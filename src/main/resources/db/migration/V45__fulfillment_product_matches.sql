CREATE TABLE fulfillment_product_matches (
    first_product_id BIGINT NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    second_product_id BIGINT NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    same_product BOOLEAN NOT NULL,
    PRIMARY KEY (first_product_id, second_product_id),
    CHECK (first_product_id < second_product_id)
);
