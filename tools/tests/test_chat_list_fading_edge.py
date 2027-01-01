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
        self.assertEqual(1, modifier.count(".messageFadingEdges("))
        self.assertRegex(
            modifier,
            r"\.then\(\s*if \(chromeFraction == 0f\) Modifier else Modifier\.messageFadingEdges\(\s*"
            r"top = minOf\(innerPadding\.calculateTopPadding\(\) \+ 24\.dp, 160\.dp\) \* chromeFraction,\s*"
            r"bottom = \{",
        )
        fade = modifier.split(".messageFadingEdges(", 1)[1]
        self.assertNotRegex(fade, r"\b(?:enabled|loading|loadingState|compressing)\b")

    def test_fading_modifier_has_no_disable_branch(self) -> None:
        text = source("ChatListFadingEdge.kt")
        fade = "internal fun Modifier.topFadingEdge" + text.split("internal fun Modifier.topFadingEdge", 1)[1].split("/**", 1)[0]
        self.assertRegex(fade, r"Modifier\.topFadingEdge\(height: Dp\): Modifier")
        self.assertNotRegex(fade, r"\b(?:enabled|loading|compressing)\b")
        self.assertNotRegex(fade, r"\bif\s*\(")
        self.assertRegex(fade, r": Modifier\s*\{\s*return this\s*\.graphicsLayer")

    def test_top_inset_and_details_panel_height_cap_are_preserved(self) -> None:
        self.assertIn(
            "minOf(innerPadding.calculateTopPadding() + 24.dp, 160.dp)",
            message_list_modifier(),
        )
        self.assertIn(
            "top = innerPadding.calculateTopPadding(),", source("ChatList.kt")
        )

    def test_transparent_mask_only_affects_the_list_not_the_background(self) -> None:
        text = source("ChatListFadingEdge.kt")
        fade = "internal fun Modifier.topFadingEdge" + text.split("internal fun Modifier.topFadingEdge", 1)[1].split("/**", 1)[0]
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


    def test_bottom_scrim_covers_80_percent_instead_of_100(self) -> None:
        source_text = source("ChatListFadingEdge.kt")
        self.assertIn("internal const val BottomScrimEndAlpha = 0.8f", source_text)
        brush = source_text.split("val bottomBrush = Brush.verticalGradient(", 1)[1].split("startY", 1)[0]
        stops = []
        for line in brush.splitlines():
            if " to Color." not in line:
                continue
            position, color = line.strip().rstrip(",").split(" to ")
            if "alpha = " in color:
                alpha_expr = color.split("alpha = ")[1].rstrip(")f")
                if alpha_expr == "1f - scrimEnd":
                    alpha = 0.2
                elif alpha_expr == "1f - 0.85f * scrimEnd":
                    alpha = 0.32
                else:
                    alpha = float(alpha_expr)
            else:
                alpha = 0.0 if color == "Color.Transparent" else 1.0
            stops.append((float(position.removesuffix("f")), alpha))
        self.assertEqual(stops[0], (0.0, 1.0))
        self.assertAlmostEqual(stops[-1][0], 1.0)
        self.assertAlmostEqual(stops[-1][1], 0.2)
        for (x, a), (y, b) in zip(stops, stops[1:]):
            self.assertLess(x, y)
            self.assertGreaterEqual(a, b)

    def test_bottom_scrim_follows_dock_surface_without_color(self) -> None:
        source_text = source("ChatListFadingEdge.kt")
        combined = source_text.split("internal fun Modifier.messageFadingEdges", 1)[1]
        self.assertIn("compositingStrategy = CompositingStrategy.Offscreen", combined)
        self.assertIn("BlendMode.DstIn", combined)
        self.assertIn("bottomEdge - bottom().coerceAtLeast(0f)", combined)
        self.assertIn("bottomOffset().coerceAtLeast(0f)", combined)
        self.assertIn("scrimEnd = scrimEndAlpha * chromeAlpha()", combined)
        self.assertIn("size = Size(size.width, bottomHeight)", combined)
        listing = source("ChatList.kt")
        self.assertIn("val bounds = appFab.dockBounds(fabRoute)", listing)
        self.assertIn("bounds.top - listOffset.y", listing)
        self.assertIn("usageInset = { appFab.usageInsetPx(fabRoute).toFloat() }", listing)
        self.assertIn("val inset = usageInset().coerceAtLeast(0f)", combined)
        self.assertIn("fade / height to clear", combined)
        self.assertIn("(fade + inset) / height to clear", combined)
        self.assertIn("var listOffset by remember { mutableStateOf(Offset.Zero) }", listing)
        self.assertIn("listOffset = it.positionInWindow()", listing)
        self.assertIn("bottomOffset = { imeInsets.getBottom(density).toFloat() },", listing)
        self.assertIn("chromeAlpha = { chromeFraction },", listing)
        dock = (ROOT / "app/src/main/java/me/rerere/rikkahub/ui/components/dock/Dock.kt").read_text(encoding="utf-8")
        self.assertIn("internal fun dockBounds(screen: Any): Rect =", dock)
        self.assertNotIn(".background(", combined)
        chat_input = (ROOT / "app/src/main/java/me/rerere/rikkahub/ui/components/ai/ChatInput.kt").read_text(encoding="utf-8")
        self.assertNotIn("drawBehind", chat_input)
        self.assertNotIn("scrimColor", chat_input)
        self.assertNotIn("showScrim", chat_input)
        self.assertNotIn("scrimAlpha", chat_input)
        self.assertIn("imeInsets: WindowInsets", listing)
        self.assertIn("(bottomBar - imeInsets.getBottom(density)).coerceAtLeast(0f)", listing)
        page = source("ChatPage.kt")
        self.assertIn("imeInsets = imeInsets,", page)
        self.assertIn("contentWindowInsets = insets,", page)

    def test_list_keeps_generation_haze_guard_without_scroll_blur(self) -> None:
        modifier = message_list_modifier()
        self.assertNotIn(".scrollMotionBlur(", modifier)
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
