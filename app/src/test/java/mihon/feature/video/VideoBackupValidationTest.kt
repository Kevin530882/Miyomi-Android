package mihon.feature.video

import android.net.Uri
import eu.kanade.tachiyomi.data.backup.BackupDecoder
import eu.kanade.tachiyomi.data.backup.BackupFileValidator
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
import org.junit.jupiter.api.Test

class VideoBackupValidationTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun validator(version: Int, uri: Uri): BackupFileValidator {
        val decoder = mockk<BackupDecoder>()
        val backup = Backup(
            emptyList(),
            backupVideos = json.encodeToString(
                VideoBackupData(version = version, categories = listOf("Favorites")),
            ),
        )
        every { decoder.decodeMetadata<Any>(uri, any(), any()) } returns BackupDecoder.Metadata(0, backup)
        return BackupFileValidator(mockk(), json, mockk(), mockk(), decoder)
    }

    @Test fun `both video backup formats pass the pre-restore validator`() = runTest {
        val uri = mockk<Uri>()
        for (version in 1..2) {
            validator(version, uri).validate(uri) shouldBe BackupFileValidator.Results(emptyList(), emptyList())
        }
    }

    @Test fun `pre-restore validation rejects an unsupported future video payload`() = runTest {
        val uri = mockk<Uri>()
        runCatching { validator(3, uri).validate(uri) }.exceptionOrNull()?.message shouldBe
            "Unsupported video backup version"
    }

    @Test fun `unused custom categories survive backup creation and restoration`() = runTest {
        val store = mockk<VideoStore>()
        val manager = mockk<VideoExtensionManager>()
        coEvery { store.backupEntries(any()) } returns emptyList()
        coEvery { store.categoryNames() } returns listOf("Default", "Favorites")
        every { manager.repositories } returns MutableStateFlow(emptyList())
        val backup = VideoBackup(store, manager, json)
        val payload = backup.create(BackupOptions(extensionStores = false))!!
        val data = json.decodeFromString<VideoBackupData>(payload)
        data.version shouldBe 2
        data.categories shouldBe listOf("Favorites")
        data.entries shouldBe emptyList()

        coEvery { store.categoryNames() } returns listOf("Default")
        coEvery { store.createCategory(any()) } returns Unit
        coEvery { store.restoreEntries(any(), any()) } returns Unit
        backup.restore(payload, RestoreOptions(extensionStores = false))
        coVerify { store.createCategory("Favorites") }
        coVerify { store.restoreEntries(emptyList(), true) }
    }
}
