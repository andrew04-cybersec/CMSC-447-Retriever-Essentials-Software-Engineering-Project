-- 003_add_academic_semester.sql
-- SCRUM-86
--
-- Academic semester reference data.
--
-- The dashboard needs "this semester" and "this academic year" presets
-- (FR-4.3). Without this table those boundaries get hardcoded as date
-- arithmetic in the frontend, which means every term rollover is a code
-- change in someone else's file. Holding them as data makes a new term one
-- INSERT.
--
-- Entity already specified on the project ER diagram as ACADEMIC_SEMESTER.

DROP TABLE IF EXISTS academic_semester;

CREATE TABLE academic_semester (
    id             SERIAL PRIMARY KEY,
    semester_name  TEXT NOT NULL UNIQUE,   -- 'Fall 2026'
    term_type      TEXT NOT NULL,          -- Fall | Winter | Spring | Summer
    academic_year  TEXT NOT NULL,          -- '2026-2027'
    start_date     DATE NOT NULL,
    end_date       DATE NOT NULL,

    CONSTRAINT semester_dates_ordered CHECK (start_date <= end_date),
    CONSTRAINT term_type_known CHECK (term_type IN ('Fall','Winter','Spring','Summer'))
);

CREATE INDEX idx_academic_semester_range ON academic_semester (start_date, end_date);

INSERT INTO academic_semester
    (semester_name, term_type, academic_year, start_date, end_date)
VALUES
    ('Fall 2025',   'Fall',   '2025-2026', DATE '2025-08-27', DATE '2025-12-19'),
    ('Winter 2026', 'Winter', '2025-2026', DATE '2026-01-02', DATE '2026-01-23'),
    ('Spring 2026', 'Spring', '2025-2026', DATE '2026-01-26', DATE '2026-05-21'),
    ('Summer 2026', 'Summer', '2025-2026', DATE '2026-06-01', DATE '2026-08-07'),
    ('Fall 2026',   'Fall',   '2026-2027', DATE '2026-08-26', DATE '2026-12-18');

COMMENT ON TABLE academic_semester IS
    'Term boundaries backing the dashboard date-range presets. Dates are approximate UMBC term dates and should be confirmed against the registrar calendar before production use.';
