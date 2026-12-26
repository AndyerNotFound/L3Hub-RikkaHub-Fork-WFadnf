"""Source-level regression checks for retired settings and their runtime implementations."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / "app/src/main/java/me/rerere/rikkahub"
PAGE = APP / "ui/pages/setting/SettingPreferencesGeneralPage.kt"
UI_PAGE = APP / "ui/pages/setting/SettingPreferencesUIPage.kt"
SETTINGS = APP / "data/datastore/Settings.kt"

RETIRED_FIELDS = (
    "hapticsStrength",
    "cornerStyle",
    "cornerScale",
    "cornerAnimThrottle",
    "buttonShadow",
    "uiCornerRadius",
    "enableVolumeKeyScroll",
    "volumeKeyScrollRatio",
)


class RetiredGeneralSettingsControlsTest(unittest.TestCase):
    def test_removed_fields_are_not_in_display_settings(self):
        settings = SETTINGS.read_text(encoding="utf-8")
        for field in RETIRED_FIELDS:
            self.assertNotRegex(settings, rf"\bval\s+{field}\b", field)

    def test_removed_controls_are_absent_from_settings_pages(self):
        general = PAGE.read_text(encoding="utf-8")
        ui = UI_PAGE.read_text(encoding="utf-8")
        for kept in ("usagePieChart", "enableQuoteHighlight"):
            self.assertIn(kept, ui)
        self.assertIn("swipeUpToNewChat", general)
        for field in RETIRED_FIELDS:
            self.assertNotIn(field, general, field)
            self.assertNotIn(field, ui, field)

        prefixes = (
            "setting_display_page_haptics_strength_",
            "setting_display_page_corner_style_",
            "setting_display_page_corner_scale_",
            "setting_display_page_corner_throttle_",
            "setting_display_page_volume_key_scroll_",
            "setting_display_page_button_shadow_",
            "setting_display_page_ui_corner_radius_",
        )
        for locale in ("values", "values-zh"):
            resource_dir = ROOT / "app/src/main/res" / locale
            names = {
                entry.attrib["name"]
                for path in resource_dir.glob("*.xml")
                for entry in ET.parse(path).getroot()
                if entry.tag == "string" and "name" in entry.attrib
            }
            self.assertFalse(
                [name for name in names if name.startswith(prefixes)],
                f"retired settings labels remain in {locale}",
            )

    def test_retired_runtime_files_and_dependencies_are_removed(self):
        for rel in (
            "ui/haptics/EnhancedHaptics.kt",
            "ui/shape/AppShape.kt",
            "ui/shape/ContiniousRoundedRectangle.kt",
            "ui/shape/NotchShape.kt",
            "ui/shape/ScoopShape.kt",
            "ui/shape/WavyShape.kt",
            "ui/theme/ButtonShadow.kt",
            "ui/theme/LocalButtonShadow.kt",
        ):
            self.assertFalse((APP / rel).exists(), rel)

        catalog = (ROOT / "gradle/libs.versions.toml").read_text(encoding="utf-8")
        gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
        self.assertNotIn("capsule", catalog)
        self.assertNotIn("squircle-shape", catalog)
        self.assertNotIn("libs.capsule", gradle)
        self.assertNotIn("libs.squircle", gradle)

    def test_active_neighboring_controls_remain(self):
        page = PAGE.read_text(encoding="utf-8")
        ui = UI_PAGE.read_text(encoding="utf-8")
        self.assertIn("enableMessageGenerationHapticEffect", page)
        self.assertIn("fullWidthComponents", page)
        self.assertIn("showMessageJumper", page)
        self.assertIn("swipeUpToNewChat", page)
        self.assertIn("usagePieChart", ui)
        self.assertIn("enableQuoteHighlight", ui)


if __name__ == "__main__":
    unittest.main()
