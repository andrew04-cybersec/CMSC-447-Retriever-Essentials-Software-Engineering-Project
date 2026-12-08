# Mock Source Data

Generated stand-ins for the departmental exports, used because the production
data has not been provided. Regenerated for Sprint 2 under SCRUM-82.

These are not throwaway placeholders. The schema, the import pipeline, the
cleaning rules and every query were built and tested against this data, and
it remains the regression fixture after real exports arrive, because it is
the only input with known-correct expected output.

## Contents

| File | Rows | Source system it stands in for |
|---|---|---|
| `retriever_essentials_pantrysoft_export.csv` | 589 | PantrySoft, Retriever Essentials |
| `retriever_care_export.csv` | 293 | Retriever CARE intake system |
| `import_rejects.csv` | varies | Output, not input. Written by the importer. |

882 rows total. 880 load; 2 are rejected as duplicates by design.

**Coverage:** 2025-08-27 through 2026-12-18, spanning Fall 2025, Winter 2026,
Spring 2026, Summer 2026 and Fall 2026. Four full terms means the dashboard
can show term-over-term comparison rather than one flat stretch.

**Volume:** calibrated against the roughly 18,000 transactions per academic
year the sponsor described. Measured against the loaded database under
SCRUM-287, the 2025-2026 academic year records **20,990** visits across its
four terms, or **19,083** across Fall, Winter and Spring if summer is excluded.
Whether summer belongs to the academic year is a reporting convention the
sponsor should confirm. All five seeded terms together record 29,279.

An earlier figure of 19,650 appeared here and matched none of those. It was
taken from the generator before the final tuning pass and the two duplicate
rejections, and has been corrected.

Either figure compresses to several hundred rows rather than 18,000 because of
the grain, below.

## Grain

One row is one department, one site, one service type, one day.

A daily aggregate, never a student-level record. This is what makes "no PII"
a structural property rather than a policy: there is no column anywhere in
the schema where a student identifier could go. See BR-1 and BR-5 in the
SRS.

## Fields

Full definitions, types and value ranges are in `docs/data-dictionary.md`.
Summary only here.

**Retriever Essentials** uses Title Case With Spaces: `Date`, `Location`,
`Service Type`, `Unique Visitors`, `Items Distributed`, `Weight (lbs)`,
`Meals Provided`.

**Retriever CARE** uses snake_case: `date_of_service`, `program`,
`case_type`, `num_cases`, `students_served`, `referral_source`.

No field name is spelled the same across the two exports, including the ones
that mean the same thing. That is deliberate and reflects reality.

`Meals Provided` was added in Sprint 2 under SCRUM-81. It is populated on
food distribution rows only, 151 of them, and represents packaged meal kits
as a program distinct from grocery items. It is deliberately not correlated
with `Items Distributed`, so anyone checking whether meals could just be
derived from items will find that it cannot. Pending sponsor confirmation
that the departments track this at all.

## Deliberate defects

Thirteen planted problems. **Do not clean these up.** They are the only
reason the import pipeline can be shown to work rather than asserted to, and
removing them makes the cleaning logic unverifiable.

| Condition | Where | Handling |
|---|---|---|
| Lowercased service type | 2 rows in Essentials, 1 in CARE | Matched case-insensitively, stored normalized |
| Mixed-case service type | 1 row in Essentials | Same |
| Site name variant, "Commons Popup" | 1 row | Resolved via an explicit alias table |
| ISO date in a US-format file | 1 row in Essentials | Parsed against multiple accepted formats |
| US date in an ISO-format file | 1 row in CARE | Same |
| Visitors not reported | 1 row | Stored NULL, never 0 |
| Weight not reported | 1 row | Stored NULL, never 0 |
| Students served not reported | 1 row in CARE | Stored NULL, never 0 |
| Weight outlier of 9999 | 1 row | Loaded, flagged as a warning. Suspicious is not invalid. |
| Zero-case record | 1 row in CARE | Loaded, flagged. Meaning unconfirmed. |
| Exact duplicate row | 1 in each file | Rejected and logged |

**Not among the planted defects:** seven combinations of date, program and
case type in the CARE export carry two rows each with different counts. That
was not deliberate and it contradicts the stated grain. It is recorded as
OI-13 rather than corrected, because collapsing those rows would regenerate
the whole dataset for something that moves no total. See
`docs/data-validation-findings.md`.

`scripts/check_integrity.py` reports the outlier, the zero-case row and the
unreported counts as warnings on every run. Warnings do not fail the check,
because discarding real-looking data on a guess is the worse error.

## Regenerating

```
python scripts/generate_mock_data.py data/mock/
```

Deterministic from a fixed seed, so the output is identical every time and a
regenerated file produces no spurious diff. Row counts and the defect list
above will match.

After regenerating, reload with `--truncate`, since the importer skips rows
already present:

```
python scripts/import_mock.py --truncate
python scripts/check_integrity.py
```

## When real data arrives

Real exports go in `data/real/`, which is gitignored. Institutional data
should not sit in a repository that outlives the semester, even
de-identified. This folder stays regardless.

Migration procedure is in `docs/real-data-readiness.md`. The first thing to
check against a real export is not the column names, it is whether one row
is a day or a person.
