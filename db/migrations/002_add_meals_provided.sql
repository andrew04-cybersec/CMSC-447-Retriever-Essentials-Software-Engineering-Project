-- 002_add_meals_provided.sql
-- SCRUM-81 / SCRUM-63
--
-- Adds the meals_provided measure to service_event.
--
-- Reported by Retriever Essentials on food distribution rows only, counting
-- packaged meal kits handed out as a program distinct from grocery items.
-- Deliberately NOT derived from items_distributed: see
-- docs/metrics-reconciliation.md for why.
--
-- Nullable by design. NULL means the service did not involve meal provision,
-- which is different from a reported zero. Consumers must distinguish them.

ALTER TABLE service_event
    ADD COLUMN IF NOT EXISTS meals_provided INTEGER;

ALTER TABLE service_event
    DROP CONSTRAINT IF EXISTS meals_provided_nonneg;

ALTER TABLE service_event
    ADD CONSTRAINT meals_provided_nonneg
    CHECK (meals_provided IS NULL OR meals_provided >= 0);

COMMENT ON COLUMN service_event.meals_provided IS
    'Packaged meal kits provided. Retriever Essentials, food distribution only. NULL means no meal service, not zero meals. Pending sponsor confirmation of the underlying field.';
