package com.aieyaan.splynt.insights;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.aieyaan.splynt.clover.*;
import com.aieyaan.splynt.product.ProductRepository;
import com.aieyaan.splynt.tenant.StoreRepository;
import tools.jackson.databind.JsonNode;

@Service
public class CloverSalesSyncService {
    private final CloverInventoryClient client;
    private final CloverOAuthCredentialRepository credentials;
    private final StoreRepository stores;
    private final ProductRepository products;
    private final SalesEventRepository sales;
    private final SaleLineItemRepository snapshots;
    public CloverSalesSyncService(CloverInventoryClient client, CloverOAuthCredentialRepository credentials,
            StoreRepository stores, ProductRepository products, SalesEventRepository sales, SaleLineItemRepository snapshots) {
        this.client = client; this.credentials = credentials; this.stores = stores; this.products = products; this.sales = sales; this.snapshots = snapshots;
    }
    @Transactional
    public void synchronize(Long storeId) {
        stores.findLockedById(storeId).filter(s -> s.isActive()).orElseThrow();
        var connection = credentials.findByStoreId(storeId).orElseThrow();
        OffsetDateTime started = OffsetDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
        OffsetDateTime coverage = connection.getSalesCoverageStart() == null ? started.minusDays(90) : connection.getSalesCoverageStart();
        OffsetDateTime cursor = connection.getSalesSyncedAt() == null ? coverage : connection.getSalesSyncedAt().minusMinutes(5);
        if (connection.getSalesRetryFrom() != null && connection.getSalesRetryFrom().isBefore(cursor))
            cursor = connection.getSalesRetryFrom();
        if (!connection.isSaleSnapshotsBackfilled() && cursor.isAfter(started.minusDays(90))) cursor = started.minusDays(90);
        JsonNode orders = client.getOrdersModifiedSince(storeId, cursor.toInstant().toEpochMilli()).path("elements");
        int skipped = importOrders(storeId, orders, coverage, started);
        connection.recordSalesRetry(cursor, skipped > 0);
        connection.markSalesSynchronized(started, coverage, skipped);
        connection.markSaleSnapshotsBackfilled();
    }
    @Transactional
    public void synchronizeOrder(Long storeId,String orderId,String eventType) {
        stores.findLockedById(storeId).filter(s -> s.isActive()).orElseThrow();
        var connection=credentials.findByStoreId(storeId).filter(CloverOAuthCredential::isConnected).orElseThrow();
        OffsetDateTime now=OffsetDateTime.now();
        OffsetDateTime coverage=connection.getSalesCoverageStart()==null?now.minusDays(90):connection.getSalesCoverageStart();
        JsonNode order=client.getOrder(storeId,orderId);
        if(order==null||!orderId.equals(order.path("id").asText()))throw new IllegalStateException("Invalid Clover order response");
        var orders=new tools.jackson.databind.json.JsonMapper().createArrayNode().add(order);
        importOrders(storeId,orders,coverage,now);
        // A single event must never advance the full-history cursor or claim a complete backfill.
    }
    int importOrders(Long storeId, JsonNode orders, OffsetDateTime coverage, OffsetDateTime started) {
        if (!orders.isArray()) throw new IllegalStateException("Invalid Clover orders response");
        int skipped = 0;
        for (JsonNode order : orders) {
            String id = order.path("id").asText("");
            if (!id.matches("[A-Za-z0-9_-]{1,64}")) throw new IllegalStateException("Invalid Clover order identifier");
            // Replace each changed order atomically: retries do not double-count, refunds remove prior sales.
            sales.deleteByStoreIdAndOrderId(storeId, id);
            snapshots.deleteByStoreIdAndOrderId(storeId, id);
            snapshots.flush();
            sales.flush();
            long created = order.path("createdTime").asLong(0);
            if (!"PAID".equals(order.path("paymentState").asText()) || order.path("testMode").asBoolean(false)
                    || order.path("deletedTimestamp").asLong(0) > 0) continue;
            if (created <= 0) { skipped++; continue; }
            OffsetDateTime occurred = OffsetDateTime.ofInstant(Instant.ofEpochMilli(created), ZoneOffset.UTC);
            if (occurred.isBefore(coverage)) continue;
            if (occurred.isAfter(started.plusMinutes(5))) { skipped++; continue; }
            JsonNode lines = client.getOrderLines(storeId, id).path("elements");
            if (!lines.isArray()) throw new IllegalStateException("Invalid Clover order lines response");
            for (JsonNode line : lines) {
                String lineId = line.path("id").asText("");
                String itemId = line.path("item").path("id").asText("");
                if (line.path("refunded").asBoolean(false) || line.path("exchanged").asBoolean(false)
                        || line.path("isOrderFee").asBoolean(false)) continue;
                if (!lineId.matches("[A-Za-z0-9_-]{1,64}") || itemId.length()>64) { skipped++; continue; }
                var product = itemId.isBlank() ? java.util.Optional.<com.aieyaan.splynt.product.Product>empty() : products.findByStoreIdAndCloverItemId(storeId, itemId);
                BigDecimal units = units(line);
                if (units == null) { skipped++; continue; }
                // Only line-level sale fields are historical evidence. Expanded catalog fields can change.
                JsonNode price = line.path("price");
                Long cents = price.isIntegralNumber() && price.canConvertToLong() ? price.asLong() : null;
                snapshots.save(new SaleLineItem(storeId, product.map(p -> p.getId()).orElse(null), id, lineId,
                        itemId.isBlank()?null:itemId, snapshotText(line,"name",512), snapshotText(line,"sku",127), cents,
                        units, quantityUnit(line), occurred));
                if (product.isEmpty()) { skipped++; continue; }
                sales.save(new SalesEvent(storeId, product.get().getId(), id, lineId, units, occurred, quantityUnit(line)));
            }
        }
        return skipped;
    }
    private static String snapshotText(JsonNode line,String field,int max) {
        JsonNode value=line.path(field);
        if(!value.isTextual() || value.asText().isBlank()) return null;
        String text=value.asText(); return text.length()<=max?text:null;
    }
    static String quantityUnit(JsonNode line) {
        String unit = line.path("unitName").asText("").trim().toLowerCase(java.util.Locale.ROOT);
        if (!unit.isBlank()) return unit.length() <= 64 ? unit : null;
        // Only the sale snapshot can identify its historical measurement; never infer
        // a past weighted unit from the product's current catalog settings.
        return "PER_UNIT".equals(line.path("item").path("priceType").asText()) ? null : "items";
    }
    static BigDecimal units(JsonNode line) {
        BigDecimal value;
        if (line.path("quantitySold").isNumber()) value = line.path("quantitySold").decimalValue();
        else if (!line.path("unitName").asText("").isBlank()
                || "PER_UNIT".equals(line.path("item").path("priceType").asText())) {
            if (!line.path("unitQty").isNumber()) return null;
            value = line.path("unitQty").decimalValue().movePointLeft(3);
        } else value = BigDecimal.ONE; // Each ordinary line item represents one unit; unitQty is not a multiplier.
        try {
            value = value.setScale(3, RoundingMode.UNNECESSARY);
            return value.signum() > 0 && value.precision() <= 18 ? value : null;
        } catch (ArithmeticException ex) { return null; }
    }
}
