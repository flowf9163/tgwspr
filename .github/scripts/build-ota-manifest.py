#!/usr/bin/env python3
"""Build the JSON manifest consumed by the app updater and the site."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
from datetime import datetime, timezone

ABI_OFFSETS = {"universal": 0, "armeabi-v7a": 1, "arm64-v8a": 2, "x86_64": 3}
APK_RE = re.compile(
    r"-android-(?P<version>\d+\.\d+\.\d+)-(?P<abi>arm64-v8a|armeabi-v7a|x86_64|universal)(?P<unsigned>-unsigned)?\.apk$"
)


def fail(message: str) -> "None":
    print(f"error: {message}", file=sys.stderr)
    raise SystemExit(1)


def sha256(path: str) -> str:
    digest = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def version_code(version: str) -> int:
    major, minor, patch = (int(part) for part in version.split("."))
    return (major * 10000 + minor * 100 + patch) * 10


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--version", required=True, help="X.Y.Z, without the v prefix")
    parser.add_argument("--assets-dir", required=True)
    parser.add_argument("--notes-file", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--min-supported-version-code", type=int, default=0)
    args = parser.parse_args()

    version = args.version.removeprefix("v")
    if not re.fullmatch(r"\d+\.\d+\.\d+", version):
        fail(f"unsupported version: {version!r}")
    base = version_code(version)

    by_abi: dict[str, dict] = {}
    for name in sorted(os.listdir(args.assets_dir)):
        if not name.endswith(".apk"):
            continue
        match = APK_RE.search(name)
        if not match:
            continue
        if match.group("version") != version:
            fail(f"{name}: version does not match {version}")
        if match.group("unsigned"):
            fail(f"{name}: refusing to publish an unsigned APK")
        abi = match.group("abi")
        if abi in by_abi:
            fail(f"duplicate {abi} APK")
        path = os.path.join(args.assets_dir, name)
        by_abi[abi] = {
            "abi": abi,
            "versionCode": base + ABI_OFFSETS[abi],
            "file": name,
            "sha256": sha256(path),
            "size": os.path.getsize(path),
        }

    missing = sorted(set(ABI_OFFSETS) - set(by_abi))
    if missing:
        fail("missing APK artifacts: " + ", ".join(missing))
    if len(by_abi) != len(ABI_OFFSETS):
        fail("unexpected APK artifact set")

    with open(args.notes_file, "r", encoding="utf-8") as fh:
        notes_lines = fh.read().replace("\r\n", "\n").split("\n")
    if notes_lines and notes_lines[0].startswith("# "):
        notes_lines = notes_lines[1:]
    notes = "\n".join(notes_lines).strip()
    if not notes:
        fail("release notes are empty")

    manifest = {
        "schema": 1,
        "version": version,
        "versionCodeBase": base,
        "publishedAt": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "minSupportedVersionCode": args.min_supported_version_code,
        "notes": notes,
        "artifacts": [by_abi[abi] for abi in ("universal", "armeabi-v7a", "arm64-v8a", "x86_64")],
    }
    with open(args.output, "w", encoding="utf-8") as fh:
        json.dump(manifest, fh, ensure_ascii=False, indent=2)
        fh.write("\n")
    print(f"wrote {args.output} for {version} ({len(by_abi)} APKs)")


if __name__ == "__main__":
    main()
