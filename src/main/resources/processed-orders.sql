CREATE TABLE IF NOT EXISTS processed_orders (
    event_id UUID PRIMARY KEY,
    order_id BIGINT NOT NULL,
    invoice_id BIGINT UNIQUE
);

-- Existing receipts have no original body to compare against.
ALTER TABLE processed_orders ADD COLUMN IF NOT EXISTS payload_hash BYTEA;

CREATE TABLE IF NOT EXISTS invoice_outbox (
    event_id UUID PRIMARY KEY,
    source_event_id UUID NOT NULL UNIQUE REFERENCES processed_orders(event_id),
    payload TEXT NOT NULL,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ
);

-- The trace of the OrderPlaced message, so the relay's publish joins the same trace
ALTER TABLE invoice_outbox ADD COLUMN IF NOT EXISTS traceparent TEXT;

CREATE INDEX IF NOT EXISTS invoice_outbox_pending
    ON invoice_outbox (next_attempt_at, event_id) WHERE published_at IS NULL;
