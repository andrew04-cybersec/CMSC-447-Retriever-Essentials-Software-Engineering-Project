# Open Questions for the Sponsor

SCRUM-85. Questions that cannot be answered from the data and that change
what the dashboard is allowed to claim. Each one names what is blocked and
what the team is doing in the meantime.

Status at the time of writing: unanswered. The datasets themselves were
requested under SCRUM-15; these are interpretation questions that remain open
regardless of whether real data arrives.

---

## 1. What should the headline figure be?

The overview leads with one number. Candidates are pounds of food distributed,
students served, and total services provided. They tell different stories and
move differently: a semester with heavy grocery distribution and light case
work looks strong on pounds and flat on students.

**Blocked:** which metric sits at the top of the dashboard.
**Meanwhile:** the overview shows all of them with equal weight, which is a
hedge rather than a design.

## 2. Does a student seen twice in one day count once or twice?

If a student visits the pantry and also receives a SNAP screening on the same
day, the source systems may record two service events and two counts of
students served.

**Blocked:** whether any combined figure can be described as a count of
students at all.
**Meanwhile:** per BR-12, combined figures are labeled as services or
interactions rather than as students. This is defensible but understates
nothing and overstates nothing only by refusing to make the claim.

## 3. Does a student referred between departments appear in both counts?

The CARE intake export records `referral_source`, and one of its values is
Retriever Essentials. So the two departments demonstrably move students
between them. A student assisted by both would plausibly be counted by both.

**Blocked:** whether summing students served across departments is meaningful
or inflated.
**Meanwhile:** same treatment as question 2. This is the specific mechanism
that makes question 2 more than theoretical.

## 4. Do the departments track packaged meals separately from grocery items?

SCRUM-63 asks the dashboard to display meals distributed. No such field
existed in the source data. A `meals_provided` column was added on the
assumption that meal kits are a distinct program from grocery distribution,
and the mock data populates it on food distribution rows only.

**Blocked:** whether this column corresponds to anything the departments
actually record. If it does not, the column is removed and SCRUM-63 is
dropped.
**Meanwhile:** the column exists and is populated in mock data, and any
display of it should read as meal kits provided rather than meals served,
because a kit is not a serving.

## 5. Is dashboard access a named list of people or a role?

The stated audience is the Dean of Students, office directors and the VP of
Student Affairs. It is not clear whether that means specific individuals or
anyone holding those positions.

**Blocked:** the authentication design. A named list is an allowlist. By
position requires reading from a university directory and handling the case
where someone changes role.
**Meanwhile:** the role model in `docs/role-permission-model.md` is written
to support either, with assignment left as the open decision.

## 6. Is the 9999 pound weight real?

One record reports a weight more than twelve times the 95th percentile. It is
implausible but not impossible, and it materially distorts any pounds total.

**Blocked:** whether pounds can be trusted as a headline figure, which feeds
question 1.
**Meanwhile:** the value is loaded rather than discarded, because silently
dropping real-looking data is the worse error, and it is flagged as a warning
by `scripts/check_integrity.py` on every run.

## 7. What does a zero-case record mean?

One CARE record reports zero cases. It could be a genuine zero-activity day,
a cancelled case, or an export artifact.

**Blocked:** nothing significant. Listed for completeness.
**Meanwhile:** loaded as reported and flagged as a warning.

## 8. Does the CARE intake system export more than one row per day? (OI-13)

Added under SCRUM-286. Seven combinations of date, program and case type in
the CARE export carry two rows each, reporting different counts. They are not
duplicates and no total is affected, since every dashboard query aggregates.

The documented grain is one row per department, site, service type and day. If
the intake system genuinely emits one row per intake batch rather than one per
day, the grain statement is what needs correcting rather than the data.

**Blocked:** whether a unique constraint can ever go on the grain key, and
whether a future per-day display can assume one row.
**Meanwhile:** loaded as reported, reported as a warning by
`scripts/check_integrity.py`, and written up in
`docs/data-validation-findings.md`. No constraint added, since rejecting those
rows would lose real service data to enforce a rule we are not sure is right.

## 9. Is the CARE `program` field a location at all? (OI-14)

Added under SCRUM-279. Retriever Essentials reports a physical location in its
`Location` field. Retriever CARE reports a program name in `program`. Both
load into `service_event.site`.

That means the site filter in FR-3.6 offers a list mixing three buildings with
three programs, and "Emergency Assistance" appears in it as both a site and a
service category. Every number behind it is correct and it still reads as a
bug to anyone using the dashboard.

The question is simple to ask: does CARE operate out of more than one
location, or out of one office running three programs? If it is one office,
`program` is closer to a service category than to a site.

**Blocked:** whether this is a one-line import change or a schema change with
a new column, a migration, an API change and a frontend change behind it.
**Meanwhile:** both load into `site`, alias resolution now runs on both
exports, and the mixed list is documented in `docs/site-alias-audit.md` rather
than restructured in the final sprint.

---

## How to use this list

Questions 1 and 2 are the ones worth the sponsor's time if attention is
limited. Question 1 determines what the dashboard leads with, and question 2
determines whether its central number is honest. Everything else can proceed
on a documented assumption.

Question 4 should be raised before the dashboard displays meals to anyone
outside the team, since it is the only item here where the team invented a
field rather than interpreting one.
