import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MAIN = ROOT / 'app/src/main'
ANDROID = '{http://schemas.android.com/apk/res/android}'


class LauncherIconsTest(unittest.TestCase):
    def test_launchers(self):
        app = ET.parse(MAIN / 'AndroidManifest.xml').find('application')
        launchers = {
            entry.get(ANDROID + 'name'): entry for entry in app
            if any(c.get(ANDROID + 'name') == 'android.intent.category.LAUNCHER'
                   for c in entry.findall('intent-filter/category'))
        }
        self.assertEqual(len(launchers), 3)
        for name, suffix in [('Light', '_light'), ('Dark', '_dark'), ('Original', '')]:
            entry = launchers['${applicationId}.Launcher' + name]
            self.assertEqual(entry.get(ANDROID + 'targetActivity'), '.RouteActivity')
            self.assertEqual(entry.get(ANDROID + 'enabled'), str(name == 'Light').lower())
            self.assertEqual(entry.get(ANDROID + 'icon'), '@mipmap/ic_launcher' + suffix)
            self.assertEqual(entry.find('meta-data').get(ANDROID + 'resource'), '@xml/shortcuts')
            ET.parse(MAIN / f'res/mipmap-anydpi-v26/ic_launcher{suffix}.xml')

    def test_icon_annotation_uses_supported_androidx_drawable_resource(self):
        source = (MAIN / 'java/me/rerere/rikkahub/LauncherIcon.kt').read_text()
        self.assertIn('import androidx.annotation.DrawableRes', source)
        self.assertIn('@DrawableRes val icon: Int', source)
        self.assertNotIn('MipmapRes', source)

    def test_documentation_uses_light(self):
        light = MAIN / 'res/drawable-nodpi/lwa_light.png'
        self.assertEqual((ROOT / 'docs/icon.png').read_bytes(), light.read_bytes())
        self.assertNotEqual(light.read_bytes(), (light.parent / 'lwa_dark.png').read_bytes())
