package com.aieyaan.splynt.restock;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import com.aieyaan.splynt.common.PageResult;
import tools.jackson.databind.json.JsonMapper;

@Service
public class RestockService {
    private final JdbcTemplate db;
    private final ProductMatches matches;
    private final JsonMapper json = new JsonMapper();

    public RestockService(JdbcTemplate db, ProductMatches matches) {
        this.db = db;
        this.matches = matches;
    }

    public record Selection(@NotNull Long productId,
            @NotNull @DecimalMin("0.000001") @Digits(integer = 8, fraction = 6) BigDecimal quantity) {}
    public record Draft(boolean shelfStocking, Boolean quoteRequested, Boolean priorityDelivery, @Size(max = 200) String preferredWholesaler,
            @Size(max = 120) String wholesalerAccountReference, @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal spendingCap,
            @NotEmpty @Size(max = 5000) List<@NotNull @Valid Selection> items) {}
    public record Item(long productId, String name, String barcode, BigDecimal quantity) {}
    public record ReceivedItem(@NotNull Long productId,
            @NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 6) BigDecimal usable,
            @NotNull @DecimalMin("0") @Digits(integer = 8, fraction = 6) BigDecimal damaged) {}
    public record Receipt(@NotEmpty @Size(max = 100) List<@NotNull @Valid ReceivedItem> items) {}
    public record Order(String id, long storeId, String storeName, String status,
            boolean shelfStocking, String currencyCode, BigDecimal quotedTotal, List<Item> items, Receipt receipt, OffsetDateTime estimatedArrival,
            OffsetDateTime submittedAt, boolean priorityDelivery, String preferredWholesaler, String wholesalerAccountReference, BigDecimal spendingCap, boolean quoteRequested, OffsetDateTime packedAt, OffsetDateTime arrivedAt, String batchId) {}

    private static final String SELECT = """
        select r.id, r.store_id, s.name, r.status, r.shelf_stocking, r.currency_code, r.quoted_total, r.items, r.receipt, r.estimated_arrival, r.submitted_at, r.priority_delivery, r.preferred_wholesaler, r.wholesaler_account_reference, r.spending_cap, r.quote_requested, r.packed_at, r.arrival_reported_at, r.fulfillment_batch_id
        from restock_requests r join stores s on s.id=r.store_id
        """;

    public PageResult<Order> list(long store, int page) {
        validatePage(page);
        var items = read(SELECT + " where r.store_id=? order by case when r.status='DRAFT' then 0 else 1 end, r.created_at desc, r.id limit 50 offset ?", store, page * 50);
        long total = db.queryForObject("select count(*) from restock_requests where store_id=?", Long.class, store);
        return PageResult.of(items, page, 50, total);
    }

    /** Internal compatibility helper. HTTP list responses use PageResult. */
    List<Order> list(long store) { return list(store, 0).items(); }

    public PageResult<Order> fulfillment(int page) {
        validatePage(page);
        var items = read(SELECT + """
             where r.status <> 'DRAFT'
             order by r.submitted_at desc, r.id
             limit 50 offset ?
            """, page * 50);
        long total = db.queryForObject("select count(*) from restock_requests where status <> 'DRAFT'", Long.class);
        return PageResult.of(items, page, 50, total);
    }

    private static void validatePage(int page) {
        if (page < 0 || page > 10_000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page is out of range.");
    }

    public record ShoppingLine(long productId, String name, String barcode, BigDecimal quantity, boolean review, List<Allocation> allocations) {}

    public record Allocation(String orderId, long storeId, String storeName, BigDecimal quantity) {}
    public record ShoppingPlan(List<ShoppingLine> items, List<Order> orders,
            long itemTotal, int itemPage, boolean itemHasMore) {}
    public record Batch(String id, OffsetDateTime startedAt, ShoppingPlan plan, int waiting, String workerEmail,
            long planOrderTotal, int planPage, boolean planHasMore) {}
    private record BatchHeader(String id, OffsetDateTime startedAt, String workerEmail) {}

    @Transactional(readOnly = true)
    public Batch activeBatch(int page) { return activeBatch(page, 0); }

    @Transactional(readOnly = true)
    public Batch activeBatch(int page, int itemPage) {
        validatePage(page);
        validatePage(itemPage);
        var batch = db.query("""
            select b.id, b.started_at, u.email from fulfillment_batches b
            left join app_users u on u.id=b.worker_id where b.active_slot=1
            """, (rs, row) -> new BatchHeader(rs.getString("id"), rs.getObject("started_at", OffsetDateTime.class), rs.getString("email")))
                .stream().findFirst().orElse(null);
        if (batch == null) {
            long waitingTotal = db.queryForObject("select count(*) from restock_requests where fulfillment_batch_id is null and status in ('APPROVED','SHOPPING')", Long.class);
            var waiting = read(SELECT + """
                where r.fulfillment_batch_id is null and r.status in ('APPROVED','SHOPPING')
                order by r.priority_delivery desc, r.submitted_at, r.id
                limit 100 offset ?
                """, page * 100);
            return new Batch(null, null, combine(waiting, itemPage), Math.toIntExact(waitingTotal), null,
                    waitingTotal, page, ((long) page + 1) * 100 < waitingTotal);
        }
        int waiting = db.queryForObject("""
            select count(*) from restock_requests
            where fulfillment_batch_id is null and status in ('APPROVED','SHOPPING')
            """, Integer.class);
        var orders = read(SELECT + """
            where r.fulfillment_batch_id=? order by r.priority_delivery desc, r.submitted_at, r.id limit 100 offset ?
            """, batch.id(), page * 100);
        long orderTotal = db.queryForObject("select count(*) from restock_requests where fulfillment_batch_id=?", Long.class, batch.id());
        return new Batch(batch.id(), batch.startedAt(), combine(orders, itemPage), waiting, batch.workerEmail(),
                orderTotal, page, ((long) page + 1) * 100 < orderTotal);
    }

    public Batch activeBatch() { return activeBatch(0); }

    @Transactional
    public void startBatch() {
        String id = UUID.randomUUID().toString();
        try {
            db.update("insert into fulfillment_batches(id, active_slot) values (?,1)", id);
        } catch (org.springframework.dao.DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A shopping batch is already active.");
        }
        int orders = db.update("""
            update restock_requests set fulfillment_batch_id=?
            where id in (
                select id from restock_requests
                where fulfillment_batch_id is null and status in ('APPROVED','SHOPPING')
                order by priority_delivery desc, submitted_at, id limit 100
            )
            """, id);
        if (orders == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "There are no orders ready to batch.");
    }

    @Transactional
    public void finishBatch(String id) {
        requireChange(db.update("""
            update fulfillment_batches set completed_at=current_timestamp, active_slot=null
            where id=? and active_slot=1 and not exists (
                select 1 from restock_requests where fulfillment_batch_id=? and status in ('APPROVED','SHOPPING')
            )
            """, id, id));
    }

    public void pack(String batchId, String orderId, boolean packed) {
        requireChange(db.update("""
            update restock_requests set packed_at=case when ? then current_timestamp else null end
            where id=? and fulfillment_batch_id=? and status in ('APPROVED','SHOPPING')
              and exists (select 1 from fulfillment_batches where id=? and active_slot=1)
            """, packed, orderId, batchId, batchId));
    }

    public record WorkerOrder(String id, long storeId, String storeName, String status,
            boolean shelfStocking, boolean priorityDelivery, String preferredWholesaler, String wholesalerAccountReference, BigDecimal spendingCap,
            List<Item> items, OffsetDateTime packedAt, OffsetDateTime arrivedAt, String address) {}

    public record WorkerBatch(String id, List<ShoppingLine> items, List<WorkerOrder> orders,
            long itemTotal, int itemPage, boolean itemHasMore,
            long orderTotal, int orderPage, boolean orderHasMore) {}

    public void assignWorker(String batchId, String email) {
        Long workerId = null;
        if (email != null && !email.isBlank()) {
            workerId = db.queryForList("""
                select id from app_users where lower(email)=lower(?) and enabled=true and email_verified=true
                """, Long.class, email.strip()).stream().findFirst().orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use an enabled account with a verified email."));
        }
        requireChange(db.update("update fulfillment_batches set worker_id=? where id=?", workerId, batchId));
    }

    @Transactional(readOnly = true)
    public WorkerBatch workerBatch(long workerId, int orderPage, int itemPage) {
        validatePage(orderPage);
        validatePage(itemPage);
        var ids = db.queryForList("""
            select b.id from fulfillment_batches b where b.worker_id=? and
                (b.active_slot=1 or exists (select 1 from restock_requests r
                    where r.fulfillment_batch_id=b.id and r.status='DELIVERING'))
            order by b.started_at asc, b.id limit 1
            """, String.class, workerId);
        if (ids.isEmpty()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No batch is assigned to this account.");
        String id = ids.getFirst();
        var orders = read(SELECT + """
            join fulfillment_batches b on b.id=r.fulfillment_batch_id
            where b.id=? and b.worker_id=? and r.status in ('APPROVED','SHOPPING','DELIVERING')
            order by r.priority_delivery desc, r.submitted_at, r.id limit 100 offset ?
            """, id, workerId, orderPage * 100);
        long orderTotal = db.queryForObject("""
            select count(*) from restock_requests r join fulfillment_batches b on b.id=r.fulfillment_batch_id
            where b.id=? and b.worker_id=? and r.status in ('APPROVED','SHOPPING','DELIVERING')
            """, Long.class, id, workerId);
        var details = db.query("""
            select r.id, r.arrival_reported_at, r.delivery_address_snapshot, s.address_line_1, s.address_line_2, s.city, s.state, s.postal_code, s.country_code
            from restock_requests r join stores s on s.id=r.store_id
            join fulfillment_batches b on b.id=r.fulfillment_batch_id where b.id=? and b.worker_id=?
            """, (rs, row) -> new WorkerStop(rs.getString("id"),
                rs.getObject("arrival_reported_at", OffsetDateTime.class),
                rs.getString("delivery_address_snapshot") != null ? rs.getString("delivery_address_snapshot") : rs.getString("address_line_1") == null ? null : java.util.stream.Stream.of(rs.getString("address_line_1"),
                    rs.getString("address_line_2"), rs.getString("city"), rs.getString("state"), rs.getString("postal_code"),
                    rs.getString("country_code")).filter(value -> value != null && !value.isBlank())
                    .collect(java.util.stream.Collectors.joining(", "))),
                id, workerId).stream().collect(java.util.stream.Collectors.toMap(WorkerStop::id, stop -> stop));
        var workerOrders = orders.stream().filter(order -> details.containsKey(order.id())).map(order -> {
            var stop = details.get(order.id());
            return new WorkerOrder(order.id(), order.storeId(), order.storeName(), order.status(),
                    order.shelfStocking(), order.priorityDelivery(),
                    needsPacking(order) ? order.preferredWholesaler() : null,
                    needsPacking(order) ? order.wholesalerAccountReference() : null, order.spendingCap(),
                    order.items(), order.packedAt(), stop.arrivedAt(),
                    "DELIVERING".equals(order.status()) ? stop.address() : null);
        }).toList();
        ShoppingPlan plan = combine(orders, itemPage);
        return new WorkerBatch(id, plan.items(), workerOrders, plan.itemTotal(), itemPage, plan.itemHasMore(),
                orderTotal, orderPage, ((long) orderPage + 1) * 100 < orderTotal);
    }

    public WorkerBatch workerBatch(long workerId, int itemPage) { return workerBatch(workerId, 0, itemPage); }
    public WorkerBatch workerBatch(long workerId) { return workerBatch(workerId, 0, 0); }

    private record WorkerStop(String id, OffsetDateTime arrivedAt, String address) {}

    @Transactional
    public void workerUpdate(long workerId, String batchId, String orderId, String action) {
        if (db.queryForList("select id from fulfillment_batches where id=? and worker_id=? for update",
                String.class, batchId, workerId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        String update = switch (action) {
            case "pack" -> "packed_at=current_timestamp where id=? and fulfillment_batch_id=? and status in ('APPROVED','SHOPPING')";
            case "dispatch" -> "status='DELIVERING' where id=? and fulfillment_batch_id=? and packed_at is not null and status in ('APPROVED','SHOPPING')";
            case "arrive" -> "arrival_reported_at=current_timestamp where id=? and fulfillment_batch_id=? and status='DELIVERING' and arrival_reported_at is null";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        };
        requireChange(db.update("update restock_requests set " + update, orderId, batchId));
    }

    public List<Item> matchPair(long first, long second) {
        if (first == second) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose two different products.");
        var items = new java.util.HashMap<Long, Item>();
        for (var order : activeBatch().plan().orders()) {
            for (var item : order.items()) {
                if (item.productId() == first || item.productId() == second) items.putIfAbsent(item.productId(), item);
            }
        }
        if (items.size() != 2) throw new ResponseStatusException(HttpStatus.CONFLICT, "Refresh the current shopping list and try again.");
        return List.of(items.get(first), items.get(second));
    }

    private ShoppingPlan combine(List<Order> orders, int itemPage) {
        var shoppingOrders = orders.stream().filter(RestockService::needsPacking)
                .filter(order -> order.packedAt() == null).toList();
        var groups = new ProductMatches.Groups(matches.decisions());
        var candidates = new LinkedHashMap<List<String>, java.util.Set<Long>>();
        for (var order : shoppingOrders) {
            for (var item : order.items()) {
                String barcode = item.barcode() == null ? "" : item.barcode().strip();
                String name = item.name().strip().replaceAll("\\s+", " ").toLowerCase(java.util.Locale.ROOT);
                var key = isGtin(barcode) ? List.of("0".repeat(14 - barcode.length()) + barcode) : List.of(name, barcode);
                candidates.computeIfAbsent(key, ignored -> new java.util.LinkedHashSet<>()).add(item.productId());
            }
        }
        for (var ids : candidates.values()) {
            var representatives = new ArrayList<Long>();
            for (long id : ids) {
                for (long representative : representatives) {
                    groups.suggest(id, representative);
                    if (groups.same(id, representative)) break;
                }
                if (representatives.stream().noneMatch(other -> groups.same(other, id))) representatives.add(id);
            }
        }
        var lines = new LinkedHashMap<Long, ShoppingLine>();
        for (var order : shoppingOrders) {
            for (var item : order.items()) {
                String barcode = item.barcode() == null ? "" : item.barcode().strip();
                var allocations = new ArrayList<Allocation>();
                allocations.add(new Allocation(order.id(), order.storeId(), order.storeName(), item.quantity()));
                var line = new ShoppingLine(item.productId(), item.name(), barcode, item.quantity(), !isGtin(barcode), allocations);
                lines.merge(groups.root(item.productId()), line, this::joinLines);
            }
        }
        var items = new ArrayList<>(lines.values());
        items.sort(java.util.Comparator.comparing(ShoppingLine::name, String.CASE_INSENSITIVE_ORDER));
        long total = items.size();
        int from = Math.min(items.size(), itemPage * 100);
        int to = Math.min(items.size(), from + 100);
        return new ShoppingPlan(List.copyOf(items.subList(from, to)), orders, total, itemPage,
                (long) (itemPage + 1) * 100 < total);
    }

    private static boolean needsPacking(Order order) {
        return "APPROVED".equals(order.status()) || "SHOPPING".equals(order.status());
    }

    private ShoppingLine joinLines(ShoppingLine previous, ShoppingLine next) {
        previous.allocations().addAll(next.allocations());
        return new ShoppingLine(previous.productId(), previous.name(), previous.barcode(), previous.quantity().add(next.quantity()),
                previous.review(), previous.allocations());
    }

    private static boolean isGtin(String barcode) {
        if (!barcode.matches("(?:[0-9]{8}|[0-9]{12,14})")) return false;
        int sum = 0;
        int weight = 1;
        for (int index = barcode.length() - 1; index >= 0; index--) {
            sum += (barcode.charAt(index) - '0') * weight;
            weight = 4 - weight;
        }
        return sum % 10 == 0;
    }

    public PageResult<Order> deliveryQueue(int page) {
        validatePage(page);
        var items = read(SELECT + """
            where r.status='DELIVERING'
            order by r.priority_delivery desc, r.submitted_at, r.id
            limit 50 offset ?
            """, page * 50);
        long total = db.queryForObject("select count(*) from restock_requests where status='DELIVERING'", Long.class);
        return PageResult.of(items, page, 50, total);
    }

    /** Internal compatibility helper. HTTP list responses use PageResult. */
    List<Order> deliveryQueue() { return deliveryQueue(0).items(); }

    private List<Order> read(String sql, Object... args) {
        return db.query(sql, (rs, index) -> new Order(rs.getString("id"), rs.getLong("store_id"),
                rs.getString("name"), rs.getString("status"), rs.getBoolean("shelf_stocking"), rs.getString("currency_code"), rs.getBigDecimal("quoted_total"),
                json.readValue(rs.getString("items"), json.getTypeFactory().constructCollectionType(List.class, Item.class)),
                json.readValue(rs.getString("receipt") == null ? "null" : rs.getString("receipt"), Receipt.class),
                rs.getObject("estimated_arrival", OffsetDateTime.class),
                rs.getObject("submitted_at", OffsetDateTime.class), rs.getBoolean("priority_delivery"),
                rs.getString("preferred_wholesaler"), rs.getString("wholesaler_account_reference"), rs.getBigDecimal("spending_cap"), rs.getBoolean("quote_requested"), rs.getObject("packed_at", OffsetDateTime.class), rs.getObject("arrival_reported_at", OffsetDateTime.class), rs.getString("fulfillment_batch_id")),
                args);
    }

    @Transactional
    public Order save(long store, String id, Draft draft) {
        if (id == null) {
            // Serialize draft creation per store so two tabs cannot open competing drafts.
            db.queryForList("select id from stores where id=? for update", Long.class, store);
            if (!db.queryForList("""
                select id from restock_requests where store_id=? and status='DRAFT' limit 1
                """, String.class, store).isEmpty()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "A draft already exists. Reopen it to make changes.");
            }
        }
        var ids = new HashSet<Long>();
        for (var selection : draft.items()) {
            if (!ids.add(selection.productId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select each product once.");
            }
        }
        var quantities = new java.util.HashMap<Long, BigDecimal>();
        draft.items().forEach(item -> quantities.put(item.productId(), item.quantity()));
        var products = new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(db).query("""
            select id, name, barcode from products where store_id=:store and id in (:ids) and active=true
            """, java.util.Map.of("store", store, "ids", ids), (rs, index) -> {
                long productId = rs.getLong("id");
                return new Item(productId, rs.getString("name"), rs.getString("barcode"), quantities.get(productId));
            });
        if (products.size() != ids.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "One or more products are unavailable in this store.");
        }
        var byId = new java.util.HashMap<Long, Item>();
        products.forEach(item -> byId.put(item.productId(), item));
        var items = draft.items().stream().map(selection -> byId.get(selection.productId())).toList();
        String serialized = json.writeValueAsString(items);
        String wholesaler = draft.preferredWholesaler() == null ? "" : draft.preferredWholesaler().strip();
        String accountReference = draft.wholesalerAccountReference() == null ? "" : draft.wholesalerAccountReference().strip();
        if (!accountReference.isEmpty() && wholesaler.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name the wholesaler for this account reference.");
        if (id == null) {
            id = UUID.randomUUID().toString();
            db.update("""
                insert into restock_requests(id,store_id,status,shelf_stocking,currency_code,items,priority_delivery,preferred_wholesaler,wholesaler_account_reference,spending_cap,quote_requested)
                select ?, id, 'DRAFT', ?, currency_code, ?, ?, ?, ?, ?, ? from stores where id=?
                """, id, draft.shelfStocking(), serialized, Boolean.TRUE.equals(draft.priorityDelivery()), wholesaler, accountReference, draft.spendingCap(), Boolean.TRUE.equals(draft.quoteRequested()), store);
        } else {
            requireChange(db.update("""
                update restock_requests set shelf_stocking=?, items=?, priority_delivery=?, preferred_wholesaler=?, wholesaler_account_reference=?, spending_cap=?, quote_requested=?
                where id=? and store_id=? and status='DRAFT'
                """, draft.shelfStocking(), serialized, Boolean.TRUE.equals(draft.priorityDelivery()), wholesaler, accountReference, draft.spendingCap(), Boolean.TRUE.equals(draft.quoteRequested()), id, store));
        }
        return read(SELECT + " where r.id=? and r.store_id=?", id, store).getFirst();
    }

    @Transactional
    public void submit(long store, String id) {
        String address = db.query("""
            select address_line_1,address_line_2,city,state,postal_code,country_code from stores where id=?
            """, (rs, row) -> java.util.stream.Stream.of(rs.getString("address_line_1"), rs.getString("address_line_2"),
                rs.getString("city"), rs.getString("state"), rs.getString("postal_code"), rs.getString("country_code"))
                .filter(value -> value != null && !value.isBlank()).collect(java.util.stream.Collectors.joining(", ")), store)
            .stream().findFirst().orElse("");
        requireChange(db.update("""
            update restock_requests set status=case when quote_requested then 'SUBMITTED' else 'APPROVED' end,
                submitted_at=current_timestamp, delivery_address_snapshot=?
            where id=? and store_id=? and status='DRAFT'
            """, address.isBlank() ? null : address, id, store));
    }

    public void approve(long store, String id) {
        transition(store, id, "QUOTED", "APPROVED");
    }

    public void quote(String id, BigDecimal total) {
        requireChange(db.update("""
            update restock_requests set quoted_total=?, status='QUOTED'
            where id=? and status='SUBMITTED' and (spending_cap is null or ? <= spending_cap)
            """, total, id, total));
    }

    public record ReducedItem(@NotNull Long productId, @NotNull @DecimalMin("1") @Digits(integer = 8, fraction = 0) BigDecimal quantity) {}

    @Transactional
    public void reduceForBudget(String id, List<ReducedItem> requested) {
        if (requested == null || requested.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Keep at least one product.");
        var orders = read(SELECT + " where r.id=? and r.status='APPROVED' and r.fulfillment_batch_id is null for update", id);
        if (orders.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Adjust quantities before shopping starts.");
        var order = orders.getFirst();
        var existing = new java.util.HashMap<Long, Item>();
        order.items().forEach(item -> existing.put(item.productId(), item));
        var seen = new HashSet<Long>();
        var reduced = new ArrayList<Item>();
        for (var item : requested) {
            if (item == null || item.productId() == null || item.quantity() == null || !seen.add(item.productId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose each product once and enter a quantity.");
            }
            var original = existing.get(item.productId());
            if (original == null || item.quantity().signum() <= 0 || item.quantity().scale() > 0 || item.quantity().compareTo(original.quantity()) > 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only reduce existing product quantities.");
            }
            reduced.add(new Item(original.productId(), original.name(), original.barcode(), item.quantity()));
        }
        requireChange(db.update("update restock_requests set items=? where id=? and status='APPROVED' and fulfillment_batch_id is null",
                json.writeValueAsString(reduced), id));
    }

    public void receive(long store, String id) {
        transition(store, id, "DELIVERED", "RECEIVED");
    }

    Order deliveredOrder(long store, String id) {
        return read(SELECT + " where r.id=? and r.store_id=? and r.status in ('DELIVERED','RECEIVED')", id, store)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private void transition(long store, String id, String from, String to) {
        requireChange(db.update("""
            update restock_requests set status=? where id=? and store_id=? and status=?
            """, to, id, store, from));
    }

    public void updateEstimate(String id, OffsetDateTime estimatedArrival) {
        requireChange(db.update("""
            update restock_requests set estimated_arrival=?
            where id=? and status in ('SHOPPING','DELIVERING')
            """, estimatedArrival, id));
    }

    public void advance(String id, String from) {
        String next = switch (from) {
            case "APPROVED" -> "SHOPPING";
            case "SHOPPING" -> "DELIVERING";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        };
        requireChange(db.update("update restock_requests set status=? where id=? and status=?", next, id, from));
    }

    private static void requireChange(int rows) {
        if (rows != 1) throw new ResponseStatusException(HttpStatus.CONFLICT,
                "This request is unavailable or its status has changed. Refresh and try again.");
    }
}
