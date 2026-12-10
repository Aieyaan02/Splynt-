ALTER TABLE restock_requests ADD COLUMN preferred_wholesaler VARCHAR(200);
ALTER TABLE restock_requests ADD COLUMN priority_delivery BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE restock_requests ADD COLUMN submitted_at TIMESTAMP WITH TIME ZONE;

UPDATE restock_requests SET submitted_at = created_at WHERE status <> 'DRAFT';
