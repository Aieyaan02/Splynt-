package com.aieyaan.splynt.product;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import com.aieyaan.splynt.tenant.*;

@SpringBootTest @Transactional
class ProductSettingsHttpTest {
    @Autowired WebApplicationContext context;
    @Autowired jakarta.persistence.EntityManager entityManager;
    @Autowired ProductRepository products;
    @Autowired OrganizationRepository organizations;
    @Autowired StoreRepository stores;
    @Autowired AppUserRepository users;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired OrganizationMembershipRepository memberships;
    MockMvc mvc;
    Store store;
    AppUser owner;
    Product product;
    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String suffix = UUID.randomUUID().toString();
        var organization = organizations.saveAndFlush(new Organization("Store", suffix));
        store = stores.saveAndFlush(new Store(organization, "Store", suffix));
        owner = users.saveAndFlush(new AppUser(suffix + "@example.com", "hash", "Owner", "One"));
        memberships.saveAndFlush(new OrganizationMembership(organization, owner, MembershipRole.OWNER));
        product = products.saveAndFlush(new Product(store, "ABC", "Coffee", "Brand", "Pantry", 4, 2, 10, null, ProductSource.MANUAL));
    }
    String path() { return "/api/stores/" + store.getId() + "/products/" + product.getId(); }
    String settings(long version, int reorder, int target) {
        return "{\"version\":" + version + ",\"name\":\"New coffee\",\"brand\":\"Brand\",\"category\":\"Pantry\",\"reorderLevel\":" + reorder + ",\"targetStock\":" + target + ",\"unitCost\":2.50}";
    }
    @Test void cloverMetadataSurvivesPersistenceAndIsVisibleThroughTheProductApi() throws Exception {
        product.setSource(ProductSource.CLOVER);
        product.setCloverDetails(new CloverCatalogDetails("COFFEE-1", "Morning coffee", "cup", "FIXED", true, false,
                java.util.List.of("Drinks", "Breakfast"), new CloverCatalogDetails.CloverMoney("CAD", "12.99", "5.01", false)));
        products.saveAndFlush(product);
        String endpoint = path();
        String subject = owner.getId().toString();
        entityManager.clear();
        mvc.perform(get(endpoint).with(jwt().jwt(j -> j.subject(subject))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cloverDetails.sku").value("COFFEE-1"))
                .andExpect(jsonPath("$.cloverDetails.categories[1]").value("Breakfast"))
                .andExpect(jsonPath("$.cloverDetails.available").value(true))
                .andExpect(jsonPath("$.cloverDetails.hidden").value(false))
                .andExpect(jsonPath("$.cloverDetails.money.currency").value("CAD"))
                .andExpect(jsonPath("$.cloverDetails.money.price").value("12.99"))
                .andExpect(jsonPath("$.cloverDetails.money.matchesStoreCurrency").value(false));
    }

    @Test void updatesTargetsAndRecalculatesLowStockWithoutChangingQuantity() throws Exception {
        mvc.perform(patch(path() + "/settings").with(jwt().jwt(j -> j.subject(owner.getId().toString())))
                .contentType("application/json").content(settings(product.getVersion(), 5, 20)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.quantity").value(4))
                .andExpect(jsonPath("$.name").value("New coffee"))
                .andExpect(jsonPath("$.lowStock").value(true))
                .andExpect(jsonPath("$.suggestedReorderQuantity").value(16));
    }
    @Test void staleSettingsCannotOverwriteMoreRecentChanges() throws Exception {
        mvc.perform(patch(path() + "/settings").with(jwt().jwt(j -> j.subject(owner.getId().toString())))
                .contentType("application/json").content(settings(999L, 5, 20)))
                .andExpect(status().isConflict());
        assertEquals(2, product.getReorderLevel().intValueExact());
    }
    @Test void rejectsInvalidTargets() throws Exception {
        mvc.perform(patch(path() + "/settings").with(jwt().jwt(j -> j.subject(owner.getId().toString())))
                .contentType("application/json").content(settings(product.getVersion(), 10, 5)))
                .andExpect(status().isBadRequest());
    }
    @Test void employeeCanReadHistoryButCannotChangeTargets() throws Exception {
        var employee = users.saveAndFlush(new AppUser(UUID.randomUUID() + "@example.com", "hash", "Employee", "One"));
        memberships.saveAndFlush(new OrganizationMembership(store.getOrganization(), employee, MembershipRole.EMPLOYEE));
        mvc.perform(patch(path() + "/settings").with(jwt().jwt(j -> j.subject(employee.getId().toString())))
                .contentType("application/json").content(settings(product.getVersion(), 5, 20)))
                .andExpect(status().isForbidden());
        mvc.perform(get(path() + "/inventory/movements").with(jwt().jwt(j -> j.subject(employee.getId().toString()))))
                .andExpect(status().isOk());
    }
    @Test void outsiderCannotReadHistoryOrChangeSettings() throws Exception {
        mvc.perform(get(path() + "/inventory/movements").with(jwt().jwt(j -> j.subject("999999"))))
                .andExpect(status().isForbidden());
        mvc.perform(patch(path() + "/settings").with(jwt().jwt(j -> j.subject("999999")))
                .contentType("application/json").content(settings(product.getVersion(), 5, 20)))
                .andExpect(status().isForbidden());
    }
    @Test void archivePreservesReadableHistory() throws Exception {
        product.setActive(false); products.saveAndFlush(product);
        mvc.perform(get(path() + "/inventory/movements").with(jwt().jwt(j -> j.subject(owner.getId().toString()))))
                .andExpect(status().isOk());
    }

    @Test void catalogReturnsBoundedPagesWithAccurateStoreSummary() throws Exception {
        for (int i = 0; i < 57; i++) {
            products.save(new Product(store, "P" + i, "Product " + String.format("%03d", i), null,
                    i % 2 == 0 ? "Drinks" : "Pantry", i < 29 ? 0 : 5, 2, 10,
                    new java.math.BigDecimal("2.00"), ProductSource.MANUAL));
        }
        entityManager.flush();
        mvc.perform(get("/api/stores/" + store.getId() + "/products/catalog?page=1&size=20&stock=low")
                .with(jwt().jwt(j -> j.subject(owner.getId().toString()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(20)).andExpect(jsonPath("$.items.length()").value(9))
                .andExpect(jsonPath("$.totalItems").value(29)).andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.summary.activeProducts").value(58))
                .andExpect(jsonPath("$.summary.lowStockProducts").value(29))
                .andExpect(jsonPath("$.categories.length()").value(2)).andExpect(jsonPath("$.hasMore").value(false));
    }

    @Test void catalogTreatsSearchWildcardsLiterallyAndRejectsInvalidPageSize() throws Exception {
        products.saveAndFlush(new Product(store, "SKU%_1", "Literal %_ product", null, "Drinks", 0, 1, 4, null, ProductSource.MANUAL));
        String endpoint = "/api/stores/" + store.getId() + "/products/catalog";
        mvc.perform(get(endpoint).param("query", "%_").with(jwt().jwt(j -> j.subject(owner.getId().toString()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalItems").value(1));
        mvc.perform(get(endpoint).param("size", "101").with(jwt().jwt(j -> j.subject(owner.getId().toString()))))
                .andExpect(status().isBadRequest());
    }

    @Test void productListEndpointsEnforceTheOneHundredItemHardCap() throws Exception {
        for (int i = 0; i < 105; i++) {
            products.save(new Product(store, "B" + i, "Bulk " + i, null, "Drinks", 0, 2, 10, null, ProductSource.MANUAL));
        }
        entityManager.flush();
        String endpoint = "/api/stores/" + store.getId() + "/products";
        var token = jwt().jwt(j -> j.subject(owner.getId().toString()));
        mvc.perform(get(endpoint).param("size", "100").with(token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(100)).andExpect(jsonPath("$.totalItems").value(106))
                .andExpect(jsonPath("$.hasMore").value(true));
        mvc.perform(get(endpoint + "/low-stock").param("size", "100").with(token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(100)).andExpect(jsonPath("$.totalItems").value(105))
                .andExpect(jsonPath("$.hasMore").value(true));
        mvc.perform(get(endpoint + "/attention?size=1000").with(token)).andExpect(status().isBadRequest());
        mvc.perform(get(endpoint + "/attention?size=100").with(token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(100)).andExpect(jsonPath("$.totalItems").value(105))
                .andExpect(jsonPath("$.hasMore").value(true));
    }

    @Test void attentionPagesPreserveAllOneHundredFiftyLowStockProductsInUrgencyOrder() throws Exception {
        for (int i = 0; i < 150; i++) products.save(new Product(store, "A" + i, "Urgent " + i, null, "Drinks", i < 20 ? 0 : 1, 5, 10, null, ProductSource.MANUAL));
        entityManager.flush();
        String endpoint = "/api/stores/" + store.getId() + "/products/attention";
        var token = jwt().jwt(j -> j.subject(owner.getId().toString()));
        mvc.perform(get(endpoint).param("page", "0").param("size", "100").with(token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(100)).andExpect(jsonPath("$.totalItems").value(150))
                .andExpect(jsonPath("$.hasMore").value(true)).andExpect(jsonPath("$.items[0].quantity").value(0));
        mvc.perform(get(endpoint).param("page", "1").param("size", "100").with(token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(50)).andExpect(jsonPath("$.totalItems").value(150))
                .andExpect(jsonPath("$.hasMore").value(false));
    }

    @Test void dashboardAggregatesMatchTenThousandProductCatalogWithoutLoadingIt() throws Exception {
        entityManager.flush();
        jdbc.batchUpdate("insert into products(barcode,name,store_id,quantity,reorder_level,target_stock,unit_cost,source,active,stock_known) values(?,?,?,?,?,?,?,?,?,?)",
                new org.springframework.jdbc.core.BatchPreparedStatementSetter() {
                    public void setValues(java.sql.PreparedStatement ps, int i) throws java.sql.SQLException {
                        ps.setString(1, "TENK-" + i); ps.setString(2, "Bulk " + i); ps.setLong(3, store.getId());
                        ps.setInt(4, i % 2 == 0 ? 0 : 10); ps.setInt(5, 5); ps.setInt(6, 20); ps.setBigDecimal(7, new java.math.BigDecimal("2.00"));
                        ps.setString(8, "MANUAL"); ps.setBoolean(9, true); ps.setBoolean(10, true);
                    }
                    public int getBatchSize() { return 9_999; }
                });
        entityManager.clear();
        mvc.perform(get("/api/stores/" + store.getId() + "/products/catalog?size=50")
                .with(jwt().jwt(j -> j.subject(owner.getId().toString())))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(50)).andExpect(jsonPath("$.totalItems").value(10_000))
                .andExpect(jsonPath("$.summary.activeProducts").value(10_000))
                .andExpect(jsonPath("$.summary.lowStockProducts").value(5_000))
                .andExpect(jsonPath("$.summary.stockedProducts").value(5_000))
                .andExpect(jsonPath("$.summary.inventoryValue").value(99_980.00));
    }
    @Test void cloverOwnsIdentityAndQuantityWhileTargetsRemainEditable() throws Exception {
        product.setSource(ProductSource.CLOVER); products.saveAndFlush(product);
        mvc.perform(patch(path() + "/settings").with(jwt().jwt(j -> j.subject(owner.getId().toString())))
                .contentType("application/json").content(settings(product.getVersion(), 5, 20)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Coffee"))
                .andExpect(jsonPath("$.reorderLevel").value(5));
        for (String operation : new String[] {"sales", "restocks"})
            mvc.perform(post(path() + "/inventory/" + operation).with(jwt().jwt(j -> j.subject(owner.getId().toString())))
                    .contentType("application/json").content("{\"quantity\":1}"))
                    .andExpect(status().isBadRequest());
        assertEquals(4, product.getQuantity().intValueExact());
    }
}
