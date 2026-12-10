package me.rerere.rikkahub.data.files

import kotlinx.coroutines.runBlocking
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.uuid.Uuid

class ToolOutputGarbageCollectorTest {
    @get:Rule val temporary = TemporaryFolder()
    private val owner = Uuid.random().toString()

    @Test
    fun `any persisted branch or draft keeps an archive and only an unreferenced archive is collected`() = runBlocking {
        val root = temporary.newFolder()
        val shell = temporary.newFolder()
        val writer = ToolOutputStore(root, shell)
        val persisted = writer.save(owner, listOf(UIMessagePart.Text("shared with a fork")))
        val draft = writer.save(owner, listOf(UIMessagePart.Text("unfinished generation")))
        val orphan = writer.save(owner, listOf(UIMessagePart.Text("deleted conversation")))
        File(shell, "${orphan.id}.txt").writeText("shell copy")
        val store = ToolOutputStore(root, shell) // A fresh process may collect old results.
        val collected = collectToolOutputGarbage(store, Long.MAX_VALUE, { setOf(draft.id) }, { it == persisted.id })
        assertEquals(1, collected)
        assertTrue(File(File(root, owner), persisted.archiveName).exists())
        assertTrue(File(File(root, owner), draft.archiveName).exists())
        assertFalse(File(File(root, owner), orphan.archiveName).exists())
        assertFalse(File(shell, "${orphan.id}.txt").exists())
    }

    @Test
    fun `unreadable draft or database retains all candidate files`() = runBlocking {
        val root = temporary.newFolder()
        val writer = ToolOutputStore(root)
        val saved = writer.save(owner, listOf(UIMessagePart.Text("original")))
        val store = ToolOutputStore(root)
        assertTrue(runCatching {
            collectToolOutputGarbage(store, Long.MAX_VALUE, { error("draft unreadable") }, { false })
        }.isFailure)
        assertTrue(runCatching {
            collectToolOutputGarbage(store, Long.MAX_VALUE, { emptySet() }, { error("DB unavailable") })
        }.isFailure)
        assertTrue(File(File(root, owner), saved.archiveName).exists())
    }

    @Test
    fun `recent files are retained and stale partials use exact-file cleanup`() = runBlocking {
        val root = temporary.newFolder()
        val writer = ToolOutputStore(root)
        val saved = writer.save(owner, listOf(UIMessagePart.Text("recent")))
        val partialId = Uuid.random().toString()
        val partial = File(File(root, owner), "$partialId.json.partial").apply { writeText("incomplete"); setLastModified(1) }
        val unrelated = File(partial.parentFile, "user-file.txt").apply { writeText("keep") }
        val store = ToolOutputStore(root)
        assertEquals(1, collectToolOutputGarbage(store, 2, { emptySet() }, { false }))
        assertFalse(partial.exists())
        assertTrue(unrelated.exists())
        assertTrue(File(File(root, owner), saved.archiveName).exists())
    }
}
