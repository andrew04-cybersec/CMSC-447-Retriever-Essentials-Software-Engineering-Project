-- =====================================================================
-- Verification copy of db/queries.sql with literal dates.
--
-- queries.sql uses :start_date and :end_date, which are parameter
-- placeholders for the backend to bind. pgAdmin does not substitute them,
-- so paste THIS file to check the queries by hand. Range below covers the
-- whole dataset; change the two dates to test a narrower window.
--
-- Do not commit results from this file as if they came from queries.sql.
-- =====================================================================

-- =====================================================================
-- Dashboard query set
-- SCRUM-83. Supersedes the Sprint 1 version of this file.
--
-- Every query takes DATE '2025-08-01' and DATE '2026-12-31' and both bounds are
-- inclusive. These are the queries backing the /summary and /metrics
-- endpoints, written with date parameters from the outset so that adding
-- date filtering in Sprint 3 is a frontend change rather than an endpoint
-- rewrite.
--
-- Null handling: department-specific measures are NULL for the department
-- that does not report them. SUM ignores NULL, so these totals are correct
-- as written, but a NULL result means "not reported" and must be passed
-- through to the client as null rather than coerced to 0. A pantry visit
-- did not provide zero meals, it provided no meal service.
-- =====================================================================


-- ---------------------------------------------------------------------
-- Q1  Headline totals            ->  GET /api/metrics  (and /summary)
--
-- The figures on the overview metric cards. students_served is the only
-- measure both departments report, so it is the only combined number
-- available. Per BR-12 it is labeled as services rather than as a count
-- of distinct students until the sponsor confirms whether a student seen
-- twice is counted twice.
-- ---------------------------------------------------------------------
SELECT COUNT(DISTINCT e.department_id)   AS departments_reporting,
       COUNT(*)                          AS service_events,
       SUM(e.students_served)            AS students_served,
       SUM(e.weight_lbs)                 AS pounds_distributed,
       SUM(e.items_distributed)          AS items_distributed,
       SUM(e.meals_provided)             AS meals_provided,
       SUM(e.case_count)                 AS cases_handled
FROM service_event e
WHERE e.event_date BETWEEN DATE '2025-08-01' AND DATE '2026-12-31';


-- ---------------------------------------------------------------------
-- Q2  By department              ->  GET /api/metrics/by-department
--
-- Backs the department comparison chart. Expect NULLs: pounds, items and
-- meals are Retriever Essentials only, cases are Retriever CARE only.
-- ---------------------------------------------------------------------
SELECT d.id                      AS department_id,
       d.name                    AS department,
       d.source_system,
       COUNT(*)                  AS service_events,
       SUM(e.students_served)    AS students_served,
       SUM(e.weight_lbs)         AS pounds_distributed,
       SUM(e.items_distributed)  AS items_distributed,
       SUM(e.meals_provided)     AS meals_provided,
       SUM(e.case_count)         AS cases_handled
FROM service_event e
JOIN department d ON d.id = e.department_id
WHERE e.event_date BETWEEN DATE '2025-08-01' AND DATE '2026-12-31'
GROUP BY d.id, d.name, d.source_system
ORDER BY d.name;


-- ---------------------------------------------------------------------
-- Q3  Monthly time series        ->  GET /api/metrics/by-month
--
-- Backs the activity-over-time chart. Returns one row per month per
-- department that reported in that month. A month with no row for a
-- department means that department reported nothing, which the frontend
-- must render differently from zero activity (FR-3.5).
-- ---------------------------------------------------------------------
SELECT DATE_TRUNC('month', e.event_date)::date AS month,
       d.name                                  AS department,
       COUNT(*)                                AS service_events,
       SUM(e.students_served)                  AS students_served,
       SUM(e.weight_lbs)                       AS pounds_distributed,
       SUM(e.meals_provided)                   AS meals_provided,
       SUM(e.case_count)                       AS cases_handled
FROM service_event e
JOIN department d ON d.id = e.department_id
WHERE e.event_date BETWEEN DATE '2025-08-01' AND DATE '2026-12-31'
GROUP BY 1, 2
ORDER BY 1, 2;


-- ---------------------------------------------------------------------
-- Q4  By service category        ->  GET /api/metrics/by-category
--
-- Backs the category breakdown. service_category is the normalized
-- cross-department rollup, which is what makes this comparable at all;
-- service_type holds each department's own wording and is not.
-- ---------------------------------------------------------------------
SELECT e.service_category,
       COUNT(*)                AS service_events,
       SUM(e.students_served)  AS students_served
FROM service_event e
WHERE e.event_date BETWEEN DATE '2025-08-01' AND DATE '2026-12-31'
GROUP BY e.service_category
ORDER BY students_served DESC NULLS LAST;


-- ---------------------------------------------------------------------
-- Q5  By semester                ->  GET /api/metrics/by-semester
--
-- Term-over-term comparison, resolved against academic_semester rather
-- than hardcoded dates. A record falling outside every defined term is
-- excluded by the join, so a gap here means the semester table needs a
-- row, not that the data is wrong.
-- ---------------------------------------------------------------------
SELECT s.semester_name,
       s.term_type,
       s.academic_year,
       s.start_date,
       s.end_date,
       COUNT(e.id)             AS service_events,
       SUM(e.students_served)  AS students_served,
       SUM(e.weight_lbs)       AS pounds_distributed,
       SUM(e.meals_provided)   AS meals_provided,
       SUM(e.case_count)       AS cases_handled
FROM academic_semester s
LEFT JOIN service_event e
       ON e.event_date BETWEEN s.start_date AND s.end_date
      AND e.event_date BETWEEN DATE '2025-08-01' AND DATE '2026-12-31'
GROUP BY s.id, s.semester_name, s.term_type, s.academic_year,
         s.start_date, s.end_date
ORDER BY s.start_date;


-- ---------------------------------------------------------------------
-- Q6  Resolve the preset ranges  ->  used to populate the date selector
--
-- Returns the date range for the current term and the current academic
-- year, so the frontend presets are a lookup rather than date arithmetic.
-- Takes no parameters; uses CURRENT_DATE. If today falls between terms it
-- returns the most recently ended term.
-- ---------------------------------------------------------------------
WITH in_term AS (
    SELECT * FROM academic_semester
    WHERE CURRENT_DATE BETWEEN start_date AND end_date
    ORDER BY start_date
    LIMIT 1
),
last_ended AS (
    SELECT * FROM academic_semester
    WHERE end_date < CURRENT_DATE
    ORDER BY end_date DESC
    LIMIT 1
),
term AS (
    SELECT * FROM in_term
    UNION ALL
    SELECT * FROM last_ended WHERE NOT EXISTS (SELECT 1 FROM in_term)
)
SELECT 'current_semester' AS preset,
       t.semester_name    AS label,
       t.start_date,
       t.end_date
FROM term t
UNION ALL
SELECT 'current_academic_year',
       s.academic_year,
       MIN(s.start_date),
       MAX(s.end_date)
FROM academic_semester s
WHERE s.academic_year = (SELECT academic_year FROM term)
GROUP BY s.academic_year;


-- ---------------------------------------------------------------------
-- Q7  Reporting coverage check   ->  diagnostic, not an endpoint
--
-- Which departments reported in which months. Used to distinguish a
-- department that reported zero activity from one that submitted no
-- export at all. Feeds the no-data-reported state the dashboard needs.
-- ---------------------------------------------------------------------
SELECT DATE_TRUNC('month', e.event_date)::date AS month,
       COUNT(DISTINCT e.department_id)         AS departments_reporting,
       STRING_AGG(DISTINCT d.name, ', ' ORDER BY d.name) AS reported_by
FROM service_event e
JOIN department d ON d.id = e.department_id
WHERE e.event_date BETWEEN DATE '2025-08-01' AND DATE '2026-12-31'
GROUP BY 1
ORDER BY 1;
