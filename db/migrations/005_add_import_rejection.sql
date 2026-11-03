-- Sprint 2: safe metadata-only import rejection log.
CREATE TABLE IF NOT EXISTS import_rejection (
    id BIGSERIAL PRIMARY KEY,
    source_file VARCHAR(120) NOT NULL,
    line_number BIGINT NOT NULL,
    reason VARCHAR(200) NOT NULL,
    rejected_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_import_rejection_at ON import_rejection (rejected_at);
