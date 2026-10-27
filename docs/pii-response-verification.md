# PII Response Verification

SCRUM-93. Verifies that no personally identifiable information reaches an API
response, by checking actual query output rather than by reasoning about the
schema.

SCRUM-39 documented the rules. This checks them.

---

## Method

Every query backing a dashboard endpoint was executed against the loaded
database and every returned value was scanned with the detection patterns in
`scripts/pii_patterns.py`. Both layers were applied: column names were
checked before values, and each value was matched against the pattern set.

This is the right level to test at, because an endpoint returns what its
query returns. A response cannot contain a field the query does not select.

## Result

| Endpoint | Rows | Values scanned | Column flags | Value matches |
|---|---|---|---|---|
| `GET /api/metrics` | 1 | 7 | 0 | 0 |
| `GET /api/metrics/by-department` | 2 | 18 | 0 | 0 |
| `GET /api/metrics/by-month` | 34 | 238 | 0 | 0 |
| `GET /api/metrics/by-category` | 6 | 18 | 0 | 0 |
| `GET /api/metrics/by-semester` | 5 | 50 | 0 | 0 |
| `GET /api/departments` | 2 | 6 | 0 | 0 |
| `GET /api/semesters` | 5 | 30 | 0 | 0 |
| **Total** | **55** | **367** | **0** | **0** |

No response field carries a value matching any PII pattern, and no column
name in any response resembles an identifier.

## A false positive this verification caught

On the first run, all 34 values in the `month` column of the monthly query
matched the date-of-birth pattern. The month label is produced by
`DATE_TRUNC` and is a date by design, not a birth date in a text field.

The pattern set was corrected rather than the result excused: `flag_value`
now returns nothing for a value that is already a date or datetime object,
on the grounds that a typed date column is not a text field containing a
date, and the grouping labels were added to the date column allowlist.

This is worth recording because it is the failure mode that makes privacy
checks useless. A check that reports 34 problems on clean data trains
everyone to ignore it, and the next real finding is ignored with the rest.
The fixtures in `data/fixtures/` were re-run after the change to confirm the
patterns still reject what they are supposed to reject.

## Structural basis

The verification above confirms the current state. The reason it is expected
to stay true is structural rather than procedural:

No column in `service_event` can hold a student identifier. The grain is one
department, one site, one service type, one day, so there is no student-level
record to expose (BR-5). Departments de-identify before export, so identifying
data does not reach the system (BR-2). Rows carrying identifier-shaped values
are rejected at import (FR-1.8). Access control tables introduced in
migration 004 hold staff accounts only.

The only text fields in any response are department names, site names, service
categories, source system names and semester labels. None of them describe an
individual.

## Scope and what is not covered

This verifies the query layer. It does not verify the backend's serialization,
which is Irfan's code and was not running at the time of this check. Two
things remain outstanding:

**Live endpoint responses.** Once the backend is reachable, the same scan
should run against actual HTTP responses rather than query results, to confirm
nothing is added during serialization. The scan logic is reusable as is.

**Error responses.** An exception handler that returns a stack trace or echoes
a request parameter can leak what the success path never would. Error paths
were not exercised here.

## Reproducing this

The patterns are in `scripts/pii_patterns.py` and `scripts/check_integrity.py`
runs the stored-value half of this check on every execution, so a regression
in the data is caught without anyone remembering to look. The response-level
scan should be re-run whenever a query is changed to return a new field.
