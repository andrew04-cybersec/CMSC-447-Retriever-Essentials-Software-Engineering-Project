# Mock Data: Sprint 1 (SCRUM-32)

Placeholder data until the stakeholder provides the real data. Structure is based
on the stakeholder meeting notes, not on a real export, so field names will need
revisiting when real data arrives.

Two files, one per source system, matching the two systems that were named in the
requirements: Pantrysoft (Retriever Essentials) and the Retriever Care intake
system.

- `retriever_essentials_pantrysoft_export.csv` — 131 rows
- `retriever_care_export.csv` — 76 rows
- Date coverage: 2025-09-01 through 2026-08-31 (two full semesters plus summer)

## Grain

One row = one day, one location/program, one service or case type, with counts.

This is the key modeling decision made, it is deliberately *NOT* one row per student
visit, because the data we are promised is de-identified and de-aggregated.
If the real exports turn out to be student-level, the schema can be changed.

## Fields: Retriever Essentials (Pantrysoft)

| Field | Format | Notes |
|---|---|---|
| Date | MM/DD/YYYY | |
| Location | text | pantry or pop-up site |
| Service Type | text | Pantry Visit, Food Distribution, SNAP Screening |
| Unique Visitors | integer | students served that day at that location |
| Items Distributed | integer | blank for SNAP screenings |
| Weight (lbs) | decimal | blank for SNAP screenings |

## Fields: Retriever Care

| Field | Format | Notes |
|---|---|---|
| date_of_service | YYYY-MM-DD | |
| program | text | |
| case_type | text | Case Management, Emergency Aid, Basic Needs Referral, Housing Support |
| num_cases | integer | |
| students_served | integer | can exceed num_cases (one case, multiple students) |
| referral_source | text | sometimes blank |

## Known inconsistencies (planted on purpose)

These are here so the cleaning and standardization work has something to
handle. Every one of them is a pattern that shows up in actual departmental
exports (possibly).

1. **Date formats differ between systems:** MM/DD/YYYY vs YYYY-MM-DD.
2. **One row in each file breaks its own file's date format**, mimicking a
   manual edit or a partial re-export.
3. **Column naming conventions differ:** Title Case With Spaces vs snake_case.
4. **Same concept, different name:** `Unique Visitors` vs `students_served`.
5. **Inconsistent category casing:** "SNAP Screening" vs "snap screening",
   "Emergency Aid" vs "emergency aid".
6. **Location naming variant:** "Commons Pop-Up" vs "Commons Popup".
7. **Missing values** in several count and weight fields.
8. **One exact duplicate row in each file.**
9. **One weight outlier** (9999 lbs) that is almost certainly a data-entry error.
10. **A zero-case row** in the Care file — unclear whether real or an artifact.

## Open questions for the stakeholder

- Is a "visit" counted per student per day, or per transaction?
- Does Retriever Care's `students_served` double-count students seen in
  multiple case types on the same day?
- Should SNAP screenings count toward the same totals as food distribution,
  or be reported separately?
- Is pounds distributed the metric leadership actually wants, or is it
  visits/students served?
