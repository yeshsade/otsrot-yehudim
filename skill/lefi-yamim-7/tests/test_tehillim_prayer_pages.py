"""Prayer-only source pages survive layout without invented study regions."""
from pathlib import Path
import sys
import unittest
from unittest.mock import patch
import fitz

ROOT = Path(__file__).resolve().parents[1]
sys.path[:0] = [str(ROOT / 'scripts'), str(ROOT / 'days/scripts')]
import source_model


class PrayerPageTests(unittest.TestCase):
    def reading(self, exclusions, markers=None):
        regions = {'friday': [{'source_page': 1}], 'saturday': [{'source_page': 3}]}
        original = repr(regions)
        with fitz.open() as doc:
            for _ in range(3):
                doc.new_page()
            tabs = markers if markers is not None else {
                0: [('friday', fitz.Rect(300, 50, 350, 60))],
                2: [('saturday', fitz.Rect(300, 50, 350, 60))]}
            with patch.object(source_model, 'weekly_markers', side_effect=lambda p: tabs.get(p.number, [])):
                result = source_model.tehillim_reading_pages(
                    doc, [1, 2, 3], regions, {'exclude_after_psalms': exclusions})
        self.assertEqual(repr(regions), original)
        return result

    def test_whole_prayer_page_kept_before_new_cycle_without_regions(self):
        self.assertEqual(self.reading([{'page': 2, 'column': 1, 'end_y_pt': 0}]),
                         {'friday': {1, 2}, 'saturday': {3}})

    def test_unreviewed_or_partly_excluded_page_is_not_silently_assigned(self):
        for exclusions in [[], [{'page': 2, 'column': 2, 'end_y_pt': 0}],
                           [{'page': 2, 'column': 1, 'end_y_pt': 10}],
                           [{'page': 2, 'column': 1, 'end_y_pt': 0, 'end_column': 2}]]:
            with self.subTest(exclusions=exclusions), self.assertRaisesRegex(ValueError, 'Review unmeasured'):
                self.reading(exclusions)

    def test_missing_preceding_day_or_new_tab_on_prayer_page_stops(self):
        for markers in [{}, {1: [('saturday', fitz.Rect(300, 50, 350, 60))]}]:
            with self.subTest(markers=markers), self.assertRaises(ValueError):
                self.reading([{'page': 2, 'column': 1, 'end_y_pt': 0}], markers)


if __name__ == '__main__':
    unittest.main()
