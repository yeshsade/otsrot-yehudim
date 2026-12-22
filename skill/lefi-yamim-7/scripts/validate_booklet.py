"""Independent round-trip audits in one physical coordinate system."""
from collections import Counter, defaultdict
import json
from pathlib import Path

import fitz

from source_model import sha256, DAYS
from placement import button_rect, likutey_halakhot_regions, in_study_lane, final_row_below_study
from shulchan import audit_shulchan_coverage


def validate_source_dimensions(page, original):
    # Physical normalization may swap width and height but may not add margins.
    if max(abs(a - b) for a, b in zip(sorted((page.rect.width, page.rect.height)),
           sorted((original.rect.width, original.rect.height)))) > .02:
        raise ValueError("Source page dimensions changed; added margins are forbidden")


def validate_internal_destination(doc, link, kind=None):
    if link.get("kind") != fitz.LINK_GOTO:
        return
    if not 0 <= link.get("page", -1) < len(doc):
        raise ValueError("Invalid internal link target")
    point = link.get("to")
    expected_y = doc[link['page']].rect.height if kind == 'previous' else 0
    if point is None or abs(point.x) > .02 or abs(point.y - expected_y) > .02:
        raise ValueError("Internal link must land at the target page's top or approved previous-page bottom")


def validate_continuation_targets(rows, navigation):
    """Daily runs retain their opening and closing commentary pages."""
    days = {slug: index for index, (slug, _) in enumerate(DAYS)}
    runs = defaultdict(lambda: defaultdict(list))
    by_page = {row['page']: row for row in rows}
    for row in rows:
        if row.get('source_page') is not None:
            key = (row.get('week_offset', 0), days.get(row.get('day_id'), -1))
            runs[row['topic_id']][key].append(row['page'])
    for link in navigation:
        if link['kind'] not in {'previous', 'next'}:
            continue
        row = by_page[link['source']]
        if row.get('source_input') == 'tikkun':
            step = -1 if link['kind'] == 'previous' else 1
            target = by_page.get(link['target'], {})
            if (target.get('source_input') != 'tikkun'
                    or target['source_input_page'] != row['source_input_page'] + step
                    or target['page'] != row['page'] + step):
                raise ValueError('Tikkun navigation must reach the adjacent replacement page')
            continue
        topic_runs = runs[row['topic_id']]
        ordered = sorted(topic_runs)
        key = (row.get('week_offset', 0), days.get(row.get('day_id'), -1))
        index = ordered.index(key) + (-1 if link['kind'] == 'previous' else 1)
        if not 0 <= index < len(ordered):
            raise ValueError('Continuation has no adjacent reading day')
        target_run = topic_runs[ordered[index]]
        expected = max(target_run) if link['kind'] == 'previous' else min(target_run)
        if link['target'] != expected:
            raise ValueError('Continuation must reach the complete adjacent reading day boundary')


def validate_tikkun_replacement(doc, rows, original, replacement):
    """Compare the saved section with the uploaded PDF, in source order."""
    section = [row for row in rows if row["topic_id"] == "tikkun_haklali"]
    if not section or len(section) != len(original):
        raise ValueError("Tikkun replacement page count differs from the approved PDF")
    start = section[0]["page"]
    omitted = set(replacement["omitted_interior_pages"])
    if any(row.get("source_input") == "interior" and row["source_input_page"] in omitted for row in rows):
        raise ValueError("Original interior Tikkun pages in replacement build")
    contents = next(row["page"] for row in rows if row["topic_id"] == "contents")
    if not any(link.get("kind") == fitz.LINK_GOTO and link["page"] == start - 1
               for link in doc[contents - 1].get_links()):
        raise ValueError("Contents must open the first Tikkun replacement page")
    for index, (row, original_page) in enumerate(zip(section, original)):
        if (row["page"] != start + index or row.get("source_input") != "tikkun"
                or row.get("source_input_page") != index + 1):
            raise ValueError("Tikkun replacement source order changed")
        page = doc[row["page"] - 1]
        if max(abs(a - b) for a, b in zip((page.rect.width, page.rect.height),
                                         replacement["page_size_pt"])) > .02:
            raise ValueError("Tikkun page does not match the booklet paper size")
        if "".join(page.get_text().split()) != "".join(original_page.get_text().split()):
            raise ValueError(f"Tikkun source text changed on page {index + 1}")
        if any(page.widgets() or ()):
            raise ValueError("Tikkun pages must not have progress checkboxes")
        for kind, offset in (("previous", -1), ("next", 1)):
            if not 0 <= index + offset < len(section):
                continue
            target = page.number + offset
            matches = [link for link in page.get_links()
                       if link.get("kind") == fitz.LINK_GOTO and link.get("page") == target]
            if len(matches) != 1:
                raise ValueError(f"Missing {kind} link between Tikkun pages")
            validate_internal_destination(doc, matches[0], kind)
    return {**replacement, "first_page": start, "pages": len(section), "passed": True}


def validate_progress_scope(progress, placements, rows):
    previous_pages = {row["page"] for row in rows if row.get("week_offset") == -1}
    for check in [*progress["checks"], *placements]:
        if check.get("week_offset", 0) != 0 or previous_pages.intersection(check["pages"]):
            raise ValueError("Previous-week completion pages must not have progress checkboxes")


def validate_topics_completions(doc, rows):
    """Check physical order and actual saved TOC/continuation destinations."""
    contents = next(row for row in rows if row["topic_id"] == "contents")
    toc_targets = {link.get("page") for link in doc[contents["page"] - 1].get_links()
                   if link.get("kind") == fitz.LINK_GOTO}
    for topic in {row["topic_id"] for row in rows if row.get("week_offset") == -1}:
        prior = [row["page"] for row in rows if row["topic_id"] == topic and row.get("week_offset") == -1]
        current = [row["page"] for row in rows if row["topic_id"] == topic and row.get("week_offset") == 0]
        if not current or prior != list(range(current[0] - len(prior), current[0])):
            raise ValueError(f"Topic completion must immediately precede current study: {topic}")
        if prior[0] - 1 not in toc_targets:
            raise ValueError(f"TOC must open the topic completion: {topic}")
        for start, target in ((prior[-1], current[0]), (current[0], prior[-1])):
            if not any(link.get("kind") == fitz.LINK_GOTO and link.get("page") == target - 1
                       for link in doc[start - 1].get_links()):
                raise ValueError(f"Missing completion/current navigation: {topic}")


def validate(path, source, source_model, placements, rows, navigation, before_hashes, interior, cover):
    doc = fitz.open(path)
    if len(doc) != len(rows):
        raise ValueError("Page count differs from provenance manifest")
    progress = json.loads(doc.embfile_get("otzarot-progress-map.v1.json"))
    if progress["pages"] != rows:
        raise ValueError("Embedded page map differs from actual build provenance")
    validate_progress_scope(progress, placements, rows)
    validate_continuation_targets(rows, navigation)
    if "gemara_identities" in source_model:
        from gemara_review import validate_progress
        validate_progress(progress, rows, source_model["days"], source_model["gemara_identities"])
    actual, planned = defaultdict(list), defaultdict(list)
    for item in placements:
        planned[item["field"]].append(item["pages"][0])
    widget_count = link_count = 0
    shulchan_coverage = []
    final_below = source_model.get('likutey_halakhot_final_below', [])
    for row, page in zip(rows, doc):
        if page.rotation:
            raise ValueError("Mixed annotation coordinate systems")
        n = row.get("source_page")
        if n:
            validate_source_dimensions(page, source[n - 1])
            original = "".join(source[n - 1].get_text().split())
            if "".join(page.get_text().split()) != original:
                raise ValueError(f"Source text changed on page {page.number + 1}")
        if row["topic_id"] == "shulchan_aruch":
            page_checks = [item for item in placements if item["pages"] == [page.number + 1]]
            regions = {}
            for item in page_checks:
                col = item["column"]
                region = item.get("learning_rect")
                if region is None or (col in regions and regions[col]["rect"] != region):
                    raise ValueError("Inconsistent Shulchan Aruch learning regions")
                regions[col] = {"column": col, "rect": region}
            coverage = audit_shulchan_coverage(page, list(regions.values()), page_checks)
            shulchan_coverage.append({"page": page.number + 1, "source_page": n, **coverage})
        words = [fitz.Rect(word[:4]) for word in page.get_text("words")]
        widgets = list(page.widgets() or [])
        lh_regions = ({r['column']: r for r in likutey_halakhot_regions(page)}
                      if row['topic_id'] == 'likutey_halakhot' and row.get('week_offset') == 0 else {})
        below_y = final_row_below_study(page, lh_regions.values()) if n in final_below else None
        if row.get("week_offset") == -1 and widgets:
            raise ValueError("Previous-week completion pages must not have progress checkboxes")
        links = page.get_links()
        source_links = [item for item in navigation if item["source"] == page.number + 1]
        for index, widget in enumerate(widgets):
            widget_count += 1
            actual[widget.field_name].append(page.number + 1)
            if not page.rect.contains(widget.rect):
                raise ValueError("Widget outside page")
            if any(widget.rect.intersects(word) for word in words):
                raise ValueError(f"Widget covers text on page {page.number + 1}: {widget.field_name}")
            if any(widget.rect.intersects(other.rect) for other in widgets[index + 1:]):
                raise ValueError("Widgets overlap")
            if any(widget.rect.intersects(link["from"]) for link in links):
                raise ValueError("Widget covers navigation")
            matches = [item for item in placements if item["field"] == widget.field_name
                       and item["pages"] == [page.number + 1]]
            if len(matches) != 1 or max(abs(a - b) for a, b in zip(widget.rect, matches[0]["rect"])) > .02:
                raise ValueError("Widget differs from canonical placement list")
            if lh_regions:
                placement = matches[0]
                region = lh_regions[placement['column']]['rect']
                final_y = below_y if widget.field_name.endswith('_3') else None
                if (max(abs(a - b) for a, b in zip(placement['learning_rect'], region)) > .03
                        or not in_study_lane(page, widget.rect, region, below_y=final_y)
                        or (final_y is not None and (
                            abs(widget.rect.width - 9) > .02 or abs(widget.rect.height - 9) > .02
                            or (placement['column'] == 1 and widget.rect.x0 < region.x1)
                            or (placement['column'] == 2 and widget.rect.x1 > region.x0)))):
                    raise ValueError('Likutey Halakhot checkbox left its bounded study lane')
        for link in links:
            link_count += 1
            control = next((item for item in source_links
                            if max(abs(a - b) for a, b in zip(item['rect'], link['from'])) < .02), None)
            validate_internal_destination(doc, link, control['kind'] if control else None)
            if not page.rect.contains(link["from"]):
                raise ValueError("Link is outside the page")
        for expected in source_links:
            if not any(max(abs(a - b) for a, b in zip(expected["rect"],
                       button_rect(page, expected["kind"], scale))) < .02
                       for scale in (1, .875, .75)):
                raise ValueError("Navigation control moved from its approved anchor")
            original = button_rect(page, expected["kind"])
            actual_rect = fitz.Rect(expected["rect"])
            if max(abs(a - b) for a, b in zip(actual_rect, original)) >= .02:
                if not any(original.intersects(widget.rect) for widget in widgets):
                    raise ValueError("Navigation shrink was not required by a checkbox collision")
            if any(actual_rect.intersects(fitz.Rect(other["rect"]))
                   for other in source_links if other is not expected):
                raise ValueError("Navigation controls overlap each other")
            matches = [link for link in links if link.get("page") == expected["target"] - 1
                and max(abs(a - b) for a, b in zip(link["from"], expected["rect"])) < .02]
            if len(matches) != 1:
                raise ValueError("Navigation target or clickable area changed")
    if dict(actual) != dict(planned):
        raise ValueError("Saved widgets differ from planned field/page ownership")
    mapped = {item["field"]: item["pages"] for item in progress["checks"]}
    if mapped != dict(planned):
        raise ValueError("Embedded map is not the actual set of fields")
    for field, pages in actual.items():
        if len(pages) <= 1:
            continue
        parents = set()
        for number in pages:
            page = doc[number - 1]
            widget = next(w for w in page.widgets() if w.field_name == field)
            kind, parent = doc.xref_get_key(widget.xref, "Parent")
            if kind != "xref":
                raise ValueError("Repeated logical checkbox is not a shared parent/Kids field")
            parents.add(parent)
        if len(parents) != 1:
            raise ValueError("Repeated Gemara widgets are not synchronized fields")
    input_size = Path(interior).stat().st_size + Path(cover).stat().st_size
    ratio = Path(path).stat().st_size / input_size
    if ratio > 1.35:
        raise ValueError(f"Unexplained output size inflation: {ratio:.3f}x")
    if [sha256(interior), sha256(cover)] != before_hashes:
        raise ValueError("Input PDF was modified")
    result = {"passed": True, "pages": len(doc), "checkbox_widgets": widget_count,
        "logical_fields": len(actual), "links": link_count,
        "source_sha256": before_hashes[0], "cover_sha256": before_hashes[1],
        "output_sha256": sha256(path), "output_to_source_size_ratio": ratio,
        "source_text_preserved": True, "source_coverage_verified": True,
        "zero_text_overlaps": True, "zero_widget_overlaps": True,
        "zero_widget_link_overlaps": True, "navigation_matches_manifest": True, "navigation_uses_fixed_anchors": True,
        "internal_links_follow_reading_direction": True,
        "previous_week_pages_have_no_checkboxes": True,
        "progress_checks_cover_current_week_only": True,
        "transparent_navigation_over_source_text_allowed": True,
        "progress_map_matches_widgets": True, "source_files_unchanged": True,
        "shulchan_source_coverage": shulchan_coverage,
        "likutey_halakhot_final_below": final_below}
    doc.close()
    return result
