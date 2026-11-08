package eu.kanade.tachiyomi.data.backup.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
enum class BackupExtensionKind { COMIC, VIDEO }

/** Small manifest entry; APK bytes are streamed separately in the same order in field 202. */
@Serializable
data class BackupInstalledExtension(
    @ProtoNumber(1) val kind: BackupExtensionKind,
    @ProtoNumber(2) val packageName: String,
    @ProtoNumber(3) val versionCode: Long,
    @ProtoNumber(4) val sha256: String,
    @ProtoNumber(5) val signatures: List<String>,
    @ProtoNumber(6) val sourceIds: List<Long> = emptyList(),
)
