"""Exercise the same CLI and exit status that guard Scala coverage in CI."""

import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from xml.etree import ElementTree


class LineCoverageTest(unittest.TestCase):
    def measure(self, statements, minimum):
        root = ElementTree.Element("scoverage")
        for filename, line, hits in statements:
            ElementTree.SubElement(
                root,
                "statement",
                {"source": filename, "line": str(line), "invocation-count": str(hits)},
            )
        with tempfile.TemporaryDirectory() as temp:
            report = Path(temp, "scoverage.xml")
            ElementTree.ElementTree(root).write(report)
            script = Path(__file__).with_name("line-coverage.py")
            return subprocess.run(
                [sys.executable, script, report, "--minimum", str(minimum)],
                check=False,
                capture_output=True,
                text=True,
            )

    def test_one_hit_covers_the_line_but_only_in_its_own_file(self):
        first = "src/main/scala/ru/tpu/project/core/service/A.scala"
        second = "src/main/scala/ru/tpu/project/core/service/B.scala"
        result = self.measure(
            [(first, 7, 0), (first, 7, 2), (first, 7, 0), (second, 7, 0)], 50
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertRegex(result.stdout, r"core/service\s+1/2\s+50\.00%")
        self.assertRegex(result.stdout, r"Total\s+1/2\s+50\.00%")

    def test_total_is_weighted_by_lines_and_checked_before_rounding(self):
        result = self.measure(
            [
                ("src/ru/tpu/project/http/routes/A.scala", 1, 1),
                ("src/ru/tpu/project/core/job/Job.scala", 1, 0),
                ("src/ru/tpu/project/core/job/Job.scala", 2, 1),
            ],
            66.67,
        )
        self.assertRegex(result.stdout, r"Total\s+2/3\s+66\.67%")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("below 66.67%", result.stderr)

    def test_sources_outside_the_main_package_remain_in_the_denominator(self):
        result = self.measure([("other/Test.scala", 1, 0)], 1)
        self.assertNotEqual(result.returncode, 0)
        self.assertRegex(result.stdout, r"other\s+0/1\s+0\.00%")

    def test_empty_instrumentation_is_an_error(self):
        result = self.measure([], 0)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("No instrumented statements", result.stderr)
