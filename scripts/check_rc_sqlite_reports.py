#!/usr/bin/env python3
"""Check that the six existing SQLite safety scenarios actually passed."""
import pathlib
import sys
import xml.etree.ElementTree as ET

EXPECTED = {
    "nestedFailureRollsBackEntireWrite",
    "nestedSuccessCommitsTogether",
    "unsupportedUpgradePreservesOriginalVersionAndRows",
    "failedMigrationRollsBackDataAndSchema",
    "unsupportedDowngradeDoesNotRecreateDatabase",
    "concurrentReadThenInsertIsSerializedAcrossHelpers",
}
CLASS = "it.edilmilan.ge360.core.common.db.SQLiteTransactionInstrumentedTest"


def verify(root):
    reports = sorted(pathlib.Path(root).rglob("TEST-*.xml"))
    if not reports:
        raise ValueError("No instrumentation reports")
    passed = set()
    for path in reports:
        xml = ET.parse(path).getroot()
        for suite in xml.iter("testsuite"):
            if any(int(suite.get(key, "0")) != 0 for key in ("errors", "failures")):
                raise ValueError("Instrumentation suite failed: " + str(path))
        for case in xml.iter("testcase"):
            if any(case.find(tag) is not None for tag in ("failure", "error")):
                raise ValueError("Instrumentation testcase failed: " + case.get("name", "?"))
            if case.get("classname") == CLASS and case.get("name") in EXPECTED:
                if case.find("skipped") is not None:
                    raise ValueError("Required SQLite test skipped: " + case.get("name"))
                passed.add(case.get("name"))
    missing = EXPECTED - passed
    if missing:
        raise ValueError("Missing SQLite scenarios: " + ", ".join(sorted(missing)))
    print("SQLite: all six required scenarios passed")


if __name__ == "__main__":
    try:
        verify(sys.argv[1])
    except (ValueError, OSError, ET.ParseError, IndexError) as exc:
        print(str(exc), file=sys.stderr)
        sys.exit(1)
