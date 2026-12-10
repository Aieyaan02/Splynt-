CREATE TABLE restock_delivery_invoices (
    order_id VARCHAR(36) PRIMARY KEY REFERENCES restock_requests(id) ON DELETE CASCADE,
    delivered_at TIMESTAMP WITH TIME ZONE NOT NULL,
    issued_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    driver_name VARCHAR(120) NOT NULL,
    stocking_minutes INTEGER CHECK (stocking_minutes >= 0 AND stocking_minutes <= 1440),
    total DECIMAL(12,2) NOT NULL CHECK (total >= 0)
);
