#!/usr/bin/env python3
"""Create whole-screen and ROI comparisons against the immutable CH002 goldens."""
import argparse
import json
import re
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

from ch006_compare_screens import SCREEN_IDS, sha256

ROOT = Path(__file__).resolve().parents[1]
REFERENCE = ROOT / "docs/implementacja_android/CH002_Android"


def window_mean(values, size=7):
    padding = size // 2
    extended = np.pad(values, padding, mode="reflect")
    integral = np.pad(extended, ((1, 0), (1, 0))).cumsum(axis=0, dtype=np.float64).cumsum(axis=1)
    return (integral[size:, size:] - integral[:-size, size:] - integral[size:, :-size] + integral[:-size, :-size]) / size ** 2


def ssim(left, right):
    """Windowed luminance SSIM, uniform 7×7 window and sample covariance."""
    if min(left.shape[:2]) < 7:
        return None
    a = np.dot(left.astype(np.float32), [0.299, 0.587, 0.114])
    b = np.dot(right.astype(np.float32), [0.299, 0.587, 0.114])
    ma, mb = window_mean(a), window_mean(b)
    va = np.maximum(0, window_mean(a * a) - ma * ma) * 49 / 48
    vb = np.maximum(0, window_mean(b * b) - mb * mb) * 49 / 48
    covariance = (window_mean(a * b) - ma * mb) * 49 / 48
    c1, c2 = (0.01 * 255) ** 2, (0.03 * 255) ** 2
    score = ((2 * ma * mb + c1) * (2 * covariance + c2)) / ((ma * ma + mb * mb + c1) * (va + vb + c2))
    return float(score[3:-3, 3:-3].mean())


def metrics(left, right):
    if left.shape != right.shape:
        raise ValueError(f"Image dimensions differ: {left.shape} != {right.shape}")
    delta = np.abs(left.astype(np.int16) - right.astype(np.int16)).max(axis=2)
    return {"pixels": int(delta.size), "maxChannelDelta": int(delta.max()),
            "meanMaxChannelDelta": float(delta.mean()),
            "over3Fraction": float((delta > 3).mean()),
            "over16Fraction": float((delta > 16).mean()), "ssimLuma7": ssim(left, right)}


def rectangle(element, width, height):
    raw = [round(element["x"] * 3.5), round(element["y"] * 3.5),
           round((element["x"] + element["w"]) * 3.5), round((element["y"] + element["h"]) * 3.5)]
    box = [max(0, raw[0]), max(0, raw[1]), min(width, raw[2]), min(height, raw[3])]
    if box[2] <= box[0] or box[3] <= box[1]:
        raise ValueError(f"ROI has no visible pixels: {element.get('text', 'unnamed')}")
    return box, raw != box


def accessible_geometry(element, nodes):
    text = " ".join(element["text"].split())
    if element["tag"] == "INPUT" and not text:
        candidates = [node for node in nodes if node.get("class") == "android.widget.EditText"]
    else:
        candidates = [node for node in nodes if text and text in (
            " ".join(node.get("text", "").split()), " ".join(node.get("content-desc", "").split()))]
    if not candidates:
        return None
    boxes = []
    for node in candidates:
        bounds = list(map(int, re.findall(r"\d+", node["bounds"])))
        x1, y1, x2, y2 = bounds
        actual = [x1 / 3.5, y1 / 3.5, (x2 - x1) / 3.5, (y2 - y1) / 3.5]
        expected = [element[key] for key in ("x", "y", "w", "h")]
        differences = [a - b for a, b in zip(actual, expected)]
        boxes.append({"actualDp": actual, "deltaDp": differences,
                      "maxDeltaDp": max(map(abs, differences)), "candidateCount": len(candidates)})
    return min(boxes, key=lambda row: sum(abs(value) for value in row["deltaDp"]))


def compare_all(capture_dir, output):
    source = json.loads((REFERENCE / "android_capture.json").read_text())
    goldens = source["runs"][0]["screens"]
    manifest = json.loads((capture_dir / "reference_capture.json").read_text())
    shots = {(shot["case"], shot["screen"]): shot for shot in manifest["captures"]}
    results = []
    pair_thumbnails = []
    for sid, golden in zip(SCREEN_IDS, goldens):
        if golden["id"] != sid:
            raise ValueError("The reference manifest has a different screen order")
        reference_path = REFERENCE / golden["png"]
        if sha256(reference_path) != golden["sha256"]:
            raise ValueError(f"Approved golden changed: {sid}")
        shot = shots[("reference/run1", sid)]
        actual_path = capture_dir / shot["png"]
        if sha256(actual_path) != shot["sha256"]:
            raise ValueError(f"Capture differs from manifest: {sid}")
        with Image.open(reference_path) as image:
            reference = image.convert("RGB")
        with Image.open(actual_path) as image:
            actual = image.convert("RGB")
        left, right = np.asarray(reference), np.asarray(actual)
        if reference.size != actual.size:
            raise ValueError(f"Expected unscaled matching images for {sid}")
        folder = output / sid
        folder.mkdir(parents=True, exist_ok=True)
        Image.blend(reference, actual, 0.5).save(folder / "overlay.png")
        delta = np.abs(left.astype(np.int16) - right.astype(np.int16)).max(axis=2)
        heatmap = np.zeros_like(left)
        heatmap[:, :, 0] = np.where(delta > 3, np.minimum(delta * 4, 255), 0)
        heatmap[:, :, 1] = np.where(delta > 3, np.clip((delta - 32) * 2, 0, 255), 0)
        Image.fromarray(heatmap).save(folder / "heatmap.png")
        rois = []
        for index, element in enumerate(golden["measured"]):
            if not element["found"]:
                raise ValueError(f"Approved measurement missing: {sid}/{index}")
            box, clipped = rectangle(element, reference.width, reference.height)
            x1, y1, x2, y2 = box
            rois.append({"id": f"{sid}-ROI-{index + 1:02d}", "tag": element["tag"], "text": element["text"],
                         "referenceDp": [element[key] for key in ("x", "y", "w", "h")],
                         "boxPx": box, "referenceExtendsOutsideFrame": clipped,
                         "metrics": metrics(left[y1:y2, x1:x2], right[y1:y2, x1:x2]),
                         "accessibilityBoundsProxy": accessible_geometry(element, shot["nodes"])})
        second = shots[("reference/run2", sid)]
        second_path = capture_dir / second["png"]
        if sha256(second_path) != second["sha256"]:
            raise ValueError(f"Second capture differs from manifest: {sid}")
        with Image.open(second_path) as image:
            repeat = np.asarray(image.convert("RGB"))
        samples = []
        for x, y in [(2, 2), (388, 2)]:
            a, b = left[round(y * 3.5), round(x * 3.5)], right[round(y * 3.5), round(x * 3.5)]
            samples.append({"pointDp": [x, y], "reference": a.tolist(), "actual": b.tolist(),
                            "maxChannelDelta": int(np.abs(a.astype(int) - b.astype(int)).max())})
        row = {"screen": sid, "referenceSha256": golden["sha256"], "actualSha256": shot["sha256"],
               "metrics": metrics(left, right), "repeat": metrics(right, repeat),
               "backgroundSamples": samples, "rois": rois, "masks": []}
        results.append(row)
        pair = Image.new("RGB", (796, 880), "white")
        draw = ImageDraw.Draw(pair)
        draw.text((8, 8), f"{sid} CH002", fill="black")
        draw.text((414, 8), f"{sid} Compose  >16: {row['metrics']['over16Fraction'] * 100:.3f}%", fill="black")
        pair.paste(reference.resize((390, 844), Image.Resampling.LANCZOS), (0, 30))
        pair.paste(actual.resize((390, 844), Image.Resampling.LANCZOS), (406, 30))
        pair.save(folder / "pair.jpg", quality=90)
        pair_thumbnails.append(pair)
        print(f"{sid}: >3={row['metrics']['over3Fraction'] * 100:.3f}% >16={row['metrics']['over16Fraction'] * 100:.3f}% SSIM={row['metrics']['ssimLuma7']:.5f} ROI={len(rois)}", flush=True)
    board = Image.new("RGB", (796 * 5, 880 * 2), "white")
    for index, pair in enumerate(pair_thumbnails):
        board.paste(pair, ((index % 5) * 796, (index // 5) * 880))
    board.save(output / "all-pairs.jpg", quality=90)
    report = {"task": "CH055", "schemaVersion": 1, "thresholds": {"rgbInterior": 3, "auxiliaryRgb": 16, "ssimSignal": 0.99},
              "ssimMethod": "Luminance, uniform 7×7 window, sample covariance, 3 px border excluded from SSIM only",
              "geometryMethod": "Android accessibility bounds are a proxy, not a font baseline measurement",
              "referenceManifestSha256": sha256(REFERENCE / "android_capture.json"),
              "captureManifestSha256": sha256(capture_dir / "reference_capture.json"),
              "renderer": manifest, "screens": results}
    (output / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n")
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--capture-dir", type=Path, required=True)
    parser.add_argument("--output-dir", type=Path, required=True)
    args = parser.parse_args()
    args.output_dir.mkdir(parents=True, exist_ok=True)
    compare_all(args.capture_dir, args.output_dir)


if __name__ == "__main__":
    main()
