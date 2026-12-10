#!/usr/bin/env python3
"""Fail CI if Surefire skips, omits, or fails any conventional Java test class."""
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

root = Path("target/surefire-reports")
reports = list(root.glob("TEST-*.xml"))
sources = list(Path("src/test/java").rglob("*.java"))
expected = {
    path.stem for path in sources
    if path.name.startswith("Test") or path.name.endswith(("Test.java", "Tests.java", "TestCase.java"))
}
reported = set()
tests = failures = errors = skipped = 0
for path in reports:
    suite = ET.parse(path).getroot()
    reported.add(suite.get("name", "").rsplit(".", 1)[-1])
    tests += int(suite.get("tests", 0))
    failures += int(suite.get("failures", 0))
    errors += int(suite.get("errors", 0))
    skipped += int(suite.get("skipped", 0))

missing = sorted(expected - reported)
if not reports or not tests or failures or errors or skipped or missing:
    print(f"Surefire: suites={len(reports)} tests={tests} failures={failures} errors={errors} skipped={skipped}")
    if missing:
        print("Missing test classes: " + ", ".join(missing))
    sys.exit(1)
print(f"Surefire OK: {len(reports)} test classes, {tests} tests, 0 failures, 0 errors, 0 skipped")
