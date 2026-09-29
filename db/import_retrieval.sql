-- SCRUM-43: CSV import + retrieval verification

-- Confirm imported row count
SELECT COUNT(*) AS imported_rows
FROM service_event;

-- Retrieve imported events grouped by department
SELECT
    d.name AS department,
    COUNT(*) AS service_events,
    SUM(e.students_served) AS students_served
FROM service_event e
JOIN department d ON d.id = e.department_id
GROUP BY d.name
ORDER BY d.name;

-- Sample imported records
SELECT
    e.event_date,
    d.name AS department,
    e.site,
    e.service_type,
    e.service_category,
    e.students_served
FROM service_event e
JOIN department d ON d.id = e.department_id
ORDER BY e.event_date
LIMIT 10;
