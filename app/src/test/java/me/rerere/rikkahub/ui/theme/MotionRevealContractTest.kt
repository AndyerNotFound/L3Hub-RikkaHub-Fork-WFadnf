package me.rerere.rikkahub.ui.theme

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 收放动画的源码契约：P1 排查出来的问题都出在调用点把默认对齐当成了同侧，
 * 或者退场自己换了一档参数。这里直接贴着源码检查，跨模块（app / ui / datacenter）一起兜住。
 */
class MotionRevealContractTest {
    private val root = repoRoot()

    @Test
    fun `every expand and shrink call states which side it anchors to`() {
        val violations = mutableListOf<String>()
        val call = Regex("""\b(expandVertically|shrinkVertically|expandHorizontally|shrinkHorizontally)\s*\(""")

        for (sourceRoot in listOf("app/src/main", "ui/src/main", "datacenter/src/main")) {
            File(root, sourceRoot)
                .walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .forEach { file ->
                    val source = stripComments(file.readText())
                    call.findAll(source).forEach { match ->
                        val name = match.groupValues[1]
                        val args = callArguments(source, match.range.last + 1)
                        val alignment = if (name.startsWith("expand")) "expandFrom" else "shrinkTowards"
                        if (!args.contains(alignment)) {
                            violations += "${file.relativeTo(root)}:${lineOf(source, match.range.first)} " +
                                "$name(${args.trim().replace('\n', ' ')}) 缺少 $alignment"
                        }
                    }
                }
        }

        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun `toast enters and exits with the same motion specs`() {
        val file = File(root, "ui/src/main/java/me/rerere/ui/toast/Toaster.kt")
        val block = callBlock(stripComments(file.readText()), "AnimatedVisibility(")
        assertNotNull("Toaster.kt 里找不到 AnimatedVisibility", block)
        val enter = block!!.substringAfter("enter =").substringBefore("exit =")
        val exit = block.substringAfter("exit =")

        val specs = Regex("""motionScheme\.\w+Spec\(\)""")
        val enterSpecs = specs.findAll(enter).map { it.value }.toSet()
        val exitSpecs = specs.findAll(exit).map { it.value }.toSet()
        assertEquals(enterSpecs, exitSpecs)
        assertTrue("进场应从上方滑入", enter.contains("slideInVertically"))
        assertTrue("退场应沿进场路径滑回", exit.contains("slideOutVertically"))
    }

    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").exists()) {
            dir = dir.parentFile
        }
        return requireNotNull(dir) { "找不到 settings.gradle.kts，当前目录：${File("").absolutePath}" }
    }

    private fun stripComments(source: String): String =
        source
            .replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("""//[^\n]*"""), "")

    private fun callArguments(source: String, start: Int): String {
        var depth = 1
        var index = start
        while (index < source.length && depth > 0) {
            when (source[index]) {
                '(' -> depth++
                ')' -> depth--
            }
            index++
        }
        return source.substring(start, (index - 1).coerceAtLeast(start))
    }

    private fun callBlock(source: String, marker: String): String? {
        val start = source.indexOf(marker)
        if (start < 0) return null
        return callArguments(source, start + marker.length)
    }

    private fun lineOf(source: String, index: Int): Int =
        source.take(index).count { it == '\n' } + 1
}
