#!/usr/bin/env python3
"""Run the mobile emulator test and require a fresh, passing JUnit result."""
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

started = time.time_ns()
subprocess.run(["./gradlew", ":fermata:connectedMobileDebugAndroidTest", "-PABI=x86_64"], check=True)
results = Path("fermata/build/outputs/androidTest-results/connected/debug/flavors/mobile")
tests = [
    case for file in results.rglob("TEST-*.xml") if file.stat().st_mtime_ns >= started
    for case in ET.parse(file).iter("testcase")
    if case.get("classname") == "me.aap.fermata.ui.PhoneNavigationTest"
    and case.get("name") == "mainTabsAndBackNavigation"
]
if not tests or any(case.find(tag) is not None for case in tests
                    for tag in ("error", "failure", "skipped")):
    raise SystemExit("PhoneNavigationTest did not produce a fresh passing result")
print("PhoneNavigationTest passed")
