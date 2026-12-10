package com.aieyaan.splynt.insights;

import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.aieyaan.splynt.product.Product;
import com.aieyaan.splynt.product.ProductRepository;
import com.aieyaan.splynt.tenant.Store;
import com.aieyaan.splynt.tenant.StoreRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

@ExtendWith(MockitoExtension.class)
class StockSnapshotBatchTest {
    @Test void recordsEveryProductAcrossMoreThanOneFiveHundredItemBatch() {
        StoreRepository stores = mock(StoreRepository.class);
        ProductRepository products = mock(ProductRepository.class);
        StockSnapshotRepository snapshots = mock(StockSnapshotRepository.class);
        Store store = mock(Store.class);
        when(store.isActive()).thenReturn(true);
        when(store.getTimezone()).thenReturn("UTC");
        when(stores.findLockedById(7L)).thenReturn(Optional.of(store));
        var first = batch(1, 500);
        var second = batch(501, 1);
        when(products.findStoreBatchById(eq(7L), any(PageRequest.class))).thenReturn(first, second);
        when(snapshots.existsByStoreIdAndProductIdAndSnapshotDate(eq(7L), anyLong(), any())).thenReturn(false);

        new StockSnapshotService(stores, products, snapshots).record(7L, Instant.parse("2026-12-04T12:00:00Z"));

        verify(products).findStoreBatchById(7L, PageRequest.of(0, 500));
        verify(products).findStoreBatchById(7L, PageRequest.of(1, 500));
        verify(snapshots, times(501)).save(any(StockSnapshot.class));
    }

    private static List<Product> batch(long firstId, int count) {
        return java.util.stream.LongStream.range(firstId, firstId + count).mapToObj(id -> {
            Product product = mock(Product.class);
            when(product.getId()).thenReturn(id);
            when(product.isStockKnown()).thenReturn(true);
            when(product.getQuantity()).thenReturn(java.math.BigDecimal.TEN);
            return product;
        }).toList();
    }
}
