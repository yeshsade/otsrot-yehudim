"""Regression checks for first-page Gemara day tabs in real source booklets."""
from pathlib import Path
import sys
import unittest

ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ROOT / "skill/lefi-yamim-7/days/scripts"))

from build_lefi_yamim import detect_rotated, detect_topics


class TopicDetectionTests(unittest.TestCase):
    def test_yitro_first_interior_page_is_gemara(self):
        source = ROOT / "android-reader-gpt/sources/yitro-856/856_יתרו_פנים.pdf"
        topics = detect_topics(source, detect_rotated(source))
        self.assertEqual(topics["הדף היומי"], 1)
        self.assertEqual(topics["נביאים וכתובים"], 67)
        self.assertEqual(topics["תהילים"], 116)
        self.assertEqual(topics["ליקוטי תפילות"], 168)

    def test_beshalach_intro_still_precedes_gemara(self):
        source = ROOT / "android-reader-gpt/sources/beshalach-855/855_בשלח_פנים.pdf"
        topics = detect_topics(source, detect_rotated(source))
        self.assertEqual(topics["הדף היומי"], 2)
        self.assertEqual(topics["נביאים וכתובים"], 56)
        self.assertEqual(topics["תהילים"], 106)


if __name__ == "__main__":
    unittest.main()
