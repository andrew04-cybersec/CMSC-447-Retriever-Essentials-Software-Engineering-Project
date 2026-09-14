# Data Dictionary

SCRUM-33. Field-level reference for both source systems and for the centralized `service_event` table they load into.

**Status:** built with the Sprint 1 mock dataset in mind since we dont have the real exports as of now.
The mock data was constructed to match the field structure described in the stakeholder meeting. If anything needs to be changed later on, it can be done.

Counts and value sets below come from profiling the mock files directly:
131 Retriever Essentials rows, 76 Retriever Care rows.
---

## Source 1: Retriever Essentials (Pantrysoft export)

Naming convention: Title Case With Spaces. 131 rows.

| Field | Type | Meaning | Format / values | Blanks | Example |
|---|---|---|---|---|---|
| `Date` | date | Day the service was provided | `MM/DD/YYYY` (one row deviates to `YYYY-MM-DD`) | 0 | `09/01/2025` |
| `Location` | text | Pantry site or pop-up where service occurred | The Retriever Essentials Pantry, Commons Pop-Up, Library Pop-Up | 0 | `Library Pop-Up` |
| `Service Type` | text | What service was provided | Pantry Visit, Food Distribution, SNAP Screening | 0 | `SNAP Screening` |
| `Unique Visitors` | integer | Students served that day at that site for that service | 1–90 | 1 | `27` |
| `Items Distributed` | integer | Count of individual items given out | 12–810; blank for SNAP screenings | 38 | `42` |
| `Weight (lbs)` | decimal | Total weight of food distributed | 11–9999; blank for SNAP screenings | 38 | `45.5` |

**Notes**

- `Items Distributed` and `Weight (lbs)` are blank on every SNAP Screening row. Screenings are a benefits service, not a food distribution, so there is nothing to weigh. Blank here means *not applicable*, not zero.
- The 9999 value in `Weight (lbs)` is a data-entry error. It doesnt mean its invalid but it will be flagged in SCRUM-34
- Four distinct `Location` values appear, but only three sites exist: "Commons Popup" and "Commons Pop-Up" are the same place.
- Five distinct `Service Type` values appear, but only three types: casing is inconsistent.

---

## Source 2: Retriever Care (intake system export)

Naming convention: snake_case. 76 rows.

| Field | Type | Meaning | Format / values | Blanks | Example |
|---|---|---|---|---|---|
| `date_of_service` | date | Day the service was provided | `YYYY-MM-DD` (one row deviates to `MM/DD/YYYY`) | 0 | `2025-09-01` |
| `program` | text | Program under which the case was handled | Retriever Care, Basic Needs Support, Emergency Assistance | 0 | `Emergency Assistance` |
| `case_type` | text | Category of case | Case Management, Emergency Aid, Basic Needs Referral, Housing Support | 0 | `Case Management` |
| `num_cases` | integer | Cases opened or handled that day | 0–12 | 0 | `5` |
| `students_served` | integer | Students involved across those cases | 1–13 | 1 | `5` |
| `referral_source` | text | Who referred the student | Self, Faculty, Dean of Students, Retriever Essentials | 4 | `Faculty` |

**Notes**

- `students_served` can exceed `num_cases`: one case may involve more than one student but they are not interchangeable.
- One row has `num_cases = 0`. Unclear whether this represents a real zero-activity day or an export artifact, could be a good question for the stakeholder.
- Blank `referral_source` means the referral path was not recorded, not that there was no referral.
- `referral_source` includes "Retriever Essentials", meaning the two departments already refer students to each other.

---

## Fields common to both sources

| Concept | Retriever Essentials | Retriever Care | Target column |
|---|---|---|---|
| Date of service | `Date` | `date_of_service` | `event_date` |
| Where / under what program | `Location` | `program` | `site` |
| What was provided | `Service Type` | `case_type` | `service_type` |
| Students reached | `Unique Visitors` | `students_served` | `students_served` |

`students_served` is the only quantitative metric both departments report, which makes it the only field that can produce a single combined number without further assumptions.

---

## Target: `service_event` table

Grain: one row per department, per site, per service type, per **day**. A daily aggregate, never a student-level record. No PII by construction.

| Column | Type | Null? | Meaning | Source |
|---|---|---|---|---|
| `id` | serial | no | Surrogate primary key | generated |
| `department_id` | integer | no | FK to `department` | assigned at import |
| `event_date` | date | no | Day of service | both sources |
| `site` | text | yes | Location or program name | `Location` / `program` |
| `service_type` | text | no | Department's own term, casing normalized | `Service Type` / `case_type` |
| `service_category` | text | no | Normalized cross-department rollup | derived at import |
| `students_served` | integer | yes | Students reached | `Unique Visitors` / `students_served` |
| `items_distributed` | integer | yes | Items given out — Essentials only | `Items Distributed` |
| `weight_lbs` | numeric(10,1) | yes | Pounds distributed — Essentials only | `Weight (lbs)` |
| `case_count` | integer | yes | Cases handled — Care only | `num_cases` |
| `referral_source` | text | yes | Referral path — Care only | `referral_source` |
| `source_file` | text | yes | Filename the row was loaded from | assigned at import |
| `loaded_at` | timestamp | yes | When the row was imported | defaults to now |

### `department` table

| Column | Type | Meaning |
|---|---|---|
| `id` | serial | Primary key |
| `name` | text | Department name, unique |
| `source_system` | text | System the data was exported from |

Current rows: `Retriever Essentials` / Pantrysoft, `Retriever Care` / Care Intake System.

---

## `service_category` mapping

`service_type` preserves each department's own wording.
`service_category` normalizes across departments so a single combined figure is possible.
This mapping is the team's proposal and **needs stakeholder confirmation**.

| Source value | `service_category` |
|---|---|
| Pantry Visit | Food Assistance |
| Food Distribution | Food Assistance |
| SNAP Screening | Benefits Screening |
| Case Management | Case Management |
| Emergency Aid | Emergency Assistance |
| Basic Needs Referral | Referral |
| Housing Support | Housing Assistance |

---

## Null handling

A blank numeric field loads as `NULL`, not `0`. The two mean different things: `NULL` is "not reported" or "not applicable," `0` is "reported, and the value was zero." `SUM()` ignores `NULL`, so a missing weight does not read as a site having distributed nothing.

That also means department-specific columns are `NULL` for the other department by design. `weight_lbs` is always `NULL` for Retriever Care rows and `case_count` is always `NULL` for Retriever Essentials rows. Anything consuming these columns including the dashboard has to handle that.s