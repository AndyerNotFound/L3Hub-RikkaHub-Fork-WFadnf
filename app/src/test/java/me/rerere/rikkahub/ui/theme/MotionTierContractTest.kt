package me.rerere.rikkahub.ui.theme

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P2 源码契约：页面转场、输入区、工具栏、列表项与自定义开关都从主题档位取 spec，
 * 不再写死 tween/spring，也不再保留单独的贝塞尔曲线常量。
 */
class MotionTierContractTest {
    private val root = repoRoot()

    private val toolbarFiles = listOf(
        "app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/skills/SkillDetailPage.kt",
        "app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/workspace/WorkspaceDetailPage.kt",
        "app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingMcpDetailPage.kt",
        "app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingMediaProviderDetailPage.kt",
        "app/src/main/java/me/rerere/rikkahub/ui/pages/backup/components/BackupComponents.kt",
    )

    private val p2Files = listOf(
        "app/src/main/java/me/rerere/rikkahub/RouteMotion.kt",
        "app/src/main/java/me/rerere/rikkahub/RouteActivity.kt",
        "app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessage.kt",
        "app/src/main/java/me/rerere/rikkahub/ui/components/ai/ChatInputFields.kt",
        "app/src/main/java/me/rerere/rikkahub/ui/components/ai/ComposerActions.kt",
        "app/src/main/java/me/rerere/rikkahub/ui/components/ai/ChatInputSingleLine.kt",
        "app/src/main/java/me/rerere/rikkahub/ui/pages/quickstart/QuickStartComponents.kt",
        "app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ApprovalOverlay.kt",
        "app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatTopBar.kt",
        "app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatStatusIndicator.kt",
        "app/src/main/java/me/rerere/rikkahub/ui/pages/home/HomeConversationsTab.kt",
        "ui/src/main/java/me/rerere/ui/components/Switch.kt",
        "app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatList.kt",
        "app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingProviderDetailPage.kt",
    ) + toolbarFiles

    @Test
    fun `p2 sites do not hardcode tween spring content size or bezier curves`() {
        val patterns = listOf(
            Regex("""\b(tween|spring)\s*\("""),
            Regex("""\banimateContentSize\s*\("""),
            Regex("""\bCubicBezierEasing\s*\("""),
        )
        val violations = mutableListOf<String>()
        for (path in p2Files) {
            val file = File(root, path)
            assertTrue("缺少文件：$path", file.exists())
            val source = stripComments(file.readText())
            for (pattern in patterns) {
                pattern.findAll(source).forEach { match ->
                    violations += "$path:${lineOf(source, match.range.first)} ${match.value}"
                }
            }
        }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun `p2 call sites read specs from the motion system`() {
        val required = listOf(
            "app/src/main/java/me/rerere/rikkahub/RouteMotion.kt" to
                listOf("rememberEffectsSpec", "rememberOffsetSpec", "rememberSpatialSpec"),
            "app/src/main/java/me/rerere/rikkahub/RouteActivity.kt" to
                listOf("rememberFadeEnter()", "rememberFadeExit()"),
            "app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessage.kt" to
                listOf("rememberEffectsSpec", "rememberOffsetSpec"),
            "app/src/main/java/me/rerere/rikkahub/ui/components/ai/ChatInputFields.kt" to
                listOf("motionContentSize()"),
            "app/src/main/java/me/rerere/rikkahub/ui/components/ai/ComposerActions.kt" to
                listOf("motionColorAsState", "motionDpAsState", "motionFloatAsState", "rememberOffsetSpec"),
            "app/src/main/java/me/rerere/rikkahub/ui/components/ai/ChatInputSingleLine.kt" to
                listOf("motionColorAsState", "rememberEffectsSpec", "rememberOffsetSpec"),
            "app/src/main/java/me/rerere/rikkahub/ui/pages/quickstart/QuickStartComponents.kt" to
                listOf("rememberEffectsSpec", "rememberSpatialSpec"),
            "app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ApprovalOverlay.kt" to
                listOf("slideInVertically(bannerSlideSpec)", "slideOutVertically(bannerSlideSpec)"),
            "app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatTopBar.kt" to
                listOf("rememberContentTransition"),
            "app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatStatusIndicator.kt" to
                listOf("rememberContentTransition"),
            "app/src/main/java/me/rerere/rikkahub/ui/pages/home/HomeConversationsTab.kt" to
                listOf("rememberEffectsSpec", "rememberOffsetSpec", "Modifier.animateItem("),
            "ui/src/main/java/me/rerere/ui/components/Switch.kt" to
                listOf("MaterialTheme.motionScheme.fastSpatialSpec()"),
            "app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatList.kt" to
                listOf("fixedMotionSpec(animationsEnabled, 240)"),
        ) + toolbarFiles.map { path ->
            path to if (path.endsWith("/SkillDetailPage.kt")) {
                listOf("MaterialTheme.motionScheme.fastSpatialSpec()")
            } else {
                listOf("rememberScaleFadeEnter", "rememberScaleFadeExit")
            }
        }

        val violations = mutableListOf<String>()
        for ((path, tokens) in required) {
            val file = File(root, path)
            assertTrue("缺少文件：$path", file.exists())
            val source = stripComments(file.readText())
            for (token in tokens) {
                if (!source.contains(token)) violations += "$path 缺少 $token"
            }
        }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun `motion curve constants are removed`() {
        assertFalse(File(root, "app/src/main/java/me/rerere/rikkahub/ui/theme/MotionEasing.kt").exists())
        val leftovers = kotlinSources()
            .filter { stripComments(it.readText()).contains("FancyTransitionEasing") }
            .map { it.relativeTo(root).path }
            .toList()
        assertTrue(leftovers.joinToString("\n"), leftovers.isEmpty())
    }

    private fun kotlinSources(): Sequence<File> =
        listOf("app/src/main", "ui/src/main", "datacenter/src/main")
            .asSequence()
            .map { File(root, it) }
            .flatMap { it.walkTopDown() }
            .filter { it.isFile && it.extension == "kt" }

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

    private fun lineOf(source: String, index: Int): Int =
        source.take(index).count { it == '\n' } + 1
}
