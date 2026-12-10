CREATE TABLE restock_damage_claims (
    id VARCHAR(36) PRIMARY KEY,
    order_id VARCHAR(36) NOT NULL REFERENCES restock_requests(id) ON DELETE CASCADE,
    product_id BIGINT NOT NULL,
    quantity DECIMAL(14,6) NOT NULL,
    description VARCHAR(1000) NOT NULL,
    status VARCHAR(12) NOT NULL DEFAULT 'PENDING',
    UNIQUE (order_id, product_id)
);

CREATE TABLE restock_damage_photos (
    claim_id VARCHAR(36) NOT NULL REFERENCES restock_damage_claims(id) ON DELETE CASCADE,
    position INTEGER NOT NULL,
    photo_type VARCHAR(16) NOT NULL,
    photo TEXT NOT NULL,
    PRIMARY KEY (claim_id, position)
);
