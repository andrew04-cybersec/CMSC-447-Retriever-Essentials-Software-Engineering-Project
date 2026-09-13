-- Core dashboard queries (SCRUM-36)
-- Every dashboard visualization is one of these four shapes.
-- :start_date and :end_date are supplied by the date-range selector.

-- Q1 - Headline metric cards
SELECT COUNT(DISTINCT d.id)   AS departments,
       SUM(e.students_served) AS students_served,
       SUM(e.weight_lbs)      AS pounds_distributed,
       SUM(e.case_count)      AS cases_opened,
       COUNT(*)               AS service_events
FROM service_event e
JOIN department d ON d.id = e.department_id
WHERE e.event_date BETWEEN :start_date AND :end_date;

-- Q2 - Breakdown by department (bar chart)
SELECT d.name                 AS department,
       SUM(e.students_served) AS students_served,
       SUM(e.weight_lbs)      AS pounds_distributed,
       SUM(e.case_count)      AS cases_opened
FROM service_event e
JOIN department d ON d.id = e.department_id
WHERE e.event_date BETWEEN :start_date AND :end_date
GROUP BY d.name
ORDER BY d.name;

-- Q3 - Monthly time series (line chart)
SELECT DATE_TRUNC('month', e.event_date) AS month,
       d.name                            AS department,
       SUM(e.students_served)            AS students_served
FROM service_event e
JOIN department d ON d.id = e.department_id
WHERE e.event_date BETWEEN :start_date AND :end_date
GROUP BY 1, 2
ORDER BY 1, 2;

-- Q4 - Cross-department rollup by service category. This is the "collective impact" number. It only works because service_category is normalized across departments.
SELECT e.service_category,
       SUM(e.students_served) AS students_served,
       COUNT(*)               AS service_events
FROM service_event e
WHERE e.event_date BETWEEN :start_date AND :end_date
GROUP BY 1
ORDER BY students_served DESC;
