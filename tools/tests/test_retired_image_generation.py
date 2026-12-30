"""Non-compiling regression guards for retiring the old image generation page."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / "app/src/main/java/me/rerere/rikkahub"
PAGES = APP / "ui/pages"
IMGGEN = PAGES / "imggen"
MEDIA = PAGES / "mediacreation"

REQUIRED_GALLERY_STRINGS = {
    "imggen_page_gallery",
    "imggen_page_delete_images_title",
    "imggen_page_delete_images_message",
    "imggen_page_delete_images_success",
    "imggen_page_delete_images_failed",
    "imggen_page_delete",
    "imggen_page_cancel",
    "imggen_page_deleting",
    "imggen_page_selected_count",
    "imggen_page_no_generated_images",
    "imggen_page_select_image",
    "imggen_page_image_saved_success",
    "imggen_page_save_failed",
    "imggen_page_save",
    "media_creation_page_copy_prompt",
}

RETIRED_STRINGS = {
    "imggen_page_title",
    "imggen_page_deprecated_warning",
    "imggen_page_cancel_generation_title",
    "imggen_page_cancel_generation_message",
    "imggen_page_confirm",
    "imggen_page_generate_image",
    "imggen_page_generation_count",
    "imggen_page_generation_count_desc",
    "imggen_page_prompt_placeholder",
    "imggen_page_settings_title",
    "chat_page_menu_image_generation",
}


class RetiredImageGenerationTest(unittest.TestCase):
    def test_old_generation_page_is_gone_and_gallery_stays_routed(self):
        self.assertFalse((IMGGEN / "ImgGenPage.kt").exists())
        self.assertFalse((IMGGEN / "ImgGenVM.kt").exists())

        page = (IMGGEN / "LegacyImageHistoryPage.kt").read_text(encoding="utf-8")
        self.assertIn("fun LegacyImageHistoryPage(", page)
        self.assertIn("ImagePreviewDialog(", page)
        self.assertIn("vm.deleteImages(", page)
        self.assertIn("filesManager.saveMessageImage(", page)
        self.assertIn("PullToRefreshBox(", page)

        vm = (IMGGEN / "LegacyImageHistoryVM.kt").read_text(encoding="utf-8")
        self.assertIn("genMediaRepository.getAllMedia()", vm)
        self.assertIn("genMediaRepository.deleteMedia(", vm)
        self.assertIn("modelId.substringBeforeLast('/')", vm)
        for retired in ("ProviderGate", "ProviderManager", "SettingsStore", "generateImage", "editImage"):
            self.assertNotIn(retired, vm)

        screens = (APP / "ui/navigation/ScreenPages.kt").read_text(encoding="utf-8")
        self.assertIn("Screen.ImageGen -> { LegacyImageHistoryPage() }", screens)
        vm_module = (APP / "di/ViewModelModule.kt").read_text(encoding="utf-8")
        self.assertTrue(
            any("LegacyImageHistoryVM" in line and "viewModelOf" in line for line in vm_module.splitlines())
        )

    def test_media_creation_owns_the_entry_and_old_menu_keeps_redirect(self):
        sessions = (MEDIA / "MediaCreationSessionsPage.kt").read_text(encoding="utf-8")
        self.assertIn("navController.navigate(Screen.ImageGen)", sessions)
        self.assertIn("R.string.imggen_page_gallery", sessions)
        self.assertIn("HugeIcons.Image03", sessions)

        item = (APP / "data/model/FloatingBarItem.kt").read_text(encoding="utf-8")
        self.assertIn("IMAGE_GEN,", item)
        page = (PAGES / "chat/ChatPage.kt").read_text(encoding="utf-8")
        self.assertIn("FloatingBarItem.IMAGE_GEN -> open(Screen.MediaCreationSessions)", page)
        sheet = (PAGES / "setting/MoreFeaturesSheet.kt").read_text(encoding="utf-8")
        self.assertIn("it == FloatingBarItem.IMAGE_GEN || it == FloatingBarItem.TASK_TREE || it in selected", sheet)

        profile = (PAGES / "home/ProfilePage.kt").read_text(encoding="utf-8")
        self.assertNotIn("Screen.ImageGen", profile)
        self.assertNotIn("chat_page_menu_image_generation", profile)
        fab = (APP / "ui/activity/FabPageActivity.kt").read_text(encoding="utf-8")
        self.assertNotIn("Screen.ImageGen", fab)

    def test_legacy_storage_database_merge_and_backup_are_preserved(self):
        database = (APP / "data/db/AppDatabase.kt").read_text(encoding="utf-8")
        self.assertIn("GenMediaEntity::class", database)

        merge = (APP / "data/sync/DatabaseMerge.kt").read_text(encoding="utf-8")
        self.assertIn('"GenMediaEntity"', merge)
        self.assertIn("WHERE path NOT IN (SELECT path FROM main.`GenMediaEntity`)", merge)

        backup = (APP / "data/sync/BackupManager.kt").read_text(encoding="utf-8")
        self.assertIn("FileFolders.IMAGES", backup)
        settings = (APP / "data/datastore/Settings.kt").read_text(encoding="utf-8")
        self.assertRegex(settings, r"\bval\s+imageGenerationModelId\b")

        entity = (APP / "data/db/entity/GenMediaEntity.kt").read_text(encoding="utf-8")
        self.assertIn('TYPE_IMAGE_GENERATION = "image_generation"', entity)
        self.assertIn('TYPE_IMAGE_EDIT = "image_edit"', entity)

    def test_gallery_strings_exist_and_retired_strings_are_gone(self):
        for path in sorted((ROOT / "app/src/main/res").glob("values*/strings.xml")):
            names = {entry.attrib["name"] for entry in ET.parse(path).getroot()}
            self.assertTrue(REQUIRED_GALLERY_STRINGS <= names, (path, REQUIRED_GALLERY_STRINGS - names))
            self.assertFalse(RETIRED_STRINGS & names, (path, RETIRED_STRINGS & names))


if __name__ == "__main__":
    unittest.main()
