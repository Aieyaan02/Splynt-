package com.aieyaan.splynt.product;

import java.util.List;
import java.util.Optional;
import java.util.Locale;
import java.math.BigDecimal;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.aieyaan.splynt.product.dto.CreateProductRequest;
import com.aieyaan.splynt.product.dto.ProductResponse;
import com.aieyaan.splynt.product.dto.ProductCatalogPage;
import com.aieyaan.splynt.common.PageResult;
import com.aieyaan.splynt.product.exception.DuplicateProductException;
import com.aieyaan.splynt.product.exception.ProductNotFoundException;
import com.aieyaan.splynt.tenant.Store;
import com.aieyaan.splynt.tenant.StoreRepository;
import com.aieyaan.splynt.tenant.exception.StoreNotFoundException;

@Service
public class ProductService {
    private static final int MAX_LIST_ITEMS = 100;

    private final ProductRepository productRepository;
    private final StoreRepository storeRepository;

    public ProductService(
            ProductRepository productRepository,
            StoreRepository storeRepository) {

        this.productRepository = productRepository;
        this.storeRepository = storeRepository;
    }

    @Transactional
    public ProductResponse createProduct(
            Long storeId,
            CreateProductRequest request) {

        validateInventoryLevels(request);

        Store store = getActiveStore(storeId);
        String barcode = request.barcode().trim();

        if (productRepository.existsByStoreIdAndBarcode(
                storeId,
                barcode)) {

            Optional<Product> existingProduct =
                    productRepository.findByStoreIdAndBarcode(
                            storeId,
                            barcode
                    );

            if (existingProduct.isPresent()
                    && !existingProduct.get().isActive()) {

                throw new DuplicateProductException(
                        "An archived product with barcode "
                                + barcode
                                + " already exists. Restore the "
                                + "archived product instead."
                );
            }

            throw new DuplicateProductException(
                    "A product with barcode "
                            + barcode
                            + " already exists in store "
                            + storeId
            );
        }

        Product product = new Product(
                store,
                barcode,
                request.name().trim(),
                normalizeOptionalText(request.brand()),
                normalizeOptionalText(request.category()),
                request.quantity(),
                request.reorderLevel(),
                request.targetStock(),
                request.unitCost(),
                ProductSource.MANUAL
        );

        Product savedProduct = productRepository.save(product);

        return ProductResponse.from(savedProduct);
    }

    @Transactional
    public ProductResponse updateSettings(Long storeId, Long productId,
            com.aieyaan.splynt.product.dto.UpdateProductSettingsRequest request) {
        Product product = getActiveProduct(storeId, productId);
        if (product.getVersion() != request.version())
            throw new org.springframework.dao.OptimisticLockingFailureException("Product changed since it was opened");
        if (request.targetStock().compareTo(request.reorderLevel()) < 0)
            throw new IllegalArgumentException("Target stock cannot be lower than the reorder level");
        // Clover owns imported catalog identity; local stock targets/costs belong to the retailer.
        if (product.getSource() != ProductSource.CLOVER) {
            product.setName(request.name().trim());
            product.setBrand(normalizeOptionalText(request.brand()));
            product.setCategory(normalizeOptionalText(request.category()));
        }
        product.setReorderLevel(request.reorderLevel());
        product.setTargetStock(request.targetStock());
        product.setUnitCost(request.unitCost());
        return ProductResponse.from(productRepository.saveAndFlush(product));
    }

    @Transactional(readOnly = true)
    public PageResult<ProductResponse> getActiveProducts(Long storeId, int page, int size) {
        getActiveStore(storeId);
        validatePage(page, size);
        var items = productRepository.findActiveBoundedByStoreId(storeId, PageRequest.of(page, size))
                .stream().map(ProductResponse::from).toList();
        return PageResult.of(items, page, size, productRepository.countActiveByStoreId(storeId));
    }

    /** Internal compatibility helper; HTTP callers must use the metadata-bearing page. */
    @Transactional(readOnly = true)
    List<ProductResponse> getActiveProducts(Long storeId) { return getActiveProducts(storeId, 0, MAX_LIST_ITEMS).items(); }

    @Transactional(readOnly = true)
    public PageResult<ProductResponse> getAttentionProducts(Long storeId, int page, int size) {
        getActiveStore(storeId);
        validatePage(page, size);
        var items = productRepository.findAttentionByStoreId(storeId, PageRequest.of(page, size))
                .stream().map(ProductResponse::from).toList();
        return PageResult.of(items, page, size, productRepository.countAttentionByStoreId(storeId));
    }

    @Transactional(readOnly = true)
    public ProductCatalogPage getCatalog(Long storeId, int page, int size, String query,
            String stock, String category) {
        getActiveStore(storeId);
        if (page < 0 || page > 100_000) throw new IllegalArgumentException("Page is out of range");
        if (size < 1 || size > 100) throw new IllegalArgumentException("Page size must be between 1 and 100");

        String normalizedQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (normalizedQuery.length() > 100) throw new IllegalArgumentException("Search text must be 100 characters or fewer");
        String normalizedStock = stock == null || stock.isBlank() ? "all" : stock.trim().toLowerCase(Locale.ROOT);
        if (!List.of("all", "low", "out", "unknown", "attention").contains(normalizedStock))
            throw new IllegalArgumentException("Unsupported stock filter");
        String normalizedCategory = category == null ? "" : category.trim();
        if (normalizedCategory.length() > 120) throw new IllegalArgumentException("Category is too long");

        String escaped = normalizedQuery.replace("!", "!!").replace("%", "!%").replace("_", "!_");
        Page<Product> results = productRepository.searchActiveCatalog(storeId, normalizedQuery,
                "%" + escaped + "%", normalizedStock, normalizedCategory,
                PageRequest.of(page, size, Sort.by(Sort.Order.asc("name"), Sort.Order.asc("id"))));
        ProductCatalogPage.Summary summary = new ProductCatalogPage.Summary(
                productRepository.countActiveByStoreId(storeId),
                productRepository.countLowStockByStoreId(storeId),
                productRepository.countStockedByStoreId(storeId),
                productRepository.countUnknownStockByStoreId(storeId),
                Optional.ofNullable(productRepository.sumInventoryValueByStoreId(storeId)).orElse(BigDecimal.ZERO),
                productRepository.hasImportedProductsByStoreId(storeId),
                productRepository.hasPartialInventoryValueByStoreId(storeId));
        var categories = productRepository.findActiveCategories(storeId, PageRequest.of(0, MAX_LIST_ITEMS));
        long totalCategories = productRepository.countActiveCategories(storeId);
        return new ProductCatalogPage(results.getContent().stream().map(ProductResponse::from).toList(),
                results.getNumber(), results.getSize(), results.getTotalElements(), results.getTotalPages(), results.hasNext(),
                categories, totalCategories, categories.size() < totalCategories, summary);
    }

    @Transactional(readOnly = true)
    public PageResult<String> getCategories(Long storeId, int page, int size) {
        getActiveStore(storeId);
        validatePage(page, size);
        return PageResult.of(productRepository.findActiveCategories(storeId, PageRequest.of(page, size)), page, size,
                productRepository.countActiveCategories(storeId));
    }

    @Transactional(readOnly = true)
    public PageResult<ProductResponse> getArchivedProducts(Long storeId, int page, int size) {
        getActiveStore(storeId);
        validatePage(page, size);
        var items = productRepository.findArchivedBoundedByStoreId(storeId, PageRequest.of(page, size))
                .stream().map(ProductResponse::from).toList();
        return PageResult.of(items, page, size, productRepository.countArchivedByStoreId(storeId));
    }

    /** Internal compatibility helper; HTTP callers must use the metadata-bearing page. */
    @Transactional(readOnly = true)
    List<ProductResponse> getArchivedProducts(Long storeId) { return getArchivedProducts(storeId, 0, MAX_LIST_ITEMS).items(); }

    @Transactional(readOnly = true)
    public ProductResponse getProductById(
            Long storeId,
            Long productId) {

        Product product = getActiveProduct(
                storeId,
                productId
        );

        return ProductResponse.from(product);
    }

    @Transactional(readOnly = true)
    public ProductResponse getProductByBarcode(
            Long storeId,
            String barcode) {

        getActiveStore(storeId);

        String normalizedBarcode = barcode.trim();

        Product product = productRepository
                .findByStoreIdAndBarcode(
                        storeId,
                        normalizedBarcode
                )
                .filter(Product::isActive)
                .orElseThrow(() -> new ProductNotFoundException(
                        "Product with barcode "
                                + normalizedBarcode
                                + " was not found in store "
                                + storeId
                ));

        return ProductResponse.from(product);
    }

    @Transactional(readOnly = true)
    public PageResult<ProductResponse> getLowStockProducts(Long storeId, int page, int size) {

        getActiveStore(storeId);
        validatePage(page, size);
        var items = productRepository.findLowStockBoundedByStoreId(storeId, PageRequest.of(page, size))
                .stream().map(ProductResponse::from).toList();
        return PageResult.of(items, page, size, productRepository.countLowStockByStoreId(storeId));
    }

    /** Internal compatibility helper; HTTP callers must use the metadata-bearing page. */
    @Transactional(readOnly = true)
    List<ProductResponse> getLowStockProducts(Long storeId) { return getLowStockProducts(storeId, 0, MAX_LIST_ITEMS).items(); }

    private static void validatePage(int page, int size) {
        if (page < 0 || page > 100_000) throw new IllegalArgumentException("Page is out of range");
        if (size < 1 || size > MAX_LIST_ITEMS) throw new IllegalArgumentException("Page size must be between 1 and " + MAX_LIST_ITEMS);
    }

    @Transactional
    public void archiveProduct(
            Long storeId,
            Long productId) {

        Product product = getActiveProduct(
                storeId,
                productId
        );

        product.setActive(false);
    }

    @Transactional
    public ProductResponse restoreProduct(
            Long storeId,
            Long productId) {

        getActiveStore(storeId);

        Product product = productRepository
                .findByStoreIdAndId(storeId, productId)
                .filter(existingProduct ->
                        !existingProduct.isActive())
                .orElseThrow(() -> new ProductNotFoundException(
                        "Archived product with ID "
                                + productId
                                + " was not found in store "
                                + storeId
                ));

        product.setActive(true);

        return ProductResponse.from(product);
    }

    private Product getActiveProduct(
            Long storeId,
            Long productId) {

        getActiveStore(storeId);

        return productRepository
                .findByStoreIdAndId(storeId, productId)
                .filter(Product::isActive)
                .orElseThrow(() -> new ProductNotFoundException(
                        "Product with ID "
                                + productId
                                + " was not found in store "
                                + storeId
                ));
    }

    private Store getActiveStore(Long storeId) {
        return storeRepository.findById(storeId)
                .filter(Store::isActive)
                .orElseThrow(() -> new StoreNotFoundException(
                        "Active store with ID "
                                + storeId
                                + " was not found"
                ));
    }

    private void validateInventoryLevels(
            CreateProductRequest request) {

        if (request.targetStock().compareTo(request.reorderLevel()) < 0) {
            throw new IllegalArgumentException(
                    "Target stock cannot be lower than the reorder level"
            );
        }
    }

    private String normalizeOptionalText(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        return value.trim();
    }
}
