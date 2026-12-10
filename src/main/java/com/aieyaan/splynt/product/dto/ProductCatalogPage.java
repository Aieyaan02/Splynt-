package com.aieyaan.splynt.product.dto;

import java.math.BigDecimal;
import java.util.List;

public record ProductCatalogPage(
        List<ProductResponse> items,
        int page,
        int size,
        long totalItems,
        int totalPages,
        boolean hasMore,
        List<String> categories,
        long totalCategories,
        boolean categoriesHasMore,
        Summary summary) {

    public record Summary(long activeProducts, long lowStockProducts, long stockedProducts,
            long unknownStockProducts, BigDecimal inventoryValue, boolean hasImportedProducts,
            boolean partialInventoryValue) {}
}
