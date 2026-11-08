package eu.kanade.tachiyomi.data.backup.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class Backup(
    @ProtoNumber(1) val backupManga: List<BackupManga>,
    @ProtoNumber(2) var backupCategories: List<BackupCategory> = emptyList(),
    // @ProtoNumber(100) var backupBrokenSources, legacy source model with non-compliant proto number,
    @ProtoNumber(101) var backupSources: List<BackupSource> = emptyList(),
    @ProtoNumber(104) var backupPreferences: List<BackupPreference> = emptyList(),
    @ProtoNumber(105) var backupSourcePreferences: List<BackupSourcePreferences> = emptyList(),
    @ProtoNumber(106) var backupExtensionStores: List<BackupExtensionStore> = emptyList(),
    // Versioned video payload is separate from comic source, title and category IDs.
    @ProtoNumber(200) val backupVideos: String? = null,
    @ProtoNumber(201) val backupInstalledExtensions: List<BackupInstalledExtension> = emptyList(),
    // Runtime readers skip these blobs when reading metadata. Writers stream one APK at a time.
    @ProtoNumber(202) val backupExtensionApks: List<ByteArray> = emptyList(),
)
