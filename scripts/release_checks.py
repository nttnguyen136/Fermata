"""Bind a signed bundle to a source snapshot and a successful full test run."""
import argparse
import contextlib
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile

from emulator import ROOT, release_temp_root
import release_smoke

CATALOG = "gradle/libs.versions.toml"
SUITES = {"mobile": "both", "auto": "landscape"}
REQUIRED = ["unit tests", "upgrade and playback", *(f"{f} {o}" for f, o in SUITES.items())]


def source_digest(code):
    # HEAD alone misses the uncommitted changes that prepare is about to publish.
    files = subprocess.check_output(
        ["git", "ls-files", "-co", "--exclude-standard", "-z"], cwd=ROOT)
    names = set(os.fsdecode(files).split("\0")) - {""}
    for extra in ("build-custom.gradle", "fermata/src/custom"):
        path = ROOT / extra
        if path.is_file():
            names.add(extra)
        elif path.is_dir():
            names.update(str(p.relative_to(ROOT)) for p in path.rglob("*") if p.is_file())
    digest = hashlib.sha256()
    for name in sorted(names):
        path = ROOT / name
        if name.startswith("docs/") or name.endswith(".md") or not path.is_file():
            continue
        content = path.read_bytes()
        if name == CATALOG:
            # prepare writes the chosen version to the catalog only after the build.
            content = re.sub(rb'(?m)^appVersionCode = "[0-9]+"', f'appVersionCode = "{code}"'.encode(), content)
        digest.update(os.fsencode(name) + b"\0" + hashlib.sha256(content).digest())
    return digest.hexdigest()


def identity(bundle, code):
    return {"versionCode": code, "sha256": hashlib.sha256(bundle.read_bytes()).hexdigest(),
            "source": source_digest(code)}


def write_json(path, value):
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(value, indent=2) + "\n")
    tmp.replace(path)


def require_build(bundle, code):
    expected = identity(bundle, code)
    record = Path(str(bundle) + ".build.json")
    if not record.is_file() or json.loads(record.read_text()) != expected:
        raise ValueError("Bundle or sources do not match the build. Run ./release.sh prepare again.")
    return expected


def require_tests(bundle, code):
    expected = require_build(bundle, code)
    expected["passed"] = REQUIRED
    receipt = Path(str(bundle) + ".tested.json")
    if not receipt.is_file() or json.loads(receipt.read_text()) != expected:
        raise ValueError(f"Missing or stale full test results. Run ./release.sh test {bundle}")


@contextlib.contextmanager
def disposable_phone(temp):
    # A private AVD also isolates browser history and the app being upgraded.
    command = [sys.executable, "scripts/emulator.py"]
    env = dict(os.environ, XDG_CACHE_HOME=str(temp))
    try:
        subprocess.run([*command, "start", "--backend", "avd"], env=env, check=True)
        yield (temp / "sumicar/avds/serial").read_text().strip()
    finally:
        subprocess.run([*command, "stop", "--backend", "avd"], env=env, check=True)


def test_release(bundle, code, previous, previous_code):
    receipt = Path(str(bundle) + ".tested.json")
    receipt.unlink(missing_ok=True)
    before = require_build(bundle, code)
    if previous_code >= code:
        raise ValueError("Expected an older bundle for the upgrade test")
    directory = ROOT / "build/release-tests" / str(code)
    directory.mkdir(parents=True, exist_ok=True)
    report = Path(tempfile.mkdtemp(dir=directory, prefix="run-"))
    print(f"Release test results: {report}", flush=True)
    results = dict(before, previous=previous_code, passed=[])
    summary = report / "results.json"
    write_json(summary, results)
    subprocess.run(["./gradlew", ":fermata:testMobileDebugUnitTest", ":fermata:testAutoDebugUnitTest"],
                   cwd=ROOT, check=True)
    results["passed"].append("unit tests")
    write_json(summary, results)
    # The disposable emulator image can be larger than the space left on the build volume.
    with tempfile.TemporaryDirectory(dir=release_temp_root()) as work, disposable_phone(Path(work)) as serial:
        release_smoke.run(serial, (previous, previous_code), (bundle, code), Path(work), report)
        results["passed"].append("upgrade and playback")
        write_json(summary, results)
        for flavor, orientation in SUITES.items():
            subprocess.run([sys.executable, "scripts/emulator.py", "test", "--backend", "avd", "--serial", serial,
                            "--flavor", flavor, "--orientation", orientation],
                           env=dict(os.environ, SUMICAR_TEST_REPORTS=str(report)), check=True)
            results["passed"].append(f"{flavor} {orientation}")
            write_json(summary, results)
    if require_build(bundle, code) != before:
        raise ValueError("Bundle or source changed during tests")
    write_json(receipt, dict(before, passed=results["passed"]))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("source", "record", "test", "check"))
    parser.add_argument("code", type=int)
    parser.add_argument("bundle", nargs="?", type=Path)
    parser.add_argument("--source")
    parser.add_argument("--previous", type=Path)
    parser.add_argument("--previous-code", type=int)
    args = parser.parse_args()
    if args.action == "source":
        print(source_digest(args.code))
    elif not args.bundle:
        parser.error("Expected a bundle")
    elif args.action == "record":
        built = identity(args.bundle, args.code)
        if built["source"] != args.source:
            raise ValueError("Sources changed during build")
        write_json(Path(str(args.bundle) + ".build.json"), built)
    elif args.action == "check":
        require_tests(args.bundle, args.code)
    else:
        if not args.previous or not args.previous_code:
            parser.error("Expected a previous bundle and version code")
        test_release(args.bundle, args.code, args.previous, args.previous_code)


if __name__ == "__main__":
    try:
        main()
    except (OSError, RuntimeError, ValueError, subprocess.SubprocessError) as error:
        sys.exit(str(error))
