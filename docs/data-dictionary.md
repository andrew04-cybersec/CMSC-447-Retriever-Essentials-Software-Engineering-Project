# Data Dictionary

SCRUM-33, revised under SCRUM-284 and SCRUM-293. Field-level reference for both source systems and for the centralized `service_event` table they load into, plus the reference and access control tables added in Sprint 2.

**Status:** built with the Sprint 1 mock dataset in mind since we dont have the real exports as of now.
The mock data was constructed to match the field structure described in the stakeholder meeting. If anything needs to be changed later on, it can be done.

Counts and value sets below come from profiling the mock files directly:
589 Retriever Essentials rows, 293 Retriever Care rows. These replace the Sprint 1 figures of 131 and 76, since the dataset was expanded under SCRUM-82 to cover four academic terms instead of one.

---

## Source 1: Retriever Essentials (Pantrysoft export)

Naming convention: Title Case With Spaces. 589 rows.

| Field | Type | Meaning | Format / values | Blanks | Example |
|---|---|---|---|---|---|
| `Date` | date | Day the service was provided | `MM/DD/YYYY` (one row deviates to `YYYY-MM-DD`) | 0 | `09/01/2025` |
| `Location` | text | Pantry site or pop-up where service occurred | The Retriever Essentials Pantry, Commons Pop-Up, Library Pop-Up | 0 | `Library Pop-Up` |
| `Service Type` | text | What service was provided | Pantry Visit, Food Distribution, SNAP Screening | 0 | `SNAP Screening` |
| `Unique Visitors` | integer | Students served that day at that site for that service | 1–179 | 1 | `27` |
| `Items Distributed` | integer | Count of individual items given out | 8–1602; blank for SNAP screenings | 199 | `42` |
| `Weight (lbs)` | decimal | Total weight of food distributed | 7.9–9999; blank for SNAP screenings | 199 | `45.5` |
| `Meals Provided` | integer | Packaged meal kits handed out | 9–340; populated on food distribution rows only | 438 | `154` |

**Notes**

- `Items Distributed` and `Weight (lbs)` are blank on every SNAP Screening row. Screenings are a benefits service, not a food distribution, so there is nothing to weigh. Blank here means *not applicable*, not zero.
- The 9999 value in `Weight (lbs)` is a data-entry error. It doesnt mean its invalid but it will be flagged in SCRUM-34
- Four distinct `Location` values appear, but only three sites exist: "Commons Popup" and "Commons Pop-Up" are the same place.
- Five distinct `Service Type` values appear, but only three types: casing is inconsistent.
- `Meals Provided` was added in Sprint 2 under SCRUM-81 to back the meals metric in SCRUM-63. It is populated on 151 of the 589 rows, all of them food distributions. It is deliberately not correlated with `Items Distributed`: meals are a separate program and not a conversion of grocery items. Pending sponsor confirmation that the departments track this at all.

---

## Source 2: Retriever Care (intake system export)

Naming convention: snake_case. 293 rows.

| Field | Type | Meaning | Format / values | Blanks | Example |
|---|---|---|---|---|---|
| `date_of_service` | date | Day the service was provided | `YYYY-MM-DD` (one row deviates to `MM/DD/YYYY`) | 0 | `2025-09-01` |
| `program` | text | Program under which the case was handled | Retriever Care, Basic Needs Support, Emergency Assistance | 0 | `Emergency Assistance` |
| `case_type` | text | Category of case | Case Management, Emergency Aid, Basic Needs Referral, Housing Support | 0 | `Case Management` |
| `num_cases` | integer | Cases opened or handled that day | 0–16 | 0 | `5` |
| `students_served` | integer | Students involved across those cases | 1–19 | 1 | `5` |
| `referral_source` | text | Who referred the student | Self, Faculty, Dean of Students, Retriever Essentials | 60 | `Faculty` |

**Notes**

- `students_served` can exceed `num_cases`: one case may involve more than one student but they are not interchangeable.
- One row has `num_cases = 0`. Unclear whether this represents a real zero-activity day or an export artifact, could be a good question for the stakeholder.
- Blank `referral_source` means the referral path was not recorded, not that there was no referral.
- `referral_source` includes "Retriever Essentials", meaning the two departments already refer students to each other.
- Seven combinations of date, program and case type carry two rows each, reporting different counts. These are not duplicates. Whether the intake system genuinely emits more than one row per day is OI-13, written up in `docs/data-validation-findings.md`.

---

## Fields common to both sources

| Concept | Retriever Essentials | Retriever Care | Target column |
|---|---|---|---|
| Date of service | `Date` | `date_of_service` | `event_date` |
| Where / under what program | `Location` | `program` | `site` |
| What was provided | `Service Type` | `case_type` | `service_type` |
| Students reached | `Unique Visitors` | `students_served` | `students_served` |

`students_served` is the only quantitative metric both departments report, which makes it the only field that can produce a single combined number without further assumptions.

Note that `site` carries a physical location for Retriever Essentials and a program name for Retriever Care, and both are stored in the same column. See `docs/site-alias-audit.md` and OI-14.

---

## Target: `service_event` table

Grain: one row per department, per site, per service type, per **day**. A daily aggregate, never a student-level record. No PII by construction.

| Column | Type | Null? | Meaning | Source |
|---|---|---|---|---|
| `id` | serial | no | Surrogate primary key | generated |
| `department_id` | integer | no | FK to `department` | assigned at import |
| `event_date` | date | no | Day of service | both sources |
| `site` | text | yes | Location or program name, alias-resolved | `Location` / `program` |
| `service_type` | text | no | Department's own term, casing normalized | `Service Type` / `case_type` |
| `service_category` | text | no | Normalized cross-department rollup | derived at import |
| `students_served` | integer | yes | Students reached | `Unique Visitors` / `students_served` |
| `items_distributed` | integer | yes | Items given out, Essentials only | `Items Distributed` |
| `weight_lbs` | numeric(10,1) | yes | Pounds distributed, Essentials only | `Weight (lbs)` |
| `meals_provided` | integer | yes | Packaged meal kits, Essentials food distribution rows only | `Meals Provided` |
| `case_count` | integer | yes | Cases handled, Care only | `num_cases` |
| `referral_source` | text | yes | Referral path, Care only | `referral_source` |
| `source_file` | text | yes | Filename the row was loaded from | assigned at import |
| `loaded_at` | timestamp | yes | When the row was imported | defaults to now |

`meals_provided` was added by `db/migrations/002_add_meals_provided.sql`. NULL on it means the service did not involve meal provision, which is not the same as a reported zero. Anything displaying it has to distinguish the two.

### `department` table

| Column | Type | Meaning |
|---|---|---|
| `id` | serial | Primary key |
| `name` | text | Department name, unique |
| `source_system` | text | System the data was exported from |

Current rows: `Retriever Essentials` / Pantrysoft, `Retriever Care` / Care Intake System.

---

## Reference data: `academic_semester`

Added by `db/migrations/003_add_academic_semester.sql` under SCRUM-86. Holds term boundaries so the "this semester" and "this academic year" presets in FR-4.3 are a lookup instead of date arithmetic hardcoded in the frontend. Adding a new term is one INSERT rather than a code change.

| Column | Type | Null? | Meaning | Example |
|---|---|---|---|---|
| `id` | serial | no | Primary key | generated |
| `semester_name` | text | no | Display name, unique | `Fall 2026` |
| `term_type` | text | no | Which kind of term | Fall, Winter, Spring, Summer |
| `academic_year` | text | no | Year the term belongs to | `2026-2027` |
| `start_date` | date | no | First day of term | `2026-08-26` |
| `end_date` | date | no | Last day of term | `2026-12-18` |

Seeded with Fall 2025, Winter 2026, Spring 2026, Summer 2026 and Fall 2026.

No column in `service_event` points at this table. A service event belongs to a term because its `event_date` falls inside that term's range, which is a range join rather than a stored key. That way correcting a term boundary corrects every figure derived from it immediately instead of needing a backfill across the whole table.

Dates are approximate UMBC term dates and should be confirmed against the registrar calendar before production use. The table currently runs out on 2026-12-18, which `check_integrity.py` warns about.

---

## Access control: `user_role`, `user_account`, `audit_log`

Added by `db/migrations/004_add_access_control.sql` under SCRUM-92. Tables and seed data only, no authentication logic, so Sprint 3 wires up an existing model rather than designing one under time pressure. The authorization matrix these implement is in `docs/role-permission-model.md`.

None of these tables hold student data. Usernames are staff accounts.

### `user_role`

| Column | Type | Null? | Meaning |
|---|---|---|---|
| `id` | serial | no | Primary key |
| `role_key` | text | no | Machine name, unique. `executive_viewer` |
| `role_title` | text | no | Display name. `Executive Viewer` |
| `description` | text | yes | Who holds this role |
| `can_view_dashboard` | boolean | no | Read dashboard figures |
| `can_view_all_depts` | boolean | no | See every department rather than one |
| `can_upload_data` | boolean | no | Submit a departmental export |
| `can_view_imports` | boolean | no | See import results and rejected rows |
| `can_view_audit_log` | boolean | no | Read the access log |
| `can_export_reports` | boolean | no | Download a report |
| `can_manage_users` | boolean | no | Create and deactivate accounts |
| `can_manage_reference` | boolean | no | Edit reference data such as term dates |

Capabilities are columns rather than a separate permission table. At four roles and eight capabilities the whole model fits in one `SELECT *`, and a join table would add indirection without adding anything.

Four roles seeded: `executive_viewer`, `department_staff`, `auditor`, `administrator`.

### `user_account`

| Column | Type | Null? | Meaning |
|---|---|---|---|
| `id` | serial | no | Primary key |
| `username` | text | no | Staff login, unique |
| `display_name` | text | no | Name shown in the interface |
| `role_id` | integer | no | FK to `user_role` |
| `department_id` | integer | yes | FK to `department`. NULL for roles not scoped to one department |
| `is_active` | boolean | no | Deactivated accounts are kept rather than deleted, so the audit log keeps its references |
| `created_at` | timestamp | no | Defaults to now |
| `last_active_at` | timestamp | yes | Updated on sign-in |

`department_id` is required in practice for `department_staff`, since it is what filters their view to their own department's records. `check_integrity.py` fails on a `department_staff` account without one.

### `audit_log`

| Column | Type | Null? | Meaning |
|---|---|---|---|
| `id` | bigserial | no | Primary key |
| `log_timestamp` | timestamp | no | When it happened, defaults to now |
| `user_id` | integer | yes | FK to `user_account`. NULL on a failed sign-in, where no user is established yet |
| `username_tried` | text | yes | What was typed, for failed sign-ins |
| `action_type` | text | no | What was attempted |
| `resource` | text | yes | What it was attempted against |
| `outcome` | text | no | `allowed`, `denied` or `error` |
| `details` | text | yes | Free text context |

Denials are recorded as well as successes. A denied request is the more interesting event to a compliance reviewer, and a log that only records what succeeded cannot answer the question an audit actually asks.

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

## Site alias resolution

Site names are resolved at import against `SITE_ALIASES` in `scripts/import_mock.py`, so the same place written two ways counts as one site (FR-1.5). Matching ignores case, punctuation and spacing, which means `Commons Pop-Up`, `Commons Popup` and `COMMONS POP UP` all resolve to `Commons Pop-Up`.

An unrecognized site is stored as reported rather than dropped, since a new pop-up location is a legitimate thing to find in an export. `check_integrity.py` then fails on it, so a new site is added deliberately instead of appearing by accident.

Canonical values: The Retriever Essentials Pantry, Commons Pop-Up, Library Pop-Up, Retriever Care, Basic Needs Support, Emergency Assistance.

---

## Null handling

A blank numeric field loads as `NULL`, not `0`. The two mean different things: `NULL` is "not reported" or "not applicable," `0` is "reported, and the value was zero." `SUM()` ignores `NULL`, so a missing weight does not read as a site having distributed nothing.

That also means department-specific columns are `NULL` for the other department by design. `weight_lbs` is always `NULL` for Retriever Care rows and `case_count` is always `NULL` for Retriever Essentials rows. Anything consuming these columns including the dashboard has to handle that.
