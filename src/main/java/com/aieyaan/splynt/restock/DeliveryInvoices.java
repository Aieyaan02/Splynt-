package com.aieyaan.splynt.restock;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import com.aieyaan.splynt.common.PageResult;

@Service
class DeliveryInvoices {
    private final JdbcTemplate db;

    DeliveryInvoices(JdbcTemplate db) {
        this.db = db;
    }

    record Issue(@PastOrPresent OffsetDateTime deliveredAt,
            @NotBlank @Size(max = 120) String driverName,
            @Min(0) @Max(1440) Integer stockingMinutes,
            @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal total) {}

    record Invoice(String orderId, OffsetDateTime deliveredAt, OffsetDateTime issuedAt, String driverName,
            Integer stockingMinutes, BigDecimal total, String currencyCode,
            String paymentStatus, BigDecimal checkAmount, LocalDate checkReceivedOn, OffsetDateTime checkClearedAt, String checkReference) {}

    record Check(@NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal amount,
            @NotNull @PastOrPresent LocalDate receivedOn, @Size(max = 80) String reference) {}

    public void recordCheck(String id, Check check) {
        int updated = db.update("""
            update restock_delivery_invoices set check_amount=?, check_received_on=?, check_reference=?
            where order_id=? and check_received_on is null and total=?
            """, check.amount(), check.receivedOn(), check.reference() == null ? null : check.reference().strip(),
                id, check.amount());
        if (updated != 1) throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Enter the full invoice amount for an invoice with no recorded check.");
    }

    public void clearCheck(String id) {
        int updated = db.update("""
            update restock_delivery_invoices set check_cleared_at=current_timestamp
            where order_id=? and check_received_on is not null and check_cleared_at is null
            """, id);
        if (updated != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "There is no pending check to clear.");
    }

    PageResult<Invoice> forOrder(String id, int page, int size) {
        validatePage(page, size);
        var rows = read(true, " where i.order_id=? order by i.issued_at desc limit ? offset ?", id, size, page * size);
        long total = db.queryForObject("select count(*) from restock_delivery_invoices where order_id=?", Long.class, id);
        return PageResult.of(rows, page, size, total);
    }

    @Transactional
    public void issue(String orderId, Issue request) {
        var rows = db.query("""
            select shelf_stocking, quoted_total, quote_requested, spending_cap from restock_requests
            where id=? and status='DELIVERING' for update
            """, (rs, index) -> new ApprovedOrder(rs.getBoolean("shelf_stocking"),
                    rs.getBigDecimal("quoted_total"), rs.getBoolean("quote_requested"), rs.getBigDecimal("spending_cap")), orderId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only an out-for-delivery order can be invoiced.");
        }
        var order = rows.getFirst();
        if (request.stockingMinutes() != null && !order.shelfStocking()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This order does not include shelf stocking.");
        }
        if (order.shelfStocking() && request.stockingMinutes() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter stocking minutes, or zero if no stocking was done.");
        }
        if (order.quoteRequested() && (order.total() == null || request.total().compareTo(order.total()) > 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The invoice total cannot exceed the approved quote.");
        }
        if (order.spendingCap() != null && request.total().compareTo(order.spendingCap()) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The invoice total cannot exceed the store's spending cap.");
        }
        db.update("""
            insert into restock_delivery_invoices(order_id,delivered_at,driver_name,stocking_minutes,total)
            values (?,?,?,?,?)
            """, orderId, request.deliveredAt() == null ? OffsetDateTime.now(ZoneOffset.UTC) : request.deliveredAt(), request.driverName().strip(), request.stockingMinutes(), request.total());
        db.update("update restock_requests set status='DELIVERED' where id=?", orderId);
    }

    PageResult<Invoice> recent(long storeId, int page, int size) {
        validatePage(page, size);
        var since = OffsetDateTime.now(ZoneOffset.UTC).minusMonths(1);
        var rows = read(false, """
             where r.store_id=? and i.issued_at>=?
             order by i.issued_at desc,i.order_id desc limit ? offset ?
            """, storeId, since, size, page * size);
        long total = db.queryForObject("""
                select count(*) from restock_delivery_invoices i join restock_requests r on r.id=i.order_id
                where r.store_id=? and i.issued_at>=?
                """, Long.class, storeId, since);
        return PageResult.of(rows, page, size, total);
    }

    private static void validatePage(int page, int size) {
        if (page < 0 || page > 100_000 || size < 1 || size > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page must be non-negative and size must be 1–100.");
    }

    private List<Invoice> read(boolean includeReference, String filter, Object... args) {
        return db.query("""
            select i.order_id,i.delivered_at,i.issued_at,i.driver_name,i.stocking_minutes,i.total,r.currency_code,
                   i.check_amount,i.check_received_on,i.check_cleared_at,i.check_reference
            from restock_delivery_invoices i join restock_requests r on r.id=i.order_id
            """ + filter, (rs, index) -> {
                var received = rs.getObject("check_received_on", LocalDate.class);
                var cleared = rs.getObject("check_cleared_at", OffsetDateTime.class);
                String status = cleared != null || rs.getBigDecimal("total").signum() == 0
                        ? "PAID" : received != null ? "CHECK_RECEIVED" : "DUE";
                return new Invoice(rs.getString("order_id"),
                        rs.getObject("delivered_at", OffsetDateTime.class), rs.getObject("issued_at", OffsetDateTime.class),
                        rs.getString("driver_name"), rs.getObject("stocking_minutes", Integer.class),
                        rs.getBigDecimal("total"), rs.getString("currency_code"), status,
                        rs.getBigDecimal("check_amount"), received, cleared, includeReference ? rs.getString("check_reference") : null);
            }, args);
    }

    private record ApprovedOrder(boolean shelfStocking, BigDecimal total, boolean quoteRequested, BigDecimal spendingCap) {}
}
