-- Retriever Essentials Basic Needs Impact Dashboard
-- Provisional schema (Sprint 1, SCRUM-36)
-- Target: PostgreSQL 14+

DROP TABLE IF EXISTS service_event;
DROP TABLE IF EXISTS department;

-- department: one row per contributing department/source system
CREATE TABLE department (
    id             SERIAL PRIMARY KEY,
    name           TEXT NOT NULL UNIQUE,   -- 'Retriever Essentials'
    source_system  TEXT                    -- 'Pantrysoft'
);

-- service_event: one row per department, per site, per service type, per DAY. Daily aggregate - never a student-level record. No PII by construction.
CREATE TABLE service_event (
    id                 SERIAL PRIMARY KEY,
    department_id      INTEGER NOT NULL REFERENCES department(id),
    event_date         DATE    NOT NULL,

    site               TEXT,           -- pantry location/program name
    service_type       TEXT NOT NULL,  -- as reported by the department
    service_category   TEXT NOT NULL,  -- normalized, cross-department rollup

    -- shared metric, reported by every department
    students_served    INTEGER,

    -- Retriever Essentials only
    items_distributed  INTEGER,
    weight_lbs         NUMERIC(10,1),

    -- Retriever Care only
    case_count         INTEGER,
    referral_source    TEXT,

    -- provenance
    source_file        TEXT,
    loaded_at          TIMESTAMP DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT students_served_nonneg CHECK (students_served  IS NULL OR students_served  >= 0),
    CONSTRAINT weight_nonneg          CHECK (weight_lbs       IS NULL OR weight_lbs       >= 0),
    CONSTRAINT items_nonneg           CHECK (items_distributed IS NULL OR items_distributed >= 0),
    CONSTRAINT cases_nonneg           CHECK (case_count       IS NULL OR case_count       >= 0)
);

CREATE INDEX idx_service_event_date  ON service_event (event_date);
CREATE INDEX idx_service_event_dept  ON service_event (department_id, event_date);
CREATE INDEX idx_service_event_cat   ON service_event (service_category, event_date);
