"""Validate tile and shortcut wiring without an Android SDK."""

from pathlib import Path
import unittest
import xml.etree.ElementTree as ET


MAIN = Path(__file__).resolve().parents[1] / "androidApp/src/main"
ANDROID = "{http://schemas.android.com/apk/res/android}"
PACKAGE = "com.bettermifitness.sync"


class SyncEntrypointsTest(unittest.TestCase):
    def setUp(self):
        manifest = ET.parse(MAIN / "AndroidManifest.xml").getroot()
        self.app = self.required_child(manifest, "application")

    @staticmethod
    def required_child(parent: ET.Element, path: str) -> ET.Element:
        child = parent.find(path)
        if child is None:
            raise AssertionError(f"Missing {path} in {parent.tag}")
        return child

    def test_launcher_shortcut_targets_private_activity(self):
        launcher = self.required_child(self.app, f"activity[@{ANDROID}name='.MainActivity']")
        meta = self.required_child(launcher, f"meta-data[@{ANDROID}name='android.app.shortcuts']")
        shortcuts = meta.attrib[ANDROID + "resource"].removeprefix("@xml/")
        shortcut = self.required_child(
            ET.parse(MAIN / f"res/xml/{shortcuts}.xml").getroot(),
            f"shortcut[@{ANDROID}shortcutId='sync_now']",
        )
        self.assertEqual("true", shortcut.get(ANDROID + "enabled"))
        intent = self.required_child(shortcut, "intent")
        self.assertEqual(PACKAGE, intent.get(ANDROID + "targetPackage"))
        target = intent.attrib[ANDROID + "targetClass"].removeprefix(PACKAGE)
        activity = self.required_child(self.app, f"activity[@{ANDROID}name='{target}']")
        self.assertEqual("false", activity.get(ANDROID + "exported"))
        # Android adds CLEAR_TASK to static shortcuts. The trampoline must not share the UI task.
        self.assertEqual("", activity.get(ANDROID + "taskAffinity"))
        self.assertIsNone(activity.find("intent-filter"))

    def test_tile_discoverable_and_bindable_only_by_system(self):
        service = self.required_child(self.app, f"service[@{ANDROID}name='.SyncTileService']")
        self.assertEqual("true", service.get(ANDROID + "exported"))
        self.assertEqual(
            "android.permission.BIND_QUICK_SETTINGS_TILE", service.get(ANDROID + "permission")
        )
        actions = {action.get(ANDROID + "name") for action in service.findall("intent-filter/action")}
        self.assertIn("android.service.quicksettings.action.QS_TILE", actions)
        self.assertIsNone(service.find(f"meta-data[@{ANDROID}name='android.service.quicksettings.ACTIVE_TILE']"))


if __name__ == "__main__":
    unittest.main()
