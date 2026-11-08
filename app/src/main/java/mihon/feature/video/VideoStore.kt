package mihon.feature.video

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Separate schema keeps existing comic libraries, backups, and tracker IDs intact. */
@Inject
@SingleIn(AppScope::class)
class VideoStore(context: Context, private val json: Json) : SQLiteOpenHelper(context, "video_media.db", null, 1) {
    private val revision = MutableStateFlow(0L)
    private val trackLock = Mutex()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE titles (id INTEGER PRIMARY KEY, source INTEGER NOT NULL, url TEXT NOT NULL, data TEXT NOT NULL, favorite INTEGER NOT NULL DEFAULT 0, UNIQUE(source,url))",
        )
        db.execSQL(
            "CREATE TABLE episodes (id INTEGER PRIMARY KEY, title_id INTEGER NOT NULL REFERENCES titles(id) ON DELETE CASCADE, url TEXT NOT NULL, data TEXT NOT NULL, position INTEGER NOT NULL DEFAULT 0, duration INTEGER NOT NULL DEFAULT 0, watched INTEGER NOT NULL DEFAULT 0, watched_ms INTEGER NOT NULL DEFAULT 0, fetched INTEGER NOT NULL, UNIQUE(title_id,url))",
        )
        db.execSQL(
            "CREATE TABLE tracking (title_id INTEGER NOT NULL REFERENCES titles(id) ON DELETE CASCADE, tracker INTEGER NOT NULL, data TEXT NOT NULL, PRIMARY KEY(title_id,tracker))",
        )
        db.execSQL("CREATE INDEX episode_title ON episodes(title_id)")
    }

    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    val library = revision.map { titlesInternal(true) }.flowOn(Dispatchers.IO)
    val updates = revision.map {
        val favorites = titlesInternal(true).associateBy { it.id }
        favorites.values.flatMap { title ->
            episodesInternal(title.id).filter { it.fetched > 0 }.map { VideoUpdate(title, it) }
        }.sortedByDescending { it.episode.fetched }.take(500)
    }.flowOn(Dispatchers.IO)

    private fun titlesInternal(favoritesOnly: Boolean = false): List<VideoTitle> = readableDatabase.query(
        "titles",
        arrayOf("id", "data", "favorite"),
        if (favoritesOnly) "favorite=1" else null,
        null,
        null,
        null,
        "id DESC",
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                add(
                    json.decodeFromString<VideoTitle>(c.getString(1)).copy(
                        id = c.getLong(0),
                        favorite =
                        c.getInt(2) != 0,
                    ),
                )
            }
        }
    }

    suspend fun find(sourceId: Long, url: String) = withContext(Dispatchers.IO) {
        titlesInternal().firstOrNull {
            it.sourceId ==
                sourceId &&
                it.url == url
        }
    }

    suspend fun favorites() = withContext(Dispatchers.IO) { titlesInternal(true) }
    suspend fun title(id: Long) = withContext(Dispatchers.IO) { titlesInternal().firstOrNull { it.id == id } }

    suspend fun save(title: VideoTitle): VideoTitle = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put("source", title.sourceId)
            put("url", title.url)
            put("data", json.encodeToString(title))
            put("favorite", if (title.favorite) 1 else 0)
        }
        val db = writableDatabase
        db.insertWithOnConflict("titles", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        // Preserve the primary key referenced by episodes and tracking on metadata updates.
        db.update("titles", values, "source=? AND url=?", arrayOf(title.sourceId.toString(), title.url))
        val saved = titlesInternal().first { it.sourceId == title.sourceId && it.url == title.url }
        revision.update { it + 1 }
        saved
    }

    suspend fun backupEntries(options: eu.kanade.tachiyomi.data.backup.create.BackupOptions) = withContext(
        Dispatchers.IO,
    ) {
        val db = readableDatabase
        db.beginTransaction()
        try {
            titlesInternal().filter { title ->
                title.favorite ||
                    (options.readEntries && episodesInternal(title.id).any { it.position > 0 || it.watched })
            }.map { title ->
                VideoBackupEntry(
                    title = if (options.categories) title else title.copy(categories = emptyList()),
                    episodes = if (options.chapters) {
                        episodesInternal(title.id).map {
                            if (options.history) {
                                it
                            } else {
                                it.copy(
                                    watchedMillis = 0,
                                )
                            }
                        }
                    } else {
                        emptyList()
                    },
                    tracking = if (options.tracking) tracksInternal(title.id) else emptyList(),
                )
            }.also { db.setTransactionSuccessful() }
        } finally {
            db.endTransaction()
        }
    }

    suspend fun restoreEntries(entries: List<VideoBackupEntry>, restoreCategories: Boolean) = withContext(
        Dispatchers.IO,
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            entries.forEach { entry ->
                val existing = titlesInternal().firstOrNull {
                    it.sourceId == entry.title.sourceId &&
                        it.url == entry.title.url
                }
                val title = entry.title.copy(
                    id = existing?.id ?: 0,
                    favorite = entry.title.favorite || existing?.favorite == true,
                    categories = if (restoreCategories) {
                        (
                            existing?.libraryCategories().orEmpty() +
                                entry.title.libraryCategories()
                            ).distinct()
                    } else {
                        existing?.categories.orEmpty()
                    },
                )
                val values = ContentValues().apply {
                    put("source", title.sourceId)
                    put("url", title.url)
                    put("data", json.encodeToString(title))
                    put("favorite", if (title.favorite) 1 else 0)
                }
                val titleId = if (existing == null) {
                    db.insertOrThrow("titles", null, values)
                } else {
                    db.update("titles", values, "id=?", arrayOf(existing.id.toString()))
                    existing.id
                }
                val previous = episodesInternal(titleId).associateBy { it.url }
                entry.episodes.distinctBy { it.url }.forEach { incoming ->
                    val episode = mergeVideoEpisode(previous[incoming.url], incoming).copy(titleId = titleId)
                    val episodeValues = ContentValues().apply {
                        put("title_id", titleId)
                        put("url", episode.url)
                        put("data", json.encodeToString(episode))
                        put("position", episode.position.coerceAtLeast(0))
                        put("duration", episode.duration.coerceAtLeast(0))
                        put("watched", if (episode.watched) 1 else 0)
                        put("watched_ms", episode.watchedMillis.coerceAtLeast(0))
                        put("fetched", episode.fetched)
                    }
                    val prior = previous[episode.url]
                    if (prior == null) {
                        db.insertOrThrow("episodes", null, episodeValues)
                    } else {
                        db.update("episodes", episodeValues, "id=?", arrayOf(prior.id.toString()))
                    }
                }
                val tracks = tracksInternal(titleId).associateBy { it.trackerId }
                entry.tracking.forEach { incoming ->
                    val prior = tracks[incoming.trackerId]
                    val track = (
                        if (prior != null &&
                            prior.progress > incoming.progress
                        ) {
                            prior
                        } else {
                            incoming
                        }
                        ).copy(titleId = titleId)
                    db.insertWithOnConflict(
                        "tracking",
                        null,
                        ContentValues().apply {
                            put("title_id", titleId)
                            put("tracker", track.trackerId)
                            put("data", json.encodeToString(track))
                        },
                        SQLiteDatabase.CONFLICT_REPLACE,
                    )
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        revision.update { it + 1 }
    }

    fun episodesFlow(titleId: Long) = revision.map { episodesInternal(titleId) }.flowOn(Dispatchers.IO)
    suspend fun episodes(titleId: Long) = withContext(Dispatchers.IO) { episodesInternal(titleId) }
    suspend fun episode(id: Long) = withContext(Dispatchers.IO) {
        readableDatabase.rawQuery("SELECT title_id FROM episodes WHERE id=?", arrayOf(id.toString())).use {
            if (it.moveToFirst()) episodesInternal(it.getLong(0)).firstOrNull { e -> e.id == id } else null
        }
    }

    private fun episodesInternal(titleId: Long): List<VideoEpisode> = readableDatabase.query(
        "episodes",
        arrayOf("id", "data", "position", "duration", "watched", "fetched", "watched_ms"),
        "title_id=?",
        arrayOf(titleId.toString()),
        null,
        null,
        "id",
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                add(
                    json.decodeFromString<VideoEpisode>(c.getString(1)).copy(
                        id = c.getLong(0),
                        position = c.getLong(2),
                        duration = c.getLong(3),
                        watched = c.getInt(4) != 0,
                        fetched = c.getLong(5),
                        watchedMillis = c.getLong(6),
                    ),
                )
            }
        }
    }

    suspend fun syncEpisodes(titleId: Long, episodes: List<VideoEpisode>) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        val existing = episodesInternal(titleId).associateBy { it.url }
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            episodes.distinctBy { it.url }.forEach { episode ->
                val values = ContentValues().apply {
                    put("title_id", titleId)
                    put("url", episode.url)
                    put("data", json.encodeToString(episode))
                }
                if (episode.url in existing) {
                    db.update("episodes", values, "title_id=? AND url=?", arrayOf(titleId.toString(), episode.url))
                } else {
                    // The first fetch establishes a baseline; later discoveries enter Updates.
                    values.put("fetched", if (existing.isEmpty()) 0 else now)
                    db.insertOrThrow("episodes", null, values)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        revision.update { it + 1 }
    }

    suspend fun progress(
        id: Long,
        position: Long,
        duration: Long,
        watched: Boolean,
        playedMillis: Long = 0,
    ) = withContext(Dispatchers.IO) {
        writableDatabase.execSQL(
            "UPDATE episodes SET position=?, duration=MAX(duration,?), watched=MAX(watched,?), " +
                "watched_ms=watched_ms+? WHERE id=?",
            arrayOf(
                position.coerceAtLeast(0),
                duration.coerceAtLeast(0),
                if (watched) 1 else 0,
                playedMillis.coerceAtLeast(0),
                id,
            ),
        )
        revision.update { it + 1 }
    }

    suspend fun tracks(titleId: Long): List<VideoTracking> = withContext(Dispatchers.IO) { tracksInternal(titleId) }

    suspend fun markWatched(titleIds: Set<Long>, watched: Boolean) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            titleIds.forEach { id ->
                db.execSQL(
                    "UPDATE episodes SET watched=?, position=? WHERE title_id=?",
                    arrayOf(if (watched) 1 else 0, 0, id),
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        revision.update { it + 1 }
    }

    private fun tracksInternal(titleId: Long): List<VideoTracking> =
        readableDatabase.rawQuery("SELECT data FROM tracking WHERE title_id=?", arrayOf(titleId.toString())).use { c ->
            buildList { while (c.moveToNext()) add(json.decodeFromString<VideoTracking>(c.getString(0))) }
        }

    suspend fun pendingTrackTitles(): List<Long> = withContext(Dispatchers.IO) {
        readableDatabase.rawQuery("SELECT data FROM tracking", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val track = json.decodeFromString<VideoTracking>(c.getString(0))
                    if (track.dirty) add(track.titleId)
                }
            }.distinct()
        }
    }

    suspend fun updateTrack(
        titleId: Long,
        trackerId: Long,
        transform: (VideoTracking) -> VideoTracking,
    ) = trackLock.withLock {
        tracks(titleId).firstOrNull { it.trackerId == trackerId }?.let { writeTrack(transform(it)) }
    }

    suspend fun saveTrack(track: VideoTracking) = trackLock.withLock { writeTrack(track) }

    private suspend fun writeTrack(track: VideoTracking) = withContext(Dispatchers.IO) {
        writableDatabase.insertWithOnConflict(
            "tracking",
            null,
            ContentValues().apply {
                put("title_id", track.titleId)
                put("tracker", track.trackerId)
                put("data", json.encodeToString(track))
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
        revision.update { it + 1 }
    }
}
