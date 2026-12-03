#!/usr/bin/env python3
"""Collect read-only OS, carrier and SMS-role evidence for the telephony matrix."""
import argparse
import hashlib
import json
import shlex
import subprocess
from datetime import datetime, timezone
from pathlib import Path


def inventory(adb, serial):
    def shell(*parts):
        return subprocess.check_output([adb, "-s", serial, "shell", shlex.join(parts)], text=True, timeout=30).strip()

    properties = {
        key: shell("getprop", key) for key in (
            "ro.product.manufacturer", "ro.product.model", "ro.build.fingerprint",
            "ro.build.version.release", "ro.build.version.sdk", "ro.build.version.security_patch",
            "ro.hardware", "ro.kernel.qemu", "gsm.operator.alpha", "gsm.operator.numeric",
            "gsm.sim.state", "persist.sys.timezone",
        )
    }
    emulator = properties["ro.kernel.qemu"] == "1" or properties["ro.hardware"] in ("ranchu", "goldfish")
    package = shell("dumpsys", "package", "app.chatra")
    permissions = {}
    for permission in ("READ_SMS", "SEND_SMS", "READ_PHONE_STATE", "READ_CONTACTS", "POST_NOTIFICATIONS"):
        prefix = f"android.permission.{permission}: granted="
        permissions[permission] = any(prefix + "true" in line for line in package.splitlines())
    return {
        "task": "CH056", "capturedAt": datetime.now(timezone.utc).isoformat(),
        "deviceIdSha256": hashlib.sha256(serial.encode()).hexdigest(),
        "environmentKind": "emulator" if emulator else "physical", "properties": properties,
        "displaySize": shell("wm", "size"), "density": shell("wm", "density"),
        "smsRoleHolders": shell("cmd", "role", "get-role-holders", "--user", "0", "android.app.role.SMS").splitlines(),
        "permissions": permissions, "telephonyAcceptance": "not-run",
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--serial", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    report = inventory(args.adb, args.serial)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n")
    print(f"Recorded {report['environmentKind']} inventory. Telephony acceptance remains not-run.")


if __name__ == "__main__":
    main()
