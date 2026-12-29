CREATE TABLE IF NOT EXISTS processed_orders (
    event_id UUID PRIMARY KEY,
    order_id BIGINT NOT NULL,
    invoice_id BIGINT UNIQUE
);
