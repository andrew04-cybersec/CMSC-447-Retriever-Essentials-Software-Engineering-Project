# Final Data Validation

SCRUM-285 through SCRUM-291, under SCRUM-314. Run against the loaded database
at the end of Sprint 3.

Every figure below came from a query against `service_event`, not from the
import script's own report. The point of this pass is to check the database
rather than trust what the loader said it did.

Reproduce with:

```
python scripts/import_mock.py --truncate
python scripts/check_integrity.py
```

## Result

25 checks passed, 4 warnings, 0 errors.

Warnings do not fail the run. A suspicious value is not an invalid one, and
discarding real-looking data on a guess is the worse error.

## SCRUM-285: review all imported departmental data

| | Rows | Students | Pounds | Items | Meals | Cases |
|---|---|---|---|---|---|---|
| Retriever Essentials | 588 | 27,209 | 156,826.7 | 135,744 | 17,679 | n/a |
| Retriever CARE | 292 | 2,070 | n/a | n/a | n/a | 1,950 |
| **Total** | **880** | **29,279** | | | | |

882 rows read, 880 loaded, 2 rejected as exact duplicates. Both rejections are
logged in `data/mock/import_rejects.csv` with the reason and the full row, so
nothing is dropped silently.

Coverage runs 2025-08-27 to 2026-12-18 with no gap longer than a term break.

## SCRUM-286: duplicate records

Two exact duplicates were rejected at import, one in each export, which is the
planted pair described in `data/mock/README.md`.

No duplicate survives in the database on the full natural key, which is what
proves the Sprint 2 idempotency work holds: re-running the importer without
`--truncate` adds nothing.

**Finding: seven grain-key collisions.** Seven combinations of department,
date, site and service type carry two rows each, every one of them in the CARE
export, and every pair reports different measures:

| Date | Site | Service type | Students | Cases |
|---|---|---|---|---|
| 2025-09-15 | Emergency Assistance | Emergency Aid | 3 / 4 | 3 / 4 |
| 2025-10-03 | Emergency Assistance | Case Management | 9 / 8 | 9 / 8 |
| 2025-10-07 | Basic Needs Support | Case Management | 10 / 7 | 6 / 7 |
| 2026-04-17 | Retriever Care | Case Management | 4 / 7 | 4 / 7 |
| 2026-05-19 | Retriever Care | Emergency Aid | 15 / 8 | 14 / 8 |
| 2026-10-14 | Emergency Assistance | Basic Needs Referral | 9 / 6 | 8 / 6 |
| 2026-11-17 | Basic Needs Support | Case Management | 7 / 5 | 5 / 7 |

These are not duplicates. They are a department reporting more than one record
for the same day, which contradicts the documented grain of one row per
department, site, service type and day.

No total is affected, because every dashboard query aggregates. The impact is
confined to the stated grain being slightly wrong and to any future display
that assumes one row per day per service.

Not corrected, for two reasons. Collapsing them would mean regenerating the
dataset, which changes every row and invalidates the counts documented
throughout the repository and the SRS, in the final sprint, to fix something
that moves no number. And it is not yet clear that it is wrong: a CARE intake
system plausibly does emit one row per intake batch rather than one per day,
in which case the grain statement is what needs correcting and not the data.

Recorded as OI-13 and reported as a warning by `check_integrity.py` so it
stays visible rather than being quietly accepted.

## SCRUM-287: missing and inconsistent values

| Condition | Count | Treatment |
|---|---|---|
| `students_served` not reported | 2 | Stored NULL, never 0 |
| `weight_lbs` NULL on Essentials rows | 199 | Not applicable, SNAP screening rows |
| `items_distributed` NULL on Essentials rows | 199 | Same |
| `meals_provided` populated | 151 | Food distribution rows only |
| `case_count` of zero | 1 | Loaded and flagged, meaning unconfirmed |
| Weight above 5,000 lbs | 1 | Loaded and flagged as an outlier |

A blank numeric field loads as NULL and never as zero. `SUM()` ignores NULL,
so a missing weight does not read as a site having distributed nothing. This
holds across all 880 rows.

**Finding: the documented academic-year figure does not reconcile.**
`data/mock/README.md` states that the complete 2025-2026 academic year records
19,650 visits. The database gives:

| Range | Students served |
|---|---|
| Fall 2025, Winter 2026, Spring 2026 | 19,083 |
| The four terms tagged academic year 2025-2026, including Summer | 20,990 |
| All rows, all five terms | 29,279 |

19,650 matches none of them. It is a stale figure from before the final
generator tuning and the two duplicate rejections. Corrected in the README to
20,990 for the academic year as `academic_semester` defines it, with the
three-term figure given alongside, since whether summer belongs to the
academic year is a reporting convention the sponsor should confirm.

Against the roughly 18,000 transactions per year the sponsor described, 20,990
is 17 percent high and 19,083 is 6 percent high. Both are the right order of
magnitude for mock data and neither needs regenerating.

## SCRUM-288: date formats and department categories

Both date conventions parse. The Essentials export is `MM/DD/YYYY` with one
row deliberately written `YYYY-MM-DD`, and the CARE export is the reverse.
Every one of the 882 rows parsed, and an unparseable date would have been
rejected to the log rather than loaded as NULL.

Service type casing normalizes correctly. Ten written forms across the two
exports reduce to seven stored values:

```
Basic Needs Referral, Case Management, Emergency Aid,
Food Distribution, Housing Support, Pantry Visit, SNAP Screening
```

`snap screening`, `Pantry visit` and `emergency aid` resolve to their
correctly cased forms rather than becoming separate types. SNAP keeps its
capitalization, which the generic title-casing would otherwise destroy.

All seven map onto the six documented `service_category` values, and no row
carries a category outside the known set.

## SCRUM-289: dashboard metrics against database results

The dashboard side of this needs Ahmad's build reading live data, which is not
finished. What can be fixed now is the reference, so the comparison is a
lookup rather than an argument about whose number is right.

**Headline figures, whole dataset**

| Metric | Value |
|---|---|
| Students served | 29,279 |
| Pounds distributed | 156,826.7 |
| Items distributed | 135,744 |
| Meals provided | 17,679 |
| Cases handled | 1,950 |
| Records | 880 |

**By service category**

| Category | Rows | Students |
|---|---|---|
| Food Assistance | 390 | 25,485 |
| Benefits Screening | 198 | 1,724 |
| Case Management | 106 | 787 |
| Emergency Assistance | 80 | 537 |
| Referral | 61 | 426 |
| Housing Assistance | 45 | 320 |

**By semester**

| Semester | Rows | Students |
|---|---|---|
| Fall 2025 | 242 | 10,221 |
| Winter 2026 | 40 | 354 |
| Spring 2026 | 237 | 8,508 |
| Summer 2026 | 127 | 1,907 |
| Fall 2026 | 234 | 8,289 |

**By site**

| Site | Rows |
|---|---|
| Commons Pop-Up | 214 |
| The Retriever Essentials Pantry | 205 |
| Library Pop-Up | 169 |
| Emergency Assistance | 119 |
| Retriever Care | 89 |
| Basic Needs Support | 84 |

Category and department totals both sum to the overall total, checked by
`check_integrity.py` rather than by hand, so a dashboard figure that disagrees
with these is a dashboard problem and not a data problem.

If the dashboard shows meals as 0 on any row where the database holds NULL,
that is the one difference to treat as a defect rather than a rounding
question. NULL means no meal service, not zero meals.

## SCRUM-290: remaining data inconsistencies

Nothing fixed, deliberately.

The thirteen defects in the mock data are planted and documented. They are the
only evidence that the cleaning logic works rather than merely existing:
remove the lowercase service type and nothing proves case-insensitive
matching, remove the duplicate pair and nothing proves the reject path.
`data/mock/README.md` says not to clean them up and that still holds.

The two items a reasonable person might call inconsistencies are the 9,999
pound weight and the zero-case record. Both load, both are flagged as
warnings, and both are sponsor questions rather than team decisions. They are
questions 5 and 4 in the sponsor message, OI-8 and OI-7.

The two genuine defects found this sprint, the unnormalized CARE site field
and the brittle alias matching, were in the code rather than the data. Both
are fixed and written up in `docs/site-alias-audit.md`.

## SCRUM-291: queries across different date ranges

`db/verify_queries.sql` runs the seven query set with literal dates, since
pgAdmin does not substitute `:param` placeholders.

| Range | Rows | Students |
|---|---|---|
| Single day, 2025-09-15 | 5 | 199 |
| Fall 2025 term | 242 | 10,221 |
| Across the term boundary, 2025-12-10 to 2026-01-10 | 33 | 1,035 |
| Whole dataset, 2025-01-01 to 2027-12-31 | 880 | 29,279 |
| A range with no data, all of 2024 | 0 | 0 |
| Start after end, 2026-06-01 to 2026-01-01 | 0 | 0 |

The empty-result case is the one worth stating explicitly, because it is what
the dashboard's no-data state in FR-3.5 depends on. The queries return no rows
rather than returning zeros, so the frontend can tell "no activity in this
range" apart from "activity totalling zero."

The semester preset resolver (Q6) was rewritten in Sprint 2 after the original
`UNION ALL` applied `ORDER BY` and `LIMIT` to the whole union instead of one
arm. Re-verified at four dates:

| Today | Current semester | Current academic year |
|---|---|---|
| 2026-11-27, inside Fall 2026 | Fall 2026 | 2026-2027 |
| 2026-12-28, winter break | Fall 2026 | 2026-2027 |
| 2026-05-25, days after Spring ends | Spring 2026 | 2025-2026 |
| 2027-06-01, past every seeded term | Fall 2026 | 2026-2027 |

Correct in all four. Inside a term it returns that term, between terms it
falls back to the most recently ended one.

**Finding: the semester table runs out on 2026-12-18.**

The last seeded term is Fall 2026. The fourth row above is the symptom: asked
for "this academic year" in June 2027 the resolver answers Fall 2026, because
Spring 2027 does not exist in the table. From 19 December the current-semester
preset stops advancing and the academic-year preset silently covers one term
instead of three.

Nothing is wrong with the query. The reference data needs extending, and the
term dates have to come from the registrar calendar rather than being guessed,
which is why this is not being seeded blind at the end of the sprint.

`check_integrity.py` now warns whenever the last seeded term ends inside the
next ninety days, so this surfaces with time to act rather than the first time
somebody notices the preset is wrong. It is warning as of today.
