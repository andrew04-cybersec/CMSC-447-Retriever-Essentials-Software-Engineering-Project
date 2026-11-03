import unittest
from pathlib import Path
import sys
sys.path.insert(0, str(Path(__file__).resolve().parent))
from pii_patterns import scan_header, scan_row

class ImportValidationTests(unittest.TestCase):
    def test_sensitive_header(self):
        self.assertTrue(scan_header(["Date", "Student ID"]))
        self.assertFalse(scan_header(["Date", "Service Type", "Unique Visitors"]))
    def test_sensitive_values(self):
        self.assertTrue(scan_row({"site": "student@example.edu"}))
        self.assertTrue(scan_row({"site": "123-45-6789"}))
        self.assertFalse(scan_row({"site": "Commons Pop-Up"}))

if __name__ == "__main__": unittest.main()
