ALTER TABLE fulfillment_batches ADD COLUMN worker_id BIGINT REFERENCES app_users(id) ON DELETE SET NULL;
ALTER TABLE restock_requests ADD COLUMN arrival_reported_at TIMESTAMP WITH TIME ZONE;
CREATE INDEX fulfillment_batch_worker ON fulfillment_batches(worker_id);
