#!/usr/bin/env python3
"""Verify the package and delivery modes in a Sumicar mobileRelease AAB."""
import argparse
import os
import subprocess
import xml.etree.ElementTree as ET
import zipfile

ANDROID = "{http://schemas.android.com/apk/res/android}"
DIST = "{http://schemas.android.com/apk/distribution}"


def check_bundle(bundle, version_code):
    tool = ["java", "-jar", os.environ["BUNDLETOOL_JAR"]]
    subprocess.run([*tool, "validate", f"--bundle={bundle}"], check=True,
                   stdout=subprocess.DEVNULL)

    def manifest(module):
        return ET.fromstring(subprocess.check_output([
            *tool, "dump", "manifest", f"--bundle={bundle}", f"--module={module}"
        ]))

    base = manifest("base")
    if base.get("package") != "com.nttng.dev.sumicar":
        raise ValueError("Expected package com.nttng.dev.sumicar")
    if base.get(ANDROID + "versionCode") != version_code:
        raise ValueError(f"Expected versionCode {version_code}")

    with zipfile.ZipFile(bundle) as archive:
        modules = sorted(path.split("/")[0] for path in archive.namelist()
                         if path.endswith("/manifest/AndroidManifest.xml")
                         and not path.startswith("base/"))
    required = {"web", "vlc", "exoplayer"}
    if not required.issubset(modules):
        raise ValueError(f"Missing required modules: {', '.join(sorted(required - set(modules)))}")

    for module in modules:
        delivery = manifest(module).find(f"{DIST}module/{DIST}delivery")
        if (delivery is None or [node.tag for node in delivery] != [DIST + "install-time"]
                or len(delivery[0])):
            raise ValueError(f"{module}: expected unconditional install-time delivery")
    print(f"Sumicar {version_code}: install-time modules: {', '.join(modules)}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bundle")
    parser.add_argument("version_code")
    args = parser.parse_args()
    if not os.environ.get("BUNDLETOOL_JAR"):
        parser.error("Set BUNDLETOOL_JAR to the bundletool JAR path")
    try:
        check_bundle(args.bundle, args.version_code)
    except ValueError as error:
        parser.exit(1, f"{error}\n")
