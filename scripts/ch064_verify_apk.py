#!/usr/bin/env python3
"""Verify release APK configuration, permissions, backup rules and package contents."""
import argparse
import hashlib
import json
import re
import struct
import subprocess
import zipfile
from pathlib import Path


def elf_load_alignment(data):
    if data[:6] != b"\x7fELF\x02\x01":
        return False
    offset = struct.unpack_from("<Q", data, 32)[0]
    size, count = struct.unpack_from("<HH", data, 54)
    alignments = [struct.unpack_from("<Q", data, offset + index * size + 48)[0]
                  for index in range(count) if struct.unpack_from("<I", data, offset + index * size)[0] == 1]
    return bool(alignments) and min(alignments) >= 16384


def verify(apk, build_tools, require_signature=False):
    def tool(name, *args):
        return subprocess.run([str(build_tools / name), *map(str, args)], capture_output=True, text=True, timeout=60)

    badging = tool("aapt2", "dump", "badging", apk)
    if badging.returncode:
        raise ValueError("aapt2 could not inspect the APK")
    manifest = tool("aapt2", "dump", "xmltree", "--file", "AndroidManifest.xml", apk)
    if manifest.returncode:
        raise ValueError("aapt2 could not inspect the manifest")
    package = re.search(r"package: name='([^']+)'", badging.stdout)
    target = re.search(r"targetSdkVersion:'(\d+)'", badging.stdout)
    minimum = re.search(r"(?:minSdkVersion|sdkVersion):'(\d+)'", badging.stdout)
    permissions = re.findall(r"uses-permission(?:-sdk-\d+)?: name='([^']+)'", badging.stdout)
    with zipfile.ZipFile(apk) as archive:
        names = archive.namelist()
        dex = [name for name in names if re.fullmatch(r"classes\d*\.dex", name)]
        fixture_present = any(b"app/chatra/core/testing/" in archive.read(name) for name in dex)
        bundled_secrets = [name for name in names if re.search(r"(?:^|/)(?:keystore\.properties|.*\.(?:jks|keystore|pem)|chatra\.sqlite3)$", name)]
        native64 = [name for name in names if re.match(r"lib/(?:arm64-v8a|x86_64)/.*\.so$", name)]
        elf_aligned = all(elf_load_alignment(archive.read(name)) for name in native64)
    alignment = tool("zipalign", "-c", "-P", "16", "4", apk)
    signature = tool("apksigner", "verify", "--print-certs", apk)
    checks = {
        "fullPackage": package is not None and package.group(1) == "app.chatra",
        "targetApiAtLeast36": target is not None and int(target.group(1)) >= 36,
        "minimumApi31": minimum is not None and int(minimum.group(1)) == 31,
        "releaseNotDebuggable": "application-debuggable" not in badging.stdout,
        "backupDisabled": bool(re.search(r"android:allowBackup[^\n]*=(?:false|\(type 0x12\)0x0)\b", manifest.stdout)),
        "noCallLogPermission": not any("CALL_LOG" in item or item.endswith("CALL_PHONE") for item in permissions),
        "noFixtureModule": not fixture_present,
        "noBundledSecrets": not bundled_secrets,
        "zipAlignment16KiB": alignment.returncode == 0,
        "elfLoadAlignment16KiB": elf_aligned,
    }
    if require_signature:
        checks["validSignature"] = signature.returncode == 0
    return {
        "task": "CH064", "apk": apk.name, "sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
        "bytes": apk.stat().st_size, "package": package.group(1) if package else None,
        "targetSdk": int(target.group(1)) if target else None,
        "permissions": permissions, "checks": checks, "passed": all(checks.values()),
        "signed": signature.returncode == 0, "bundledSecrets": bundled_secrets,
        "nativeLibraries": [name for name in names if name.startswith("lib/") and name.endswith(".so")],
        "scope": "Static APK verification. Device smoke, Play declarations and release-channel acceptance are separate evidence.",
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--build-tools", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--require-signature", action="store_true")
    args = parser.parse_args()
    report = verify(args.apk, args.build_tools, args.require_signature)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n")
    print(json.dumps({"passed": report["passed"], "checks": report["checks"], "signed": report["signed"]}))
    raise SystemExit(0 if report["passed"] else 1)


if __name__ == "__main__":
    main()
