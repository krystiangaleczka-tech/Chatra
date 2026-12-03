#!/usr/bin/env python3
"""Regression checks against false visual acceptance and modified goldens."""
import json
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path
from unittest.mock import patch

import numpy as np
from PIL import Image

import ch055_compare as audit
from ch055_capture import Device, capture


class VisualComparisonTest(unittest.TestCase):
    def test_notification_overlay_is_rejected_before_saving_images(self):
        device = Device("adb", "device-test")
        xml = b'<hierarchy><node package="app.chatra.demo" text="Chatra"/><node package="com.android.systemui" resource-id="android:id/notification_header"/></hierarchy>'
        with tempfile.TemporaryDirectory() as directory, patch.object(device, "shell"), patch.object(device, "xml", return_value=(xml, ET.fromstring(xml))), patch.object(device, "run") as read:
            output = Path(directory)
            with self.assertRaisesRegex(RuntimeError, "notification or another app"):
                capture(device, output, "S01", True, "reference/run1")
            self.assertFalse(list(output.rglob("*.xml")))
            self.assertFalse(list(output.rglob("*.png")))
            read.assert_not_called()

    def test_lock_screen_is_not_saved_as_app_evidence(self):
        device = Device("adb", "device-test")
        xml = b'<hierarchy><node package="com.android.systemui" text="Lock screen" /></hierarchy>'
        with tempfile.TemporaryDirectory() as directory, patch.object(device, "shell"), patch.object(device, "xml", return_value=(xml, ET.fromstring(xml))), patch.object(device, "run") as read:
            output = Path(directory)
            with self.assertRaisesRegex(RuntimeError, "expected screen"):
                capture(device, output, "S01", True, "reference/run1")
            self.assertFalse(list(output.rglob("*.xml")))
            self.assertFalse(list(output.rglob("*.png")))
            read.assert_not_called()

    def test_failed_ui_dump_cannot_reuse_a_previous_screen(self):
        device = Device("adb", "emulator-test")
        responses = ["", "ERROR: null root node"] * 3
        with patch.object(device, "shell", side_effect=responses), patch.object(device, "run") as read, patch("ch055_capture.time.sleep"):
            with self.assertRaisesRegex(RuntimeError, "fresh UI hierarchy"):
                device.xml()
            read.assert_not_called()

    def test_identical_images_and_single_pixel_difference(self):
        original = np.full((20, 20, 3), 128, dtype=np.uint8)
        self.assertAlmostEqual(1.0, audit.ssim(original, original), places=12)
        changed = original.copy()
        changed[10, 10, 0] += 17
        result = audit.metrics(original, changed)
        self.assertEqual(17, result["maxChannelDelta"])
        self.assertEqual(1 / 400, result["over3Fraction"])
        self.assertEqual(1 / 400, result["over16Fraction"])
        self.assertLess(result["ssimLuma7"], 1)

    def test_incompatible_dimensions_are_rejected(self):
        with self.assertRaises(ValueError):
            audit.metrics(np.zeros((10, 10, 3)), np.zeros((11, 10, 3)))

    def test_outside_frame_region_is_recorded_and_empty_region_is_rejected(self):
        box, clipped = audit.rectangle({"x": 3, "y": 1, "w": 2, "h": 2}, 14, 14)
        self.assertEqual([10, 4, 14, 10], box)
        self.assertTrue(clipped)
        with self.assertRaises(ValueError):
            audit.rectangle({"x": 10, "y": 1, "w": 1, "h": 1}, 14, 14)

    def fixture(self, root):
        reference, captures, output = root / "reference", root / "captures", root / "output"
        reference.mkdir()
        output.mkdir()
        screens, shots = [], []
        for sid in audit.SCREEN_IDS:
            path = reference / f"{sid}.png"
            Image.new("RGB", (16, 16), (180, 200, 220)).save(path)
            screens.append({"id": sid, "png": path.name, "sha256": audit.sha256(path),
                            "measured": [{"found": True, "x": 0, "y": 0, "w": 4, "h": 4, "text": "Test", "tag": "H1"}]})
            for run in (1, 2):
                relative = Path(f"reference/run{run}/{sid}.png")
                target = captures / relative
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(path.read_bytes())
                shots.append({"case": f"reference/run{run}", "screen": sid, "png": str(relative),
                              "sha256": audit.sha256(target), "nodes": []})
        (reference / "android_capture.json").write_text(json.dumps({"runs": [{"screens": screens}]}))
        (captures / "reference_capture.json").write_text(json.dumps({"captures": shots}))
        return reference, captures, output

    def test_modified_approved_golden_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            reference, captures, output = self.fixture(Path(directory))
            Image.new("RGB", (16, 16), "red").save(reference / "S01.png")
            with patch.object(audit, "REFERENCE", reference), self.assertRaisesRegex(ValueError, "golden changed"):
                audit.compare_all(captures, output)

    def test_missing_screen_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            reference, captures, output = self.fixture(Path(directory))
            manifest = captures / "reference_capture.json"
            data = json.loads(manifest.read_text())
            data["captures"] = [shot for shot in data["captures"] if shot["screen"] != "S01"]
            manifest.write_text(json.dumps(data))
            with patch.object(audit, "REFERENCE", reference), self.assertRaises(KeyError):
                audit.compare_all(captures, output)

    def test_modified_capture_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            reference, captures, output = self.fixture(Path(directory))
            Image.new("RGB", (16, 16), "red").save(captures / "reference/run1/S01.png")
            with patch.object(audit, "REFERENCE", reference), self.assertRaisesRegex(ValueError, "Capture differs"):
                audit.compare_all(captures, output)


if __name__ == "__main__":
    unittest.main()
