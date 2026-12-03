#!/usr/bin/env python3
"""Run authorized carrier tests with an optional second phone verifying reception."""
import argparse
import hashlib
import json
import re
import shlex
import subprocess
from pathlib import Path

PACKAGE = "app.chatra.qa"
PERMISSIONS = ("READ_SMS", "SEND_SMS", "READ_PHONE_STATE", "POST_NOTIFICATIONS")
METHODS = {
    "short": ("realImmediateSmsKeepsUnicodeAndMultipartBodyInProvider", "deviceSms"),
    "unicode": ("realImmediateSmsKeepsUnicodeAndMultipartBodyInProvider", "deviceSms"),
    "long": ("realImmediateSmsKeepsUnicodeAndMultipartBodyInProvider", "deviceSms"),
    "schedule": ("realScheduledSmsIsSentOnceAfterDeadline", "deviceSchedule"),
    "mms": ("realPhotoMmsUsesCarrierTransportAndSentProviderRow", "deviceMms"),
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--sender", required=True)
    parser.add_argument("--receiver")
    parser.add_argument("--recipient", required=True)
    parser.add_argument("--cases", nargs="+", choices=METHODS, default=list(METHODS))
    parser.add_argument("--require-delivery", action="store_true")
    parser.add_argument("--output-dir", type=Path, required=True)
    args = parser.parse_args()
    if args.sender == args.receiver:
        parser.error("Sender and receiver must be different physical devices")
    output = args.output_dir
    output.mkdir(parents=True, exist_ok=True)

    def shell(serial, *parts):
        return subprocess.check_output([args.adb, "-s", serial, "shell", shlex.join(parts)], text=True, timeout=40).strip()

    def instrument(serial, name, parameters, file):
        parts = ["am", "instrument", "-w", "-r", "-e", "class", f"app.chatra.acceptance.DeviceAcceptanceTest#{name}"]
        for key, value in parameters.items():
            parts += ["-e", key, str(value)]
        parts += [f"{PACKAGE}.test/androidx.test.runner.AndroidJUnitRunner"]
        with file.open("w") as log:
            subprocess.run([args.adb, "-s", serial, "shell", shlex.join(parts)], stdout=log, stderr=subprocess.STDOUT, timeout=330, check=True)
        text = file.read_text()
        return "OK (1 test)" in text and "INSTRUMENTATION_STATUS_CODE: 0" in text and not re.search(r"INSTRUMENTATION_STATUS_CODE: -[1234]", text)

    roles = {}
    report = {"task": "CH056", "package": PACKAGE, "cases": [], "rolesRestored": {}, "recipientProvidedByOperator": True, "receiverVerificationRequested": args.receiver is not None}
    recovery = output / "role-recovery.json"
    if recovery.exists():
        raise RuntimeError("Restore the roles in the existing recovery record before starting another run")
    try:
        for serial in (args.sender,) + ((args.receiver,) if args.receiver else ()):
            if shell(serial, "getprop", "ro.kernel.qemu") == "1":
                raise RuntimeError("Carrier acceptance requires physical devices")
            roles[serial] = shell(serial, "cmd", "role", "get-role-holders", "--user", "0", "android.app.role.SMS").splitlines()
            recovery.write_text(json.dumps(roles, indent=2) + "\n")
            recovery.chmod(0o600)
            shell(serial, "cmd", "role", "add-role-holder", "--user", "0", "android.app.role.SMS", PACKAGE)
            for permission in PERMISSIONS:
                shell(serial, "pm", "grant", PACKAGE, f"android.permission.{permission}")
        shell(args.sender, "appops", "set", PACKAGE, "SCHEDULE_EXACT_ALARM", "allow")
        for case in args.cases:
            started = int(shell(args.sender, "date", "+%s"))
            receive_since = int(shell(args.receiver, "date", "+%s")) * 1000 - 60_000 if args.receiver else None
            method, flag = METHODS[case]
            parameters = {flag: "true", "recipient": args.recipient}
            if case in ("short", "unicode", "long"):
                parameters.update(smsCase=case, requireDelivery=str(args.require_delivery).lower())
            sent = instrument(args.sender, method, parameters, output / f"{case}-send.log")
            raw = shell(args.sender, "logcat", "-d", "-v", "epoch", "-s", "ChatraDeviceQA:I", "*:S")
            lines = [line for line in raw.splitlines() if re.match(r"\s*\d+\.\d+", line) and float(line.split()[0]) >= started]
            (output / f"{case}-metrics.log").write_text("\n".join(lines) + "\n")
            hashes = re.findall(r"(?:SMS|MMS)_PAYLOAD_SHA256=([0-9a-f]{64})", "\n".join(lines))
            received = False if args.receiver else None
            if hashes and args.receiver:
                incoming = "realIncomingPhotoMmsHasReadableImageAndUnchangedText" if case == "mms" else "realIncomingTestPayloadIsReceivedExactlyOnce"
                incoming_flag = "deviceIncomingMms" if case == "mms" else "deviceIncoming"
                received = instrument(args.receiver, incoming, {incoming_flag: "true", "expectedPayloadSha256": hashes[-1], "receivedSinceMillis": receive_since}, output / f"{case}-receive.log")
            row = {"case": case, "senderPassed": sent, "receiverPassed": received, "payloadSha256": hashes[-1] if hashes else None, "requiresDeliveryReport": args.require_delivery and case in ("short", "unicode", "long")}
            report["cases"].append(row)
            (output / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n")
            print(json.dumps(row), flush=True)
    finally:
        for serial, original in roles.items():
            key = hashlib.sha256(serial.encode()).hexdigest()
            try:
                if original:
                    for holder in original:
                        shell(serial, "cmd", "role", "add-role-holder", "--user", "0", "android.app.role.SMS", holder)
                else:
                    shell(serial, "cmd", "role", "remove-role-holder", "--user", "0", "android.app.role.SMS", PACKAGE)
                actual = shell(serial, "cmd", "role", "get-role-holders", "--user", "0", "android.app.role.SMS").splitlines()
                report["rolesRestored"][key] = actual == original
            except (subprocess.SubprocessError, OSError):
                report["rolesRestored"][key] = False
        report["passed"] = len(report["cases"]) == len(args.cases) and all(row["senderPassed"] and (row["receiverPassed"] is True or not args.receiver) for row in report["cases"]) and all(report["rolesRestored"].values())
        (output / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n")
        if roles and all(report["rolesRestored"].values()):
            recovery.unlink(missing_ok=True)
    raise SystemExit(0 if report["passed"] else 1)


if __name__ == "__main__":
    main()
