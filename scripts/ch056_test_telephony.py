#!/usr/bin/env python3
"""Check that the carrier harness restores roles and never retries a timed-out send."""
import json
import shlex
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

import ch056_telephony_pair as harness


class TelephonyHarnessTest(unittest.TestCase):
    def run_harness(self, output, *, peer=False, timeout=False, restore_failure=False):
        roles = {"sender": "original.sender", "receiver": "original.receiver"}
        calls = []

        def shell(command, **_):
            serial = command[2]
            parts = shlex.split(command[-1])
            if parts[:3] == ["cmd", "role", "get-role-holders"]:
                return roles[serial] + "\n"
            if parts[:3] == ["cmd", "role", "add-role-holder"]:
                target = parts[-1]
                if restore_failure and target.startswith("original."):
                    raise subprocess.CalledProcessError(1, command)
                roles[serial] = target
            if parts[0] == "getprop":
                return "0\n"
            if parts[0] == "date":
                return "1000\n"
            if parts[0] == "logcat":
                return "1000.5 1 2 I ChatraDeviceQA: SMS_PAYLOAD_SHA256=" + "a" * 64
            return ""

        def instrument(command, stdout, **_):
            calls.append(command)
            if timeout:
                raise subprocess.TimeoutExpired(command, 330)
            stdout.write("INSTRUMENTATION_STATUS_CODE: 0\nOK (1 test)\n")
            return SimpleNamespace(returncode=0)

        arguments = ["test", "--sender", "sender", "--recipient", "+48222111222", "--cases", "short", "--output-dir", str(output)]
        if peer:
            arguments += ["--receiver", "receiver"]
        with patch.object(sys, "argv", arguments), patch.object(harness.subprocess, "check_output", side_effect=shell), patch.object(harness.subprocess, "run", side_effect=instrument), patch("builtins.print"):
            if timeout:
                with self.assertRaises(subprocess.TimeoutExpired):
                    harness.main()
            else:
                with self.assertRaises(SystemExit) as result:
                    harness.main()
                self.assertEqual(1 if restore_failure else 0, result.exception.code)
        return roles, calls, json.loads((output / "report.json").read_text())

    def test_single_phone_records_unverified_peer_and_restores_original_role(self):
        with tempfile.TemporaryDirectory() as directory:
            output = Path(directory)
            roles, calls, report = self.run_harness(output)
            self.assertEqual("original.sender", roles["sender"])
            self.assertEqual(1, len(calls))
            self.assertIsNone(report["cases"][0]["receiverPassed"])
            self.assertFalse(report["receiverVerificationRequested"])
            self.assertFalse((output / "role-recovery.json").exists())

    def test_pair_checks_receive_once_and_restores_both_roles(self):
        with tempfile.TemporaryDirectory() as directory:
            roles, calls, report = self.run_harness(Path(directory), peer=True)
            self.assertEqual({"sender": "original.sender", "receiver": "original.receiver"}, roles)
            self.assertEqual(2, len(calls))
            self.assertTrue(report["cases"][0]["receiverPassed"])

    def test_send_timeout_restores_role_without_resending(self):
        with tempfile.TemporaryDirectory() as directory:
            roles, calls, report = self.run_harness(Path(directory), timeout=True)
            self.assertEqual("original.sender", roles["sender"])
            self.assertEqual(1, len(calls))
            self.assertFalse(report["passed"])

    def test_failed_restoration_preserves_recovery_record_and_fails_report(self):
        with tempfile.TemporaryDirectory() as directory:
            output = Path(directory)
            _, _, report = self.run_harness(output, restore_failure=True)
            self.assertFalse(report["passed"])
            self.assertTrue((output / "role-recovery.json").exists())


if __name__ == "__main__":
    unittest.main()
