"""Source-level regression checks for retired landscape-specific UI."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / "app/src/main/java/me/rerere/rikkahub"


class LandscapeFeatureRemovalTest(unittest.TestCase):
    def test_orientation_preference_and_activity_lock_are_removed(self):
        settings = (APP / "data/datastore/Settings.kt").read_text(encoding="utf-8")
        page = (APP / "ui/pages/setting/SettingPreferencesUIPage.kt").read_text(encoding="utf-8")
        activity = (APP / "RouteActivity.kt").read_text(encoding="utf-8")
        manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")

        self.assertNotIn("enum class DisplayMode", settings)
        self.assertNotIn("val displayMode:", settings)
        self.assertNotIn("displayMode", page)
        self.assertNotIn("requestedOrientation", activity)
        self.assertNotIn("android:screenOrientation=", manifest)
        self.assertFalse((APP / "ui/activity/DisplayModeOrientation.kt").exists())

    def test_old_landscape_setting_is_ignored_and_dropped(self):
        test = (ROOT / "app/src/test/java/me/rerere/rikkahub/data/datastore/SettingsFieldsTest.kt").read_text(encoding="utf-8")
        self.assertIn('"displayMode":"LANDSCAPE"', test)
        self.assertRegex(test, r"retired.*display.*fields.*import.*drop")
        self.assertIn('"displayMode"))', test)

    def test_tool_details_always_use_a_bottom_sheet(self):
        page = (APP / "ui/components/message/ChatMessageTools.kt").read_text(encoding="utf-8")
        chat = (APP / "ui/pages/chat/ChatPage.kt").read_text(encoding="utf-8")

        self.assertIn("displayMode = SheetDisplayMode.Bottom", page)
        self.assertNotIn("ORIENTATION_LANDSCAPE", page)
        self.assertNotIn("LocalToolDetailHost", page + chat)
        self.assertNotIn("ToolDetailSidePanel", chat)
        self.assertFalse((APP / "ui/components/message/tools/ToolDetailHost.kt").exists())
        self.assertFalse((APP / "ui/pages/chat/ToolDetailSidePanel.kt").exists())

    def test_model_editor_uses_one_pager_layout_at_every_size(self):
        editor = (APP / "ui/pages/setting/SettingModelEditorPage.kt").read_text(encoding="utf-8")

        self.assertIn("ModelSettingsPagerForm(model", editor)
        self.assertIn("HorizontalPager(", editor)
        self.assertNotIn("ModelSettingsWideForm", editor)
        self.assertNotIn("currentWindowDpSize", editor)

    def test_retired_orientation_labels_are_absent_from_all_translations(self):
        for path in (ROOT / "app/src/main/res").glob("values*/strings.xml"):
            root = ET.parse(path).getroot()
            names = [node.attrib.get("name", "") for node in root if node.tag == "string"]
            self.assertFalse(
                [name for name in names if name.startswith("setting_display_page_display_mode_")],
                str(path),
            )

    def test_feature_docs_drop_retired_landscape_descriptions(self):
        retired = (
            "横屏三栏",
            "LANDSCAPE_UI_SCALE",
            "横屏侧滑",
            "横屏终端看板",
            "横屏隐藏状态栏",
            "模型编辑三栏",
        )
        for name in ("fork-features.md", "fork-features.txt"):
            text = (ROOT / "docs" / name).read_text(encoding="utf-8")
            self.assertFalse([item for item in retired if item in text], name)


if __name__ == "__main__":
    unittest.main()
