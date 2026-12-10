package com.aieyaan.splynt.restock;

import com.aieyaan.splynt.product.Product;
import com.aieyaan.splynt.product.ProductRepository;
import com.aieyaan.splynt.product.ProductSource;
import com.aieyaan.splynt.tenant.*;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "splynt.sales.enabled=true")
@Transactional
class RestockHttpTest {
    @Autowired WebApplicationContext context;
    @Autowired OrganizationRepository organizations;
    @Autowired StoreRepository stores;
    @Autowired ProductRepository products;
    @Autowired AppUserRepository users;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired JdbcTemplate db;
    @Autowired jakarta.persistence.EntityManager entityManager;

    @Autowired RestockService restock;

    @Autowired DeliveryInvoices invoices;

    @Test
    void workerCanOnlyUseAssignedBatchAndLosesAccessWhenRevoked() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String suffix = UUID.randomUUID().toString();
        var org = organizations.saveAndFlush(new Organization("Worker test", suffix));
        var store = stores.saveAndFlush(new Store(org, "Delivery stop", suffix));
        db.update("update stores set address_line_1=? where id=?", "100 Demo Avenue", store.getId());
        var product = products.saveAndFlush(new Product(store, "ABC", "Water", null, null, 1, 5, 20, null, ProductSource.MANUAL));
        var draft = new RestockService.Draft(false, false, false, "Warehouse", "Customer account 42", null,
                java.util.List.of(new RestockService.Selection(product.getId(), BigDecimal.ONE)));
        var order = restock.save(store.getId(), null, draft);
        restock.submit(store.getId(), order.id());
        assertEquals("100 Demo Avenue, US", db.queryForObject("select delivery_address_snapshot from restock_requests where id=?", String.class, order.id()));
        db.update("update stores set address_line_1=? where id=?", "999 Changed Avenue", store.getId());
        restock.startBatch();
        var batch = restock.activeBatch();
        String email = "worker-" + suffix + "@example.com";
        var worker = users.saveAndFlush(new AppUser(email, "hash", "Test", "Worker"));
        var token = jwt().jwt(value -> value.subject(worker.getId().toString()));
        String path = "/api/fulfillment/batch";
        mvc.perform(get(path).with(token)).andExpect(status().isForbidden());
        db.update("update app_users set email_verified=true where id=?", worker.getId());
        mvc.perform(get(path).with(token)).andExpect(status().isForbidden());
        restock.assignWorker(batch.id(), email);
        mvc.perform(get(path).with(token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.orders[0].id").value(order.id()))
                .andExpect(jsonPath("$.orderTotal").value(1)).andExpect(jsonPath("$.orderHasMore").value(false))
                .andExpect(jsonPath("$.itemTotal").value(1)).andExpect(jsonPath("$.itemHasMore").value(false))
                .andExpect(jsonPath("$.orders[0].address").doesNotExist())
                .andExpect(jsonPath("$.orders[0].wholesalerAccountReference").value("Customer account 42"))
                .andExpect(jsonPath("$.orders[0].quotedTotal").doesNotExist());
        mvc.perform(get("/api/platform/fulfillment").with(token)).andExpect(status().isForbidden());
        mvc.perform(post(path + "/other-batch/orders/" + order.id() + "/pack").with(token))
                .andExpect(status().isForbidden());
        String update = path + "/" + batch.id() + "/orders/" + order.id();
        mvc.perform(post(update + "/dispatch").with(token)).andExpect(status().isConflict());
        for (String action : java.util.List.of("pack", "dispatch", "arrive")) {
            mvc.perform(post(update + "/" + action).with(token)).andExpect(status().isNoContent());
        }
        mvc.perform(get(path).with(token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.orders[0].address").value("100 Demo Avenue, US"))
                .andExpect(jsonPath("$.orders[0].wholesalerAccountReference").doesNotExist());
        restock.assignWorker(batch.id(), null);
        mvc.perform(get(path).with(token)).andExpect(status().isForbidden());
        mvc.perform(post(update + "/arrive").with(token)).andExpect(status().isForbidden());
    }

    @Test
    void directRequestCanBeShoppedAndInvoicedWithoutQuote() {
        String suffix = UUID.randomUUID().toString();
        var org = organizations.saveAndFlush(new Organization("Direct order test", suffix));
        var store = stores.saveAndFlush(new Store(org, "Direct order shop", suffix));
        var item = products.saveAndFlush(new Product(store, "ABC", "Water", null, null, 1, 5, 20, null, ProductSource.MANUAL));
        var draft = new RestockService.Draft(false, false, false, null, null, null,
                java.util.List.of(new RestockService.Selection(item.getId(), BigDecimal.ONE)));
        var order = restock.save(store.getId(), null, draft);

        restock.submit(store.getId(), order.id());
        assertEquals("APPROVED", restock.list(store.getId()).getFirst().status());
        restock.startBatch();
        assertTrue(restock.activeBatch().plan().orders().stream().anyMatch(row -> row.id().equals(order.id())));
        restock.advance(order.id(), "APPROVED");
        restock.advance(order.id(), "SHOPPING");
        invoices.issue(order.id(), new DeliveryInvoices.Issue(null, "Alex", null, new BigDecimal("12.50")));
        assertEquals("DELIVERED", restock.list(store.getId()).getFirst().status());
    }

    @Test
    void spendingCapIsRetainedAndRejectsAnOverBudgetInvoice() {
        String suffix = UUID.randomUUID().toString();
        var org = organizations.saveAndFlush(new Organization("Budget test", suffix));
        var store = stores.saveAndFlush(new Store(org, "Budget shop", suffix));
        var product = products.saveAndFlush(new Product(store, "ABC", "Water", null, null, 1, 5, 20, null, ProductSource.MANUAL));
        var draft = new RestockService.Draft(false, false, false, "Wholesale A", "Account 42", new BigDecimal("20.00"),
                java.util.List.of(new RestockService.Selection(product.getId(), BigDecimal.ONE)));
        var order = restock.save(store.getId(), null, draft);
        assertEquals("Account 42", order.wholesalerAccountReference());
        assertEquals(0, new BigDecimal("20.00").compareTo(order.spendingCap()));
        restock.submit(store.getId(), order.id());
        restock.reduceForBudget(order.id(), java.util.List.of(new RestockService.ReducedItem(product.getId(), BigDecimal.ONE)));
        assertEquals(0, BigDecimal.ONE.compareTo(restock.list(store.getId()).getFirst().items().getFirst().quantity()));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> restock.reduceForBudget(order.id(), java.util.List.of(new RestockService.ReducedItem(product.getId(), new BigDecimal("2")))));
        restock.advance(order.id(), "APPROVED");
        restock.advance(order.id(), "SHOPPING");
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> invoices.issue(order.id(), new DeliveryInvoices.Issue(null, "Alex", null, new BigDecimal("20.01"))));
        assertEquals("DELIVERING", restock.list(store.getId()).getFirst().status());
    }

    @Test
    void shoppingPlanCombinesVerifiedBarcodesAndPreservesAllocations() {
        String suffix = UUID.randomUUID().toString();
        var org = organizations.saveAndFlush(new Organization("Shopping test", suffix));
        var first = stores.saveAndFlush(new Store(org, "First shop", suffix));
        var second = stores.saveAndFlush(new Store(org, "Second shop", suffix + "-second"));
        String insert = """
            insert into restock_requests
                (id,store_id,status,shelf_stocking,currency_code,items,priority_delivery,submitted_at)
            values (?,?,?,?,?,?,?,current_timestamp)
            """;
        String items = """
            [{"productId":1,"name":"Water","barcode":"036000291452","quantity":%d},
             {"productId":2,"name":"Soda","barcode":"local","quantity":1}]
            """;
        db.update(insert, "first", first.getId(), "APPROVED", false, "USD", items.formatted(3), false);
        db.update(insert, "second", second.getId(), "SHOPPING", true, "USD", items.formatted(7), true);
        db.update(insert, "quoted", second.getId(), "QUOTED", false, "USD", items.formatted(99), false);

        restock.startBatch();
        var plan = restock.activeBatch().plan();
        assertEquals(2, plan.items().size());
        var soda = plan.items().stream().filter(line -> line.name().equals("Soda")).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("2").compareTo(soda.quantity()));
        assertTrue(soda.review());
        assertEquals(java.util.List.of("Second shop", "First shop"),
                soda.allocations().stream().map(RestockService.Allocation::storeName).toList());
        var batch = restock.activeBatch();
        restock.pack(batch.id(), "second", true);
        var remaining = restock.activeBatch().plan().items();
        assertTrue(remaining.stream().flatMap(line -> line.allocations().stream())
                .allMatch(allocation -> allocation.orderId().equals("first")));
        db.update(insert, "late", first.getId(), "APPROVED", false, "USD", items.formatted(50), false);
        assertEquals(1, restock.activeBatch().waiting());
        assertTrue(restock.activeBatch().plan().orders().getFirst().packedAt() != null);
        var water = plan.items().stream().filter(line -> line.name().equals("Water")).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("10").compareTo(water.quantity()));
        assertEquals(java.util.List.of("second", "first"), plan.orders().stream().map(RestockService.Order::id).toList());
        assertEquals(0, new BigDecimal("7").compareTo(plan.orders().getFirst().items().getFirst().quantity()));
        restock.advance("second", "SHOPPING");
        assertEquals("second", restock.deliveryQueue().getFirst().id());
        assertEquals(2, restock.activeBatch().plan().orders().size());
        assertEquals(2, restock.activeBatch().plan().orders().size());
    }

    @Test
    void shoppingLinePagesExposeCountsAndPreserveEveryLine() throws Exception {
        String suffix = UUID.randomUUID().toString();
        var org = organizations.saveAndFlush(new Organization("Line paging", suffix));
        var store = stores.saveAndFlush(new Store(org, "Line paging shop", suffix));
        var lines = new java.util.ArrayList<java.util.Map<String, Object>>();
        for (int i = 0; i < 101; i++) lines.add(java.util.Map.of(
                "productId", 10_000L + i, "name", "Product " + i, "barcode", "", "quantity", 1));
        db.update("""
            insert into restock_requests(id,store_id,status,shelf_stocking,currency_code,items,priority_delivery,submitted_at)
            values (?,?, 'APPROVED', false, 'USD', ?, false, current_timestamp)
            """, suffix, store.getId(),
                new tools.jackson.databind.json.JsonMapper().writeValueAsString(lines));
        restock.startBatch();

        var first = restock.activeBatch(0, 0).plan();
        var second = restock.activeBatch(0, 1).plan();

        assertEquals(101, first.itemTotal());
        assertEquals(100, first.items().size());
        assertTrue(first.itemHasMore());
        assertEquals(1, second.items().size());
        assertFalse(second.itemHasMore());
        var ids = new java.util.HashSet<Long>();
        first.items().forEach(item -> ids.add(item.productId()));
        second.items().forEach(item -> ids.add(item.productId()));
        assertEquals(101, ids.size());
    }

    @Test
    void ownerAndOperatorCompleteAnIsolatedRequestWithoutChangingStock() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String suffix = UUID.randomUUID().toString();
        var org = organizations.saveAndFlush(new Organization("First organization", suffix));
        var otherOrg = organizations.saveAndFlush(new Organization("Other organization", suffix + "-other"));
        var store = stores.saveAndFlush(new Store(org, "Corner shop", suffix));
        var otherStore = stores.saveAndFlush(new Store(otherOrg, "Other shop", suffix + "-other"));
        var owner = users.saveAndFlush(new AppUser(suffix + "@example.com", "hash", "Store", "Owner"));
        var operator = users.saveAndFlush(new AppUser("operator-" + suffix + "@example.com", "hash", "Platform", "Operator"));
        memberships.saveAndFlush(new OrganizationMembership(org, owner, MembershipRole.OWNER));
        db.update("update app_users set email_verified=true where id=?", operator.getId());
        db.update("insert into platform_admin(singleton,user_id) values (1,?)", operator.getId());
        var ownerToken = jwt().jwt(token -> token.subject(owner.getId().toString()));
        var operatorToken = jwt().jwt(token -> token.subject(operator.getId().toString()).claim("platform_mfa", true));
        var item = products.saveAndFlush(new Product(store, "ABC", "Water", null, null, 1, 5, 20, null, ProductSource.MANUAL));
        var otherItem = products.saveAndFlush(new Product(otherStore, "ABC", "Other water", null, null, 1, 5, 20, null, ProductSource.MANUAL));
        String path = "/api/stores/" + store.getId() + "/restock";
        String operatorPath = "/api/platform/fulfillment";

        mvc.perform(get("/api/stores/" + otherStore.getId() + "/restock").with(ownerToken))
                .andExpect(status().isForbidden());
        mvc.perform(post(path).with(ownerToken).contentType("application/json").content(draft(otherItem.getId())))
                .andExpect(status().isBadRequest());
        String body = mvc.perform(post(path).with(ownerToken).contentType("application/json").content(draft(item.getId())))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("DRAFT"))
                .andReturn().getResponse().getContentAsString();
        String id = new JsonMapper().readTree(body).path("id").asText();
        mvc.perform(get(operatorPath).with(ownerToken)).andExpect(status().isForbidden());
        mvc.perform(get(operatorPath).with(operatorToken)).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(post(path + "/" + id + "/submit").with(ownerToken)).andExpect(status().isNoContent());
        mvc.perform(post(operatorPath + "/" + id + "/advance").with(operatorToken)
                .contentType("application/json").content("{\"status\":\"APPROVED\"}")).andExpect(status().isConflict());
        mvc.perform(post(operatorPath + "/" + id + "/quote").with(operatorToken)
                .contentType("application/json").content("{\"total\":12.50}")).andExpect(status().isNoContent());
        mvc.perform(post(path + "/" + id + "/approve").with(ownerToken)).andExpect(status().isNoContent());
        String amendmentPath = operatorPath + "/" + id + "/items";
        for (String invalidItems : java.util.List.of("[]", "[null]", "[{\"productId\":" + item.getId() + ",\"quantity\":1.5}]")) {
            mvc.perform(put(amendmentPath).with(operatorToken).contentType("application/json").content(invalidItems))
                    .andExpect(status().isBadRequest());
        }
        for (String status : new String[]{"APPROVED", "SHOPPING"}) {
            mvc.perform(post(operatorPath + "/" + id + "/advance").with(operatorToken)
                    .contentType("application/json").content("{\"status\":\"" + status + "\"}"))
                    .andExpect(status().isNoContent());
        }
        var estimatedArrival = java.time.OffsetDateTime.now().plusHours(2).withNano(0);
        String estimate = """
                {"estimatedArrival":"%s"}
                """.formatted(estimatedArrival);
        String estimatePath = operatorPath + "/" + id + "/estimate";
        mvc.perform(post(estimatePath).with(ownerToken).contentType("application/json").content(estimate))
                .andExpect(status().isForbidden());
        mvc.perform(post(estimatePath).with(operatorToken).contentType("application/json").content(estimate))
                .andExpect(status().isNoContent());
        String orderBody = mvc.perform(get(path).with(ownerToken)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var storedEstimate = java.time.OffsetDateTime.parse(new JsonMapper().readTree(orderBody)
                .path("items").path(0).path("estimatedArrival").asText());
        assertEquals(estimatedArrival.toInstant(), storedEstimate.toInstant());

        String invoicePath = operatorPath + "/" + id + "/invoice";
        String invoice = """
                {"deliveredAt":"%s","driverName":"Alex","stockingMinutes":25,"total":11.25}
                """.formatted(java.time.OffsetDateTime.now().minusMinutes(5));
        mvc.perform(post(invoicePath).with(ownerToken).contentType("application/json").content(invoice))
                .andExpect(status().isForbidden());
        mvc.perform(post(invoicePath).with(operatorToken).contentType("application/json")
                .content(invoice.replace("11.25", "13.00"))).andExpect(status().isBadRequest());
        mvc.perform(post(invoicePath).with(operatorToken).contentType("application/json")
                .content(invoice.replaceFirst("\"deliveredAt\":\"[^\"]+\"", "\"deliveredAt\":null")))
                .andExpect(status().isNoContent());
        mvc.perform(post(invoicePath).with(operatorToken).contentType("application/json").content(invoice))
                .andExpect(status().isConflict());
        mvc.perform(get(path + "/invoices").with(ownerToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].driverName").value("Alex"))
                .andExpect(jsonPath("$.items[0].stockingMinutes").value(25))
                .andExpect(jsonPath("$.items[0].total").value(11.25))
                .andExpect(jsonPath("$.items[0].deliveredAt").isNotEmpty());
        mvc.perform(get("/api/stores/" + otherStore.getId() + "/restock/invoices").with(ownerToken))
                .andExpect(status().isForbidden());
        var actualArrival = db.queryForObject("select delivered_at from restock_delivery_invoices where order_id=?",
                java.time.OffsetDateTime.class, id);
        assertTrue(actualArrival.isBefore(storedEstimate));
        mvc.perform(post(estimatePath).with(operatorToken).contentType("application/json").content(estimate))
                .andExpect(status().isConflict());
        String checkPath = invoicePath + "/check";
        String check = """
                {"amount":11.25,"receivedOn":"%s","reference":"CHECK-42"}
                """.formatted(java.time.LocalDate.now().minusDays(1));
        mvc.perform(post(checkPath + "/clear").with(operatorToken)).andExpect(status().isConflict());
        mvc.perform(post(checkPath).with(ownerToken).contentType("application/json").content(check))
                .andExpect(status().isForbidden());
        mvc.perform(post(checkPath).with(operatorToken).contentType("application/json").content(check.replace("11.25", "1.00")))
                .andExpect(status().isConflict());
        mvc.perform(post(checkPath).with(operatorToken).contentType("application/json").content(check))
                .andExpect(status().isNoContent());
        mvc.perform(post(checkPath).with(operatorToken).contentType("application/json").content(check))
                .andExpect(status().isConflict());
        mvc.perform(get(path + "/invoices").with(ownerToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].paymentStatus").value("CHECK_RECEIVED"))
                .andExpect(jsonPath("$.items[0].checkReference").doesNotExist());
        mvc.perform(get(invoicePath).with(operatorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].checkReference").value("CHECK-42"));
        mvc.perform(post(checkPath + "/clear").with(operatorToken)).andExpect(status().isNoContent());
        mvc.perform(get(path + "/invoices").with(ownerToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].paymentStatus").value("PAID"));
        seedHistoricalInvoice(store.getId(), "yesterday", java.time.OffsetDateTime.now().minusDays(1));
        seedHistoricalInvoice(store.getId(), "old", java.time.OffsetDateTime.now().minusMonths(1).minusDays(1));
        mvc.perform(get(path + "/invoices").with(ownerToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].orderId").value(id))
                .andExpect(jsonPath("$.items[1].orderId").value("yesterday"));
        for (int index = 0; index < 55; index++) seedHistoricalInvoice(store.getId(), UUID.randomUUID().toString(), java.time.OffsetDateTime.now().minusMinutes(10 + index));
        mvc.perform(get(path + "/invoices?page=0&size=50").with(ownerToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(50)).andExpect(jsonPath("$.totalItems").value(57)).andExpect(jsonPath("$.hasMore").value(true));
        mvc.perform(get(path + "/invoices?page=1&size=50").with(ownerToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(7)).andExpect(jsonPath("$.hasMore").value(false));

        mvc.perform(post(path + "/" + id + "/receive").with(ownerToken)).andExpect(status().isNoContent());
        mvc.perform(get(path).with(ownerToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("RECEIVED"));
        String claimsPath = path + "/" + id + "/damage-claims";
        var photo = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(2, 2,
                java.awt.image.BufferedImage.TYPE_INT_RGB), "png", photo);
        byte[] cleanPhoto = photo.toByteArray();
        photo.writeBytes("private attachment metadata".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var evidence = new org.springframework.mock.web.MockMultipartFile("photo", "proof.png", "image/png", photo.toByteArray());
        var invalid = new org.springframework.mock.web.MockMultipartFile("photo", "fake.png", "image/png", new byte[]{1, 2, 3});
        mvc.perform(multipart(claimsPath).file(invalid).param("productId", item.getId().toString())
                .param("quantity", "2").param("description", "Crushed bottles").with(ownerToken))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart(claimsPath).file(evidence).file(evidence).param("productId", item.getId().toString())
                .param("quantity", "2").param("description", "Crushed bottles").with(ownerToken))
                .andExpect(status().isNoContent());
        String claims = mvc.perform(get(claimsPath).with(ownerToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("PENDING")).andExpect(jsonPath("$.items[0].photoCount").value(2)).andReturn().getResponse().getContentAsString();
        String claimId = new JsonMapper().readTree(claims).path("items").path(0).path("id").asText();
        for (int index = 0; index < 55; index++) db.update("insert into restock_damage_claims(id,order_id,product_id,quantity,description) values(?,?,?,?,?)",
                UUID.randomUUID().toString(), id, 100_000L + index, BigDecimal.ONE, "Bulk claim " + index);
        mvc.perform(get(claimsPath + "?page=0&size=50").with(ownerToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(50)).andExpect(jsonPath("$.totalItems").value(56)).andExpect(jsonPath("$.hasMore").value(true));
        mvc.perform(get(claimsPath + "?page=1&size=50").with(ownerToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(6)).andExpect(jsonPath("$.hasMore").value(false));
        String reviewPath = operatorPath + "/damage-claims/" + claimId;
        mvc.perform(get(reviewPath + "/photo").with(ownerToken)).andExpect(status().isForbidden());
        mvc.perform(get(reviewPath + "/photo?position=2").with(operatorToken)).andExpect(status().isOk())
                .andExpect(content().bytes(cleanPhoto));
        mvc.perform(post(reviewPath + "/review").with(operatorToken)
                .contentType("application/json").content("{\"approve\":true}")).andExpect(status().isNoContent());
        mvc.perform(get(claimsPath).with(ownerToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("APPROVED"));
        assertEquals(0, BigDecimal.ONE.compareTo(db.queryForObject(
                "select quantity from products where id=?", BigDecimal.class, item.getId())));
        mvc.perform(multipart(claimsPath).file(evidence).param("productId", item.getId().toString())
                .param("quantity", "2").param("description", "Duplicate claim").with(ownerToken))
                .andExpect(status().isConflict());
    }

    @Test
    void aThousandProductsFitInOneEditableDraft() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String suffix = UUID.randomUUID().toString();
        var organization = organizations.saveAndFlush(new Organization("Bulk", suffix));
        var store = stores.saveAndFlush(new Store(organization, "Bulk store", suffix));
        var owner = users.saveAndFlush(new AppUser(suffix + "@example.com", "hash", "Store", "Owner"));
        memberships.saveAndFlush(new OrganizationMembership(organization, owner, MembershipRole.OWNER));
        var token = jwt().jwt(value -> value.subject(owner.getId().toString()));
        db.batchUpdate("insert into products(store_id,barcode,name) values (?,?,?)",
                java.util.stream.IntStream.range(0, 1000)
                        .mapToObj(index -> new Object[]{store.getId(), "bulk-" + index, "Product " + index}).toList());
        var ids = db.queryForList("select id from products where store_id=? order by id", Long.class, store.getId());
        var mapper = new JsonMapper();
        var selected = ids.stream().map(id -> java.util.Map.of("productId", id, "quantity", 2)).toList();
        String payload = mapper.writeValueAsString(java.util.Map.of("items", selected, "shelfStocking", false));
        String path = "/api/stores/" + store.getId() + "/restock";
        String targetPath = path + "/targets";
        String categoryRule = """
                {"type":"CATEGORY","key":"Drinks","target":24}
                """;
        mvc.perform(put(targetPath).with(token).contentType("application/json").content(categoryRule))
                .andExpect(status().isNoContent());
        String productRule = """
                {"type":"PRODUCT","key":"%s","target":36}
                """.formatted(ids.getFirst());
        mvc.perform(put(targetPath).with(token).contentType("application/json").content(productRule))
                .andExpect(status().isNoContent());
        mvc.perform(get(targetPath).with(token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].target").value(24)).andExpect(jsonPath("$.items[1].target").value(36));
        mvc.perform(put(targetPath).with(jwt().jwt(value -> value.subject("999999")))
                .contentType("application/json").content(categoryRule)).andExpect(status().isForbidden());
        mvc.perform(put(targetPath).with(token).contentType("application/json")
                .content(productRule.replace("\"target\":36", "\"target\":null"))).andExpect(status().isNoContent());
        mvc.perform(get(targetPath).with(token)).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
        String saved = mvc.perform(post(path).with(token).contentType("application/json").content(payload))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.items.length()").value(1000))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(post(path).with(token).contentType("application/json").content(payload))
                .andExpect(status().isConflict());
        String id = mapper.readTree(saved).path("id").asText();
        String edited = mapper.writeValueAsString(java.util.Map.of("items", selected.subList(1, 1000), "shelfStocking", false));
        mvc.perform(put(path + "/" + id).with(token).contentType("application/json").content(edited))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(999));
        mvc.perform(post(path + "/" + id + "/submit").with(token)).andExpect(status().isNoContent());
    }

    @Test
    void forecastUsesCoveredUnitSalesAndStopsWhenStockIsStale() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String suffix = UUID.randomUUID().toString();
        var organization = organizations.saveAndFlush(new Organization("Forecast", suffix));
        var store = stores.saveAndFlush(new Store(organization, "Forecast store", suffix));
        var owner = users.saveAndFlush(new AppUser(suffix + "@example.com", "hash", "Store", "Owner"));
        memberships.saveAndFlush(new OrganizationMembership(organization, owner, MembershipRole.OWNER));
        var product = products.saveAndFlush(new Product(store, "FORECAST", "Water", null, null,
                4, 5, 20, null, ProductSource.CLOVER));
        var token = jwt().jwt(value -> value.subject(owner.getId().toString()));
        String path = "/api/stores/" + store.getId() + "/restock/forecast";
        var now = java.time.OffsetDateTime.now().minusMinutes(1);
        db.update("""
            insert into clover_oauth_credentials(merchant_id,store_id,access_token,refresh_token,
                last_synced_at,sales_synced_at,sales_coverage_start,created_at,updated_at)
            values (?,?, 'test', 'test', ?,?,?,?,?)
            """, suffix, store.getId(), now, now, now.minusDays(15), now, now);
        for (int day = 1; day <= 4; day++) {
            db.update("""
                insert into sales_events(store_id,product_id,order_id,line_id,units,occurred_at,quantity_unit)
                values (?,?,?,?,14,?,'items')
                """, store.getId(), product.getId(), "forecast-" + suffix + "-" + day, "line", now.minusDays(day));
        }
        mvc.perform(get(path).with(token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestions[0].dailySales").value(4))
                .andExpect(jsonPath("$.suggestions[0].expectedUnits").value(12));
        mvc.perform(put(path).with(token).contentType("application/json").content("{\"leadDays\":5}"))
                .andExpect(status().isNoContent());
        mvc.perform(get(path).with(token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestions[0].expectedUnits").value(20));
        db.update("update clover_oauth_credentials set last_synced_at=? where store_id=?", now.minusDays(2), store.getId());
        entityManager.clear();
        mvc.perform(get(path).with(token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("STALE_STOCK"))
                .andExpect(jsonPath("$.suggestions").isEmpty());
    }

    @Test
    void forecastPagesAreUrgencyOrderedOutOfStockThenLowestStockCover() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String suffix = UUID.randomUUID().toString();
        var organization = organizations.saveAndFlush(new Organization("Urgency forecast", suffix));
        var store = stores.saveAndFlush(new Store(organization, "Urgency store", suffix));
        var owner = users.saveAndFlush(new AppUser(suffix + "@example.com", "hash", "Store", "Owner"));
        memberships.saveAndFlush(new OrganizationMembership(organization, owner, MembershipRole.OWNER));
        var zero = products.saveAndFlush(new Product(store, "ZERO", "Out of stock", null, null, 0, 5, 20, null, ProductSource.CLOVER));
        var slowerCover = products.saveAndFlush(new Product(store, "COVER-A", "One day cover", null, null, 10, 15, 20, null, ProductSource.CLOVER));
        var fasterCover = products.saveAndFlush(new Product(store, "COVER-B", "Half day cover", null, null, 10, 15, 20, null, ProductSource.CLOVER));
        var unknown = products.saveAndFlush(new Product(store, "UNKNOWN", "Unknown stock", null, null, 0, 5, 20, null, ProductSource.CLOVER));
        db.update("update products set stock_known=false where id=?", unknown.getId());
        var now = java.time.OffsetDateTime.now().minusMinutes(1);
        db.update("""
            insert into clover_oauth_credentials(merchant_id,store_id,access_token,refresh_token,
                last_synced_at,sales_synced_at,sales_coverage_start,created_at,updated_at)
            values (?,?, 'test', 'test', ?,?,?,?,?)
            """, suffix, store.getId(), now, now, now.minusDays(15), now, now);
        for (int day = 1; day <= 3; day++) {
            for (var product : java.util.List.of(zero, slowerCover, fasterCover, unknown)) {
                int units = product.getId().equals(fasterCover.getId()) || product.getId().equals(unknown.getId()) ? 20 : 10;
                db.update("""
                    insert into sales_events(store_id,product_id,order_id,line_id,units,occurred_at,quantity_unit)
                    values (?,?,?,?,?,?,'items')
                    """, store.getId(), product.getId(), "urgency-" + suffix + "-" + day, "line-" + product.getId(),
                        units, now.minusDays(day));
            }
        }
        entityManager.flush();
        var token = jwt().jwt(value -> value.subject(owner.getId().toString()));

        mvc.perform(get("/api/stores/" + store.getId() + "/restock/forecast").with(token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalItems").value(4))
                .andExpect(jsonPath("$.suggestions[0].productId").value(zero.getId()))
                .andExpect(jsonPath("$.suggestions[1].productId").value(fasterCover.getId()))
                .andExpect(jsonPath("$.suggestions[3].productId").value(unknown.getId()));
    }

    private void seedHistoricalInvoice(long store, String id, java.time.OffsetDateTime time) {
        db.update("""
                insert into restock_requests(id,store_id,status,shelf_stocking,currency_code,items)
                values (?,?,'RECEIVED',false,'USD','[]')
                """, id, store);
        db.update("""
                insert into restock_delivery_invoices(order_id,delivered_at,issued_at,driver_name,total)
                values (?,?,?,'Previous driver',10)
                """, id, time, time);
    }

    private static String draft(long productId) {
        return "{\"shelfStocking\":true,\"quoteRequested\":true,\"items\":[{\"productId\":" + productId + ",\"quantity\":10}]}";
    }
}
