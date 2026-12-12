"""Non-compiling regression checks for the retired-feature upgrade contract."""
from pathlib import Path
import re
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / "app/src/main/java/me/rerere/rikkahub"


class RetiredFeatureRemovalTest(unittest.TestCase):
    def test_retired_rendering_and_routes_are_absent(self):
        forbidden = re.compile(
            r"AdvancedAppearanceSetting|advancedAppearanceSetting|SettingPreferencesMessageStyle|"
            r"ChatMessageBackgroundStyle|ChatBubbleStyleOverrides|LocalAdvancedPageMaterial|"
            r"LocalSeparateWindowColors|advancedMaterial|GradientRendererMode"
        )
        for source_root in (APP / "ui", ROOT / "ui/src/main/java"):
            for path in source_root.rglob("*.kt"):
                if path.name == "RetiredNavigationState.kt":
                    continue
                self.assertIsNone(forbidden.search(path.read_text()), str(path))
        self.assertNotIn("SettingPreferencesAdvancedAppearance", (APP / "Screen.kt").read_text())

    def test_settings_serialization_has_no_retired_fields_but_keeps_basic_effects(self):
        settings = (APP / "data/datastore/Settings.kt").read_text()
        for field in (
            "advancedAppearanceSetting", "chatMessageBackgroundStyle", "userChatBubbleStyleOverrides",
            "assistantChatBubbleStyleOverrides", "thinkingToolCardStyleOverrides", "customizeThinkingToolCards",
            "showTopBarBackground", "enableTopBarBlur", "topBarBlurRadius", "topBarSurfaceOpacity",
            "inputBlurRadius", "inputSurfaceOpacity",
        ):
            self.assertNotRegex(settings, rf"\bval\s+{field}\b")
        for field in ("themeId", "palette", "blurOpacity", "glassOpacity", "enableBlurEffect", "chatCustomFontPaths"):
            self.assertRegex(settings, rf"\bval\s+{field}\b")
        self.assertNotIn("ADVANCED_APPEARANCE_SETTING", (APP / "data/datastore/SettingsFields.kt").read_text())

    def test_retired_navigation_restore_routes_only_the_removed_screens_to_preferences(self):
        source = (APP / "ui/navigation/RetiredNavigationState.kt").read_text()
        for route in ("SettingPreferencesAdvancedAppearance", "SettingPreferencesMessageStyle"):
            self.assertIn(f"Screen\\${route}", source)
        self.assertIn("Screen.SettingPreferences::class.java.name", source)
        self.assertIn("(value.get(\"type\") as? String) in retired", source)
        self.assertIn("migrateRetiredNavigationState(savedInstanceState)", (APP / "RouteActivity.kt").read_text())

    def test_both_restore_paths_migrate_before_decoding(self):
        for name in ("BackupManager.kt", "PendingDelta.kt"):
            source = (APP / "data/sync" / name).read_text()
            self.assertIn("SettingsJsonMigrator.migrate(raw)", source)
            self.assertIn("cleanup = RetiredFeatureSettings.cleanupOf", source)
        migration = (APP / "data/datastore/migration/SettingsJsonMigrator.kt").read_text()
        self.assertIn("RetiredFeatureSettings.clean(JsonObject(root))", migration)
        self.assertIn("RetiredFeatureSettings.forRestore", migration)
        store = (APP / "data/datastore/PreferencesStore.kt").read_text()
        self.assertIn("PreferenceStoreV6Migration(),", store)

    def test_only_exact_owned_runtime_paths_are_deletable(self):
        source = (APP / "data/files/RetiredFeatureFiles.kt").read_text()
        self.assertIn('deleteOwnedDirectory(filesDir, "litert-models")', source)
        self.assertIn('deleteOwnedDirectory(cacheDir, "litertlm")', source)
        self.assertIn("Files.isSymbolicLink", source)
        self.assertNotIn("deleteRecursively", source)
        self.assertNotRegex(source, r"File\([^\n]*(?:modelPath|runtimePath)")

    def test_preview_resources_survive_without_retired_setting_strings(self):
        expected = {"message_preview_title", "message_preview_truncated", "message_preview_missing", "message_preview_failed"}
        for locale in ("values", "values-zh"):
            resource_dir = ROOT / "app/src/main/res" / locale
            preview = ET.parse(resource_dir / "message_preview_strings.xml").getroot()
            self.assertEqual(expected, {entry.attrib["name"] for entry in preview})
            self.assertFalse((resource_dir / "advanced_appearance.xml").exists())
            for path in resource_dir.glob("*.xml"):
                for entry in ET.parse(path).getroot():
                    name = entry.attrib.get("name", "")
                    self.assertFalse(name.startswith(("message_style_", "aa_", "setting_page_preferences_message_style")), str(path))

    def test_critical_recovery_and_preservation_cases_have_kotlin_tests(self):
        tests = ROOT / "app/src/test/java/me/rerere/rikkahub/data"
        settings = (tests / "datastore/RetiredFeatureSettingsTest.kt").read_text()
        files = (tests / "files/RetiredFeatureFilesTest.kt").read_text()
        for case in ("localhost OpenAI", "shared surviving model ids", "datastore migration", "backup migration", "conversation config"):
            self.assertIn(case, settings)
        for case in ("unreadable references", "symlinked upload", "symlink targets", "retried"):
            self.assertIn(case, files)


if __name__ == "__main__":
    unittest.main()
