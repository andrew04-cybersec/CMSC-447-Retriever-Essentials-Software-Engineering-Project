BEGIN;
CREATE TABLE IF NOT EXISTS account_invitation (
 id BIGSERIAL PRIMARY KEY,
 email TEXT NOT NULL,
 role_id INTEGER NOT NULL REFERENCES user_role(id),
 department_id INTEGER REFERENCES department(id),
 invited_by INTEGER NOT NULL REFERENCES user_account(id),
 token_hash TEXT NOT NULL UNIQUE,
 expires_at TIMESTAMPTZ NOT NULL,
 consumed_at TIMESTAMPTZ,
 revoked_at TIMESTAMPTZ
);
CREATE TABLE IF NOT EXISTS upload_reminder_delivery (
 department_id INTEGER NOT NULL REFERENCES department(id),
 recipient_id INTEGER NOT NULL REFERENCES user_account(id),
 reminder_day DATE NOT NULL,
 PRIMARY KEY(department_id, recipient_id, reminder_day)
);
COMMIT;
