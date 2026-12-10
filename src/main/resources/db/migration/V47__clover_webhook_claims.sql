ALTER TABLE clover_webhook_jobs ADD COLUMN claim_token VARCHAR(36);

CREATE INDEX clover_webhook_store_pending
    ON clover_webhook_jobs (store_id, merchant_id, state, available_at);
