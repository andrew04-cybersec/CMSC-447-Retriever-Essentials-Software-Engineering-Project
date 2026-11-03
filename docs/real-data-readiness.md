# Real Data Readiness and Migration Path

SCRUM-94. States what happens when the production departmental exports
arrive, and what would have to change.

Supersedes SCRUM-21.

---

## Current position

The system runs on a generated dataset. 882 source rows across two exports,
880 loaded after duplicate rejection, covering August 2025 through December
2026. Volume is calibrated against the roughly 18,000 transactions per
academic year the sponsor described, which at daily aggregate grain is
several hundred rows rather than 18,000.

This is not a placeholder that gets thrown away. The schema, the import
pipeline, the cleaning rules and the queries were all built against data
constructed to behave like the real thing, including defects taken from
patterns that appear in actual departmental exports. When production data
arrives it enters a pipeline that has already been exercised.

## What is already real

**The pipeline.** Field mapping, multi-format date parsing, category
normalization, site alias resolution, null handling, duplicate rejection
across runs, and reject logging all work on arbitrary input in the expected
shape. None of it is specific to the generated data.

**The schema.** `service_event` and `department` hold any department's data
at daily aggregate grain. Adding a third department is one INSERT into
`department` plus category mappings, with no schema change (NFR-SC-1).

**The validation.** PII detection runs at both column and value level and is
independent of where the file came from.

**The verification.** `scripts/check_integrity.py` verifies loaded contents
rather than trusting the import, and will run against real data unchanged.

## What changes when real data arrives

The work is confined to the mapping layer. Nothing downstream of the import
should need to change.

| Area | Expected change | Effort |
|---|---|---|
| Column names | Real exports will use different headers. Update the per-source field mapping in `scripts/import_mock.py`. | Low. One dictionary per source. |
| Service type vocabulary | Real values will not match the assumed set. Extend `SERVICE_CATEGORY`. Unmapped types are rejected with a reason rather than silently miscategorized. | Low to moderate, depends on how many categories exist. |
| Site names | Real site list and spelling variants. Extend `SITE_ALIASES`. | Low. |
| Date formats | Already handled by multi-format parsing. A format outside the accepted list is rejected rather than guessed. | None unless an unexpected format appears. |
| New measures | A department may report something not modeled, as happened with meals. Add a nullable column. | Low per measure. |
| Grain | **The one change that is not low effort.** See below. |

## The grain assumption

Every other decision in this system rests on one row meaning one department,
one site, one service type, one day.

If production exports turn out to be transaction level, with one row per
student interaction, that assumption fails and the consequences are not
confined to the mapping layer. The import would need to aggregate before
loading, which is feasible, but the exports would then contain student-level
records, which raises the privacy question the current design avoids
entirely.

The first thing to check against a real export is therefore not the column
names. It is whether one row is a day or a person.

If it is a person, the correct response is to aggregate at import and never
store the student-level form, keeping BR-1 and BR-5 intact. That is a change
to one function, not to the schema, but it must be a deliberate decision
rather than something discovered after the data is loaded.

## Procedure when the exports arrive

1. Inspect a sample before loading anything. Confirm the grain first, then
   the column names, then the value vocabularies.
2. Run `scripts/pii_patterns.py` against the header. If a column should not
   have been sent, raise it with the department before proceeding, rather
   than stripping it quietly.
3. Update the field mapping, category mapping and site aliases.
4. Load into a scratch database first, not the working one.
5. Run `scripts/check_integrity.py`. Unmapped categories and unexpected
   nulls surface here.
6. Compare aggregate totals against whatever figures the department already
   reports. A discrepancy means the mapping is wrong, and it is far cheaper
   to find now than after it appears on a dashboard.
7. Reload the working database with `--truncate`, since the generated data
   and real data should not coexist.

## Keeping the generated data

The generated dataset stays in the repository after real data arrives. It is
the only input with known-correct expected output, which makes it the
regression test for every future pipeline change. `scripts/generate_mock_data.py`
regenerates it deterministically from a fixed seed.

Real exports should not be committed. `data/real/` belongs in `.gitignore`
even though the contents are de-identified, because a repository outlives a
semester and institutional data should not sit in one indefinitely.

## If real data never arrives

This is the likely outcome and it is an acceptable one. The system
demonstrates a complete path from departmental export to filtered
visualization, with cleaning rules derived from real-world data problems and
verified by automated checks. What it would not demonstrate is that the
assumed field structure matches what the departments actually produce, which
is a limitation to state plainly in the final report rather than one to
paper over.
