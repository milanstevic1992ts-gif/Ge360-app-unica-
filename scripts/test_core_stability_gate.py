import pathlib
import tempfile
import unittest
from run_core_stability_tests import BASELINE, discover, validate_reports


class RegressionGateTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = pathlib.Path(self.temp.name)

    def report(self, xml):
        folder = self.root / "app/build/test-results/testDebugUnitTest"
        folder.mkdir(parents=True, exist_ok=True)
        (folder / "TEST-example.xml").write_text(xml, encoding="utf-8")

    def test_valid(self):
        self.report('<testsuite tests="1" failures="0" errors="0"><testcase name="ok"/></testsuite>')
        validate_reports(self.root, ["app"])

    def test_missing(self):
        with self.assertRaises(ValueError):
            validate_reports(self.root, ["app"])

    def test_all_skipped(self):
        self.report('<testsuite tests="1"><testcase name="skip"><skipped/></testcase></testsuite>')
        with self.assertRaises(ValueError):
            validate_reports(self.root, ["app"])

    def test_failed(self):
        self.report('<testsuite tests="1" failures="1"><testcase name="bad"><failure/></testcase></testsuite>')
        with self.assertRaises(ValueError):
            validate_reports(self.root, ["app"])

    def test_invalid_xml(self):
        self.report("<broken")
        with self.assertRaises(ValueError):
            validate_reports(self.root, ["app"])

    def test_inconsistent_count(self):
        self.report('<testsuite tests="2"><testcase name="ok"/></testsuite>')
        with self.assertRaises(ValueError):
            validate_reports(self.root, ["app"])

    def test_disappearing_module(self):
        with self.assertRaises(ValueError):
            discover(self.root)

    def test_discover_baseline_and_new_module(self):
        modules = BASELINE | {"feature/future"}
        for module in modules:
            path = self.root / module / "src/test/Test.kt"
            path.parent.mkdir(parents=True)
            path.write_text("test", encoding="utf-8")
        self.assertEqual(sorted(modules), discover(self.root))


if __name__ == "__main__":
    unittest.main()
