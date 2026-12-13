package me.rerere.rikkahub.data.files

import kotlinx.serialization.builtins.ListSerializer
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
    private fun preview(store: ToolOutputStore, saved: ToolOutputStore.Saved) =
        store.attach(listOf(UIMessagePart.Text("preview not original")), saved)

    @Test
    fun `archive references survive message serialization`() {
        val root = temporary.newFolder()
        val store = ToolOutputStore(root)
        val output = listOf(UIMessagePart.Text("x".repeat(40_000) + "\noriginal tail"))
        val saved = store.save(owner, output)
        val restored = json.decodeFromString(serializer, json.encodeToString(serializer, preview(store, saved)))
        assertEquals(setOf(saved.id), restored.toolOutputAttachmentIds())
        assertEquals(output, json.decodeFromString(serializer, File(File(root, owner), saved.archiveName).readText()))
    }

    @Test
    fun `multipart archives preserve the archived execution metadata`() {
        val root = temporary.newFolder()
        val store = ToolOutputStore(root)
        val output = listOf(
            UIMessagePart.Text("large stdout").withToolExecutionStatus(ToolExecutionStatus(exitCode = 7)),
            UIMessagePart.Text("""{"value":"original tail"}"""),
        )
        val saved = store.save(owner, output)
        val archived = json.decodeFromString(serializer, File(File(root, owner), saved.archiveName).readText())
        assertEquals(output, archived)
        assertTrue(hasToolError(archived))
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
