CREATE TABLE fulfillment_batches (
    id VARCHAR(36) PRIMARY KEY,
    started_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE,
    active_slot INTEGER UNIQUE CHECK (active_slot = 1)
);

ALTER TABLE restock_requests ADD COLUMN fulfillment_batch_id VARCHAR(36) REFERENCES fulfillment_batches(id);
ALTER TABLE restock_requests ADD COLUMN packed_at TIMESTAMP WITH TIME ZONE;
CREATE INDEX restock_fulfillment_batch ON restock_requests(fulfillment_batch_id);
