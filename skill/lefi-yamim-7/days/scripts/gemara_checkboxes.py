"""Source-based Gemara planning shared by full builds and topic previews."""

from pathlib import Path
from collections import defaultdict
import re

import fitz

from layout_rules import checkbox_rect, gemara_identity


def plan_gemara(doc, analysis, entries, size=12):
    from add_day_notes import (DAYS, DAF_YOMI_TOPIC,
                               calculate_base_continuation_segments, final_day_content_page)
    from add_vcheck_boxes import CandidateBox, TopicPlan

    source_path = Path(analysis["input_pdf"])
    if not source_path.is_file():
        raise FileNotFoundError(f"Pristine source PDF is required: {source_path}")
    segments, _ = calculate_base_continuation_segments(analysis)
    final_days = {}
    for index, (slug, _) in enumerate(DAYS):
        for number in segments.get(slug, {}).get(DAF_YOMI_TOPIC, []):
            final_days[final_day_content_page(number, index)] = slug
    plan = TopicPlan(DAF_YOMI_TOPIC, "gemara", [], kind="gemara")
    per_day = {}
    with fitz.open(source_path) as source:
        for final, original in entries:
            identity = gemara_identity(source[original - 1])
            if identity is None:
                continue
            day = final_days[final]
            per_day.setdefault(day, set()).add(identity["amud"])
            rect = checkbox_rect(doc[final - 1], size)
            field = f'vcheck_gemara_{day}_{identity["key"]}'
            plan.pages.append(final)
            plan.candidates.append(CandidateBox(
                DAF_YOMI_TOPIC, "gemara", final, 1,
                1 if identity["amud"] == "a" else 2, tuple(rect), rect, field))
    if set(per_day) != {slug for slug, _ in DAYS} or any(amud != {"a", "b"} for amud in per_day.values()):
        raise ValueError(f"Gemara recognition must find amud a and b for every day: {per_day}")
    return plan


def join_shared_fields(doc):
    """Make repeated logical fields actual PDF parent/Kids fields.

    Identical names alone are insufficient for synchronized Acrobat widgets.
    Build the field tree directly: insert_pdf(join_duplicates=True) groups only
    two of three same-named widgets in some PyMuPDF versions.
    """
    groups = defaultdict(list)
    for page in doc:
        for widget in page.widgets() or ():
            groups[widget.field_name].append((page.xref, widget.xref))
    repeated = {name: entries for name, entries in groups.items() if len(entries) > 1}
    if not repeated:
        return doc
    catalog = doc.pdf_catalog()
    kind, fields = doc.xref_get_key(catalog, "AcroForm/Fields")
    if kind != "array":
        raise ValueError("PDF has widgets but no AcroForm fields array")
    roots = [int(value) for value in re.findall(r"(\d+)\s+0\s+R", fields)]
    first_to_parent = {}
    remaining = set()
    for name, entries in repeated.items():
        refs = [widget_ref for _, widget_ref in entries]
        if not set(refs).issubset(roots):
            raise ValueError(f"Cannot join non-root checkbox field: {name}")
        parent = doc.get_new_xref()
        kids = " ".join(f"{ref} 0 R" for ref in refs)
        doc.update_object(parent, f"<< /FT /Btn /T {fitz.get_pdf_str(name)} /Ff 0 /V /Off /Kids [{kids}] >>")
        first_to_parent[refs[0]] = parent
        remaining.update(refs[1:])
        for page_ref, widget_ref in entries:
            doc.xref_set_key(widget_ref, "Parent", f"{parent} 0 R")
            # Keep annotations distinct during garbage=4 serialization and
            # provide their actual owning page to PDF readers.
            doc.xref_set_key(widget_ref, "P", f"{page_ref} 0 R")
            doc.xref_set_key(widget_ref, "NM", fitz.get_pdf_str(f"widget-{widget_ref}"))
            for key in ("T", "V", "FT", "Ff"):
                doc.xref_set_key(widget_ref, key, "null")
    updated = [first_to_parent.get(ref, ref) for ref in roots if ref not in remaining]
    doc.xref_set_key(catalog, "AcroForm/Fields", "[" + " ".join(f"{ref} 0 R" for ref in updated) + "]")
    return doc


def set_checkbox_state(doc, field_name, checked):
    """Field-level editor for scripts, preserving all custom V appearances.

    Editing one annotation with Widget.update is not a field-level operation
    in every PyMuPDF release. Update the shared value and all /AS states.
    PDF viewers should likewise operate on the parent field, not a lone kid.
    """
    found = False
    for page in doc:
        for widget in page.widgets() or ():
            if widget.field_name != field_name:
                continue
            found = True
            state = widget.on_state() if checked else "Off"
            kind, ref = doc.xref_get_key(widget.xref, "Parent")
            parent = int(ref.split()[0]) if kind == "xref" else widget.xref
            doc.xref_set_key(parent, "V", "/" + state)
            doc.xref_set_key(widget.xref, "AS", "/" + state)
    if not found:
        raise KeyError(field_name)
