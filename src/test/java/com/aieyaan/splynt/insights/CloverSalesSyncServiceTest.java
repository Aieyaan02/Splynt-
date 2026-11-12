package com.aieyaan.splynt.insights;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.math.BigDecimal;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import com.aieyaan.splynt.clover.*;
import com.aieyaan.splynt.product.*;
import com.aieyaan.splynt.tenant.*;
import tools.jackson.databind.json.JsonMapper;
@SpringBootTest @Transactional
class CloverSalesSyncServiceTest {
    @MockitoBean CloverInventoryClient client;
    @Autowired CloverSalesSyncService sync;
    @Autowired CloverOAuthCredentialRepository credentials;
    @Autowired OrganizationRepository organizations;
    @Autowired StoreRepository stores;
    @Autowired ProductRepository products;
    @Autowired SalesEventRepository sales;
    JsonMapper json = new JsonMapper();
    Store store;
    Product product;
    @BeforeEach void setup() {
        String suffix = UUID.randomUUID().toString();
        var org = organizations.saveAndFlush(new Organization("Sales", suffix));
        store = stores.saveAndFlush(new Store(org, "Sales", suffix));
        product = new Product(store, "ABC", "Coffee", null, null, 10, 5, 20, null, ProductSource.CLOVER);
        product.setCloverItemId("item1"); product = products.saveAndFlush(product);
        var credential = new CloverOAuthCredential(suffix, "unused-encrypted", "unused-encrypted", null, null);
        credential.assignStore(store.getId()); credentials.saveAndFlush(credential);
        orders("PAID");
        when(client.getOrderLines(store.getId(), "order1")).thenReturn(json.readTree(
                "{\"elements\":[{\"id\":\"line1\",\"item\":{\"id\":\"item1\"}},{\"id\":\"line2\",\"item\":{\"id\":\"item1\"}}]}"));
    }
    void orders(String state) {
        when(client.getOrdersModifiedSince(eq(store.getId()), anyLong())).thenReturn(json.readTree(
                "{\"elements\":[{\"id\":\"order1\",\"paymentState\":\"" + state + "\",\"createdTime\":"
                + OffsetDateTime.now().minusDays(2).toInstant().toEpochMilli() + "}]}"));
    }
    @Test void repeatedImportIsIdempotentAndDoesNotTouchStock() {
        sync.synchronize(store.getId()); sync.synchronize(store.getId());
        var events = sales.findAllByStoreIdAndOccurredAtGreaterThanEqualOrderByOccurredAtAsc(store.getId(), OffsetDateTime.now().minusDays(90));
        assertEquals(2, events.size());
        assertEquals(0, events.getFirst().getUnits().compareTo(BigDecimal.ONE));
        assertEquals(10, products.findById(product.getId()).orElseThrow().getQuantity().intValueExact());
    }
    @Test void laterRefundRemovesPreviouslyCountedSales() {
        sync.synchronize(store.getId()); orders("REFUNDED"); sync.synchronize(store.getId());
        assertTrue(sales.findAllByStoreIdAndOccurredAtGreaterThanEqualOrderByOccurredAtAsc(store.getId(), OffsetDateTime.now().minusDays(90)).isEmpty());
    }
    @Test void unknownProductCannotLeakOtherStoresCatalogIntoSales() {
        when(client.getOrderLines(store.getId(), "order1")).thenReturn(json.readTree("{\"elements\":[{\"id\":\"line1\",\"item\":{\"id\":\"other-store-item\"}}]}"));
        sync.synchronize(store.getId());
        assertTrue(sales.findAllByStoreIdAndOccurredAtGreaterThanEqualOrderByOccurredAtAsc(store.getId(), OffsetDateTime.now().minusDays(90)).isEmpty());
        assertNotNull(credentials.findByStoreId(store.getId()).orElseThrow().getSalesSyncError());
    }
    @Test void ordinaryQuantityDoesNotMultiplyByFixedPointField() {
        assertEquals(0, CloverSalesSyncService.units(json.readTree("{\"unitQty\":1000}")).compareTo(BigDecimal.ONE));
        assertEquals(0, CloverSalesSyncService.units(json.readTree("{\"unitQty\":2500,\"unitName\":\"oz\"}")).compareTo(new BigDecimal("2.5")));
        assertEquals(0, CloverSalesSyncService.units(json.readTree("{\"quantitySold\":3}")).compareTo(new BigDecimal("3")));
        assertNull(CloverSalesSyncService.units(json.readTree("{\"quantitySold\":-1}")));
    }
    @Test void unresolvedPaidLinesRetryOriginalWindowUntilCatalogMatchReturns() {
        when(client.getOrderLines(store.getId(), "order1")).thenReturn(json.readTree("{\"elements\":[{\"id\":\"line1\",\"item\":{\"id\":\"missing\"}}]}"));
        sync.synchronize(store.getId());
        var connection = credentials.findByStoreId(store.getId()).orElseThrow();
        var retryFrom = connection.getSalesRetryFrom();
        assertNotNull(retryFrom); assertNotNull(connection.getSalesSyncError());
        sync.synchronize(store.getId());
        assertEquals(retryFrom, connection.getSalesRetryFrom());
        verify(client, times(2)).getOrdersModifiedSince(store.getId(), retryFrom.toInstant().toEpochMilli());
        when(client.getOrderLines(store.getId(), "order1")).thenReturn(json.readTree("{\"elements\":[{\"id\":\"line1\",\"item\":{\"id\":\"item1\"}}]}"));
        sync.synchronize(store.getId());
        assertNull(connection.getSalesRetryFrom()); assertNull(connection.getSalesSyncError());
        assertEquals(1, sales.findAllByStoreIdAndOccurredAtGreaterThanEqualOrderByOccurredAtAsc(store.getId(), retryFrom).size());
    }
    @Test void intentionalUnpaidAndRefundedExclusionsDoNotBlockAdvice() {
        for (String state : new String[]{"OPEN", "REFUNDED", "PARTIALLY_REFUNDED"}) {
            orders(state); sync.synchronize(store.getId());
            var connection = credentials.findByStoreId(store.getId()).orElseThrow();
            assertNull(connection.getSalesSyncError()); assertNull(connection.getSalesRetryFrom());
        }
    }

    @Test void saleRetainsItsHistoricalUnitInsteadOfCurrentCatalogUnit() {
        product.setCloverDetails(new CloverCatalogDetails(null, null, "lb", "PER_UNIT", true, false, java.util.List.of()));
        products.saveAndFlush(product);
        when(client.getOrderLines(store.getId(), "order1")).thenReturn(json.readTree("{\"elements\":[{\"id\":\"line1\",\"item\":{\"id\":\"item1\"},\"unitName\":\"oz\",\"unitQty\":2500}]}"));
        sync.synchronize(store.getId());
        var event = sales.findAllByStoreIdAndOccurredAtGreaterThanEqualOrderByOccurredAtAsc(store.getId(), OffsetDateTime.now().minusDays(90)).getFirst();
        assertEquals("oz", event.getQuantityUnit());
        assertEquals(0, new BigDecimal("2.5").compareTo(event.getUnits()));
    }
    @Test void unknownWeightedUnitIsNotAssumedToBeAnItem() {
        assertNull(CloverSalesSyncService.quantityUnit(json.readTree("{\"item\":{\"priceType\":\"PER_UNIT\"}}")));
        assertEquals("items", CloverSalesSyncService.quantityUnit(json.readTree("{}")));
        assertEquals("oz", CloverSalesSyncService.quantityUnit(json.readTree("{\"unitName\":\" OZ \"}")));
    }


    @Autowired SaleLineItemRepository snapshots;
    @Autowired StockSnapshotRepository stocks;
    @Autowired StockSnapshotService stockRecorder;
    @Test void saleSnapshotsUseLineFieldsAndKeepUnmatchedItemsWithoutCrossStoreLinking() {
        when(client.getOrderLines(store.getId(), "order1")).thenReturn(json.readTree("""
            {"elements":[
              {"id":"line1","name":"Old coffee","sku":"OLD-SKU","price":125,"item":{"id":"item1","name":"New coffee","sku":"NEW-SKU","price":999}},
              {"id":"line2","name":"Deleted snack","price":200,"item":{"id":"missing"}}
            ]}
            """));
        sync.synchronize(store.getId()); sync.synchronize(store.getId());
        var rows=snapshots.findAllByStoreIdAndSoldAtGreaterThanEqualOrderBySoldAtAsc(store.getId(),OffsetDateTime.now().minusDays(90));
        assertEquals(2,rows.size());
        var matched=rows.stream().filter(x->x.getProductId()!=null).findFirst().orElseThrow();
        assertEquals(product.getId(),matched.getProductId());
        assertEquals("Old coffee",matched.getItemNameSnapshot());
        assertEquals("OLD-SKU",matched.getSkuSnapshot());
        assertEquals(125L,matched.getUnitPriceCentsSnapshot());
        var unmatched=rows.stream().filter(x->x.getProductId()==null).findFirst().orElseThrow();
        assertEquals("Deleted snack",unmatched.getItemNameSnapshot());
        assertNull(unmatched.getSkuSnapshot());
        orders("REFUNDED"); sync.synchronize(store.getId());
        assertTrue(snapshots.findAllByStoreIdAndSoldAtGreaterThanEqualOrderBySoldAtAsc(store.getId(),OffsetDateTime.now().minusDays(90)).isEmpty());
    }
    @Test void absentSaleSnapshotFieldsAreNotInventedFromCurrentCatalog() {
        sync.synchronize(store.getId());
        var row=snapshots.findAllByStoreIdAndSoldAtGreaterThanEqualOrderBySoldAtAsc(store.getId(),OffsetDateTime.now().minusDays(90)).getFirst();
        assertNull(row.getItemNameSnapshot()); assertNull(row.getSkuSnapshot()); assertNull(row.getUnitPriceCentsSnapshot());
    }
    @Test void dailySnapshotsAreIdempotentAndUnknownStockIsNotZero() {
        var time=java.time.Instant.parse("2026-01-10T12:00:00Z");
        stockRecorder.record(store.getId(),time);
        product.reconcileStock(BigDecimal.valueOf(7)); products.saveAndFlush(product);
        stockRecorder.record(store.getId(),time.plusSeconds(60));
        var first=stocks.findAllByStoreIdAndSnapshotDateGreaterThanEqual(store.getId(),java.time.LocalDate.of(2026,1,1));
        assertEquals(1,first.size()); assertEquals(0,BigDecimal.TEN.compareTo(first.getFirst().getQuantity()));
        product.markStockUnknown(); products.saveAndFlush(product);
        stockRecorder.record(store.getId(),time.plusSeconds(86400));
        var rows=stocks.findAllByStoreIdAndSnapshotDateGreaterThanEqual(store.getId(),java.time.LocalDate.of(2026,1,1));
        assertEquals(2,rows.size()); assertEquals(1,rows.stream().filter(x->x.getQuantity()==null).count());
    }

    @Test void existingCursorGetsOneTimeNinetyDaySnapshotBackfill() {
        var c=credentials.findByStoreId(store.getId()).orElseThrow();
        c.markSalesSynchronized(OffsetDateTime.now().minusHours(1),OffsetDateTime.now().minusDays(90),0);
        sync.synchronize(store.getId());
        var cursor=org.mockito.ArgumentCaptor.forClass(Long.class);
        verify(client).getOrdersModifiedSince(eq(store.getId()),cursor.capture());
        assertTrue(cursor.getValue()<OffsetDateTime.now().minusDays(89).toInstant().toEpochMilli());
        assertTrue(c.isSaleSnapshotsBackfilled());
    }
    @Test void customSaleWithoutCatalogReferenceIsRetainedAsUnmatched() {
        when(client.getOrderLines(store.getId(),"order1")).thenReturn(json.readTree("""
            {"elements":[{"id":"custom1","name":"Custom sale","price":150}]}
            """));
        sync.synchronize(store.getId());
        var rows=snapshots.findAllByStoreIdAndSoldAtGreaterThanEqualOrderBySoldAtAsc(store.getId(),OffsetDateTime.now().minusDays(90));
        assertEquals(1,rows.size()); assertNull(rows.getFirst().getProductId());
        assertEquals("Custom sale",rows.getFirst().getItemNameSnapshot());
    }
    @Test void targetedOrderEventsReuseImporterAndDoNotAdvanceHistoryCursor() {
        when(client.getOrder(store.getId(),"order1")).thenReturn(json.readTree("{\"id\":\"order1\",\"paymentState\":\"PAID\",\"createdTime\":"+OffsetDateTime.now().minusDays(2).toInstant().toEpochMilli()+"}"));
        sync.synchronizeOrder(store.getId(),"order1","UPDATE"); sync.synchronizeOrder(store.getId(),"order1","UPDATE");
        assertEquals(2,snapshots.findAllByStoreIdAndSoldAtGreaterThanEqualOrderBySoldAtAsc(store.getId(),OffsetDateTime.now().minusDays(90)).size());
        assertNull(credentials.findByStoreId(store.getId()).orElseThrow().getSalesSyncedAt());
        when(client.getOrder(store.getId(),"order1")).thenReturn(json.readTree("{\"id\":\"order1\",\"deletedTimestamp\":123}"));
        sync.synchronizeOrder(store.getId(),"order1","DELETE");
        assertTrue(snapshots.findAllByStoreIdAndSoldAtGreaterThanEqualOrderBySoldAtAsc(store.getId(),OffsetDateTime.now().minusDays(90)).isEmpty());
    }
}
