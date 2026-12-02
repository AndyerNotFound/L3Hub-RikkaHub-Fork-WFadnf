package me.rerere.workspace

import org.junit.Assert.assertEquals
import org.junit.Test

class WorkspacePathMaskTest {
    private val root = "/home/alice/repos/project"

    @Test
    fun `disabled mask keeps real paths`() {
        assertEquals(root, WorkspacePathMask.displayRoot(root, enabled = false))
        assertEquals(root, WorkspacePathMask.resolve(root, root, enabled = false))
        assertEquals("$root/src/a.kt", WorkspacePathMask.displayPath(root, "$root/src/a.kt", enabled = false))
        assertEquals("cd $root && pwd", WorkspacePathMask.maskText(root, "cd $root && pwd", enabled = false))
    }

    @Test
    fun `root and children map to tilde alias`() {
        assertEquals("~/", WorkspacePathMask.displayRoot(root, enabled = true))
        assertEquals("~/", WorkspacePathMask.displayPath(root, root, enabled = true))
        assertEquals("~/src/a.kt", WorkspacePathMask.displayPath(root, "$root/src/a.kt", enabled = true))
    }

    @Test
    fun `alias resolves back to real path`() {
        assertEquals(root, WorkspacePathMask.resolve(root, "~", enabled = true))
        assertEquals(root, WorkspacePathMask.resolve(root, "~/", enabled = true))
        assertEquals("$root/src/a.kt", WorkspacePathMask.resolve(root, "~/src/a.kt", enabled = true))
        assertEquals("$root/src/a.kt", WorkspacePathMask.resolve(root, "$root/src/a.kt", enabled = true))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `alias cannot escape the root`() {
        WorkspacePathMask.resolve(root, "~/../etc", enabled = true)
    }

    @Test
    fun `similar directory names are not masked`() {
        val text = "cp $root/file $root-other/file"
        val masked = WorkspacePathMask.maskText(root, text, enabled = true)
        assertEquals("cp ~/file $root-other/file", masked)
    }

    @Test
    fun `text mask keeps root slash structure`() {
        assertEquals("ls ~/ && pwd", WorkspacePathMask.maskText(root, "ls $root/ && pwd", enabled = true))
        assertEquals("file is at ~/", WorkspacePathMask.maskText(root, "file is at $root", enabled = true))
    }

    @Test
    fun `slash root is not rewritten as free text`() {
        assertEquals("/etc/hostname", WorkspacePathMask.maskText("/", "/etc/hostname", enabled = true))
        assertEquals("~/", WorkspacePathMask.displayPath("/", "/", enabled = true))
        assertEquals("~/etc", WorkspacePathMask.displayPath("/", "/etc", enabled = true))
    }
}
