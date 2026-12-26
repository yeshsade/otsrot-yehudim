"""Read back both Bo854 delivery PDFs, compare units and render QA sheets."""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import sys

import fitz
from PIL import Image, ImageDraw

REPO = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(REPO / 'skill/lefi-yamim-7/days/scripts'))
from gemara_checkboxes import set_checkbox_state


def write(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n')


def sheets(doc, rows, output, prefix):
    files = []
    width, height = 680, 710
    for start in range(0, len(rows), 6):
        chosen = rows[start:start + 6]
        sheet = Image.new('RGB', (width * 3, height * 2), '#ddd')
        for index, row in enumerate(chosen):
            page = doc[row['page'] - 1]
            pix = page.get_pixmap(matrix=fitz.Matrix(1.35, 1.35), alpha=False)
            image = Image.frombytes('RGB', (pix.width, pix.height), pix.samples)
            image.thumbnail((width - 8, height - 40))
            tile = Image.new('RGB', (width, height), 'white')
            tile.paste(image, ((width - image.width) // 2, 32))
            label = (f"PDF {row['page']} / source {row.get('source_input_page', '-')} / "
                     f"{row['topic_id']} / {row.get('day_id') or '-'} / week {row['week_offset']}")
            ImageDraw.Draw(tile).text((8, 8), label, fill='black')
            sheet.paste(tile, ((index % 3) * width, (index // 3) * height))
        path = output / f'{prefix}-{start // 6 + 1:02d}.png'
        sheet.save(path)
        files.append(str(path))
    return files


def audit(directory, edition, output):
    matches = list(directory.glob('854 בא — לפי *.pdf'))
    assert len(matches) == 1, matches
    path = matches[0]
    validation = json.loads((directory / 'validation.json').read_text())
    assert validation['independent_checker']['passed']
    doc = fitz.open(path)
    progress = json.loads(doc.embfile_get('otzarot-progress-map.v1.json'))
    rows, checks = progress['pages'], progress['checks']
    widgets = [(page.number + 1, w.field_name, w.field_value)
               for page in doc for w in page.widgets() or ()]
    assert all(value == 'Off' for _, _, value in widgets)
    assert {field for _, field, _ in widgets} == {c['field'] for c in checks}
    contexts = [row for row in rows if row['week_offset'] == -1]
    assert {r['source_input_page'] for r in contexts} == {88, 126, 171, 172}
    assert not any(p == row['page'] for p, _, _ in widgets for row in contexts)
    assert not any(c['week_offset'] == -1 for c in checks)
    gemara = [c for c in checks if c['topic_id'] == 'gemara']
    shared = [c for c in gemara if len(c['pages']) > 1]
    assert len(gemara) == 14 and len(shared) == 9
    for check in shared:
        set_checkbox_state(doc, check['field'], True)
    copy = fitz.open(stream=doc.tobytes(), filetype='pdf')
    active = {c['field'] for c in shared}
    for page in copy:
        for widget in page.widgets() or ():
            kind, ref = copy.xref_get_key(widget.xref, 'Parent')
            parent = int(ref.split()[0]) if kind == 'xref' else widget.xref
            expected = '/Yes' if widget.field_name in active else '/Off'
            assert copy.xref_get_key(parent, 'V')[1] == expected
            assert copy.xref_get_key(widget.xref, 'AS')[1] == expected
    copy.close()
    doc.close()
    doc = fitz.open(path)  # Render the untouched file, with every field Off.
    teh = [r for r in rows if r['topic_id'] == 'tehillim']
    selected = [r for r in rows if r['topic_id'] in {'cover', 'contents'}]
    selected += contexts
    for topic in ['gemara', 'nach', 'mishnah', 'shulchan_aruch', 'mishnah_berurah',
                  'zohar', 'likutey_moharan', 'likutey_halakhot', 'sifrei_rabeinu',
                  'sefer_hamidot', 'likutey_tefilot', 'tikkun_haklali']:
        candidates = [r for r in rows if r['topic_id'] == topic and r['week_offset'] == 0]
        selected.extend(candidates[:1])
        selected.extend(candidates[-1:])
    selected = sorted({r['page']: r for r in selected}.values(), key=lambda r: r['page'])
    previews = sheets(doc, teh, output, edition + '-tehillim')
    previews += sheets(doc, selected, output, edition + '-representative')
    result = {'pdf': str(path), 'sha256': hashlib.sha256(path.read_bytes()).hexdigest(),
              'size_bytes': path.stat().st_size, 'pages': len(doc), 'widgets': len(widgets),
              'logical_units': len(checks), 'units_by_topic': dict(Counter(c['topic_id'] for c in checks)),
              'completion_pages': contexts, 'gemara_units': len(gemara),
              'shared_gemara_pairs': len(shared), 'shared_parent_and_child_states_roundtrip': True,
              'all_delivered_fields_initially_off': True, 'preview_files': previews,
              'tehillim_rendered_pages': [r['page'] for r in teh],
              'visual_review_pending': True}
    doc.close()
    return result, {c['field']: (c['topic_id'], c['day_id'], c['week_offset'], c['column']) for c in checks}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--days', type=Path, required=True)
    parser.add_argument('--topics', type=Path, required=True)
    parser.add_argument('--output-dir', type=Path, required=True)
    args = parser.parse_args()
    args.output_dir.mkdir(parents=True, exist_ok=True)
    days, d_units = audit(args.days, 'days', args.output_dir)
    topics, t_units = audit(args.topics, 'topics', args.output_dir)
    assert d_units == t_units, 'Logical study units must agree across editions'
    report = {'days': days, 'topics': topics, 'same_logical_units_across_editions': True,
              'scope': 'PDF structure and scripted field-state roundtrip; Android/viewer UI not tested.'}
    write(args.output_dir / 'final-functional-audit.json', report)
    print(json.dumps({k: {f: v[f] for f in ['pages', 'widgets', 'logical_units', 'shared_gemara_pairs']}
                      for k, v in report.items() if isinstance(v, dict)}, indent=2))


if __name__ == '__main__':
    main()
