CREATE TABLE clover_webhook_jobs (
 id VARCHAR(64) PRIMARY KEY,
 store_id BIGINT NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
 merchant_id VARCHAR(64) NOT NULL,
 object_id VARCHAR(80) NOT NULL,
 event_type VARCHAR(16) NOT NULL,
 event_time BIGINT NOT NULL,
 state VARCHAR(16) NOT NULL DEFAULT 'PENDING',
 attempts INTEGER NOT NULL DEFAULT 0,
 available_at TIMESTAMP WITH TIME ZONE NOT NULL,
 created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX clover_webhook_due ON clover_webhook_jobs(state,available_at);
