package me.rerere.rikkahub.data.files

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.ResultQueryMode
import me.rerere.ai.ui.MAX_SELECTOR_INPUT_BYTES
import me.rerere.ai.ui.TOOL_OUTPUT_ATTACHMENT_METADATA
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.ToolExecutionStatus
import me.rerere.ai.ui.hasToolError
import me.rerere.ai.ui.withToolExecutionStatus
import me.rerere.rikkahub.utils.JsonInstant as json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.uuid.Uuid

class ToolOutputStoreTest {
    @get:Rule val temporary = TemporaryFolder()
    private val owner = Uuid.random().toString()
    private val serializer = ListSerializer(UIMessagePart.serializer())
    private val pointer = json.parseToJsonElement("""{"mode":"json_pointer","pointer":"/value"}""")
    private fun text(parts: List<UIMessagePart>) = parts.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
    private fun preview(store: ToolOutputStore, saved: ToolOutputStore.Saved) =
        store.attach(listOf(UIMessagePart.Text("preview not original")), saved)

    @Test
    fun `archive references survive message serialization and a fresh store instance`() {
        val root = temporary.newFolder()
        val store = ToolOutputStore(root)
        val output = listOf(UIMessagePart.Text("x".repeat(40_000) + "\noriginal tail"))
        val saved = store.save(owner, output)
        val restored = json.decodeFromString(serializer, json.encodeToString(serializer, preview(store, saved)))
        val selected = ToolOutputStore(root).select(restored,
            json.parseToJsonElement("""{"mode":"line_range","start_line":2,"end_line":2}"""), null)
        assertTrue(text(selected).contains("original tail"))
        assertFalse(text(selected).contains("preview not original"))
        assertEquals(setOf(saved.id), restored.toolOutputAttachmentIds())
        assertEquals(saved.bytes, store.selectionInputBytes(restored))
    }

    @Test
    fun `selectors see original multipart indexes and preserve the archived execution metadata`() {
        val root = temporary.newFolder()
        val store = ToolOutputStore(root)
        val output = listOf(
            UIMessagePart.Text("large stdout").withToolExecutionStatus(ToolExecutionStatus(exitCode = 7)),
            UIMessagePart.Text("""{"value":"original tail"}"""),
        )
        val saved = store.save(owner, output)
        val ref = preview(store, saved)
        val selected = store.select(ref, json.parseToJsonElement("""{"mode":"json_pointer","pointer":"/value","part_index":1}"""), null)
        assertTrue(text(selected).contains("original tail"))
        val archived = json.decodeFromString(serializer, File(File(root, owner), saved.archiveName).readText())
        assertEquals(output, archived)
        assertTrue(hasToolError(archived))
    }

    @Test
    fun `missing and same-length corrupted archives report bounded errors without falling back`() {
        val root = temporary.newFolder()
        val store = ToolOutputStore(root)
        val saved = store.save(owner, listOf(UIMessagePart.Text("""{"value":"private original"}""")))
        val ref = preview(store, saved)
        val archive = File(File(root, owner), saved.archiveName)
        val bytes = archive.readBytes()
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        archive.writeBytes(bytes)
        assertTrue(text(store.select(ref, pointer, null)).contains("tool_output_corrupt"))
        assertTrue(archive.delete())
        assertTrue(text(store.select(ref, pointer, null)).contains("tool_output_missing"))
        assertFalse(text(store.select(ref, pointer, null)).contains("private original"))
    }

    @Test
    fun `oversized originals remain durable but selection refuses to load them`() {
        val root = temporary.newFolder()
        val store = ToolOutputStore(root)
        val saved = store.save(owner, listOf(UIMessagePart.Text("x".repeat(MAX_SELECTOR_INPUT_BYTES + 1))))
        val ref = preview(store, saved)
        assertTrue(File(File(root, owner), saved.archiveName).isFile)
        assertTrue(text(store.select(ref, pointer, null)).contains("selector_input_too_large"))
        assertEquals(-1, store.selectionInputBytes(ref))
    }

    @Test
    fun `path traversal references and narrowed modes never expose original content`() {
        val store = ToolOutputStore(temporary.newFolder())
        val saved = store.save(owner, listOf(UIMessagePart.Text("""{"value":"private original"}""")))
        val ref = preview(store, saved)
        assertTrue(text(store.select(ref, pointer, setOf(ResultQueryMode.LINE_RANGE))).contains("mode_disabled"))
        val invalid = listOf(UIMessagePart.Text("preview", metadata = buildJsonObject {
            put(TOOL_OUTPUT_ATTACHMENT_METADATA, buildJsonObject {
                put("conversation_id", "../escape"); put("id", saved.id); put("bytes", saved.bytes)
            })
        }))
        assertTrue(text(store.select(invalid, pointer, null)).contains("reference_invalid"))
    }

    @Test
    fun `GC names are exact and new process results are protected`() {
        val root = temporary.newFolder()
        val writer = ToolOutputStore(root)
        val first = writer.save(owner, listOf(UIMessagePart.Text("one")))
        assertTrue(writer.candidates(Long.MAX_VALUE).isEmpty())
        assertFalse(writer.removeUnreferenced(first))
        val collector = ToolOutputStore(root)
        val candidates = collector.candidates(Long.MAX_VALUE)
        assertEquals(listOf(first.id), candidates.map { it.id })
        assertTrue(collector.removeUnreferenced(candidates.single()))
        assertFalse(File(File(root, owner), first.archiveName).exists())
        assertFalse(collector.removeUnreferenced(first.copy(conversationId = "../escape")))
    }
}
