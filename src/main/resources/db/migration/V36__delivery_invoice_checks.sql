ALTER TABLE restock_delivery_invoices ADD COLUMN check_amount DECIMAL(12,2);
ALTER TABLE restock_delivery_invoices ADD COLUMN check_received_on DATE;
ALTER TABLE restock_delivery_invoices ADD COLUMN check_reference VARCHAR(80);
ALTER TABLE restock_delivery_invoices ADD COLUMN check_cleared_at TIMESTAMP WITH TIME ZONE;
