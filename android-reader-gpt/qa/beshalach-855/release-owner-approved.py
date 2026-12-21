"""Release only the exact Beshalach855 checker exception approved in this chat.

The original independent checker remains unchanged and failed. This script is
not a replacement checker: it requires its exact known failure plus successful
internal saved-PDF validation and a separately recorded final visual review.
"""
import hashlib
import json
from pathlib import Path
import shutil

BASE = Path(__file__).resolve().parent
REPO = BASE.parents[2]
OUTPUT = REPO / 'output' / 'beshalach-855'


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def release():
    approval = json.loads((BASE / 'owner-delivery-authorization.json').read_text())
    visual = json.loads((BASE / 'final-visual-review.json').read_text())
    assert approval['owner_statement'] == 'אני מאשר מסירה'
    assert digest(BASE / 'independent-checker.py') == approval['checker_sha256']
    deliveries = []
    for edition, run, name in [
        ('days', 'days-run03', '855 בשלח — לפי ימים.pdf'),
        ('topics', 'topics-run02', '855 בשלח — לפי נושאים.pdf'),
    ]:
        root = OUTPUT / run
        candidate = root / 'qa' / 'candidate.pdf'
        audit = json.loads((root / 'validation.json').read_text())
        report = (root / 'claude-checker.txt').read_text()
        problems = [line.strip()[2:] for line in report.splitlines()
                    if line.strip().startswith('- ')]
        assert problems == [approval['approved_checker_problem']], problems
        assert '✗ נמצאו 1 בעיות:' in report
        assert audit['passed'] is True
        for key in ['source_text_preserved', 'source_coverage_verified',
                    'zero_text_overlaps', 'zero_widget_overlaps',
                    'zero_widget_link_overlaps', 'navigation_matches_manifest',
                    'navigation_uses_fixed_anchors', 'internal_links_follow_reading_direction',
                    'previous_week_pages_have_no_checkboxes',
                    'progress_checks_cover_current_week_only',
                    'progress_map_matches_widgets', 'source_files_unchanged']:
            assert audit[key] is True, key
        assert audit['source_sha256'] == approval['source_sha256']
        assert audit['cover_sha256'] == approval['cover_sha256']
        assert digest(candidate) == audit['output_sha256']
        assert visual[edition]['passed'] is True
        assert visual[edition]['candidate_sha256'] == digest(candidate)
        delivery = OUTPUT / name
        if delivery.exists():
            assert digest(delivery) == digest(candidate)
        else:
            shutil.copyfile(candidate, delivery)
        assert digest(delivery) == digest(candidate)
        audit['independent_checker'] = {
            'sha256': approval['checker_sha256'], 'passed': False,
            'problems': problems, 'owner_authorized_delivery_exception': True,
        }
        audit['delivery_status'] = 'internal_passed_independent_exception_owner_approved'
        (BASE / f'{edition}-delivery-validation.json').write_text(
            json.dumps(audit, ensure_ascii=False, indent=2) + '\n')
        shutil.copyfile(root / 'claude-checker.txt', BASE / f'{edition}-claude-checker.txt')
        deliveries.append({'edition': edition, 'name': name, 'path': str(delivery),
                           'sha256': digest(delivery), 'pages': audit['pages'],
                           'checkbox_widgets': audit['checkbox_widgets'],
                           'logical_fields': audit['logical_fields'], 'links': audit['links'],
                           'independent_checker_passed': False,
                           'owner_exception_applied': True})
    (BASE / 'local-delivery.json').write_text(
        json.dumps(deliveries, ensure_ascii=False, indent=2) + '\n')
    print(json.dumps(deliveries, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    release()
