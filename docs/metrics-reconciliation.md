# Dashboard Metrics Reconciliation

SCRUM-81. Confirms that every metric the dashboard is being built to display
has a backing column in the database, and records the decisions taken where
one did not.

Status: decided. Changes applied in `db/migrations/002_add_meals_provided.sql`.

## Why this was needed

The Sprint 2 dashboard tickets name four display metrics. Three of them map
onto existing columns. One of them, meals distributed, had no backing field
anywhere in the schema or the source data, which meant SCRUM-63 could not be
built as written.

## Reconciliation

| Ticket | Metric | Backing column | Status |
|---|---|---|---|
| SCRUM-62 | Students served | `service_event.students_served` | Already present |
| SCRUM-63 | Meals distributed | `service_event.meals_provided` | **Added this sprint** |
| SCRUM-64 | Food / pounds distributed | `service_event.weight_lbs` | Already present |
| SCRUM-65 | Other agreed metrics | `items_distributed`, `case_count`, and a count of service events | Already present |

## The meals decision

Three options were available.

**Derive meals from items distributed.** Rejected. Any conversion ratio between
grocery items and meals would be invented by this team rather than reported by
the department. The entire data integrity position of this project rests on
every figure being traceable to something a department actually recorded, and a
fabricated ratio would undermine that for the sake of one chart.

**Drop the metric.** Rejected. Meals is a legitimate basic needs measure and the
sponsor is likely to expect it. Removing it to avoid a schema change trades a
real capability for convenience.

**Add a reported field.** Chosen. `meals_provided` is a nullable integer on
`service_event`, populated only on food distribution rows, representing
packaged meal kits handed out as a distinct program from grocery items.

### Consequences of that choice

The column is nullable and is null for every Retriever CARE row and for every
Retriever Essentials row that is not a food distribution. That is the same
pattern already used by `items_distributed` and `weight_lbs`, so it introduces
no new handling burden, but it does mean the dashboard must distinguish a null
from a zero. A pantry visit did not provide zero meals, it provided no meal
service at all.

`meals_provided` is deliberately not correlated with `items_distributed` in the
mock data. Anyone checking whether meals could simply be derived from items
will find that it cannot, which is the intended signal.

### Open with the sponsor

Whether the departments track packaged meal kits separately from grocery
distribution, and if so under what name. If they do not, this column comes out
and SCRUM-63 is dropped. Carried in `docs/open-questions.md` and on SCRUM-85.

Until that is answered, any dashboard display of meals should be labeled as
meal kits provided rather than meals served, because a kit is not a serving and
the two figures would differ.

## What the API should return

The metrics endpoints should expose the following for any date range. Null is a
valid value for every department-specific measure and must be passed through as
null rather than coerced to zero.

| Field | Source | Scope |
|---|---|---|
| `students_served` | sum of `students_served` | Both departments |
| `service_events` | count of rows | Both departments |
| `pounds_distributed` | sum of `weight_lbs` | Retriever Essentials only |
| `items_distributed` | sum of `items_distributed` | Retriever Essentials only |
| `meals_provided` | sum of `meals_provided` | Retriever Essentials only |
| `cases_handled` | sum of `case_count` | Retriever CARE only |

`students_served` is the only measure both departments report, so it is the
only one that can carry a combined figure. Per BR-12 that combined figure is
labeled as services or interactions rather than as a count of distinct
students, because the CARE intake data records referrals originating from
Retriever Essentials and a student assisted by both would appear in both.
