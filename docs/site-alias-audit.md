# Site Alias Audit

SCRUM-279, SCRUM-280, SCRUM-281. Satisfies FR-1.5: the same site written two
ways in the exports counts as one site.

Audited against the Sprint 2 dataset, 589 Retriever Essentials rows and 293
Retriever CARE rows.

## Variants found in the exports

**Retriever Essentials, `Location` column**

| Value as written | Rows | Resolves to |
|---|---|---|
| `Commons Pop-Up` | 213 | Commons Pop-Up |
| `Commons Popup` | 1 | Commons Pop-Up |
| `Library Pop-Up` | 170 | Library Pop-Up |
| `The Retriever Essentials Pantry` | 205 | The Retriever Essentials Pantry |

Four written forms, three physical locations.

**Retriever CARE, `program` column**

| Value as written | Rows | Resolves to |
|---|---|---|
| `Emergency Assistance` | 119 | Emergency Assistance |
| `Retriever Care` | 89 | Retriever Care |
| `Basic Needs Support` | 85 | Basic Needs Support |

Three written forms, three programs, no spelling variants present.

## Two defects found

**1. CARE site names were never normalized.**

`read_essentials` passed `Location` through `normalize_site`. `read_care` did
not: it stored `program` with nothing but a `.strip()`. The alias resolution
that FR-1.5 asks for was running on one of the two exports.

No CARE variant happens to exist in the current mock data, so this never
produced a visible wrong number, which is exactly why it survived two sprints.
It would have surfaced the first time a real CARE export wrote "Retriever
C.A.R.E." or "Basic Needs" instead of the full program name.

Fixed. `read_care` now calls `normalize_site` on `program`.

**2. The alias table only matched exact lowercase strings.**

`SITE_ALIASES` was keyed on `raw.lower()`, so it needed a separate entry for
every punctuation and spacing variant of the same name. `Commons Pop-Up` and
`Commons Popup` each had their own row. `Commons Pop Up`, with a space and no
hyphen, matched neither and would have loaded as a fourth site.

Fixed with a folding step. `site_key()` lowercases, converts hyphens, periods,
underscores and slashes to spaces, collapses repeated whitespace and rejoins
`pop up` into one token. Every punctuation variant of a name now folds to the
same key, so the alias table holds one entry per genuinely different wording
rather than one per typo.

Verified:

```
'Commons Popup'                  -> 'Commons Pop-Up'
'COMMONS  POP UP'                -> 'Commons Pop-Up'
'commons pop-up'                 -> 'Commons Pop-Up'
'Commons Pop Up'                 -> 'Commons Pop-Up'
'RE Pantry'                      -> 'The Retriever Essentials Pantry'
'Albin O. Kuhn Library Pop-Up'   -> 'Library Pop-Up'
'Retriever C.A.R.E.'             -> 'Retriever Care'
'New Hilltop Popup'              -> 'New Hilltop Popup'   (unrecognized, kept)
```

## Result after re-import

880 rows loaded, 2 rejected as duplicates, unchanged from before the patch.
Per-site totals:

| Site | Rows | Department |
|---|---|---|
| Commons Pop-Up | 214 | Retriever Essentials |
| The Retriever Essentials Pantry | 205 | Retriever Essentials |
| Library Pop-Up | 169 | Retriever Essentials |
| Emergency Assistance | 119 | Retriever CARE |
| Retriever Care | 89 | Retriever CARE |
| Basic Needs Support | 84 | Retriever CARE |

Six distinct values where seven were stored before, because `Commons Popup`
now folds into `Commons Pop-Up`. The Commons count moved from 213 to 214 and
no total changed, which is the expected shape of this fix: one site stopped
being counted as two, and no measure moved.

## An unrecognized name is kept, not dropped

`normalize_site` returns an unknown name as reported rather than discarding
the row. A new pop-up location is a legitimate thing to find in an export and
guessing it away would lose real service data.

The integrity check is what makes that safe. `check_integrity.py` compares
every stored site against `KNOWN_SITES` and fails on anything unresolved, so a
new site gets added to `SITE_ALIASES` as a deliberate decision rather than
appearing silently in the dashboard filter as a fourth location nobody
recognizes.

## Flagged, not fixed: `site` holds two different concepts

Retriever Essentials reports a physical location. Retriever CARE reports a
program name. Both load into `service_event.site`.

That means the site filter in FR-3.6 will offer a list mixing three buildings
with three programs, and `Emergency Assistance` appears in it as both a site
and a service category, which reads as a bug to anyone using the dashboard
even though every number behind it is correct.

This is not being restructured in Sprint 3. Separating it would mean a new
column, a migration, a change to the import, a change to the API response
shape and a change to the dashboard filter, in the final sprint, to fix a
labelling problem rather than a wrong figure. The cost lands on three people
and the benefit is cosmetic.

Recorded as an open question instead: whether CARE's `program` is a location
at all, or whether CARE operates out of one office and `program` should map to
`service_category` rather than to `site`. That is a question for the sponsor,
and the answer decides whether this is a one-line import change or a schema
change. Added to `docs/open-questions.md` as OI-14.
