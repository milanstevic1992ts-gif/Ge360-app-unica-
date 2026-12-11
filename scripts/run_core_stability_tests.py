#!/usr/bin/env python3
"""Fail-closed regression gate; only test/build outputs are touched by Gradle."""
import argparse
import pathlib
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[1]
# Explicit baseline: disappearing test modules must not silently reduce coverage.
BASELINE = {
    "app", "core/backup", "core/bridge", "core/common",
    "feature/agenda", "feature/attrezzi", "feature/backup", "feature/centrocantiere",
    "feature/clienti", "feature/fisco", "feature/giornata", "feature/jarvis",
    "feature/planimetrie", "feature/preventivi", "feature/scanner", "feature/spese",
}


def discover(root):
    modules = set()
    for module in [root / "app", *(root / "core").glob("*"), *(root / "feature").glob("*")]:
        sources = module / "src/test"
        if any(p.is_file() and p.suffix in {".kt", ".java"} for p in sources.rglob("*")):
            modules.add(module.relative_to(root).as_posix())
    missing = BASELINE - modules
    if missing:
        raise ValueError("Test source modules missing: " + ", ".join(sorted(missing)))
    return sorted(modules)


def validate_reports(root, modules):
    total = 0
    errors = []
    for module in modules:
        reports = sorted((root / module / "build/test-results/testDebugUnitTest").glob("TEST-*.xml"))
        executed = 0
        skipped = 0
        if not reports:
            errors.append(module + ": missing JUnit XML")
        for report in reports:
            try:
                suite = ET.parse(report).getroot()
                if suite.tag != "testsuite":
                    raise ValueError("unexpected XML root")
                cases = suite.findall("testcase")
                if int(suite.attrib["tests"]) != len(cases):
                    raise ValueError("inconsistent testcase count")
                for case in cases:
                    if case.find("failure") is not None or case.find("error") is not None:
                        errors.append(module + ": failed " + case.get("name", "?"))
                    if case.find("skipped") is not None:
                        skipped += 1
                    else:
                        executed += 1
                if any(int(suite.get(key, "0")) != 0 for key in ("failures", "errors")):
                    errors.append(module + ": suite reports failures/errors")
            except (ET.ParseError, OSError, ValueError, KeyError) as exc:
                errors.append(module + ": invalid report " + report.name + " (" + str(exc) + ")")
        if not executed:
            errors.append(module + ": no executed tests")
        total += executed
        print(f"{module}: {executed} executed, {skipped} skipped", flush=True)
    if errors:
        raise ValueError("\n".join(errors))
    print(f"Regression reports: {total} executed tests across {len(modules)} modules")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--gradle", default="gradle")
    parser.add_argument("--static-only", action="store_true")
    args = parser.parse_args()
    modules = discover(ROOT)
    scripts = sorted((ROOT / "scripts").glob("verify-*.sh"))
    if not scripts:
        raise ValueError("No static contract scripts")
    failed = []
    for script in scripts:
        print(f"=== {script.name} ===", flush=True)
        if subprocess.run(["bash", str(script)], cwd=ROOT).returncode:
            failed.append(script.name)
    if failed:
        print("Static checks failed: " + ", ".join(failed), file=sys.stderr)
    if args.static_only:
        return int(bool(failed))
    tasks = [":" + module.replace("/", ":") + ":testDebugUnitTest" for module in modules]
    # Rerun rather than accepting stale reports or cache hits; --continue retains
    # diagnostics from independent modules even when one fails.
    result = subprocess.run([args.gradle, *tasks, "--continue", "--rerun-tasks",
                             "--no-build-cache", "--stacktrace"], cwd=ROOT)
    validate_reports(ROOT, modules)
    return int(bool(failed) or result.returncode != 0)


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (ValueError, OSError) as exc:
        print(str(exc), file=sys.stderr)
        sys.exit(1)
