import pathlib
import tempfile
import unittest
from check_rc_sqlite_reports import CLASS, EXPECTED, verify


class SQLiteEvidenceTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = pathlib.Path(self.temp.name)

    def write(self, names, skipped=None, failure=None, classname=CLASS):
        cases = []
        for name in sorted(names):
            result = "<skipped/>" if name == skipped else "<failure/>" if name == failure else ""
            cases.append(f'<testcase classname="{classname}" name="{name}">{result}</testcase>')
        (self.root / "TEST-sqlite.xml").write_text("<testsuite>" + "".join(cases) + "</testsuite>")

    def test_complete(self):
        self.write(EXPECTED)
        verify(self.root)

    def test_no_reports(self):
        with self.assertRaises(ValueError):
            verify(self.root)

    def test_missing_case(self):
        self.write(set(sorted(EXPECTED)[1:]))
        with self.assertRaises(ValueError):
            verify(self.root)

    def test_skipped_case(self):
        self.write(EXPECTED, skipped=sorted(EXPECTED)[0])
        with self.assertRaises(ValueError):
            verify(self.root)

    def test_failed_case(self):
        self.write(EXPECTED, failure=sorted(EXPECTED)[0])
        with self.assertRaises(ValueError):
            verify(self.root)

    def test_wrong_class(self):
        self.write(EXPECTED, classname="unrelated.Test")
        with self.assertRaises(ValueError):
            verify(self.root)

    def test_malformed_report(self):
        import xml.etree.ElementTree as ET
        (self.root / "TEST-sqlite.xml").write_text("<broken")
        with self.assertRaises(ET.ParseError):
            verify(self.root)
