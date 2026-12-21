# Source review

`likutey_halakhot_final_below` lists current-week interior source pages with both final Likutey Halakhot boxes below the columns. Standing owner approval of 2026-12-21 applies to future issues: when the final side lane is blocked, preflight the two-column portrait page and place both final boxes in one row just below the lower study edge, outside the text, without asking again. Record the exact pages and standing-approval provenance with the source hashes. Preserve all intermediate checkpoints, counts and original page dimensions. All boxes still require clear space and the regular side gap and paper-edge clearance; unresolved conflicts still stop.

`inspect_source.py` writes discovery plus an unanswered JSON template. Bind review to both source and cover SHA-256. Read booklet metadata from the actual cover. Confirm four previous-week subjects with the owner, referring to one-based SOURCE page indices. Never copy an old issue's answers into a new issue.

For Toldot 845 only, the owner explicitly confirmed source pages 67 (Mishnah Berurah), 99 (Likutey Moharan), 152 (Likutey Halakhot), and 151 (Gemara). The Hebrew cover dates are כ״ח חשון – ד׳ כסלו תשפ״ז; Sunday is 2026-11-08. These are validation-case answers, not defaults for future booklets.

## Tehillim

A whole prayer-only page after Psalm 150 must remain in the reading run even
when it has no measured study regions. Review it explicitly with a full-page
`exclude_after_psalms` entry (`column: 1`, `end_y_pt: 0`, default `end_column: 4`).
It stays with the preceding weekly day until the next black weekly tab, with
no progress boxes. An unmeasured page without this review, a preceding day,
or with a conflicting new day tab still stops for review.

Detect the seven black weekly day tabs, in source reading order and right-to-left column order. Small monthly “ליום…” references are not weekly boundaries. A boundary can occur inside a column and the last Psalm can end at the top of a new page. Inspect actual chapters and the final verse of Psalm 150; its font alone cannot distinguish subsequent verses/prayers. Do not stop at an earlier page just because almost all of the day fits there.

`tehillim.exclude_after_psalms` contains reviewed end cutoffs in upright normalized page coordinates. For the supplied 845 source, the approved measurement is `{"page":92,"column":1,"end_y_pt":57.61}`. It preserves the final line of Psalm 150 and excludes later prayers. Do not reuse this number for another source. Record inspection in `review_provenance` and set `boundaries_reviewed: true` only after the semantic boundary review.

Daily 845 source spans: Sunday 89–90, Monday 90, Tuesday 91–92, Wednesday 93–94, Thursday 94–95, Friday 95–97, Saturday 97–98. Shared source pages appear in two days when needed; boxes only mark each day's portion. Source 99 belongs to previous-week Likutey Moharan.

Raster pages are not blank because text extraction returns little text. Preserve the introduction in the topic edition; the historical day edition omits it. Keep all actual source text on included pages. Gray future text can remain visible but must not become current study progress.

A newly structured or unreadable source requires review/OCR and a tested recognition change. Do not assert universal recognition based on a single validated booklet.

## Gemara duplicates and day ownership

`discovery.json` includes `gemara_review_required`: actual repeated amud identities, unusual daily page counts and the provisional daily runs. This restores the manual-confirmation gate from Skill 6 and also catches repeated amudim split across normal-size runs. One amud printed with two commentaries is retained in full; it is not automatically reference-only material.

When review is required, ask which amud (A, B or both) is duplicated and confirm the affected day's original source run. The answers file uses `gemara_review: {"confirmed_by_owner": true, "day_runs": [{"day_id": "sunday", "source_pages": [2,3,4,5], "duplicate_amud": null}, ...]}`. Include all seven runs in chronological order, with `duplicate_amud` equal to null, `a`, `b` or `both` as verified against the source. Record how the owner's answer resolved the boundary. This is review input; the source model recomputes ownership from it. Every Gemara/commentary source page must remain exactly once in the daily partition. All copies of a duplicated amud must belong to its confirmed day; one shared PDF field covers all physical copies. Never invent confirmation or reuse a different source hash's review.

For Vayetze 846, the owner confirmed Thursday's doubled A (Arakhin2a, sources17/19), with all sources16–21 on Thursday. The preceding Wednesday therefore ends at source15. These are an exact-input regression case, not defaults for another issue.

At a tractate transition, the final daf may contain only one amud. Verify the tractate, amud identity, and day boundary against the source and the owner's confirmation. Preserve the full source run, including commentary, and count the single amud as one study unit. Use `duplicate_amud: null` when inspection finds a single occurrence. For Vayechi 851, the owner confirmed that Monday ends Arakhin with one amud on interior source pages 8–9 and that Tuesday starts Temurah on source page 10.

## Owner question format for Gemara duplication — 2026-11-08

The owner explicitly restored this workflow: state one day and its full one-based SOURCE-page range in the uploaded interior, then ask which amud is duplicated. Use: **״יום רביעי — עמודי מקור16–21 בקובץ הפנים. איזה עמוד כפול: א׳, ב׳ או שניהם?״** Wait for the answer, record it against the source hashes, then ask the next unresolved day. Do not lead with the detected pair, ask the owner to confirm two identical photos, or present a table of predicted answers. The owner's short answer ״ב״ confirms B for that stated day/run. Show a photo only if requested, for both duplication and completion questions; during Beshalach855 preparation the owner explicitly requested page numbers without images. Keep all copies and commentaries; the internal identity review must independently agree with the owner's answer before building.

A completion may reside on an inside cover page. After owner confirmation with its image, record `previous_week.gemara: {"input":"cover","page":3}` using the original cover index. Never call it an interior source page. The builder stages it in memory and writes explicit input provenance; original uploaded PDFs remain untouched.

An inside cover page can instead be the first commentary page of the current week's Gemara. Record the owner's classification as `current_week_cover.gemara_sunday: {"input":"cover","page":2}` and put that selector first in Sunday's reviewed `gemara_review.day_runs[0].source_pages`, before the one-based interior pages. The builder stages the page in memory, keeps its cover origin in `source-origins.json`, and preserves that reading order. Do not mark it as previous-week material or omit it from the daily run.

Tehillim cycle restart (Miketz849): a weekly portion can finish Psalm150 and restart at Psalm1 later on the same physical page after prayers. `tehillim.exclude_after_psalms` entries accept optional `end_column` (inclusive, default4) to bound a reviewed prayer interval. For example an interval starting at column1/y0 and ending at column2 excludes those right-hand prayer columns while retaining fresh Psalm study in columns3–4. Validate interval bounds against the exact source. Preserve prayer ink without widgets; do not omit the following new Psalm cycle or treat prayers with the same body font as study. Record semantic/geometry provenance in the hash-bound review and validate all seven day portions.
