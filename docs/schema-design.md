# Provisional Schema: Basic Needs Impact Dashboard

Status: **proposal**, for discussion in SCRUM-12. Not final.
Ticket: SCRUM-36. Files: `schema.sql`, `queries.sql`.

Verified by loading the Sprint 1 mock data: 205 of 207 rows loaded, 2 duplicates rejected, all four dashboard queries return correct results.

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

## Open questions for SCRUM-12

1. Does `students_served` double-count a student seen in two service types
   on the same day? If so, headline totals overstate reach and we need to
   say so on the dashboard.
2. Should SNAP screenings roll into the same headline number as food
   distribution, or be reported separately?
3. Is pounds distributed the metric leadership wants, or is it students
   served? They trend differently.
4. Confirm the `service_category` mapping above with the stakeholder.
5. Do we need to store anything at finer than daily grain?
