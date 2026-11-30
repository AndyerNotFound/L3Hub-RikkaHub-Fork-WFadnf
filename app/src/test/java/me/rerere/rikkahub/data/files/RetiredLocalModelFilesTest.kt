/*
 * Keep this file's fixture names together: a renamed directory or a new neighbour should make the
 * "keeps sibling files" case fail instead of silently widening the cleanup.
 */
package me.rerere.rikkahub.data.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException

/**
 * 退役本地推理目录的清理：删的是这两个专用目录本身，不是别的模型文件。
 *
 * 目录里的东西没有固定形态 —— 模型文件名跟用户选的文件走，进程被杀时会留下
 * `.importing-*.tmp`，运行时缓存是嵌套的，还可能混着软链。这里逐条盯着
 * 「该删的删干净、不该动的原样留着」。
 */
class RetiredLocalModelFilesTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private fun filesRoot() = File(temporary.root, "files")

    private fun cacheRoot() = File(temporary.root, "cache")

    private fun modelDirectory() = File(filesRoot(), "litert-models")

    private fun cacheDirectory() = File(cacheRoot(), "litertlm")

    private fun write(file: File, contents: String): File {
        file.parentFile?.let { parent ->
            assertTrue("建不出父目录: $parent", parent.isDirectory || parent.mkdirs())
        }
        Files.write(file.toPath(), contents.toByteArray(StandardCharsets.UTF_8))
        return file
    }

    private fun read(file: File): String =
        String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)

    /** FAT / exFAT 之类的文件系统不支持软链，返回 false 让调用方跳过。 */
    private fun link(target: File, link: File): Boolean {
        link.parentFile?.mkdirs()
        return try {
            Files.createSymbolicLink(link.toPath(), target.toPath())
            true
        } catch (error: IOException) {
            false
        } catch (error: UnsupportedOperationException) {
            false
        } catch (error: SecurityException) {
            false
        }
    }

    private fun existsNoFollow(file: File): Boolean =
        Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)

    private fun cleanup(): List<RetiredLocalModelFiles.Failure> =
        RetiredLocalModelFiles.cleanup(filesRoot(), cacheRoot())

    @Test
    fun `deletes model directory with arbitrary names and leftovers`() {
        write(File(modelDirectory(), "qwen3-0.6b.litertlm"), "weights")
        // 导入时文件名跟着用户选的文件走，空格、括号、中文都会出现
        write(File(modelDirectory(), "我的 模型 (2).litertlm"), "weights")
        write(File(modelDirectory(), "weights-without-extension"), "weights")
        // 进程被杀留下的半截临时文件，和写了一半的正式文件
        write(File(modelDirectory(), ".importing-1234567890.tmp"), "half")
        write(File(modelDirectory(), "truncated.litertlm"), "tru")

        val failures = cleanup()

        assertTrue("不应有删除失败: $failures", failures.isEmpty())
        assertFalse(modelDirectory().exists())
    }

    @Test
    fun `deletes nested runtime cache`() {
        write(File(cacheDirectory(), "engine.cache"), "cache")
        write(File(cacheDirectory(), "qwen3-0.6b/backend/gpu/kernel.bin"), "kernel")
        write(File(cacheDirectory(), "qwen3-0.6b/backend/cpu/deep/leaf.bin"), "leaf")

        val failures = cleanup()

        assertTrue("不应有删除失败: $failures", failures.isEmpty())
        assertFalse(cacheDirectory().exists())
    }

    @Test
    fun `keeps sibling files and externally located files`() {
        write(File(modelDirectory(), "stale.litertlm"), "stale")
        write(File(cacheDirectory(), "stale/engine.cache"), "stale")
        // 名字相近但不是这两个专门目录，一个都不该碰
        val siblingModel = write(File(filesRoot(), "litert-models-backup/keep.litertlm"), "keep")
        val upload = write(File(filesRoot(), "upload/photo.jpg"), "photo")
        val otherCache = write(File(cacheRoot(), "litertlm-notes.txt"), "notes")
        val externalFile = write(File(temporary.root, "external/weights.litertlm"), "external")

        val failures = cleanup()

        assertTrue("不应有删除失败: $failures", failures.isEmpty())
        assertFalse(modelDirectory().exists())
        assertFalse(cacheDirectory().exists())
        assertEquals("keep", read(siblingModel))
        assertEquals("photo", read(upload))
        assertEquals("notes", read(otherCache))
        assertEquals("external", read(externalFile))
    }

    @Test
    fun `missing directories are normal and re-runs are safe`() {
        // 全新安装：两个目录都不存在，什么也不做
        assertTrue(cleanup().isEmpty())

        write(File(modelDirectory(), "model.litertlm"), "weights")
        write(File(cacheDirectory(), "nested/engine.cache"), "cache")
        assertTrue(cleanup().isEmpty())
        assertFalse(modelDirectory().exists())
        assertFalse(cacheDirectory().exists())

        // 再来一轮：路径已经不在，仍然当成功，不抛也不报失败
        assertTrue(cleanup().isEmpty())
    }

    @Test
    fun `unlinks root symbolic link without touching its target`() {
        val elsewhere = File(temporary.root, "elsewhere")
        val outsideWeight = write(File(elsewhere, "weights.litertlm"), "outside")
        assumeTrue("需要软链支持", link(elsewhere, modelDirectory()))

        val failures = cleanup()

        assertTrue("不应有删除失败: $failures", failures.isEmpty())
        assertFalse("软链本身该被摘掉", existsNoFollow(modelDirectory()))
        assertTrue(existsNoFollow(elsewhere))
        assertEquals("outside", read(outsideWeight))
    }

    @Test
    fun `keeps a non-directory at the retired path`() {
        val placeholder = write(filesRoot(), "litert-models")
        write(File(cacheDirectory(), "engine.cache"), "cache")

        val failures = cleanup()

        // 同名普通文件不是旧模型目录：一个字节都不动，记一笔失败，也不妨碍另一个根
        assertEquals("litert-models", read(placeholder))
        assertFalse(cacheDirectory().exists())
        assertEquals("只该报这一条: $failures", 1, failures.size)
        assertEquals(modelDirectory(), failures[0].directory)
    }

    @Test
    fun `unlinks nested symbolic link without touching its target`() {
        write(File(cacheDirectory(), "engine.cache"), "cache")
        val externalDirectory = File(temporary.root, "external-cache")
        val externalFile = write(File(externalDirectory, "gpu/kernel.bin"), "kernel")
        assumeTrue("需要软链支持", link(externalDirectory, File(cacheDirectory(), "shared")))
        assumeTrue("需要软链支持", link(externalFile, File(cacheDirectory(), "kernel.link")))
        assumeTrue(
            "需要软链支持",
            link(File(temporary.root, "missing"), File(cacheDirectory(), "dangling.link")),
        )

        val failures = cleanup()

        assertTrue("不应有删除失败: $failures", failures.isEmpty())
        assertFalse(cacheDirectory().exists())
        assertTrue(existsNoFollow(externalFile))
        assertEquals("kernel", read(externalFile))
    }

    /**
     * 一个根出错只占它自己那一项，另一个照清 —— 启动时两个目录是两条独立的路。
     *
     * 触发失败用的是普通文件：`filesDir` 那个位置上放的是普通文件而不是目录，
     * 所以它该作为一条 Failure 报上来。少数平台会把 `普通文件/litert-models` 报成
     * 「不存在」，那种情况下按目录不存在处理也算合理，测试跳过而不是硬判失败。
     */
    @Test
    fun `one root failing does not hide the other`() {
        val placeholder = write(filesRoot(), "这不是目录")
        write(File(cacheDirectory(), "qwen3-0.6b/engine.cache"), "cache")

        val failures = cleanup()

        // 这两条不依赖平台差异：出事的根一个字节都没动，另一个根照清不误
        assertEquals("这不是目录", read(placeholder))
        assertFalse(cacheDirectory().exists())

        assumeTrue(
            "这个平台把 <普通文件>/litert-models 报成了 NoSuchFileException，按目录不存在处理，跳过",
            failures.size == 1,
        )
        val failure = failures[0]
        assertEquals(modelDirectory(), failure.directory)
        assertTrue("失败原因是 IOException: ${failure.error}", failure.error is IOException)
        assertFalse(
            "非 NoSuchFileException 才该报上来: ${failure.error}",
            failure.error is NoSuchFileException,
        )
    }
}
