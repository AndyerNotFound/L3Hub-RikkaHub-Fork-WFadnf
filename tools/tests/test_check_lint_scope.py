"""The lint gate covers the bridge integration and reports the wider backlog."""
import importlib.util
from pathlib import Path
import tempfile
import unittest
import xml.etree.ElementTree as ET

spec = importlib.util.spec_from_file_location("check_lint_scope", Path(__file__).parents[1] / "check-lint-scope.py")
lint = importlib.util.module_from_spec(spec)
spec.loader.exec_module(lint)

ROOT = "/home/runner/work/L3Hub/L3Hub/app/src/main/java/me/rerere/rikkahub/"


def report(*issues):
    root = ET.Element("issues")
    for severity, name, path in issues:
        issue = ET.SubElement(root, "issue", id=name, severity=severity, message=name)
        ET.SubElement(issue, "location", file=path, line="7")
    return ET.tostring(root)


class LintScopeTest(unittest.TestCase):
    def write(self, payload):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        path = Path(directory.name) / "lint-results-githubDebug.xml"
        path.write_bytes(payload)
        return path

    def test_backlog_outside_the_bridge_integration_does_not_gate(self):
        path = self.write(report(
            ("Error", "MissingTranslation", ROOT + "ui/pages/chat/ChatList.kt"),
            ("Warning", "UseKtx", ROOT + "data/sync/bridge/SyncBridge.kt"),
        ))
        self.assertEqual({"Error": 1, "Warning": 1}, lint.totals(path))
        self.assertEqual([], lint.scoped_issues(path))

    def test_any_bridge_diagnostic_gates_with_its_location(self):
        path = self.write(report(
            ("Error", "MissingPermission", ROOT + "data/ai/bridge/HostToolAdapter.kt"),
            ("Warning", "UnusedResources", ROOT + "ui/pages/chat/ChatList.kt"),
        ))
        self.assertEqual(
            [("Error", "MissingPermission", ROOT + "data/ai/bridge/HostToolAdapter.kt", "7")],
            lint.scoped_issues(path),
        )


if __name__ == "__main__":
    unittest.main()
