"""Verify release APKs, name their assets and write the panel's update manifest."""

import argparse
import hashlib
import json
import re
import shutil
import subprocess
import zipfile
from datetime import datetime, timezone
from pathlib import Path


ABIS = {"arm64-v8a", "armeabi-v7a", "x86_64", "universal"}
FLAVORS = ("gecko", "webview")


def sha256(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def run(tool, *args):
    return subprocess.check_output([str(tool), *map(str, args)], text=True)


def collect(args):
    assets = []
    signers = set()
    files = []
    for flavor in ([args.panel_flavor] if args.panel_flavor else FLAVORS):
        folder = args.outputs / "apk" / flavor / "release"
        metadata = json.loads((folder / "output-metadata.json").read_text(encoding="utf-8"))
        if metadata["applicationId"] != "ru.fhnb.iotkiosk":
            raise ValueError(f"Unexpected package in {folder}")
        seen = set()
        for item in metadata["elements"]:
            abi = next((f["value"] for f in item["filters"] if f["filterType"] == "ABI"), "universal")
            if args.panel_flavor and abi != "universal":
                continue
            if abi not in ABIS or abi in seen:
                raise ValueError(f"Unexpected APK filter in {folder}: {abi}")
            seen.add(abi)
            apk = folder / item["outputFile"]
            if apk.parent != folder or apk.suffix != ".apk":
                raise ValueError(f"Unexpected APK path {apk}")
            report = run(args.apksigner, "verify", "--verbose", "--print-certs", apk)
            matches = re.findall(r"^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-fA-F]{64})$", report, re.M)
            if len(matches) != 1:
                raise ValueError(f"Expected a single signing certificate on {apk}")
            signers.add(matches[0].lower())
            package = run(args.aapt, "dump", "badging", apk).splitlines()
            expected = f"package: name='ru.fhnb.iotkiosk' versionCode='{args.code}' versionName='{args.version}'"
            if not package[0].startswith(expected) or "sdkVersion:'26'" not in package:
                raise ValueError(f"Unexpected package/version or minSdk on {apk}")
            if "application-debuggable" in package:
                raise ValueError(f"Unexpected debuggable flag on {apk}")
            if flavor == "gecko":
                with zipfile.ZipFile(apk) as archive:
                    native = {name.split("/")[1] for name in archive.namelist()
                              if name.startswith("lib/") and name.endswith("/libxul.so")}
                expected_abis = ABIS - {"universal"} if abi == "universal" else {abi}
                if native != expected_abis:
                    raise ValueError(f"Gecko engine architecture mismatch on {apk}: {native}")
            if flavor == "webview" and apk.stat().st_size > 25 * 1024 * 1024:
                raise ValueError(f"WebView APK exceeds 25 MiB: {apk}")
            prefix = f"IOTKiosk-{matches[0].lower()}" if args.panel_flavor else "IOTKiosk"
            name = f"{prefix}-{flavor}-{abi}-{args.version}.apk"
            files.append((apk, name))
            assets.append(dict(flavor=flavor, abi=abi, file=name, size=apk.stat().st_size, sha256=sha256(apk)))
        required = {"universal"} if args.panel_flavor else ABIS
        if seen != required:
            raise ValueError(f"Missing APKs for {flavor}: {required - seen}")
        if not args.panel_flavor:
            files.append((args.outputs / "mapping" / f"{flavor}Release" / "mapping.txt", f"mapping-{flavor}.txt"))
    if len(signers) != 1:
        raise ValueError("The APKs have different signing certificates")
    args.destination.mkdir(parents=True, exist_ok=True)
    if any(args.destination.iterdir()):
        raise ValueError("Choose an empty release directory to avoid mixing builds")
    for path, name in files:
        shutil.copyfile(path, args.destination / name)
    manifest = dict(schema=1, channel="stable", versionName=args.version, versionCode=args.code,
                    minSdk=26, publishedAt=datetime.now(timezone.utc).isoformat(timespec="seconds"),
                    signerSha256=signers.pop(), changelog=args.notes.read_text(encoding="utf-8"),
                    assets=assets)
    manifest_name = f"update-{manifest['signerSha256']}-{args.panel_flavor}.json" if args.panel_flavor else "update.json"
    (args.destination / manifest_name).write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
                                                  encoding="utf-8")
    if args.panel_flavor:
        return
    sums = "".join(f"{sha256(path)}  {path.name}\n" for path in sorted(args.destination.iterdir()))
    (args.destination / "checksums.txt").write_text(sums, encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--outputs", type=Path, default=Path("app/build/outputs"))
    parser.add_argument("--destination", type=Path, required=True)
    parser.add_argument("--apksigner", type=Path, required=True)
    parser.add_argument("--aapt", type=Path, required=True)
    parser.add_argument("--notes", type=Path, required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--panel-flavor", choices=FLAVORS,
                        help="Package a separately signed universal APK and its companion manifest for an existing release")
    parser.add_argument("--code", type=int, required=True)
    collect(parser.parse_args())
