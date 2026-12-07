BEGIN;
ALTER TABLE user_account ADD COLUMN IF NOT EXISTS password_hash TEXT;
CREATE TABLE IF NOT EXISTS account_session (
 token_hash TEXT PRIMARY KEY,
 user_id INTEGER NOT NULL REFERENCES user_account(id) ON DELETE CASCADE,
 expires_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_account_session_user ON account_session(user_id);
COMMIT;
