#!/usr/bin/env python3
"""Exercise conversation details through the demo's normal UI entry points."""
import argparse
import json
import re
from pathlib import Path

from ch055_capture import Device, PACKAGE


def nodes(device):
    xml, root = device.xml()
    parents = {child: parent for parent in root.iter() for child in parent}
    app = []
    for node in root.iter("node"):
        if node.get("package") != PACKAGE:
            continue
        attributes = dict(node.attrib)
        ancestor = node
        while ancestor is not None:
            if ancestor.get("enabled") == "false":
                attributes["enabled"] = "false"
                break
            ancestor = parents.get(ancestor)
        app.append(attributes)
    if not app:
        raise RuntimeError("The demo is not visible. Unlock the QA device before retrying.")
    return xml, app


def matches(node, text):
    return text in (node.get("text"), node.get("content-desc"))


def tap(device, text):
    _, app = nodes(device)
    for node in app:
        if matches(node, text) and node.get("enabled") == "true":
            left, top, right, bottom = map(int, re.findall(r"\d+", node["bounds"]))
            if right > left and bottom > top:
                device.shell("input", "tap", str((left + right) // 2), str((top + bottom) // 2))
                return
    raise AssertionError(f"Visible enabled action missing: {text}")


def save(device, output, name):
    xml, app = nodes(device)
    _, screenshot = device.screenshot()
    screenshot.save(output / f"{name}.png")
    (output / f"{name}.xml").write_bytes(xml)
    return app


def open_screen(device, screen):
    device.shell("am", "force-stop", PACKAGE)
    device.shell("am", "start", "-W", "-f", "0x10008000", "-n", f"{PACKAGE}/app.chatra.MainActivity",
                 "--es", "screen", screen, "--ez", "frame", "false")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--serial", required=True)
    parser.add_argument("--output-dir", type=Path, required=True)
    args = parser.parse_args()
    output = args.output_dir
    output.mkdir(parents=True, exist_ok=True)
    device = Device(args.adb, args.serial)
    checks = {}
    try:
        open_screen(device, "S03")
        tap(device, "Wiadomość SMS do Ola Nowak")
        device.shell("input", "text", "CH065_szkic_QA")
        device.shell("input", "keyevent", "KEYCODE_BACK")
        before = save(device, output, "conversation-before")
        draft = next(node["text"] for node in before if node.get("class") == "android.widget.EditText" and "CH065_szkic_QA" in node.get("text", ""))
        tap(device, "Szczegóły rozmowy")
        detail = save(device, output, "details-contact")
        checks["detailsThroughConversationHeader"] = any(matches(node, "Szczegóły rozmowy") for node in detail)
        tap(device, "Wycisz")
        tap(device, "Wycisz na godzinę")
        checks["mutedStatus"] = any(matches(node, "Powiadomienia wyciszone") for node in nodes(device)[1])
        tap(device, "Zmień wyciszenie")
        tap(device, "Włącz powiadomienia")
        tap(device, "Szukaj w tej rozmowie")
        save(device, output, "details-scoped-search")
        device.shell("input", "keyevent", "KEYCODE_BACK")
        tap(device, "Wróć do wiadomości")
        after = save(device, output, "conversation-after")
        checks["draftRetained"] = any(node.get("class") == "android.widget.EditText" and node.get("text") == draft for node in after)
        texts = ("Dotarły, wyglądają super. Ostre jak z aparatu!", "To w sobotę o 18:00?", "Wezmę wino i deser.")
        previous = {node["text"]: node["bounds"] for node in before if node.get("text") in texts}
        current = {node["text"]: node["bounds"] for node in after if node.get("text") in texts}
        checks["visibleMessageBoundsRetained"] = bool(previous) and previous == current
        for label, name in (("Paczka24", "alphanumeric"), ("Brygada rowerowa", "group")):
            open_screen(device, "S02")
            for _ in range(5):
                _, app = nodes(device)
                if any(matches(node, label) and node.get("bounds") != "[0,0][0,0]" for node in app):
                    break
                _, screenshot = device.screenshot()
                device.shell("input", "swipe", str(screenshot.width // 2), str(screenshot.height * 3 // 4), str(screenshot.width // 2), str(screenshot.height // 3), "400")
            tap(device, label)
            tap(device, "Szczegóły rozmowy")
            app = save(device, output, f"details-{name}")
            checks[f"{name}ParticipantsShown"] = any(matches(node, label) for node in app)
            if name == "alphanumeric":
                checks["alphanumericCallDisabled"] = any(matches(node, "Zadzwoń") and node.get("enabled") == "false" for node in app)
        report = {"task": "CH065", "package": PACKAGE, "checks": checks, "passed": all(checks.values())}
        (output / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n")
        print(json.dumps(report, ensure_ascii=False))
        if not report["passed"]:
            raise AssertionError("Details UI smoke failed")
    finally:
        device.shell("am", "force-stop", PACKAGE)


if __name__ == "__main__":
    main()
