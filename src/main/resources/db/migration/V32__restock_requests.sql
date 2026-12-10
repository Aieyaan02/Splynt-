CREATE TABLE restock_requests (
    id VARCHAR(36) PRIMARY KEY,
    store_id BIGINT NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    status VARCHAR(16) NOT NULL,
    shelf_stocking BOOLEAN NOT NULL,
    currency_code VARCHAR(3) NOT NULL,
    quoted_total DECIMAL(12,2),
    items TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX restock_store_recent ON restock_requests(store_id, created_at);
