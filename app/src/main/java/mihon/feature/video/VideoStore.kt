package mihon.feature.video

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import tachiyomi.domain.category.model.Category

/** Separate schema keeps existing comic libraries, backups, and tracker IDs intact. */
@Inject
@SingleIn(AppScope::class)
class VideoStore(
    context: Context,
    private val json: Json,
    @mihon.core.metro.AppCoroutineScope private val applicationScope: kotlinx.coroutines.CoroutineScope,
) : SQLiteOpenHelper(context, "video_media.db", null, 4) {
    private val parityPreferences = context.getSharedPreferences("video_library_display", Context.MODE_PRIVATE)
    val lastLibraryUpdate = MutableStateFlow(parityPreferences.getLong("last_library_update", 0L))
    internal fun recordLibraryUpdate() {
        val now = System.currentTimeMillis()
        parityPreferences.edit().putLong("last_library_update", now).apply()
        lastLibraryUpdate.value = now
    }
    private val revision = MutableStateFlow(0L)
    private val trackLock = Mutex()
    private val notesLock = Mutex()
    internal fun saveNotes(titleId: Long, notes: String) {
        applicationScope.launch {
            notesLock.withLock { title(titleId)?.let { save(it.copy(notes = notes)) } }
        }
    }
    private val categoryLock = Mutex()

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
        createCategoriesAndHistory(db)
        createParityColumns(db)
        db.execSQL("ALTER TABLE categories ADD COLUMN position INTEGER NOT NULL DEFAULT 0")
    }

    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createCategoriesAndHistory(db)
            // Earlier releases did not store viewing dates; retain those entries at upgrade time.
            db.execSQL(
                "UPDATE episodes SET last_watched=? WHERE watched_ms>0 OR position>0 OR watched=1",
                arrayOf(System.currentTimeMillis()),
            )
            // Existing assignments become ordinary editable categories. No title or episode is removed.
            db.rawQuery("SELECT id, data FROM titles", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val title = json.decodeFromString<VideoTitle>(cursor.getString(1))
                    val migrated = title.copy(categories = title.legacyLibraryCategories())
                    db.execSQL(
                        "UPDATE titles SET data=? WHERE id=?",
                        arrayOf<Any>(json.encodeToString(migrated), cursor.getLong(0)),
                    )
                    migrated.libraryCategories().forEach { name ->
                        if (name !=
                            "Default"
                        ) {
                            db.execSQL("INSERT OR IGNORE INTO categories(name) VALUES(?)", arrayOf(name))
                        }
                    }
                }
            }
        }
        if (oldVersion < 4) createParityColumns(db)
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE categories ADD COLUMN position INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE categories SET position=id")
        }
    }

    private fun createParityColumns(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE episodes ADD COLUMN bookmark INTEGER NOT NULL DEFAULT 0")
    }

    private fun createCategoriesAndHistory(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE categories (id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE)")
        db.execSQL("ALTER TABLE episodes ADD COLUMN last_watched INTEGER NOT NULL DEFAULT 0")
    }

    private fun categoriesInternal() = readableDatabase.rawQuery(
        "SELECT name FROM categories ORDER BY position, id",
        null,
    ).use { c ->
        buildList {
            add("Default")
            while (c.moveToNext()) add(c.getString(0))
        }
    }

    val categories = revision.map { categoriesInternal() }.flowOn(Dispatchers.IO)
    val categoryDefinitions = revision.map {
        readableDatabase.rawQuery("SELECT id, name, position FROM categories ORDER BY position, id", null).use { c ->
            buildList {
                while (c.moveToNext()) add(Category(c.getLong(0), c.getString(1), c.getLong(2), 0))
            }
        }
    }.flowOn(Dispatchers.IO)

    suspend fun reorderCategory(name: String, newIndex: Int) = categoryLock.withLock {
        withContext(Dispatchers.IO) {
            val names = categoriesInternal().filterNot { it == "Default" }.toMutableList()
            if (!names.remove(name)) return@withContext
            names.add(newIndex.coerceIn(0, names.size), name)
            val db = writableDatabase
            db.beginTransaction()
            try {
                names.forEachIndexed { index, category ->
                    db.execSQL("UPDATE categories SET position=? WHERE name=?", arrayOf<Any>(index, category))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            revision.update { it + 1 }
        }
    }
    suspend fun categoryNames() = withContext(Dispatchers.IO) { categoriesInternal() }

    suspend fun createCategory(name: String) = withContext(Dispatchers.IO) {
        val value = name.trim()
        require(value.isNotBlank() && !value.equals("Default", true)) { "Choose a category name other than Default" }
        require(categoriesInternal().none { it.equals(value, true) }) { "Category already exists" }
        writableDatabase.execSQL(
            "INSERT INTO categories(name,position) VALUES(?," +
                "(SELECT COALESCE(MAX(position),0)+1 FROM categories))",
            arrayOf(value),
        )
        revision.update { it + 1 }
    }

    suspend fun changeCategory(old: String, replacement: String?) = withContext(Dispatchers.IO) {
        require(old != "Default") { "Default is a system category" }
        val next = replacement?.trim()
        require(
            next == null || (
                next.isNotBlank() && categoriesInternal().none {
                    it != old && it.equals(next, true)
                }
                ),
        ) {
            "Choose a unique category name"
        }
        val db = writableDatabase
        db.beginTransaction()
        try {
            titlesInternal().filter { old in it.libraryCategories() }.forEach { title ->
                val updated = title.copy(
                    categories = title.libraryCategories().flatMap {
                        if (it == old) listOfNotNull(next) else listOf(it)
                    }.ifEmpty { listOf("Default") },
                )
                db.execSQL("UPDATE titles SET data=? WHERE id=?", arrayOf<Any>(json.encodeToString(updated), title.id))
            }
            if (next == null) {
                db.delete("categories", "name=?", arrayOf(old))
            } else {
                db.execSQL("UPDATE categories SET name=? WHERE name=?", arrayOf(next, old))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        revision.update { it + 1 }
    }

    val history = revision.map {
        titlesInternal().flatMap { title ->
            val episodes = episodesInternal(title.id)
            episodes.filter { it.lastWatched > 0 }.map { VideoHistoryEntry(title, it, episodes.size) }
        }.sortedByDescending { it.episode.lastWatched }
    }.flowOn(Dispatchers.IO)

    val statistics = revision.map {
        val titles = titlesInternal()
        val episodes = titles.flatMap { episodesInternal(it.id) }
        val libraryIds = titles.filter { it.favorite }.map { it.id }.toSet()
        val libraryEpisodes = episodes.filter { it.titleId in libraryIds }
        VideoStatistics(
            titles.count { it.favorite },
            libraryEpisodes.size,
            libraryEpisodes.count { it.watched },
            episodes.sumOf { it.watchedMillis },
            titles.count { title ->
                title.favorite &&
                    episodes.filter { it.titleId == title.id }.let { it.isNotEmpty() && it.all { e -> e.watched } }
            },
        )
    }.flowOn(Dispatchers.IO)

    suspend fun clearHistory(episodeId: Long? = null) = withContext(Dispatchers.IO) {
        writableDatabase.execSQL(
            "UPDATE episodes SET last_watched=0" + if (episodeId == null) "" else " WHERE id=?",
            if (episodeId == null) emptyArray<Any>() else arrayOf<Any>(episodeId),
        )
        revision.update { it + 1 }
    }

    internal val libraryEntries = revision.map {
        titlesInternal(true).map { title ->
            VideoLibraryEntry(title, episodesInternal(title.id), tracksInternal(title.id))
        }
    }.flowOn(Dispatchers.IO)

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

    suspend fun backupEntries(options: BackupOptions) = withContext(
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
                    title = if (options.categories) title else title.copy(categories = listOf("Default")),
                    episodes = if (options.chapters) {
                        episodesInternal(title.id).map {
                            if (options.history) {
                                it
                            } else {
                                it.copy(
                                    watchedMillis = 0,
                                    lastWatched = 0,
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
                    notes = entry.title.notes.ifBlank { existing?.notes.orEmpty() },
                    categories = if (restoreCategories) {
                        (
                            existing?.libraryCategories().orEmpty() +
                                entry.title.libraryCategories()
                            ).distinct()
                    } else {
                        existing?.libraryCategories() ?: listOf("Default")
                    },
                )
                if (restoreCategories) {
                    title.libraryCategories().filterNot { it == "Default" }.forEach { name ->
                        db.execSQL("INSERT OR IGNORE INTO categories(name) VALUES(?)", arrayOf(name))
                    }
                }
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
                        put("last_watched", episode.lastWatched)
                        put("bookmark", if (episode.bookmark) 1 else 0)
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

    fun titleFlow(titleId: Long) = revision.map {
        titlesInternal().firstOrNull { title -> title.id == titleId }
    }.flowOn(Dispatchers.IO)

    fun tracksFlow(titleId: Long) = revision.map { tracksInternal(titleId) }.flowOn(Dispatchers.IO)

    fun episodesFlow(titleId: Long) = revision.map { episodesInternal(titleId) }.flowOn(Dispatchers.IO)
    suspend fun episodes(titleId: Long) = withContext(Dispatchers.IO) { episodesInternal(titleId) }
    suspend fun episode(id: Long) = withContext(Dispatchers.IO) {
        readableDatabase.rawQuery("SELECT title_id FROM episodes WHERE id=?", arrayOf(id.toString())).use {
            if (it.moveToFirst()) episodesInternal(it.getLong(0)).firstOrNull { e -> e.id == id } else null
        }
    }

    private fun episodesInternal(titleId: Long): List<VideoEpisode> = readableDatabase.query(
        "episodes",
        arrayOf("id", "data", "position", "duration", "watched", "fetched", "watched_ms", "last_watched", "bookmark"),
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
                        lastWatched = c.getLong(7),
                        bookmark = c.getInt(8) != 0,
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
                "watched_ms=watched_ms+?, last_watched=CASE WHEN ? > 0 THEN ? ELSE last_watched END WHERE id=?",
            arrayOf(
                position.coerceAtLeast(0),
                duration.coerceAtLeast(0),
                if (watched) 1 else 0,
                playedMillis.coerceAtLeast(0),
                playedMillis.coerceAtLeast(0),
                System.currentTimeMillis(),
                id,
            ),
        )
        revision.update { it + 1 }
    }

    suspend fun tracks(titleId: Long): List<VideoTracking> = withContext(Dispatchers.IO) { tracksInternal(titleId) }

    suspend fun migrate(
        originalId: Long,
        targetId: Long,
        copy: Boolean,
        progress: Boolean,
        categories: Boolean,
        tracking: Boolean,
    ) = withContext(Dispatchers.IO) {
        require(originalId != targetId)
        val db = writableDatabase
        db.beginTransaction()
        try {
            val original = titlesInternal().first { it.id == originalId }
            val target = titlesInternal().first { it.id == targetId }
            val updated = target.copy(
                favorite = true,
                notes = target.notes.ifBlank { original.notes },
                categories = if (categories) {
                    (target.categories + original.libraryCategories()).distinct()
                } else {
                    target.categories
                },
            )
            db.execSQL(
                "UPDATE titles SET data=?, favorite=1 WHERE id=?",
                arrayOf<Any>(json.encodeToString(updated), targetId),
            )
            if (progress) {
                val previous = episodesInternal(originalId)
                episodesInternal(targetId).forEach { episode ->
                    val match = migrationEpisodeMatch(episode, previous) ?: return@forEach
                    val merged = migrationEpisodeProgress(episode, match)
                    db.execSQL(
                        "UPDATE episodes SET position=?, duration=?, watched=?, watched_ms=?, last_watched=?, bookmark=? WHERE id=?",
                        arrayOf<Any>(
                            merged.position,
                            merged.duration,
                            if (merged.watched) 1 else 0,
                            merged.watchedMillis,
                            merged.lastWatched,
                            if (merged.bookmark) 1 else 0,
                            episode.id,
                        ),
                    )
                }
            }
            if (tracking) {
                tracksInternal(originalId).forEach { track ->
                    db.insertWithOnConflict(
                        "tracking",
                        null,
                        ContentValues().apply {
                            put("title_id", targetId)
                            put("tracker", track.trackerId)
                            put("data", json.encodeToString(track.copy(titleId = targetId)))
                        },
                        SQLiteDatabase.CONFLICT_IGNORE,
                    )
                }
            }
            if (!copy) db.execSQL("UPDATE titles SET favorite=0 WHERE id=?", arrayOf(originalId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        revision.update { it + 1 }
    }

    suspend fun bookmarkEpisodes(ids: Set<Long>, bookmark: Boolean) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEach {
                db.execSQL("UPDATE episodes SET bookmark=? WHERE id=?", arrayOf<Any>(if (bookmark) 1 else 0, it))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        revision.update { it + 1 }
    }

    suspend fun markEpisodesWatched(ids: Set<Long>, watched: Boolean) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEach {
                db.execSQL(
                    "UPDATE episodes SET watched=?, position=0 WHERE id=?",
                    arrayOf<Any>(if (watched) 1 else 0, it),
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        revision.update { it + 1 }
    }

    // Use the same substring / tracker-identity match as manga.sq:getDuplicateLibraryManga.
    suspend fun duplicates(title: VideoTitle): List<VideoTitle> = withContext(Dispatchers.IO) {
        val tracks = tracksInternal(title.id)
        titlesInternal(true).filter { candidate ->
            candidate.id != title.id && (
                readableDatabase.rawQuery(
                    "SELECT trim(?) != '' AND lower(?) LIKE '%' || lower(?) || '%'",
                    arrayOf(title.title, candidate.title, title.title),
                ).use { it.moveToFirst() && it.getInt(0) != 0 } ||
                    tracksInternal(candidate.id).any { other ->
                        tracks.any {
                            it.mediaId != 0L && it.trackerId == other.trackerId && it.mediaId == other.mediaId
                        }
                    }
                )
        }
    }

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

internal data class VideoLibraryEntry(
    val title: VideoTitle,
    val episodes: List<VideoEpisode>,
    val tracking: List<VideoTracking>,
)
