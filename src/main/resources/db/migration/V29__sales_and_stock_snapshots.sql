CREATE TABLE sale_line_items (
 id BIGSERIAL PRIMARY KEY,
 store_id BIGINT NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
 product_id BIGINT REFERENCES products(id) ON DELETE SET NULL,
 order_id VARCHAR(64) NOT NULL,
 line_id VARCHAR(64) NOT NULL,
 clover_item_id VARCHAR(64),
 item_name_snapshot VARCHAR(512),
 sku_snapshot VARCHAR(127),
 unit_price_cents_snapshot BIGINT,
 quantity NUMERIC(18,3) NOT NULL CHECK (quantity > 0),
 quantity_unit VARCHAR(64),
 sold_at TIMESTAMP WITH TIME ZONE NOT NULL,
 UNIQUE(store_id, order_id, line_id)
);
CREATE INDEX sale_line_items_store_time ON sale_line_items(store_id, sold_at);
CREATE TABLE stock_snapshots (
 id BIGSERIAL PRIMARY KEY,
 store_id BIGINT NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
 product_id BIGINT NOT NULL REFERENCES products(id) ON DELETE CASCADE,
 quantity NUMERIC(18,6),
 snapshot_date DATE NOT NULL,
 UNIQUE(store_id, product_id, snapshot_date)
);
CREATE INDEX stock_snapshots_store_date ON stock_snapshots(store_id, snapshot_date);
