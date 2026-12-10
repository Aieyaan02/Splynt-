package com.aieyaan.splynt.restock;

import com.aieyaan.splynt.clover.CloverOAuthCredentialRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/stores/{storeId}/restock/forecast")
@PreAuthorize("@storeAuthorizationService.canManage(authentication, #storeId)")
public class RestockForecastController {
    private static final int WINDOW_DAYS = 14;
    private final JdbcTemplate db;
    private final CloverOAuthCredentialRepository connections;
    private final boolean salesEnabled;

    public RestockForecastController(JdbcTemplate db, CloverOAuthCredentialRepository connections,
            @Value("${splynt.sales.enabled:false}") boolean salesEnabled) {
        this.db = db;
        this.connections = connections;
        this.salesEnabled = salesEnabled;
    }

    public record Suggestion(long productId, BigDecimal dailySales, BigDecimal expectedUnits) {}
    public record Forecast(int leadDays, int historyDays, String status, List<Suggestion> suggestions,
            int page, int size, long totalItems, boolean hasMore) {}
    public record Settings(@Min(1) @Max(30) int leadDays) {}

    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@PathVariable long storeId, @Valid @RequestBody Settings settings) {
        db.update("update stores set restock_lead_days=? where id=?", settings.leadDays(), storeId);
    }

    @GetMapping
    public Forecast forecast(@PathVariable long storeId, @RequestParam(defaultValue = "0") int page) {
        if (page < 0 || page > 100_000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page is out of range.");
        final int size = 100;
        int leadDays = db.queryForObject("select restock_lead_days from stores where id=?", Integer.class, storeId);
        var connection = connections.findByStoreId(storeId).filter(value -> value.isConnected()).orElse(null);
        if (!salesEnabled || connection == null) return new Forecast(leadDays, WINDOW_DAYS, "NO_SALES", List.of(), page, size, 0, false);
        var now = OffsetDateTime.now(ZoneOffset.UTC);
        var freshSince = now.minusDays(1);
        if (connection.getLastSyncedAt() == null || connection.getLastSyncedAt().isBefore(freshSince)
                || connection.getLastSyncError() != null) {
            return new Forecast(leadDays, WINDOW_DAYS, "STALE_STOCK", List.of(), page, size, 0, false);
        }
        var end = connection.getSalesSyncedAt();
        if (end == null || end.isBefore(freshSince) || end.isAfter(now) || connection.getSalesSyncError() != null
                || connection.getSalesCoverageStart() == null
                || connection.getSalesCoverageStart().isAfter(end.minusDays(WINDOW_DAYS))) {
            return new Forecast(leadDays, WINDOW_DAYS, "LIMITED_SALES", List.of(), page, size, 0, false);
        }
        String eligible = """
            from sales_events e join products p on p.id=e.product_id and p.store_id=e.store_id
            where e.store_id=? and e.occurred_at>=? and e.occurred_at<? and p.active=true and p.source='CLOVER'
              and (p.stock_known=false or p.quantity <= p.reorder_level)
            group by e.product_id
            having count(distinct cast(e.occurred_at as date))>=3
               and sum(case when e.quantity_unit='items' then 0 else 1 end)=0
            """;
        long total = db.queryForObject("select count(*) from (select e.product_id " + eligible + ") eligible_products",
                Long.class, storeId, end.minusDays(WINDOW_DAYS), end);
        var suggestions = db.query("""
            with sales as (
                select e.product_id, sum(e.units) as units
                from sales_events e
                where e.store_id=? and e.occurred_at>=? and e.occurred_at<?
                group by e.product_id
                having count(distinct cast(e.occurred_at as date))>=3
                   and sum(case when e.quantity_unit='items' then 0 else 1 end)=0
            )
            select sales.product_id, sales.units
            from sales join products p on p.id=sales.product_id
            where p.active=true and p.source='CLOVER'
              and (p.stock_known=false or p.quantity <= p.reorder_level)
            order by case when p.stock_known=true and p.quantity<=0 then 0
                          when p.stock_known=true then 1 else 2 end,
                     case when p.stock_known=true and sales.units>0
                          then p.quantity / sales.units else null end asc nulls last,
                     sales.units desc, sales.product_id asc
            limit ? offset ?
            """, (rs, row) -> {
                BigDecimal units = rs.getBigDecimal("units");
                BigDecimal days = BigDecimal.valueOf(WINDOW_DAYS);
                return new Suggestion(rs.getLong("product_id"), units.divide(days, 3, RoundingMode.HALF_UP),
                        units.multiply(BigDecimal.valueOf(leadDays)).divide(days, 0, RoundingMode.CEILING));
            }, storeId, end.minusDays(WINDOW_DAYS), end, size, page * size);
        return new Forecast(leadDays, WINDOW_DAYS, "READY", suggestions, page, size, total, ((long) page + 1) * size < total);
    }
}
