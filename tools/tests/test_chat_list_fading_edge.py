"""Non-compiling guards for the chat list's persistent top fading edge.

These source checks catch generation-dependent removal of the mask and protect
its drawing contract. They do not replace Kotlin type checks, Android lint, or
on-device rendering and performance checks.
"""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]
CHAT = ROOT / "app/src/main/java/me/rerere/rikkahub/ui/pages/chat"


def source(name: str) -> str:
    return (CHAT / name).read_text(encoding="utf-8")


def message_list_modifier() -> str:
    chat_list = source("ChatList.kt")
    return chat_list.split(
        "ChatFontProvider(displaySetting = settings.displaySetting) {", 1
    )[1].split(".nestedScroll(createPullConnection)", 1)[0]


class ChatListFadingEdgeTest(unittest.TestCase):
    def test_message_list_does_not_disable_the_fade_during_generation(self) -> None:
        modifier = message_list_modifier()
        self.assertEqual(1, modifier.count(".topFadingEdge("))
        self.assertRegex(
            modifier,
            r"\.then\(\s*if \(chromeFraction == 0f\) Modifier else Modifier\.topFadingEdge\(\s*"
            r"height = minOf\(innerPadding\.calculateTopPadding\(\) \+ 24\.dp, 160\.dp\) \* chromeFraction,?\s*\)\s*\)",
        )
        fade = modifier.split(".topFadingEdge(", 1)[1]
        self.assertNotRegex(fade, r"\b(?:enabled|loading|loadingState|compressing)\b")

    def test_fading_modifier_has_no_disable_branch(self) -> None:
        fade = source("ChatListFadingEdge.kt")
        self.assertRegex(fade, r"fun Modifier\.topFadingEdge\(height: Dp\): Modifier")
        self.assertNotRegex(fade, r"\b(?:enabled|loading|compressing)\b")
        self.assertNotRegex(fade, r"\bif\s*\(")
        self.assertRegex(fade, r": Modifier\s*\{\s*return this\s*\.graphicsLayer")

    def test_top_inset_and_details_panel_height_cap_are_preserved(self) -> None:
        self.assertIn(
            "height = minOf(innerPadding.calculateTopPadding() + 24.dp, 160.dp)",
            message_list_modifier(),
        )
        self.assertIn(
            "top = innerPadding.calculateTopPadding(),", source("ChatList.kt")
        )

    def test_transparent_mask_only_affects_the_list_not_the_background(self) -> None:
        fade = source("ChatListFadingEdge.kt")
        self.assertIn("compositingStrategy = CompositingStrategy.Offscreen", fade)
        self.assertLess(fade.index(".graphicsLayer {"), fade.index(".drawWithCache {"))
        draw = fade.split("onDrawWithContent {", 1)[1]
        self.assertLess(draw.index("drawContent()"), draw.index("drawRect("))
        self.assertIn("blendMode = BlendMode.DstIn", draw)
        self.assertIn("size = Size(size.width, fadeHeight)", draw)
        self.assertIn("val fadeHeight = height.toPx()", fade)
        self.assertIn("0f to Color.Transparent", fade)
        self.assertIn("0.6f to Color.Black.copy(alpha = 0.15f)", fade)
        self.assertIn("1f to Color.Black", fade)
        self.assertIn("startY = 0f", fade)
        self.assertIn("endY = fadeHeight", fade)
        self.assertNotIn(".background(", fade)

    def test_scroll_blur_and_generation_haze_optimization_are_preserved(self) -> None:
        modifier = message_list_modifier()
        self.assertLess(
            modifier.index(".scrollMotionBlur("), modifier.index(".topFadingEdge(")
        )
        self.assertIn("!followScrollBlurPaused", modifier)
        self.assertRegex(
            modifier,
            r"if \(contentSource != null && !loading && !compressing\)\s*\{\s*"
            r"Modifier\.hazeSource\(contentSource, zIndex = 1f\)",
        )

    def test_conversation_overview_keeps_the_same_fading_modifier(self) -> None:
        self.assertIn(".topFadingEdge(listTop)", source("ChatListPreview.kt"))

    def test_changed_kotlin_has_no_duplicate_imports_or_trailing_whitespace(self) -> None:
        for name in ("ChatList.kt", "ChatListFadingEdge.kt"):
            with self.subTest(path=name):
                text = source(name)
                imports = re.findall(r"^import .+$", text, flags=re.MULTILINE)
                self.assertEqual(len(imports), len(set(imports)))
                self.assertTrue(text.endswith("\n"))
                self.assertFalse(any(line.rstrip() != line for line in text.splitlines()))


if __name__ == "__main__":
    unittest.main()
