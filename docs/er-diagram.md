# Entity Relationship Diagram

SCRUM-298. The full database as it stands at the end of Sprint 3, covering the
Sprint 1 core, the Sprint 2 additions and the access control layer.

A rendered copy is at `docs/er-diagram.png` for use in the SRS and in slides.
The source below renders directly on GitHub, so the two stay in step as long
as both are updated together.

```mermaid
erDiagram
    DEPARTMENT ||--o{ SERVICE_EVENT : "reports"
    ACADEMIC_SEMESTER ||..o{ SERVICE_EVENT : "date range contains"
    USER_ROLE ||--o{ USER_ACCOUNT : "grants"
    USER_ACCOUNT ||--o{ AUDIT_LOG : "performs"
    DEPARTMENT ||--o{ USER_ACCOUNT : "scopes"

    DEPARTMENT {
        serial id PK
        text name UK "Retriever Essentials"
        text source_system "Pantrysoft"
    }

    SERVICE_EVENT {
        serial id PK
        integer department_id FK
        date event_date "grain: one day"
        text site "location or program"
        text service_type "department wording"
        text service_category "cross-dept rollup"
        integer students_served "nullable, NULL not 0"
        integer items_distributed "Essentials only"
        numeric weight_lbs "Essentials only"
        integer meals_provided "Essentials food rows only"
        integer case_count "CARE only"
        text referral_source "CARE only"
        text source_file "provenance"
        timestamp loaded_at "provenance"
    }

    ACADEMIC_SEMESTER {
        serial id PK
        text semester_name UK "Fall 2026"
        text term_type "Fall Winter Spring Summer"
        text academic_year "2026-2027"
        date start_date
        date end_date
    }

    USER_ROLE {
        serial id PK
        text role_key UK "executive_viewer"
        text role_title
        text description
        boolean can_view_dashboard
        boolean can_view_all_depts
        boolean can_upload_data
        boolean can_view_imports
        boolean can_view_audit_log
        boolean can_export_reports
        boolean can_manage_users
        boolean can_manage_reference
    }

    USER_ACCOUNT {
        serial id PK
        text username UK "staff account"
        text display_name
        integer role_id FK
        integer department_id FK "NULL if unscoped"
        boolean is_active
        timestamp created_at
        timestamp last_active_at
    }

    AUDIT_LOG {
        bigserial id PK
        timestamp log_timestamp
        integer user_id FK "NULL on failed sign-in"
        text username_tried
        text action_type
        text resource
        text outcome "allowed denied error"
        text details
    }
```

## Reading the diagram

Six tables in two groups that do not touch each other except through
`department`.

**The measurement side** is `department`, `service_event` and
`academic_semester`. This is everything the dashboard reads.

**The access side** is `user_role`, `user_account` and `audit_log`. This is
who is allowed to read it and what they did.

`department` is the only table in both groups, because a department staff
account is scoped to one department's records.

## Why `academic_semester` has a dashed line

Every other relationship on the diagram is a foreign key. This one is not.

A `service_event` row belongs to a semester because its `event_date` falls
between that semester's `start_date` and `end_date`, which is a range join
rather than a stored reference. Nothing in `service_event` points at
`academic_semester`.

That is deliberate. Storing a `semester_id` on every service event would mean
the term a record belongs to is fixed at import time, so correcting a term
boundary afterwards would need a backfill across the whole table. With a range
join, correcting a date in `academic_semester` corrects every figure derived
from it immediately. The cost is that the join is slightly more expensive,
which `idx_academic_semester_range` and `idx_service_event_date` cover.

## Why capabilities are columns on `user_role`

A normalized design would put capabilities in their own table with a join
table linking roles to them. At four roles and eight capabilities that
indirection buys nothing: the entire permission model fits in one `SELECT *`
and is readable by anyone on the team without a mental join.

This is worth revisiting if capabilities outgrow a screen, or if permissions
ever need to be granted to an individual account rather than to a role.

## Where the measures live

All four measures sit on `service_event` rather than in a separate measures
table, and three of the four are populated by only one department:

| Measure | Populated by | NULL means |
|---|---|---|
| `students_served` | both | not reported |
| `items_distributed` | Essentials | not applicable |
| `weight_lbs` | Essentials | not applicable |
| `meals_provided` | Essentials, food distribution rows only | no meal service, not zero meals |
| `case_count` | CARE | not applicable |

The reasoning for one wide table over per-department tables is in
`docs/schema-design.md`. The short version is that separate tables would put a
UNION in every dashboard query and would make adding a third department a
rewrite of all of them.

## Grain

One `service_event` row is one department, one site, one service type, one
day. A daily aggregate, never a student-level record.

This is the single most important thing on the diagram. There is no column
anywhere in it where a student identifier could be stored, which is what makes
the no-PII requirement a property of the structure rather than a rule someone
has to remember to follow. See BR-1 and BR-5 in the SRS.
