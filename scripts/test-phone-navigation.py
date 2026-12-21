#!/usr/bin/env python3
"""Run the mobile instrumentation suite and validate its per-device JUnit report."""
from collections import Counter, defaultdict
import json
import math
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

from emulator import ADB, ROOT, devices, wait_ready

CLASS = "me.aap.fermata.ui.PhoneNavigationTest"
SOURCE = ROOT / "fermata/src/androidTestMobile/java" / (CLASS.replace(".", "/") + ".java")
RESULTS = ROOT / "fermata/build/outputs/androidTest-results/connected/debug/flavors/mobile"
REPORTS = ROOT / "build/phone-tests"


def required_tests():
    source = SOURCE.read_text()
    names = set(re.findall(r"@Test\s+(?:@[^\n]+\s+)*public void (\w+)\(", source))
    if not names or len(names) != source.count("@Test"):
        raise ValueError("Could not identify every @Test in PhoneNavigationTest")
    return names


def validate(files, serial, expected):
    seen = Counter()
    problems = []
    for report in files:
        root = ET.parse(report)
        for suite in root.iter("testsuite"):
            device = suite.find("./properties/property[@name='device']")
            if device is None or device.get("value") != serial:
                raise ValueError(f"Unexpected device in {report.name}")
            for case in suite.findall("testcase"):
                name = case.get("name")
                if case.get("classname") == CLASS:
                    seen[name] += 1
                for tag in ("error", "failure", "skipped"):
                    if case.find(tag) is not None:
                        problems.append(f"{name} ({tag})")
    problems.extend(f"{name} (ran {seen[name]} times)" for name in sorted(expected) if seen[name] != 1)
    if problems:
        raise ValueError("Invalid JUnit results: " + ", ".join(problems))


def metrics(lines):
    counters = dict.fromkeys(("css_open", "css_close", "custom_view", "renderer_stall"), 0)
    times = defaultdict(list)
    cycles = 0
    for line in lines:
        event = line.strip()
        if event in counters:
            counters[event] += 1
        elif match := re.fullmatch(r"(panel|js_\w+) ms=(\d+)", event):
            times[match[1]].append(int(match[2]))
        elif match := re.fullmatch(r"cycles_completed count=(\d+)", event):
            cycles += int(match[1])
    summary = {}
    for event, samples in times.items():
        samples.sort()
        n = len(samples)
        summary[event] = {"samples": n, "p50": samples[(n-1)//2],
                          "p95": samples[math.ceil(n * .95)-1], "max": samples[-1]}
    return {"events": counters, "cycles_completed": cycles, "latency_ms": summary}


def run():
    serial = os.environ.get("ANDROID_SERIAL")
    if not serial:
        available = devices()
        if len(available) != 1:
            raise ValueError("Select one emulator with ANDROID_SERIAL")
        serial = available[0]
    if serial not in devices():
        raise ValueError(f"Expected a connected emulator, got {serial}")
    wait_ready(serial)
    expected = required_tests()
    orientation = os.environ.get("SUMICAR_ORIENTATION", "current")
    if orientation not in ("current", "portrait", "landscape"):
        raise ValueError("Invalid orientation")
    destination = REPORTS / orientation
    if destination.exists():
        shutil.rmtree(destination)
    destination.mkdir(parents=True)
    adb = [ADB, "-s", serial]
    log = destination / "logcat.txt"
    # Only capture the test process diagnostics. Never clear the device's log buffers.
    with log.open("w") as output:
        logger = subprocess.Popen([*adb, "logcat", "-T", "1", "-v", "raw", "-s", "SumicarVideo:I",
                                   "TestRunner:E", "AndroidRuntime:E", "WebRecovery:W"], stdout=output)
        try:
            started = time.time_ns()
            result = subprocess.run(["./gradlew", ":fermata:connectedMobileDebugAndroidTest", "-PABI=x86_64"],
                                    cwd=ROOT, env=dict(os.environ, ANDROID_SERIAL=serial))
        finally:
            logger.terminate()
            logger.wait(timeout=10)
    # -T 1 may include the last record from the previous run. Use an explicit boundary.
    events = log.read_text(errors="replace").splitlines()
    data = metrics(events[events.index("suite_started")+1:] if "suite_started" in events else [])
    (destination / "video.json").write_text(json.dumps(data, indent=2) + "\n")
    print(json.dumps(data))
    reports = []
    for file in RESULTS.rglob("TEST-*.xml"):
        if file.stat().st_mtime_ns >= started:
            reports.append(shutil.copy2(file, destination / file.name))
    try:
        validate(reports, serial, expected)
        result.check_returncode()
        if data["cycles_completed"] != 50 or not {"panel", "js_toggle", "js_seek", "js_skip"} <= data["latency_ms"].keys():
            raise ValueError("Incomplete fullscreen diagnostics")
    except (ValueError, ET.ParseError, subprocess.CalledProcessError):
        with (destination / "failure.png").open("wb") as screenshot:
            subprocess.run([*adb, "exec-out", "screencap", "-p"], stdout=screenshot, timeout=15)
        print(f"Diagnostics: {destination}", file=sys.stderr)
        raise
    print(f"PhoneNavigationTest passed: {len(expected)} tests on {serial} ({orientation})")


if __name__ == "__main__":
    try:
        run()
    except (OSError, ValueError, RuntimeError, ET.ParseError, subprocess.SubprocessError) as error:
        sys.exit(str(error))
