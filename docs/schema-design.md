# Provisional Schema: Basic Needs Impact Dashboard

Status: **in use**, revised under SCRUM-298. The Sprint 1 proposal below was accepted in SCRUM-12 and has been extended twice since.
Tickets: SCRUM-36, SCRUM-81, SCRUM-86, SCRUM-92, SCRUM-298.
Files: `schema.sql`, `queries.sql`, `migrations/002`, `003`, `004`.

Verified by loading the Sprint 1 mock data: 205 of 207 rows loaded, 2 duplicates rejected, all four dashboard queries return correct results.

Re-verified against the expanded Sprint 2 dataset: 880 of 882 rows loaded, the same 2 duplicates rejected, all seven queries correct, 25 integrity checks passing. See `docs/data-validation-findings.md`.

**The current diagram is in `docs/er-diagram.md`**, which renders on GitHub, with a copy at `docs/er-diagram.png` for the SRS and slides. Six tables: the three described below plus `academic_semester`, `user_role`, `user_account` and `audit_log`.

## Grain

**One row = one department, one site, one service type, one day.**

A daily aggregate, not a student-level record. This follows from the stakeholder saying the data will be de-identified and de-aggregated, and it means no PII can enter the system by construction rather than by policy.

## Two tables

**`department`:** one row per contributing department, with its source
system. Adding a third department is one INSERT, no schema change.

**`service_event`** — everything else. Shared columns every department
reports (`event_date`, `service_type`, `students_served`) plus
department-specific columns that are NULL where they don't apply:
`items_distributed` and `weight_lbs` for Retriever Essentials, `case_count`
and `referral_source` for Retriever Care.

## Why one table instead of per-department tables

Requirement 1 is to centralize the data. Separate tables per department would mean every dashboard query is a UNION, and adding a third department would mean rewriting every query in the project: which is the spreadsheet problem with extra steps in my opinion.

The nullable-column approach trades some relational purity for queries that are four lines long and readable by anyone on the team. At two departments and one semester, that is the right trade. If this grew to five or six departments, splitting the department-specific columns into detail tables would be worth the added joins.

## `service_category:` the column that makes "collective impact" work

`service_type` holds what the department actually calls it: "Pantry Visit", "Emergency Aid", "SNAP Screening". Useful, but not comparable across departments.

`service_category` is a normalized rollup assigned at import:

| Source service type | service_category |
|---|---|
| Pantry Visit, Food Distribution | Food Assistance |
| SNAP Screening | Benefits Screening |
| Case Management | Case Management |
| Emergency Aid | Emergency Assistance |
| Basic Needs Referral | Referral |
| Housing Support | Housing Assistance |

Without this, there is no way to answer "how many students did the university help this semester" across departments which is the whole point of the project. This mapping needs stakeholder confirmation for sure.

## Indexes

`event_date` is indexed on its own and in combination with `department_id` and `service_category`, because every dashboard query filters on a date range first.

## Data quality handling at import

Dedupe on (department, date, site, service type, value) caught both planted
duplicates in the mock data. Dates parsed against both MM/DD/YYYY and
YYYY-MM-DD, since the two source systems disagree and each file has at least
one row breaking its own convention. Service types matched case-insensitively.
Blank numeric fields load as NULL rather than 0 "not reported" and "zero"
are different, and SUM ignores NULL.

Unparseable rows are rejected and logged, never silently dropped.

## What was added after Sprint 1

Three migrations, each with its reasoning written into the file itself.

**`002_add_meals_provided.sql`** added `meals_provided` to `service_event`.
SCRUM-63 asked the dashboard to display meals distributed and there was no
field holding it, which went unnoticed for three weeks because the ticket sat
in a different track from the schema. It is a reported measure and not derived
from `items_distributed`: a conversion ratio between grocery items and meals
would be a number the team invented, and once it is on a dashboard nobody
remembers it was invented.

Nullable on purpose. NULL means the service did not involve meal provision,
which is not the same as a reported zero.

**`003_add_academic_semester.sql`** added term boundaries as reference data.
The alternative was hardcoding date arithmetic in the frontend, which makes
every term rollover a code change in someone else's file. Holding them as data
makes a new term one INSERT.

No foreign key joins it to `service_event`. The relationship is a range join on
`event_date`, so correcting a term boundary corrects every figure derived from
it immediately instead of needing a backfill.

**`004_add_access_control.sql`** added `user_role`, `user_account` and
`audit_log`. Tables and seed data only, no authentication logic, so that the
Sprint 3 security work is wiring up an existing model rather than designing
one under time pressure.

Capabilities are columns on `user_role` rather than a separate permission
table. At four roles and eight capabilities the whole model fits in one
`SELECT *`, and a join table would add indirection without adding anything.
Worth revisiting if capabilities outgrow a screen, or if a permission ever
needs granting to an individual account rather than to a role.

The audit log records denials as well as successes, because a denied request
is the more interesting event to a compliance reviewer.

## Where the stated grain does not quite hold

The grain above says one row per department, site, service type and day. Seven
combinations in the CARE data carry two rows each, reporting different counts.

They are not duplicates and no total is affected, since every query
aggregates. Either the intake system genuinely emits one row per intake batch,
in which case the grain statement is what needs correcting, or the mock
generator is producing something the real system would not. That cannot be
settled without a real export, so it is recorded as OI-13 and reported as a
warning rather than quietly collapsed.

There is deliberately no unique constraint on the grain key. Adding one would
reject those rows at import and lose real service data to enforce a rule we
are not yet sure is correct.

## Open questions from SCRUM-12, and where they went

1. Does `students_served` double-count a student seen in two service types
   on the same day? If so, headline totals overstate reach and we need to
   say so on the dashboard. **Still open, OI-2, question 1 to the sponsor.**
2. Should SNAP screenings roll into the same headline number as food
   distribution, or be reported separately? **Resolved by `service_category`:
   screenings roll up as Benefits Screening, separately from Food Assistance.**
3. Is pounds distributed the metric leadership wants, or is it students
   served? They trend differently. **Still open, OI-3, question 2 to the
   sponsor.**
4. Confirm the `service_category` mapping above with the stakeholder. **Still
   open, OI-4.**
5. Do we need to store anything at finer than daily grain? **Resolved: no.
   Daily is what makes the no-PII guarantee structural, and nothing in the
   requirements needs finer.**
