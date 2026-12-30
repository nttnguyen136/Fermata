#!/usr/bin/env python3
"""Run mobile or standalone Auto instrumentation and validate its per-device JUnit report."""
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
import uuid
import xml.etree.ElementTree as ET

from emulator import ADB, ROOT, select_device, wait_ready

FLAVOR = os.environ.get("SUMICAR_FLAVOR", "mobile")
if FLAVOR not in ("mobile", "auto"):
    raise ValueError("Invalid flavor")
CLASS = "me.aap.fermata.ui." + ("AutoNavigationTest" if FLAVOR == "auto" else "PhoneNavigationTest")
SOURCE = ROOT / f"fermata/src/androidTest{FLAVOR.title()}/java" / (CLASS.replace(".", "/") + ".java")
RESULTS = ROOT / "fermata/build/outputs/androidTest-results/connected/debug/flavors" / FLAVOR
REPORTS = Path(os.environ.get("SUMICAR_TEST_REPORTS", ROOT / "build/phone-tests"))


def required_tests():
    source = SOURCE.read_text()
    names = set(re.findall(r"@Test\s+(?:@[^\n]+\s+)*public void (\w+)\(", source))
    if not names or len(names) != source.count("@Test"):
        raise ValueError(f"Could not identify every @Test in {CLASS}")
    return names


def selection(names, requested):
    if not requested:
        return names, []
    methods = [name.strip() for name in requested.split(",")]
    if len(set(methods)) != len(methods) or not set(methods) <= names:
        raise ValueError(f"Unknown or duplicate test in {requested!r}. Available: {sorted(names)}")
    prefix = "-Pandroid.testInstrumentationRunnerArguments."
    return set(methods), [prefix + "filter=me.aap.fermata.ui.SelectedMethods",
                          prefix + "sumicarMethods=" + ":".join(methods)]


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
    problems.extend(f"unexpected test {name}" for name in sorted(seen.keys() - expected))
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


def platform_options(serial):
    if serial.startswith("emulator-"):
        return serial, []
    # The default AGP runner can fail a successful TCP device run. The built-in
    # platform records the sanitized serial and Android release together.
    release = subprocess.check_output([ADB, "-s", serial, "shell", "getprop", "ro.build.version.release"],
                                      text=True, timeout=10).strip()
    return serial.replace(":", "_") + " - " + release, ["-Pandroid.experimental.androidTest.builtin_test_platform=true"]


def run():
    requested = os.environ.get("ANDROID_SERIAL")
    backend = "avd" if requested and requested.startswith("emulator-") else "waydroid"
    serial = select_device(backend, requested)
    if not serial:
        raise ValueError("Start a test device with scripts/emulator.py start")
    wait_ready(serial)
    report_device, platform = platform_options(serial)
    expected, options = selection(required_tests(), os.environ.get("SUMICAR_TESTS", ""))
    orientation = os.environ.get("SUMICAR_ORIENTATION", "current")
    if orientation not in ("current", "portrait", "landscape"):
        raise ValueError("Invalid orientation")
    destination = REPORTS
    if FLAVOR == "auto":
        destination /= "auto"
    if options:
        if len(expected) == 1:
            destination = destination / "isolated" / next(iter(expected))
        else:
            destination /= "selected"
    destination /= orientation
    if destination.exists():
        shutil.rmtree(destination)
    destination.mkdir(parents=True)
    adb = [ADB, "-s", serial]
    run_id = uuid.uuid4().hex
    remote = f"/data/local/tmp/sumicar-{run_id}"
    options_for_run = [*options, f"-Pandroid.testInstrumentationRunnerArguments.sumicarRun={run_id}"]
    subprocess.run([*adb, "shell", "mkdir", remote], check=True, timeout=15)
    log = destination / "logcat.txt"
    # Only capture the test process diagnostics. Never clear the device's log buffers.
    with log.open("w") as output:
        logger = subprocess.Popen([*adb, "logcat", "-T", "1", "-v", "raw", "-s", "SumicarVideo:I",
                                   "TestRunner:E", "AndroidRuntime:E", "WebRecovery:W"], stdout=output)
        try:
            started = time.time_ns()
            result = subprocess.run(["./gradlew", f":fermata:connected{FLAVOR.title()}DebugAndroidTest",
                                     "-PABI=x86_64", *platform, *options_for_run],
                                    cwd=ROOT, env=dict(os.environ, ANDROID_SERIAL=serial))
        finally:
            logger.terminate()
            logger.wait(timeout=10)
            # Each assertion captures the UI while the failing Activity is still open.
            subprocess.run([*adb, "pull", remote + "/.", destination], timeout=30, check=True)
            subprocess.run([*adb, "shell", "rm", "-r", remote], timeout=15, check=True)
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
        validate(reports, report_device, expected)
        result.check_returncode()
        if "fullscreenSurvivesFiftyCycles" in expected and data["cycles_completed"] != 50:
            raise ValueError("Incomplete fullscreen cycles")
        required_metrics = {"panel", "js_toggle", "js_seek", "js_skip"}
        if FLAVOR == "mobile" and not options and not required_metrics <= data["latency_ms"].keys():
            raise ValueError("Incomplete fullscreen diagnostics")
    except (ValueError, ET.ParseError, subprocess.CalledProcessError):
        if not any(destination.glob("*.png")):
            with (destination / "after-run.png").open("wb") as screenshot:
                subprocess.run([*adb, "exec-out", "screencap", "-p"], stdout=screenshot, timeout=15)
        print(f"Diagnostics: {destination}", file=sys.stderr)
        raise
    print(f"{CLASS} passed: {len(expected)} tests on {serial} ({orientation}): {sorted(expected)}")


if __name__ == "__main__":
    try:
        run()
    except (OSError, ValueError, RuntimeError, ET.ParseError, subprocess.SubprocessError) as error:
        sys.exit(str(error))
