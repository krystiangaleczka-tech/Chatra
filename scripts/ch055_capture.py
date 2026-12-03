#!/usr/bin/env python3
"""Capture the demo's ten reference screens and the 360/430 dp font matrix.

Run on a dedicated QA device. The package is fixed to app.chatra.demo.
Display, animation, locale and font settings are restored after capture.
"""
import argparse
import hashlib
import io
import json
import re
import shlex
import subprocess
import time
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from pathlib import Path

from PIL import Image

PACKAGE = "app.chatra.demo"
SCREENS = tuple(f"S{i:02d}" for i in range(1, 11))
ANCHORS = dict(zip(SCREENS, ("Chatra", "Rozmowy", "Ola Nowak", "Dodaj do wiadomości",
    "Zaplanuj wysyłkę", "Zaplanowane", "paczk", "Nowa wiadomość", "Wygląd", "Ustawienia")))


class Device:
    def __init__(self, adb, serial):
        self.command = [adb, "-s", serial]

    def run(self, *args):
        return subprocess.check_output(self.command + list(args), timeout=45)

    def shell(self, *args):
        return self.run("shell", shlex.join(args)).decode("utf-8", errors="replace").strip()

    def setting(self, namespace, key):
        return self.shell("settings", "get", namespace, key)

    def put(self, namespace, key, value):
        if value == "null":
            self.shell("settings", "delete", namespace, key)
        else:
            self.shell("settings", "put", namespace, key, str(value))

    def xml(self):
        remote = "/sdcard/chatra-ch055.xml"
        for _ in range(3):
            self.shell("rm", "-f", remote)
            result = self.shell("uiautomator", "dump", remote)
            if "dumped to:" in result:
                raw = self.run("exec-out", "cat", remote)
                return raw, ET.fromstring(raw)
            time.sleep(0.5)
        raise RuntimeError("The device did not produce a fresh UI hierarchy")

    def screenshot(self):
        raw = self.run("exec-out", "screencap", "-p")
        with Image.open(io.BytesIO(raw)) as image:
            return raw, image.convert("RGB")


def override(value):
    match = re.search(r"Override (?:size|density): (\S+)", value)
    return match.group(1) if match else "reset"


def capture(device, output, screen, reference, label):
    device.shell("am", "force-stop", PACKAGE)
    device.shell("am", "start", "-W", "-f", "0x10008000", "-n", f"{PACKAGE}/app.chatra.MainActivity",
                 "--es", "screen", screen, "--ez", "frame", str(reference).lower())
    xml, root = device.xml()
    nodes = [node.attrib for node in root.iter("node") if node.get("package") == PACKAGE]
    folder = output / label
    folder.mkdir(parents=True, exist_ok=True)
    if not any(ANCHORS[screen] in (node.get("text", "") + node.get("content-desc", "")) for node in nodes):
        raise RuntimeError(f"{label}/{screen} did not reach the expected screen")
    for node in root.iter("node"):
        resource = node.get("resource-id", "")
        foreign_package = node.get("package", "") not in ("", PACKAGE, "android", "com.android.systemui")
        notification = any(name in resource for name in ("heads_up", "notification_header", "notification_main_column", "notification_stack_scroller"))
        if foreign_package or notification:
            raise RuntimeError("A notification or another app covers the demo")
    # The second image catches first-frame shader/layout changes. Both are retained.
    first_raw, first = device.screenshot()
    time.sleep(0.4)
    raw, image = device.screenshot()
    if reference:
        if image.width < 1365 or image.height < 2954:
            raise ValueError("Reference capture requires the complete 390×844 dp frame at DPR 3.5")
        image = image.crop((0, 0, 1365, 2954))
        first = first.crop((0, 0, 1365, 2954))
    folder = output / label
    (folder / "raw").mkdir(parents=True, exist_ok=True)
    (folder / "raw" / f"android-{screen}.png").write_bytes(raw)
    (folder / f"android-{screen}.xml").write_bytes(xml)
    destination = folder / f"android-{screen}.png"
    image.save(destination)
    stable = first.tobytes() == image.tobytes()
    if not stable:
        first.save(folder / f"first-frame-{screen}.png")
    print(f"{label}/{screen} {image.width}×{image.height} stable={stable}", flush=True)
    return {"screen": screen, "case": label, "referenceFrame": reference,
            "png": str(destination.relative_to(output)), "sha256": hashlib.sha256(destination.read_bytes()).hexdigest(),
            "size": list(image.size), "successiveFramesIdentical": stable,
            "firstRawSha256": hashlib.sha256(first_raw).hexdigest(),
            "nodes": nodes}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--serial", required=True)
    parser.add_argument("--output-dir", type=Path, required=True)
    parser.add_argument("--matrix", choices=("reference", "responsive"), default="reference")
    parser.add_argument("--screens", nargs="+", choices=SCREENS, default=SCREENS)
    parser.add_argument("--widths", nargs="+", type=int, choices=(360, 390, 430), default=(360, 430))
    parser.add_argument("--font-scales", nargs="+", type=float, choices=(1.0, 1.3, 2.0), default=(1.0, 2.0))
    args = parser.parse_args()
    output = args.output_dir
    output.mkdir(parents=True, exist_ok=True)
    device = Device(args.adb, args.serial)
    assert device.run("get-state").strip() == b"device"
    settings = [("system", "font_scale"), ("global", "window_animation_scale"),
                ("global", "transition_animation_scale"), ("global", "animator_duration_scale"),
                ("secure", "immersive_mode_confirmations")]
    previous = {(namespace, key): device.setting(namespace, key) for namespace, key in settings}
    original_size = device.shell("wm", "size")
    original_density = device.shell("wm", "density")
    original_night = device.shell("cmd", "uimode", "night")
    api = int(device.shell("getprop", "ro.build.version.sdk"))
    locales = device.shell("cmd", "locale", "get-app-locales", PACKAGE) if api >= 33 else ""
    initial_locale = re.search(r"\[(.*?)\]", locales)
    report = {"task": "CH055", "startedAt": datetime.now(timezone.utc).isoformat(),
              "serial": args.serial, "api": api,
              "fingerprint": device.shell("getprop", "ro.build.fingerprint"),
              "model": device.shell("getprop", "ro.product.model"),
              "hardware": device.shell("getprop", "ro.hardware"),
              "timezone": device.shell("getprop", "persist.sys.timezone"),
              "systemLocale": device.shell("getprop", "persist.sys.locale"),
              "originalSize": original_size, "originalDensity": original_density,
              "systemNightMode": original_night,
              "initialSettings": {f"{n}/{k}": v for (n, k), v in previous.items()},
              "driverSha256": hashlib.sha256(Path(__file__).read_bytes()).hexdigest(),
              "apkSha256": device.shell("sha256sum", device.shell("pm", "path", PACKAGE).splitlines()[0].removeprefix("package:")).split()[0],
              "gitCommit": subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip(),
              "gitDiffSha256": hashlib.sha256(subprocess.check_output(["git", "diff", "--", "android"])).hexdigest(),
              "captures": []}
    destination = output / f"{args.matrix}_capture.json"
    destination.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n")
    try:
        for namespace, key in settings:
            if key != "font_scale":
                device.put(namespace, key, "confirmed" if key == "immersive_mode_confirmations" else "0")
        if api >= 33:
            device.shell("cmd", "locale", "set-app-locales", PACKAGE, "--user", "0", "--locales", "pl-PL")
            report["appLocales"] = device.shell("cmd", "locale", "get-app-locales", PACKAGE)
        cases = [("reference/run1", 390, 1.0), ("reference/run2", 390, 1.0)] if args.matrix == "reference" else [
            (f"responsive/{width}-font{scale:g}", width, scale) for width in args.widths for scale in args.font_scales]
        for label, width, scale in cases:
            reference = args.matrix == "reference"
            device.shell("am", "force-stop", PACKAGE)
            device.shell("wm", "density", "560" if reference else "320")
            device.shell("wm", "size", "1440x3120" if reference else f"{width * 2}x1688")
            device.put("system", "font_scale", scale)
            for screen in args.screens:
                shot = capture(device, output, screen, reference, label)
                shot.update({"designWidthDp": width, "fontScale": scale, "densityDpi": 560 if reference else 320})
                report["captures"].append(shot)
                destination.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n")
    finally:
        restorations = [
            lambda: device.shell("am", "force-stop", PACKAGE),
            lambda: device.shell("wm", "size", override(original_size)),
            lambda: device.shell("wm", "density", override(original_density)),
        ]
        for (namespace, key), value in previous.items():
            restorations.append(lambda n=namespace, k=key, v=value: device.put(n, k, v))
        if api >= 33:
            command = ["cmd", "locale", "set-app-locales", PACKAGE, "--user", "0"]
            if initial_locale and initial_locale.group(1):
                command += ["--locales", initial_locale.group(1)]
            restorations.append(lambda: device.shell(*command))
        report["restorationErrors"] = []
        for restore in restorations:
            try:
                restore()
            except (subprocess.SubprocessError, OSError) as error:
                report["restorationErrors"].append(type(error).__name__)
        report["finishedAt"] = datetime.now(timezone.utc).isoformat()
        destination.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n")
        if report["restorationErrors"]:
            raise RuntimeError("Some device settings could not be restored. See the capture manifest.")


if __name__ == "__main__":
    main()
