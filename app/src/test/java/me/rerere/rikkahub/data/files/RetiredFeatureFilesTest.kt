package me.rerere.rikkahub.data.files

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RetiredFeatureFilesTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private fun root() = temporary.newFolder()
    private fun file(parent: File, path: String): File = File(parent, path).apply {
        parentFile!!.mkdirs()
        writeText("fixture")
    }

    @Test
    fun `only the exact unreferenced background and its inventory entry are deleted`() = runTest {
        val files = root()
        val old = file(files, "upload/background.png")
        val shared = file(files, "upload/shared.png")
        val chat = file(files, "upload/chat.png")
        val inventory = mutableListOf<String>()
        val cleaner = RetiredFeatureFiles(files, root())
        val result = cleaner.cleanBackgrounds(
            setOf("upload/background.png", shared.toURI().toString()),
            hasReference = { it.name == "shared.png" },
            forgetManagedFile = { inventory += it },
        )
        assertFalse(old.exists())
        assertTrue(shared.exists())
        assertTrue(chat.exists())
        assertEquals(listOf("upload/background.png"), inventory)
        assertEquals(2, result.completed.size)
        assertEquals(1, result.deleted)
    }

    @Test
    fun `all references are checked before deletion and unreadable references retain every file`() = runTest {
        val files = root()
        val first = file(files, "upload/first.png")
        val second = file(files, "upload/second.png")
        var reads = 0
        val result = runCatching {
            RetiredFeatureFiles(files, root()).cleanBackgrounds(
                setOf("upload/first.png", "upload/second.png"),
                hasReference = { if (++reads == 2) error("reference read failed") else false },
                forgetManagedFile = { error("must not delete") },
            )
        }
        assertTrue(result.isFailure)
        assertTrue(first.exists())
        assertTrue(second.exists())
    }

    @Test
    fun `external paths traversal directories and symlinks are never background candidates`() = runTest {
        val files = root()
        val outside = file(root(), "external.png")
        val upload = File(files, "upload").apply { mkdirs() }
        val linked = File(upload, "linked.png")
        Files.createSymbolicLink(linked.toPath(), outside.toPath())
        val cleaner = RetiredFeatureFiles(files, root())
        val paths = setOf(outside.path, "../external.png", "upload/../external.png", "https://example.org/a.png",
            "file://other-host${outside.path}", "upload", "upload/linked.png", "upload/./a.png")
        paths.forEach { assertNull(it, cleaner.backgroundFile(it)) }
        val result = cleaner.cleanBackgrounds(paths, { error("external paths must not be read") }, { error("must not delete") })
        assertEquals(paths, result.completed)
        assertTrue(outside.exists())
        assertTrue(Files.isSymbolicLink(linked.toPath()))
    }

    @Test
    fun `a symlinked upload folder cannot expose outside files`() {
        val files = root()
        val outside = root()
        file(outside, "background.png")
        Files.createSymbolicLink(File(files, "upload").toPath(), outside.toPath())
        assertNull(RetiredFeatureFiles(files, root()).backgroundFile("upload/background.png"))
    }

    @Test
    fun `old runtime directories are removed without touching external models or symlink targets`() {
        val files = root()
        val cache = root()
        val model = file(files, "litert-models/model.litertlm")
        val partial = file(files, "litert-models/.importing-123.tmp")
        val runtime = file(cache, "litertlm/kernel.cache")
        val retained = file(files, "upload/model.gguf")
        val outside = file(root(), "model.onnx")
        Files.createSymbolicLink(File(files, "litert-models/linked").toPath(), outside.toPath())
        val cleaner = RetiredFeatureFiles(files, cache)
        assertTrue(cleaner.cleanLocalRuntime())
        assertFalse(model.exists())
        assertFalse(partial.exists())
        assertFalse(runtime.exists())
        assertTrue(retained.exists())
        assertTrue(outside.exists())
        assertTrue(cleaner.cleanLocalRuntime())
    }

    @Test
    fun `a symlinked legacy directory is not followed or treated as cleaned`() {
        val files = root()
        val outside = root()
        val model = file(outside, "model.litertlm")
        Files.createSymbolicLink(File(files, "litert-models").toPath(), outside.toPath())
        assertFalse(RetiredFeatureFiles(files, root()).cleanLocalRuntime())
        assertTrue(model.exists())
    }

    @Test
    fun `failed inventory update can be retried after the file has already been removed`() = runTest {
        val files = root()
        val background = file(files, "upload/old.png")
        val cleaner = RetiredFeatureFiles(files, root())
        val paths = setOf("upload/old.png")
        assertTrue(runCatching {
            cleaner.cleanBackgrounds(paths, { false }, { error("database temporarily unavailable") })
        }.isFailure)
        assertFalse(background.exists())
        val inventory = mutableListOf<String>()
        val retried = cleaner.cleanBackgrounds(paths, { false }, { inventory += it })
        assertEquals(paths, retried.completed)
        assertEquals(listOf("upload/old.png"), inventory)
    }
}
