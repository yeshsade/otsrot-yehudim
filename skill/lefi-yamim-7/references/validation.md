# Delivery validation

The builder records input hashes, source page ownership, normalized source-only layout and actual planned widgets/links. It validates the reopened saved PDF, not only in-memory objects.

Required checks: unchanged source hashes; expected source coverage; source-text equality; valid internal link targets and clickable rectangles; no checkbox/text, checkbox/checkbox or checkbox/link collisions; map fields and page lists equal actual widgets; semantic labels/grouping; shared Gemara parent/Kids fields; size within the allowed budget. The independent Claude checker runs after these checks, and its content hash is recorded. Its passing count policy does not replace the skill's measured geometry checks, including Tehillim.

Continuation links must target the complete adjacent daily subject run, including its opening and closing commentary pages. Forward links land at the top of the next run’s first page. Backward links land at the bottom of the previous run’s last page. TOC, day-card and return links land at the target top. Check these coordinates on the reopened PDF after shared-field joining, including unequal-height target pages. The audit records `internal_links_follow_reading_direction`.

For Tikkun Haklali, verify every saved page against the approved replacement PDF in upload order at the booklet’s portrait size. Verify that the interior Tikkun pages were omitted, the TOC opens the first replacement page, and the replacement has zero widgets. Check that each pair of consecutive Tikkun pages has reciprocal links to the next page top and previous page bottom. The audit records `tikkun_replacement`.

Previous-week completion pages retain content and reciprocal links but must have zero widgets and zero progress checks. The saved-PDF validator must reject both a `week_offset: -1` check and a check incorrectly labeled current-week whose page belongs to the previous week. This owner correction applies to every topic and both editions.

Gemara source review must pass before layout, including duplication across daily boundaries. The saved-PDF map must contain exactly one progress unit for each actual amud on its confirmed day, including every physical copy. Reject two independent fields for a confirmed duplicate, missing copies, wrong-day assignment, or omitted commentary in the source partition. Save `qa/gemara-review.json` alongside the source model.

Render representative Nach, Gemara, Mishnah Berurah, landscape and straight study pages, continuation buttons and complete daily Tehillim boundaries. Pixel collisions detect raster ink as well as extracted glyphs. A known source-selection or visual failure must remain a failed candidate until resolved.

The embedded schema is `otzarot.progress-map/1`, attachment name `otzarot-progress-map.v1.json`. Extra `reading_regions` identifies exact study geometry where two days share a column/half. The reader must interpret this when assigning reading portions; a half-only page map is insufficient for such sources.

Shared Gemara widgets are a standard parent field with children. For scripted state changes, use `gemara_checkboxes.set_checkbox_state` so the parent value and all child appearances change together. A single PyMuPDF widget update can leave another child's appearance stale; test the intended viewer separately before claiming viewer-specific synchronization.

Do not claim cross-booklet compatibility, every PDF viewer, visual approval or an unbuilt edition from a single successful run. Report actual validation and material limitations.

Likutey Halakhot: remeasure the saved study footprint independently, compare recorded geometry, and require every current-week checkbox to remain in the bounded side lane (gap2–12 pt, paper margin≥18 pt). Marginal notes remain ink obstacles. Reject unresolved lanes instead of searching to the paper edge. The 2026-11-08 regression audit is planning/placement validation on existing delivered pages, not a new complete-booklet build.
