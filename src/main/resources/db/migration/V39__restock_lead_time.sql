ALTER TABLE stores ADD COLUMN restock_lead_days INTEGER NOT NULL DEFAULT 3
    CHECK (restock_lead_days BETWEEN 1 AND 30);
