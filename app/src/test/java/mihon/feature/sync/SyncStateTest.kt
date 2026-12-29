package mihon.feature.sync

import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test

class SyncStateTest {
    @Test
    fun `a local bookmark change does not discard an independent incoming read update`() {
        selectSyncValue(JsonPrimitive(false), JsonPrimitive(true), JsonPrimitive(false)) shouldBe JsonPrimitive(true)
        selectSyncValue(JsonPrimitive(false), JsonPrimitive(false), JsonPrimitive(true)) shouldBe JsonPrimitive(true)
    }
    private val read = SyncKey("comic", "123", "/title", "/chapter", "read")
    private val member = read.copy(unitUrl = "", field = "inLibrary")

    @Test
    fun `unread and removed membership propagate as explicit false values`() {
        val initial = captureSyncChanges(
            SyncLocalState(),
            mapOf(
                read to JsonPrimitive(true),
                member to JsonPrimitive(true),
            ),
            "phone",
        )
        val reset =
            captureSyncChanges(initial, mapOf(read to JsonPrimitive(false), member to JsonPrimitive(false)), "phone")
        mergeSyncRecords(initial.records, reset.records).all { it.value == JsonPrimitive(false) } shouldBe true
    }

    @Test
    fun `concurrent edits to different fields survive regardless of sync order`() {
        val a = listOf(SyncRecord(read, JsonPrimitive(true), 2, "a"))
        val b = listOf(SyncRecord(member, JsonPrimitive(false), 2, "b"))
        mergeSyncRecords(a, b).toSet() shouldBe mergeSyncRecords(b, a).toSet()
        mergeSyncRecords(a, b).size shouldBe 2
    }

    @Test
    fun `equal logical revisions use stable device ordering`() {
        val a = listOf(SyncRecord(read, JsonPrimitive(true), 2, "a"))
        val b = listOf(SyncRecord(read, JsonPrimitive(false), 2, "b"))
        mergeSyncRecords(a, b).single().value shouldBe JsonPrimitive(false)
        mergeSyncRecords(b, a).single().value shouldBe JsonPrimitive(false)
    }

    @Test
    fun `unchanged snapshots do not create new revisions`() {
        val snapshot = mapOf(read to JsonPrimitive(true))
        val state = captureSyncChanges(SyncLocalState(), snapshot, "a")
        captureSyncChanges(state, snapshot, "a") shouldBe state
    }

    @Test
    fun `wire format includes required default fields and exact source ID strings`() {
        val key = member.copy(sourceId = "9223372036854775806")
        val document = SyncDocument(records = listOf(SyncRecord(key, JsonPrimitive(true), 1, "a")))
        val wire = syncJson.parseToJsonElement(syncJson.encodeToString(document)).jsonObject
        wire["version"] shouldBe JsonPrimitive(1)
        val encodedKey = wire.getValue("records").jsonArray.single().jsonObject.getValue("key").jsonObject
        encodedKey["unitUrl"] shouldBe JsonPrimitive("")
        encodedKey["sourceId"] shouldBe JsonPrimitive("9223372036854775806")
    }

    @Test
    fun `edits during a network request advance above newly received remote revisions`() {
        val state = captureSyncChanges(SyncLocalState(), mapOf(read to JsonPrimitive(false)), "a")
        val received = listOf(SyncRecord(read, JsonPrimitive(false), 100, "b"))
        val updated = captureSyncChanges(
            state.copy(records = mergeSyncRecords(state.records, received)),
            mapOf(read to JsonPrimitive(true)),
            "a",
        )
        updated.records.single().revision shouldBe 101
        updated.records.single().value shouldBe JsonPrimitive(true)
    }
}
