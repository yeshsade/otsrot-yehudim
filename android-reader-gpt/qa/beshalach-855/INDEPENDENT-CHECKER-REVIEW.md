# Independent checker review: Mishnah Berurah per-page count

This is a technical validation conflict, not an unanswered source question. The owner did not approve shared Mishnah Berurah fields. The suggestion to merge their progress was withdrawn; preserve independent page fields.

## Established rule and evidence

Skill7 says: “Mishnah Berurah gets one at the lower right of each page.”

Beshalach855 has eight current-week Mishnah Berurah source pages84–91. Saturday spans90–91 (printed92–93); both pages visibly carry the Saturday tab. Previous-week source166 is separate and has no progress box. Both candidates have exactly one independent box on each of the eight current-week pages. See `mishnah-berurah-per-page-audit.json`. All internal saved-PDF text, geometry, collision, navigation and map checks pass.

The unchanged Claude checker at commit `f46efa122c6a8c884f832c2d524a7b6e41730059`, SHA-256 `8b88335f57631fb69f91ab708035abe7622d4b47c1eba7dbd85ce33759b68001`, declares `PER_DAY['mishnah_berurah'] = {1}` and compares logical fields per day at lines157–164. It therefore rejects Saturday's two valid per-page boxes. Fetching the branch again confirmed this is still its latest revision.

## Correction to review independently

Count exactly one independent Mishnah Berurah progress field and physical widget for **every actual current-week Mishnah Berurah page**, cross-checking the page map and source ownership. Reject missing pages, missing widgets, duplicate widgets, fields shared across different page-level units, and any previous-week progress. Keep every other existing checker constraint intact. Do not change the allowed daily count from1 to an arbitrary set or skip the topic; either would miss real errors.

Regression cases should include a normal one-page day, a two-page day, two boxes on one page, a missing box on either page, a map/page mismatch and accidental shared field aggregation. This review request does not change or replace the independent checker; its failure still prevents delivery.

## Other completed work

The narrower clear Nach gap and physically normalized front/back covers are fixed in the production engine and covered by74 passing tests. New complete builds and final visual review are still required after the independent checker is corrected and reviewed. Keep all source copies and temporary Drive files until validated delivery; no final PDF has been published.
