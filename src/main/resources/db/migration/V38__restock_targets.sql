CREATE TABLE restock_targets (
    store_id BIGINT NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    rule_type VARCHAR(8) NOT NULL CHECK (rule_type IN ('CATEGORY','PRODUCT')),
    rule_key VARCHAR(120) NOT NULL,
    target DECIMAL(14,6) NOT NULL CHECK (target > 0),
    PRIMARY KEY (store_id, rule_type, rule_key)
);
