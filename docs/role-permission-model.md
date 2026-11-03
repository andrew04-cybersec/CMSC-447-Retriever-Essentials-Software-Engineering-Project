# Role and Permission Model

SCRUM-91. Defines the roles the system recognizes, what each may do, and
which API endpoint each may call.

Written so that Sprint 3 access control is an implementation task rather than
a design task. The backend should enforce the matrix in section 3 and nothing
beyond it.

Tables implementing this are in `db/migrations/004_add_access_control.sql`.

---

## 1. Roles

Four roles. The first three come from the sponsor's stated audience and from
the actors on the project use case diagram. The fourth exists because someone
has to maintain the system.

| Role key | Name | Who holds it | Why it exists |
|---|---|---|---|
| `executive_viewer` | Executive Viewer | Dean of Students, office directors, VP of Student Affairs | The audience the dashboard was built for. Reads figures to support funding, staffing and grant decisions. |
| `department_staff` | Department Staff | Retriever Essentials and Retriever CARE operations staff | Supplies the data. Needs to confirm a submission was accepted and see what was rejected. |
| `auditor` | System Auditor | Security or compliance reviewer | Confirms that access was limited to authorized users and that every import is attributable. Deliberately cannot alter anything. |
| `administrator` | System Administrator | Development and maintenance team | Maintains the service category mapping, the semester table and user accounts. |

### Deliberate exclusions

There is **no student-facing role and no public role.** The system holds no
student-level data, but it does describe program participation at site and
day granularity, and a small figure from one site on one day can be narrow
enough to identify someone within a campus community. Read access is
restricted on that basis even though no PII is stored.

There is **no role that can edit a loaded record.** Corrections happen by
re-importing a corrected export, so that every stored figure remains
traceable to a departmental submission (BR-11). A role that could edit rows
directly would break that guarantee silently.

---

## 2. Capabilities

| Capability | executive_viewer | department_staff | auditor | administrator |
|---|---|---|---|---|
| View dashboard metrics | yes | no | no | yes |
| View per-department breakdown | yes | own department only | no | yes |
| Select a date range | yes | yes | no | yes |
| Submit a CSV export | no | yes | no | yes |
| View import results and reject log | no | own submissions only | yes | yes |
| View the audit log | no | no | yes | yes |
| Export a report | yes | no | yes | yes |
| Manage users and roles | no | no | no | yes |
| Manage reference data | no | no | no | yes |

Department staff see only their own department's data. A Retriever Essentials
staff member has no reason to see CARE case counts, and restricting it costs
nothing to implement at the query layer via a `department_id` filter.

---

## 3. Endpoint authorization matrix

This is the part Sprint 3 implements. Every request is checked against it.
An unauthenticated request returns 401. An authenticated request without the
required role returns 403 and no data.

| Method and path | executive_viewer | department_staff | auditor | administrator |
|---|---|---|---|---|
| `GET /api/metrics` | allow | deny | deny | allow |
| `GET /api/metrics/by-department` | allow | own dept | deny | allow |
| `GET /api/metrics/by-month` | allow | own dept | deny | allow |
| `GET /api/metrics/by-category` | allow | own dept | deny | allow |
| `GET /api/metrics/by-semester` | allow | own dept | deny | allow |
| `GET /api/departments` | allow | allow | allow | allow |
| `GET /api/semesters` | allow | allow | allow | allow |
| `POST /api/upload` | deny | allow | deny | allow |
| `GET /api/imports/{id}` | deny | own only | allow | allow |
| `GET /api/audit` | deny | deny | allow | allow |
| `POST /api/users` | deny | deny | deny | allow |

"own dept" means the request is allowed but the result set is filtered to the
requesting user's `department_id`. It is not a separate endpoint.

---

## 4. Rules the implementation must follow

**Authorization is checked on every request, not at login.** A session that
was valid when it started may belong to a user whose role has since changed.
Checking once at sign-in is the common shortcut and it is wrong here, because
role changes are exactly the scenario an auditor will ask about.

**Denial returns no data and no hint.** A 403 body says the request was not
permitted. It does not say which role would have been sufficient, and it does
not return a partial result set. Leaking the shape of the data to an
unauthorized caller is still a leak.

**Every authorization decision is logged, including denials.** A denied
request is more interesting to an auditor than an allowed one. The audit log
records the user, the action, the outcome and the timestamp.

**Role assignment is data, not code.** Adding a director to the executive
viewer role is an INSERT, not a deployment. This is why the roles live in a
table rather than as an enum in the application.

---

## 5. Open decision

Whether a user is granted a role individually, by name, or automatically
based on their position in the university directory, is unresolved and is
question 5 in `docs/open-questions.md`.

The model above supports either. A named list is rows in `user_account`
pointing at a role. By position requires a directory lookup at sign-in that
resolves to the same role keys. Nothing in the matrix changes between the two
approaches, which is why this design does not need the answer in order to
proceed.
