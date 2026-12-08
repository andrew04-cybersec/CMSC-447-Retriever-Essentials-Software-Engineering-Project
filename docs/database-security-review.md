# Database Security and Privacy Review

SCRUM-293 through SCRUM-297, under SCRUM-315. End-of-project review of what
the database stores, who can reach it and what protects student privacy.

Builds on `docs/role-permission-model.md`, which specifies the authorization
design, and `docs/pii-response-verification.md`, which verified that nothing
in an API response matches a PII pattern. This document reviews the stored
schema itself and consolidates the measures in one place for the SRS.

## SCRUM-293: every stored field, reviewed

51 columns across six tables. Each was checked against one question: does
this need to exist, and could it carry something about an identifiable
student?

**`service_event`, 14 columns.** No column can hold a student identifier,
because the grain is a daily aggregate. `event_date`, `site`, `service_type`
and `service_category` describe a service, not a person. The five measures are
counts. `source_file` and `loaded_at` are provenance. `department_id` is a
foreign key.

One column deserves attention. `referral_source` is the only free-text field
in the table that a department fills in rather than the import deriving. It
currently holds four values, all of them roles or departments:

```
Dean of Students, Faculty, Retriever Essentials, Self
```

None identifies a person. The risk is not what is there, it is that a real
export could put a staff member's name or a student's name in that field, and
nothing in the schema would stop it. The PII value check covers this column
specifically, which is the control that matters.

**`department`, 3 columns.** Organizational, no personal data.

**`academic_semester`, 6 columns.** Calendar reference data.

**`user_role`, 12 columns.** Role definitions and capability flags. No
personal data.

**`user_account`, 8 columns.** Staff accounts. `username` and `display_name`
identify staff members, which is the point of an account table and is not
student data. No password column exists, because authentication is Sprint 3
backend work and credentials were deliberately left out of the data layer
rather than stubbed.

**`audit_log`, 8 columns.** Access records. `user_id` and `username_tried`
identify staff, not students.

## SCRUM-296: fields identified for removal

**None removed.** Two flagged, with reasons for keeping each.

**`audit_log.username_tried`** records what was typed at a failed sign-in.
This is standard practice and it is what makes a brute-force attempt visible
in the log. It carries a known hazard: a user who types their password into
the username box has their password written to the audit log in plain text.

Not removed, because dropping it would make failed sign-ins unattributable and
that is the main thing an audit log exists to show. Recorded instead as a
constraint the backend must honour, below, and added to
`docs/role-permission-model.md` section 4.

**`service_event.referral_source`** is free text from a department and is the
one place in the measurement schema where a name could land. Not removed,
because it answers a question the sponsor raised directly, which is whether
the two departments refer students to each other. The control is the import
check rather than the absence of the column.

## SCRUM-294: personally identifiable information

Re-verified against the current 880-row database rather than relying on the
Sprint 2 result.

| Check | Result |
|---|---|
| Columns in `service_event` whose name resembles PII | 0 of 14 |
| Distinct stored text values scanned across all tables | 52 |
| Values matching an email, SSN, phone, long digit run or date-of-birth pattern | 0 |
| Student identifiers anywhere in the schema | none, structurally impossible |

The column-name check scopes to `service_event` deliberately. `user_account.
username` and `audit_log.username_tried` do match the PII column patterns, and
that is correct: they hold staff account names, which the system is supposed
to record. Widening the check to every table would report two findings on a
clean database every run, and a check that always reports something trains
everyone to ignore it.

The deeper point is that none of this depends on the checks passing. One
`service_event` row is one department, one site, one service type, one day.
There is no column where a student identifier could go, so the absence of PII
is a property of the structure rather than a rule somebody has to remember.
See BR-1 and BR-5 in the SRS.

## SCRUM-295: access permissions

The authorization model is specified endpoint by endpoint in
`docs/role-permission-model.md` and implemented as data in
`db/migrations/004_add_access_control.sql`. Four roles, eight capabilities.

| Role | Dashboard | All depts | Upload | Imports | Audit log | Export | Users | Reference |
|---|---|---|---|---|---|---|---|---|
| Executive Viewer | yes | yes | no | no | no | yes | no | no |
| Department Staff | no | no | yes | yes | no | no | no | no |
| System Auditor | no | no | no | yes | yes | yes | no | no |
| Administrator | yes | yes | yes | yes | yes | yes | yes | yes |

Verified in the database by `check_integrity.py`:

- all four roles are seeded
- at least one role holds every capability, so no capability is unreachable
- every account resolves to a role that exists
- every `department_staff` account is scoped to a department

That last one matters more than it looks. Department Staff is the only role
restricted to one department's records, and the restriction is enforced by
`user_account.department_id`. An account holding that role with a NULL
department would see either everything or nothing depending on how the API
reads a NULL, and neither is the intended behaviour. The check now fails on
it rather than leaving it to be discovered.

**Database-level permissions are not yet set.** The application currently
connects as the `postgres` superuser, which is acceptable for development and
is not acceptable for deployment. Recorded in `docs/real-data-readiness.md`:
production needs a dedicated application role with INSERT and SELECT on
`service_event` and SELECT on the reference tables, and nothing else. No
hosting environment exists yet to apply it to, which is OI-9.

## SCRUM-297: privacy measures, consolidated

**1. The grain.** One row is one department, one site, one service type, one
day. A daily aggregate, never a student-level record. This is the primary
control and everything else is secondary to it.

**2. No identifier columns.** Nothing in the schema names, numbers or
otherwise identifies a student. There is no student table and no foreign key
to one.

**3. Import-time rejection.** `scripts/pii_patterns.py` screens both column
names and values before anything is written. The column layer catches an
export that adds a `student_name` or `email` field. The value layer catches
emails, SSNs, phone numbers, long digit runs and dates of birth appearing in a
column that should not hold them. Fixtures in `data/fixtures/` prove the
rejections fire.

Personal names are deliberately not matched by value. Any pattern broad enough
to catch "Jane Smith" also catches "Dean of Students" and "Basic Needs
Support", and a check that rejects valid data is worse than one that relies on
the structural guarantee above.

**4. Verification on the stored result.** `check_integrity.py` re-runs the
screen against what is actually in the database, so a value that bypassed
import is still caught.

**5. Role-based authorization.** Four roles, capabilities as data, Department
Staff scoped to one department.

**6. Audit logging of denials as well as successes.** A denied request is the
more interesting event to a compliance reviewer, and a log that only records
what succeeded cannot answer the question an audit asks.

**7. Real exports are gitignored.** `data/real/` never enters version control.
Institutional data should not sit in a repository that outlives the semester,
even de-identified.

## Constraints the backend must honour

These are data-layer decisions that only hold if the API respects them.

1. Never write a password, token or secret to `audit_log.username_tried` or
   `audit_log.details`. The username field receives whatever was typed, so a
   sign-in handler must not pass the whole submitted form through.
2. Log the denial as well as the allow. An authorization failure that returns
   403 without an audit row is invisible to the auditor role.
3. Filter Department Staff by `user_account.department_id` at the query level,
   not in the frontend. A hidden column in the browser is not access control.
4. Treat NULL `meals_provided` as absent, not zero, in every response.
5. Connect as an application role in production, not as `postgres`.

## What this review does not cover

Authentication, session handling, transport security and the API surface
itself are backend work and are Irfan's SCRUM-310. This document covers what
the database stores and who the data model says may read it. It does not
verify that the running API enforces any of it, which is SCRUM-269 and
SCRUM-270.
