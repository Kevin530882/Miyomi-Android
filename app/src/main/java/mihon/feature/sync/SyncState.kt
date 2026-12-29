package mihon.feature.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

internal val syncJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

internal fun selectSyncValue(before: JsonElement?, current: JsonElement, incoming: JsonElement?): JsonElement =
    if (before != null && before != current) current else incoming ?: current

@Serializable
data class SyncKey(val kind: String, val sourceId: String, val url: String, val unitUrl: String = "", val field: String)

@Serializable
data class SyncRecord(val key: SyncKey, val value: JsonElement, val revision: Long, val device: String)

@Serializable
data class SyncDocument(val version: Int = 1, val records: List<SyncRecord> = emptyList())

/** Each field has its own logical clock, including false membership/read/watched values. */
internal fun mergeSyncRecords(first: List<SyncRecord>, second: List<SyncRecord>): List<SyncRecord> =
    (first + second).groupBy { it.key }.values.map { versions ->
        versions.maxWith(compareBy<SyncRecord> { it.revision }.thenBy { it.device })
    }

@Serializable
internal data class SyncLocalState(
    val records: List<SyncRecord> = emptyList(),
    val observed: List<SyncRecord> = emptyList(),
)

internal fun captureSyncChanges(
    state: SyncLocalState,
    snapshot: Map<SyncKey, JsonElement>,
    device: String,
): SyncLocalState {
    val old = state.observed.associate { it.key to it.value }
    val revision = (state.records.maxOfOrNull { it.revision } ?: 0) + 1
    val changes = snapshot.filter { (key, value) -> old[key] != value }.map { (key, value) ->
        SyncRecord(key, value, revision, device)
    }
    return SyncLocalState(
        mergeSyncRecords(state.records, changes),
        snapshot.map { (key, value) -> SyncRecord(key, value, 0, "") },
    )
}
