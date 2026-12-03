#!/usr/bin/env python3
"""Regression checks for release, signing and 16 KiB verification."""
import struct
import tempfile
import unittest
import zipfile
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

import ch064_verify_apk as audit


class ReleaseVerificationTest(unittest.TestCase):
    def elf(self, alignment):
        data = bytearray(120)
        data[:6] = b"\x7fELF\x02\x01"
        struct.pack_into("<Q", data, 32, 64)
        struct.pack_into("<HH", data, 54, 56, 1)
        struct.pack_into("<I", data, 64, 1)
        struct.pack_into("<Q", data, 112, alignment)
        return bytes(data)

    def test_elf_rejects_4k_and_accepts_16k(self):
        self.assertFalse(audit.elf_load_alignment(self.elf(4096)))
        self.assertTrue(audit.elf_load_alignment(self.elf(16384)))
        self.assertFalse(audit.elf_load_alignment(b"invalid"))

    def inspect(self, *, package="app.chatra", debug=False, backup=False, signed=False, fixture=False, native_alignment=16384, require_signature=False):
        badging = f"package: name='{package}'\nsdkVersion:'31'\ntargetSdkVersion:'36'\n"
        if debug:
            badging += "application-debuggable\n"
        manifest = f"A: android:allowBackup(0x01010280)=(type 0x12)0x{int(backup)}\n"

        def run(command, **_):
            name = Path(command[0]).name
            stdout = badging if name == "aapt2" and command[2] == "badging" else manifest
            return SimpleNamespace(stdout=stdout, stderr="", returncode=1 if name == "apksigner" and not signed else 0)

        with tempfile.TemporaryDirectory() as directory:
            apk = Path(directory) / "release.apk"
            with zipfile.ZipFile(apk, "w") as archive:
                archive.writestr("classes.dex", b"app/chatra/core/testing/Fixture" if fixture else b"release")
                archive.writestr("lib/arm64-v8a/qa.so", self.elf(native_alignment))
            with patch.object(audit.subprocess, "run", side_effect=run):
                return audit.verify(apk, Path("/build-tools"), require_signature)

    def test_unsigned_candidate_is_recorded_explicitly(self):
        report = self.inspect()
        self.assertTrue(report["passed"])
        self.assertFalse(report["signed"])

    def test_required_signature_cannot_be_skipped(self):
        self.assertFalse(self.inspect(require_signature=True)["passed"])
        self.assertTrue(self.inspect(require_signature=True, signed=True)["passed"])

    def test_debug_and_demo_packages_fail(self):
        self.assertFalse(self.inspect(debug=True)["passed"])
        self.assertFalse(self.inspect(package="app.chatra.demo")["passed"])

    def test_backup_fixture_and_native_misalignment_fail(self):
        self.assertFalse(self.inspect(backup=True)["passed"])
        self.assertFalse(self.inspect(fixture=True)["passed"])
        self.assertFalse(self.inspect(native_alignment=4096)["passed"])


if __name__ == "__main__":
    unittest.main()
