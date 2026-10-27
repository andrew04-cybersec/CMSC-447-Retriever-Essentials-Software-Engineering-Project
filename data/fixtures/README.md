# PII rejection fixtures

SCRUM-84. Test inputs that the import validation must reject. These exist so
that the PII safeguards can be demonstrated rather than asserted.

## `pii_rejection_fixture.csv`

One row carrying a `student_id` column that should never have been exported.
Caught at the column layer, before any value is read.

Expected: the whole file is rejected on the header, with the reason naming the
column. No row is loaded.

## `pii_values_fixture.csv`

Four rows in an otherwise valid export. Three carry a value that looks like an
identifier in a column that should hold a count or a category. The fourth is
clean and must still load.

| Row | Field | Why it must be rejected |
|---|---|---|
| 1 | Unique Visitors | 7-digit value, identifier shaped. Real counts here are at most four digits. |
| 2 | Location | Email address in a site name column. |
| 3 | Meals Provided | Phone number in a count column. |
| 4 | none | Clean control row. Must load. |

Expected: 3 rejected, 1 loaded.

## Rule these fixtures also verify

A rejection triggered by a privacy rule must not write the offending value
into the reject log (NFR-PR-5). The log records the column and the pattern
that matched, never the content. Check `import_rejects.csv` after running
these and confirm no identifier appears in it.
