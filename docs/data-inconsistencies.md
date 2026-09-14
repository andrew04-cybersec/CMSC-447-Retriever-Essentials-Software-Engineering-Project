# Data Inconsistencies & Common Fields

SCRUM-34. What the two departments record differently, what they record the same, and how each difference is resolved during import.

**Status:** based on the Sprint 1 mock dataset (131 Retriever Essentials rows, 76 Retriever Care rows). Real exports will almost certainly add more. Every finding below is reproducible by profiling the files in `data/mock/`.

---

## 1. Fields common to both departments

Only four concepts appear in both exports:

| Concept | Retriever Essentials | Retriever Care | Loads into |
|---|---|---|---|
| Date of service | `Date` | `date_of_service` | `event_date` |
| Where / program | `Location` | `program` | `site` |
| What was provided | `Service Type` | `case_type` | `service_type` |
| Students reached | `Unique Visitors` | `students_served` | `students_served` |

**`students_served` is the only quantitative metric both departments report.**
Everything else is department-specific: pounds and items for Essentials, cases and referral source for Care. Any single combined figure on the dashboard has to be built on this field, or on a count of service events.

---

## 2. Naming convention mismatch

Retriever Essentials uses `Title Case With Spaces`. Retriever Care uses `snake_case`. No field name is spelled identically across the two exports, including fields that mean the same thing.

**Resolved at import:** both are mapped onto the schema's snake_case column names. The mapping is explicit in `scripts/import_mock.py`, not inferred.

---

## 3. Date format mismatch

| | Convention | Deviations found |
|---|---|---|
| Retriever Essentials | `MM/DD/YYYY` | 1 row uses `2026-01-29` |
| Retriever Care | `YYYY-MM-DD` | 1 row uses `03/12/2026` |

Each file also contains at least one row that breaks its own convention, which is what a manual edit or partial re-export looks like in practice.

**Resolved at import:** dates are parsed against a list of accepted formats rather than one assumed format. Anything unparseable is rejected and logged.

---

## 4. Inconsistent casing within a single column

Both departments have casing variants of their own category values:

| Column | Distinct values present | Real distinct categories |
|---|---|---|
| `Service Type` (RE) | 5 | 3 |
| `case_type` (Care) | 5 | 4 |

Specifically: `snap screening` appears once alongside 37 `SNAP Screening`; `Pantry visit` once alongside 51 `Pantry Visit`; `emergency aid` once alongside 21 `Emergency Aid`.

Service types are matched case-insensitively and stored in a single normalized casing.

---

## 5. Site naming variants

`Location` contains four distinct values but only three real sites: `Commons Popup` (1 row) and `Commons Pop-Up` (43 rows) are the same place.

**Resolved at import:** an explicit alias table maps known variants onto a canonical name. Fuzzy matching was deliberately not used since a site being merged into the wrong one is worse than a variant showing up separately where a human can notice it.

---

## 6. Blank values, and what they mean

| Field | Blanks | Means |
|---|---|---|
| `Items Distributed` (RE) | 38 | Not applicable — every one is a SNAP Screening row |
| `Weight (lbs)` (RE) | 38 | Not applicable — same rows |
| `Unique Visitors` (RE) | 1 | Not reported |
| `students_served` (Care) | 1 | Not reported |
| `referral_source` (Care) | 4 | Referral path not recorded |

Two different meanings are hiding in "blank": **not applicable** (a screening has no weight) and **not reported** (someone left the field empty). The current schema cannot distinguish them. In practice it does not matter for aggregation, since both are excluded from `SUM()`, but it would matter if anyone ever wanted to measure reporting completeness.

**Resolved at import:** blanks load as `NULL`, never `0`. A missing weight
must not read as "this site distributed zero pounds."

---

## 7. Duplicate rows

One exact duplicate in each file. Both were caught and rejected during import; see `data/mock/import_rejects.csv`.

A duplicate is defined as matching on department, date, site, service type, **and every reported count**. Repeat activity on the same day at the same site differs in at least one count, so this test does not discard real data if anything.

**Limitation:** deduplication happens within a single import run. Re-running the importer without `--truncate` would load the same rows again which is documented in the script.

---

## 8. Suspect values

**Weight outlier.** `Weight (lbs)` has a median of 148 and a 95th percentile of 806, but a maximum of 9999. That value is over 12× the 95th percentile and is almost certainly a data-entry error.

**Zero-case row.** One Care row has `num_cases = 0`. Unclear whether this represents a real zero-activity day, a cancelled case, or an export artifact. Loaded as-is.

**`students_served` exceeds `num_cases` in 14 rows.** This is expected since one case can involve more than one student and it shows the two fields are not interchangeable and must not be summed together.

---

## 9. Coverage differences

| | Date range | Distinct days reported | Months with data |
|---|---|---|---|
| Retriever Essentials | 2025-09-01 – 2026-08-25 | 105 | 12 |
| Retriever Care | 2025-09-01 – 2026-07-30 | 68 | 11 |

Only 41 days have activity from both departments.

**Implication for the dashboard:** a narrow date range may return data from one department and nothing from the other. The frontend needs to distinguish "no data reported" from "zero activity" otherwise a month where Care didnt export will show up as "Care helped nobody" sorta thing.

---

## 10. Cross-department double counting

`referral_source` in the Care export includes `Retriever Essentials` as a value, meaning the two departments already refer students to one another.

A student referred from the pantry to the Care team would plausibly be counted by both, so **summing `students_served` across departments may overstate the number of distinct students helped.**

This cannot be resolved from the data and it depends on how each department counts, which only they can answer. Until it is answered, any combined figure should be labelled as total services or total interactions rather than as a count of students.

Open question for the stakeholder.

---

## Summary of resolutions

| Issue | Handled where | How |
|---|---|---|
| Field naming | import | explicit per-source mapping |
| Date formats | import | multi-format parsing, reject on failure |
| Category casing | import | case-insensitive match, normalized storage |
| Site variants | import | explicit alias table |
| Blank vs zero | import | blanks → `NULL` |
| Duplicates | import | full-row match, rejected and logged |
| Cross-dept comparison | schema | `service_category` rollup column |
| Weight outlier | flagged | loaded, needs stakeholder confirmation |
| Zero-case row | flagged | loaded, needs stakeholder confirmation |
| Coverage gaps | unresolved | frontend must distinguish no-data from zero |
| Double counting | unresolved | needs stakeholder answer |
