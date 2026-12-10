package com.aieyaan.splynt.insights;

import java.math.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.aieyaan.splynt.clover.CloverOAuthCredentialRepository;
import com.aieyaan.splynt.product.*;
import com.aieyaan.splynt.tenant.*;

@Service
public class InsightsService {
    private final SalesEventRepository sales;
    private final ProductRepository products;
    private final StoreRepository stores;
    private final CloverOAuthCredentialRepository connections;
    public InsightsService(SalesEventRepository sales, ProductRepository products, StoreRepository stores,
            CloverOAuthCredentialRepository connections) {
        this.sales = sales; this.products = products; this.stores = stores; this.connections = connections;
    }
    @Transactional(readOnly = true)
    public Insights read(Long storeId) {
        Store store = stores.findById(storeId).filter(Store::isActive).orElseThrow();
        var connection = connections.findByStoreId(storeId);
        var coverage = connection.map(c -> c.getSalesCoverageStart()).orElse(null);
        var synced = connection.map(c -> c.getSalesSyncedAt()).orElse(null);
        String syncError = connection.map(c -> c.getSalesSyncError()).orElse(null);
        ZoneId zone = ZoneId.of(store.getTimezone());
        AnalysisWindow window = analysisWindow(coverage, synced, zone, Instant.now());
        ZonedDateTime start = window.start().atStartOfDay(zone);
        ZonedDateTime end = window.end().atStartOfDay(zone);
        var events = sales.findWindow(storeId, YearMonth.from(end).minusMonths(24).atDay(1).atStartOfDay(zone).toOffsetDateTime(), end.toOffsetDateTime());
        Set<Long> soldProductIds = events.stream().map(SalesEvent::getProductId)
                .collect(java.util.stream.Collectors.toSet());
        Map<Long, Product> catalog = new HashMap<>();
        if (!soldProductIds.isEmpty()) {
            products.findActiveByStoreIdAndIdIn(storeId, soldProductIds)
                    .forEach(p -> catalog.put(p.getId(), p));
        }
        Summary summary = calculate(events, catalog, zone, start.toLocalDate(), end.toLocalDate());
        var history = HistoricalSalesAnalysis.calculate(events, catalog, zone, coverage, end.toLocalDate());
        String location = java.util.stream.Stream.of(store.getCity(), store.getState(), store.getCountryCode())
                .filter(s -> s != null && !s.isBlank()).collect(java.util.stream.Collectors.joining(", "));
        return new Insights(store.getName(), location, zone.getId(), synced, syncError,
                start.toLocalDate(), end.toLocalDate(), summary,
                "Paid, non-refunded Clover order lines only. Timing reflects order creation, not checkout time. Only full local calendar days covered by the last successful import are included.",
                history.status(), history);
    }
    // A failed or stopped importer must not turn missing days into zero-sale days.
    static AnalysisWindow analysisWindow(OffsetDateTime coverage, OffsetDateTime synced, ZoneId zone, Instant now) {
        LocalDate today = now.atZone(zone).toLocalDate();
        LocalDate end = synced == null ? today : synced.atZoneSameInstant(zone).toLocalDate();
        if (end.isAfter(today)) end = today;
        if (coverage == null || synced == null) return new AnalysisWindow(end, end);
        ZonedDateTime localCoverage = coverage.atZoneSameInstant(zone);
        LocalDate firstCompleteDay = localCoverage.toLocalDate();
        if (!localCoverage.toInstant().equals(firstCompleteDay.atStartOfDay(zone).toInstant())) {
            firstCompleteDay = firstCompleteDay.plusDays(1);
        }
        LocalDate start = end.minusDays(30);
        if (firstCompleteDay.isAfter(start)) start = firstCompleteDay;
        if (start.isAfter(end)) start = end;
        return new AnalysisWindow(start, end);
    }
    record AnalysisWindow(LocalDate start, LocalDate end) {}
    static Summary calculate(List<SalesEvent> events, Map<Long, Product> catalog, ZoneId zone, LocalDate start, LocalDate end) {
        int days = (int) ChronoUnit.DAYS.between(start, end);
        Map<Long, BigDecimal> totals = new HashMap<>();
        Map<Long, Set<String>> quantityUnits = new HashMap<>();
        Map<Long, Set<String>> productOrders = new HashMap<>();
        BigDecimal[] hourlyOrders = new BigDecimal[24]; Arrays.fill(hourlyOrders, BigDecimal.ZERO);
        BigDecimal[] weekdayOrders = new BigDecimal[7]; Arrays.fill(weekdayOrders, BigDecimal.ZERO);
        BigDecimal[] hourly = new BigDecimal[24]; Arrays.fill(hourly, BigDecimal.ZERO);
        BigDecimal[] weekdays = new BigDecimal[7]; Arrays.fill(weekdays, BigDecimal.ZERO);
        Set<String> orders = new HashSet<>();
        for (SalesEvent event : events) {
            var local = event.getOccurredAt().atZoneSameInstant(zone);
            if (local.toLocalDate().isBefore(start) || !local.toLocalDate().isBefore(end)) continue;
            totals.merge(event.getProductId(), event.getUnits(), BigDecimal::add);
            quantityUnits.computeIfAbsent(event.getProductId(), ignored -> new HashSet<>()).add(Objects.toString(event.getQuantityUnit(), "unknown"));
            hourly[local.getHour()] = hourly[local.getHour()].add(event.getUnits());
            int day = local.getDayOfWeek().getValue() - 1;
            weekdays[day] = weekdays[day].add(event.getUnits());
            productOrders.computeIfAbsent(event.getProductId(), ignored -> new HashSet<>()).add(event.getOrderId());
            if (orders.add(event.getOrderId())) {
                hourlyOrders[local.getHour()] = hourlyOrders[local.getHour()].add(BigDecimal.ONE);
                weekdayOrders[day] = weekdayOrders[day].add(BigDecimal.ONE);
            }
        }
        boolean sufficient = days >= 14 && orders.size() >= 30;
        long totalTopProducts = totals.keySet().stream().filter(catalog::containsKey).count();
        List<ProductInsight> leaders = totals.entrySet().stream().filter(e -> catalog.containsKey(e.getKey()))
                .sorted(Comparator.<Map.Entry<Long, BigDecimal>>comparingInt(e -> productOrders.get(e.getKey()).size()).reversed().thenComparing(Map.Entry::getKey)).limit(10)
                .map(e -> {
                    Product p = catalog.get(e.getKey());
                    Set<String> observedUnits = quantityUnits.get(e.getKey());
                    boolean comparable = observedUnits.size() == 1 && !observedUnits.contains("unknown");
                    String unit = comparable ? observedUnits.iterator().next() : "Mixed or unknown units";
                    String stockUnit = p.getCloverDetails() != null && "PER_UNIT".equals(p.getCloverDetails().priceType())
                            ? Objects.toString(p.getCloverDetails().unitName(), "unknown").trim().toLowerCase(Locale.ROOT) : "items";
                    BigDecimal velocity = sufficient && comparable ? e.getValue().divide(BigDecimal.valueOf(days), 3, RoundingMode.HALF_UP) : null;
                    BigDecimal cover = !p.isStockKnown() || !unit.equals(stockUnit) || velocity == null || velocity.signum() == 0 ? null
                            : p.getQuantity().max(BigDecimal.ZERO).divide(velocity, 1, RoundingMode.HALF_UP);
                    return new ProductInsight(p.getId(), p.getName(), comparable ? e.getValue() : null, velocity, cover, p.isStockKnown() && unit.equals(stockUnit) ? p.getQuantity() : null, productOrders.get(e.getKey()).size(), unit);
                }).toList();
        BigDecimal total = totals.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Summary(days, orders.size(), total, sufficient, leaders, (int) totalTopProducts, totalTopProducts > leaders.size(),
                List.of(hourly), List.of(weekdays), List.of(hourlyOrders), List.of(weekdayOrders));
    }
    public record ProductInsight(Long productId, String name, BigDecimal units, BigDecimal unitsPerDay, BigDecimal estimatedDaysRemaining, BigDecimal currentStock, int orders, String unit) {
        public ProductInsight(Long id, String name, BigDecimal units, BigDecimal perDay, BigDecimal cover, BigDecimal stock) {
            this(id, name, units, perDay, cover, stock, 0, "items");
        }
    }
    public record Summary(int completeDays, int orders, BigDecimal units, boolean sufficientForVelocity,
            List<ProductInsight> topProducts, int totalTopProducts, boolean topProductsHasMore,
            List<BigDecimal> hourlyUnits, List<BigDecimal> weekdayUnits,
            List<BigDecimal> hourlyOrders, List<BigDecimal> weekdayOrders) {
        public Summary(int days, int orders, BigDecimal units, boolean sufficient, List<ProductInsight> products,
                List<BigDecimal> hours, List<BigDecimal> weekdays, List<BigDecimal> orderHours, List<BigDecimal> orderWeekdays) {
            this(days, orders, units, sufficient, products, products.size(), false, hours, weekdays, orderHours, orderWeekdays);
        }
        public Summary(int days, int orders, BigDecimal units, boolean sufficient, List<ProductInsight> products,
                List<BigDecimal> hours, List<BigDecimal> weekdays) {
            this(days, orders, units, sufficient, products, products.size(), false, hours, weekdays, Collections.nCopies(24, BigDecimal.ZERO), Collections.nCopies(7, BigDecimal.ZERO));
        }
    }
    public record Insights(String storeName, String location, String timezone, OffsetDateTime lastSyncedAt, String syncError,
            LocalDate from, LocalDate untilExclusive, Summary summary, String methodology, String seasonalStatus, HistoricalSalesAnalysis.History history) {}
}
