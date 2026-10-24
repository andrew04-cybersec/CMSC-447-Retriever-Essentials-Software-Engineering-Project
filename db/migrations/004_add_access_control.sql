-- 004_add_access_control.sql
-- SCRUM-92
--
-- Access control data layer. Tables and seed data only, no authentication
-- logic, so that Sprint 3 wires up an existing model rather than designing
-- one under time pressure.
--
-- Implements docs/role-permission-model.md. Entities correspond to
-- USER_ROLE, USER_ACCOUNT and AUDIT_LOG on the project ER diagram.
--
-- Safe to re-run.

DROP TABLE IF EXISTS audit_log;
DROP TABLE IF EXISTS user_account;
DROP TABLE IF EXISTS user_role;

-- ---------------------------------------------------------------------
-- user_role
--
-- Capabilities are columns rather than a separate permission table. At
-- four roles and nine capabilities that is readable in one SELECT, and a
-- join table would add indirection without adding anything. Revisit if
-- capabilities outgrow a screen.
-- ---------------------------------------------------------------------
CREATE TABLE user_role (
    id                    SERIAL PRIMARY KEY,
    role_key              TEXT NOT NULL UNIQUE,
    role_title            TEXT NOT NULL,
    description           TEXT,

    can_view_dashboard    BOOLEAN NOT NULL DEFAULT FALSE,
    can_view_all_depts    BOOLEAN NOT NULL DEFAULT FALSE,
    can_upload_data       BOOLEAN NOT NULL DEFAULT FALSE,
    can_view_imports      BOOLEAN NOT NULL DEFAULT FALSE,
    can_view_audit_log    BOOLEAN NOT NULL DEFAULT FALSE,
    can_export_reports    BOOLEAN NOT NULL DEFAULT FALSE,
    can_manage_users      BOOLEAN NOT NULL DEFAULT FALSE,
    can_manage_reference  BOOLEAN NOT NULL DEFAULT FALSE
);

-- ---------------------------------------------------------------------
-- user_account
--
-- department_id is NULL for roles that are not scoped to one department.
-- For department_staff it is required, and it is what filters their view
-- to their own department's records.
-- ---------------------------------------------------------------------
CREATE TABLE user_account (
    id             SERIAL PRIMARY KEY,
    username       TEXT NOT NULL UNIQUE,
    display_name   TEXT NOT NULL,
    role_id        INTEGER NOT NULL REFERENCES user_role(id),
    department_id  INTEGER REFERENCES department(id),
    is_active      BOOLEAN NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_active_at TIMESTAMP
);

CREATE INDEX idx_user_account_role ON user_account (role_id);
CREATE INDEX idx_user_account_dept ON user_account (department_id);

-- ---------------------------------------------------------------------
-- audit_log
--
-- Records denials as well as successes. A denied request is the more
-- interesting event to a compliance reviewer, and a log that only records
-- what succeeded cannot answer the question an audit actually asks.
--
-- user_id is nullable so that a failed sign-in, where no user is yet
-- established, is still recorded.
-- ---------------------------------------------------------------------
CREATE TABLE audit_log (
    id             BIGSERIAL PRIMARY KEY,
    log_timestamp  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    user_id        INTEGER REFERENCES user_account(id),
    username_tried TEXT,
    action_type    TEXT NOT NULL,
    resource       TEXT,
    outcome        TEXT NOT NULL,
    details        TEXT,

    CONSTRAINT outcome_known CHECK (outcome IN ('allowed','denied','error'))
);

CREATE INDEX idx_audit_log_time ON audit_log (log_timestamp DESC);
CREATE INDEX idx_audit_log_user ON audit_log (user_id, log_timestamp DESC);
CREATE INDEX idx_audit_log_outcome ON audit_log (outcome, log_timestamp DESC);

-- ---------------------------------------------------------------------
-- seed the four roles from docs/role-permission-model.md
-- ---------------------------------------------------------------------
INSERT INTO user_role (
    role_key, role_title, description,
    can_view_dashboard, can_view_all_depts, can_upload_data,
    can_view_imports, can_view_audit_log, can_export_reports,
    can_manage_users, can_manage_reference
) VALUES
    ('executive_viewer', 'Executive Viewer',
     'Dean of Students, office directors and VP of Student Affairs. Reads dashboard figures.',
     TRUE,  TRUE,  FALSE, FALSE, FALSE, TRUE,  FALSE, FALSE),

    ('department_staff', 'Department Staff',
     'Retriever Essentials and Retriever CARE operations staff. Submits exports, sees own department only.',
     FALSE, FALSE, TRUE,  TRUE,  FALSE, FALSE, FALSE, FALSE),

    ('auditor', 'System Auditor',
     'Compliance reviewer. Reads the audit log. Cannot alter any record.',
     FALSE, FALSE, FALSE, TRUE,  TRUE,  TRUE,  FALSE, FALSE),

    ('administrator', 'System Administrator',
     'Development and maintenance team. Manages users and reference data.',
     TRUE,  TRUE,  TRUE,  TRUE,  TRUE,  TRUE,  TRUE,  TRUE);

COMMENT ON TABLE user_role IS
    'Role definitions backing the authorization matrix in docs/role-permission-model.md. Role assignment is data, so adding a director is an INSERT rather than a deployment.';
COMMENT ON TABLE audit_log IS
    'Access and upload events including denials. Records no student data: usernames are staff accounts only.';
