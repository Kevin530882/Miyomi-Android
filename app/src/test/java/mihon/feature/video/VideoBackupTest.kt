package mihon.feature.video

import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.data.backup.BackupReader
import eu.kanade.tachiyomi.data.backup.BackupWriter
import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.restore.RestoreOptions
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import okio.Buffer
import org.junit.jupiter.api.Test

class VideoBackupTest {
    private val title =
        VideoTitle(
            id = 9,
            sourceId = 9_007_199_254_740_999,
            url = "/series",
            title = "Example",
            favorite = true,
            categories = listOf("Anime", "18+"),
        )
    private val episode =
        VideoEpisode(
            id = 41,
            titleId = 9,
            url = "/episode",
            name = "Episode 2",
            number = 2f,
            position = 45_000,
            duration = 90_000,
            watchedMillis = 40_000,
        )
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `video-only stream preserves progress categories and tracking without comic entries`() {
        val data =
            VideoBackupData(
                entries = listOf(VideoBackupEntry(title, listOf(episode), listOf(VideoTracking(9, 2, 300, 12, 1)))),
            )
        val buffer = Buffer()
        BackupWriter(buffer, ProtoBuf).writeMetadata(Backup(emptyList(), backupVideos = json.encodeToString(data)))
        val reader = BackupReader(buffer, ProtoBuf)
        reader.nextEntry() shouldBe false
        json.decodeFromString<VideoBackupData>(reader.readMetadata().backupVideos!!) shouldBe data
    }

    @Test
    fun `old comic backup without a video payload remains readable`() {
        val bytes = ProtoBuf.encodeToByteArray(Backup.serializer(), Backup(emptyList()))
        BackupReader(Buffer().write(bytes), ProtoBuf).readMetadata().backupVideos shouldBe null
    }

    @Test
    fun `video selections round trip and old saved option arrays enable videos`() {
        BackupOptions.fromBooleanArray(BackupOptions(videos = false).asBooleanArray()).videos shouldBe false
        RestoreOptions.fromBooleanArray(RestoreOptions(videos = false).asBooleanArray()).videos shouldBe false
        BackupOptions.fromBooleanArray(BooleanArray(10)).videos shouldBe true
        RestoreOptions.fromBooleanArray(BooleanArray(5)).videos shouldBe true
        BackupOptions(
            libraryEntries = false,
            categories = false,
            appSettings = false,
            extensionStores = false,
            sourceSettings = false,
        ).canCreate() shouldBe
            true
    }

    @Test
    fun `old title JSON keeps its previous library category`() {
        json.decodeFromString<VideoTitle>(
            """{"sourceId":7,"url":"/movie","title":"Movie","kind":"MOVIE","favorite":true}""",
        ).libraryCategories() shouldBe
            listOf("Movie/Series")
    }

    @Test
    fun `older restored progress never erases newer local viewing history`() {
        val local = episode.copy(position = 70_000, watchedMillis = 65_000, watched = true)
        val merged = mergeVideoEpisode(local, episode.copy(id = 8, titleId = 100))
        merged.position shouldBe 70_000
        merged.watchedMillis shouldBe 65_000
        merged.watched shouldBe true
        merged.id shouldBe local.id
        merged.titleId shouldBe local.titleId
    }

    @Test
    fun `newer backup can restore a deliberate seek backwards without duplicating viewing time`() {
        val merged = mergeVideoEpisode(episode, episode.copy(position = 10_000, watchedMillis = 50_000))
        merged.position shouldBe 10_000
        merged.watchedMillis shouldBe 50_000
    }

    @Test
    fun `episode ordering starts at one and resume chooses an unfinished episode`() {
        val first = episode.copy(number = 1f, watched = true)
        val third = episode.copy(number = 3f, position = 0)
        orderedVideoEpisodes(listOf(third, episode, first)).map { it.number } shouldBe listOf(1f, 2f, 3f)
        resumeVideoEpisode(listOf(third, episode, first)) shouldBe episode
    }

    @Test
    fun `metadata refresh retains a catalog cover fallback and selected categories`() {
        val before = title.copy(cover = "https://example.org/catalog.jpg")
        val details = SAnime.create().apply { thumbnail_url = "https://example.org/details.jpg" }
        val updated = before.withDetails(details)
        updated.cover shouldBe details.thumbnail_url
        updated.catalogCover shouldBe before.cover
        updated.categories shouldBe before.categories
    }

    @Test
    fun `video export honors disabled videos while preserving selected repositories`() = runTest {
        val store = mockk<VideoStore>()
        val manager = mockk<VideoExtensionManager>()
        val repository =
            VideoRepository(
                "https://example.org/index.pb",
                "Example",
                "a".repeat(64),
                "https://example.org",
                false,
                null,
            )
        every { manager.repositories } returns MutableStateFlow(listOf(repository))
        val payload = VideoBackup(store, manager, json).create(BackupOptions(videos = false))!!
        val data = json.decodeFromString<VideoBackupData>(payload)
        data.entries shouldBe emptyList()
        data.repositories shouldBe listOf(repository)
        coVerify(exactly = 0) { store.backupEntries(any()) }
    }

    @Test
    fun `video restore respects an excluded video library`() = runTest {
        val store = mockk<VideoStore>()
        val manager = mockk<VideoExtensionManager>()
        val payload = json.encodeToString(VideoBackupData(entries = listOf(VideoBackupEntry(title, listOf(episode)))))
        VideoBackup(store, manager, json).restore(payload, RestoreOptions(videos = false, extensionStores = false))
        coVerify(exactly = 0) { store.restoreEntries(any(), any()) }
    }

    @Test
    fun `video restore delegates category selection and progress together`() = runTest {
        val store = mockk<VideoStore>()
        val manager = mockk<VideoExtensionManager>()
        val entries = listOf(VideoBackupEntry(title, listOf(episode)))
        coEvery { store.restoreEntries(any(), any()) } returns Unit
        VideoBackup(
            store,
            manager,
            json,
        ).restore(
            json.encodeToString(VideoBackupData(entries = entries)),
            RestoreOptions(categories = false, extensionStores = false),
        )
        coVerify(exactly = 1) { store.restoreEntries(entries, false) }
    }
}
