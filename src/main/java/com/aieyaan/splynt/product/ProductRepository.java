package com.aieyaan.splynt.product;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.math.BigDecimal;
import org.springframework.data.repository.query.Param;

public interface ProductRepository
        extends JpaRepository<Product, Long> {

    @Query("select p from Product p where p.store.id = :storeId order by p.id asc")
    List<Product> findStoreBatchById(@Param("storeId") Long storeId, Pageable pageable);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Product p where p.store.id = :storeId and p.id = :productId")
    Optional<Product> findLockedByStoreIdAndId(@Param("storeId") Long storeId, @Param("productId") Long productId);

    @Query("""
            SELECT p
            FROM Product p
            WHERE p.store.id = :storeId
              AND p.id = :productId
            """)
    Optional<Product> findByStoreIdAndId(
            @Param("storeId") Long storeId,
            @Param("productId") Long productId
    );

    @Query("""
            SELECT p
            FROM Product p
            WHERE p.store.id = :storeId
              AND p.barcode = :barcode
            """)
    Optional<Product> findByStoreIdAndBarcode(
            @Param("storeId") Long storeId,
            @Param("barcode") String barcode
    );

    @Query("""
            SELECT p
            FROM Product p
            WHERE p.store.id = :storeId
              AND p.cloverItemId = :cloverItemId
            """)
    Optional<Product> findByStoreIdAndCloverItemId(
            @Param("storeId") Long storeId,
            @Param("cloverItemId") String cloverItemId
    );

    @Query("select case when count(p) > 0 then true else false end from Product p where p.store.id = :storeId")
    boolean existsByStoreId(@Param("storeId") Long storeId);

    @Query("""
            SELECT CASE
                WHEN COUNT(p) > 0 THEN true
                ELSE false
            END
            FROM Product p
            WHERE p.store.id = :storeId
              AND p.barcode = :barcode
            """)
    boolean existsByStoreIdAndBarcode(
            @Param("storeId") Long storeId,
            @Param("barcode") String barcode
    );

    @Query("""
            SELECT p
            FROM Product p
            WHERE p.store.id = :storeId
              AND p.active = true
            ORDER BY p.name ASC
            """)
    List<Product> findAllByStoreIdAndActiveTrueOrderByNameAsc(
            @Param("storeId") Long storeId
    );

    @Query("select p from Product p where p.store.id = :storeId and p.active = true and p.id in :productIds")
    List<Product> findActiveByStoreIdAndIdIn(@Param("storeId") Long storeId,
            @Param("productIds") java.util.Collection<Long> productIds);

    @Query("select p from Product p where p.store.id = :storeId and p.active = true order by p.name asc, p.id asc")
    List<Product> findActiveBoundedByStoreId(@Param("storeId") Long storeId, Pageable pageable);

    @Query("select p from Product p where p.store.id = :storeId and p.active = false order by p.name asc, p.id asc")
    List<Product> findArchivedBoundedByStoreId(@Param("storeId") Long storeId, Pageable pageable);

    @Query("""
            select p from Product p where p.store.id = :storeId and p.active = true
              and p.stockKnown = true and p.quantity <= p.reorderLevel
            order by p.quantity asc, p.name asc, p.id asc
            """)
    List<Product> findLowStockBoundedByStoreId(@Param("storeId") Long storeId, Pageable pageable);

    @Query("""
            select p from Product p
            where p.store.id = :storeId and p.active = true
              and (p.stockKnown = false or p.quantity <= p.reorderLevel)
            order by case when p.stockKnown = true and p.quantity <= 0 then 0
                           when p.stockKnown = true then 1 else 2 end,
                     p.quantity asc, p.name asc, p.id asc
            """)
    List<Product> findAttentionByStoreId(@Param("storeId") Long storeId, Pageable pageable);

    @Query("select count(p) from Product p where p.store.id = :storeId and p.active = true and (p.stockKnown = false or p.quantity <= p.reorderLevel)")
    long countAttentionByStoreId(@Param("storeId") Long storeId);

    @Query("select count(p) from Product p where p.store.id = :storeId and p.active = false")
    long countArchivedByStoreId(@Param("storeId") Long storeId);

    @Query(value = """
            select p from Product p
            where p.store.id = :storeId and p.active = true
              and (:query = '' or lower(p.name) like :pattern escape '!' or
                   lower(coalesce(p.barcode, '')) like :pattern escape '!' or
                   lower(coalesce(p.brand, '')) like :pattern escape '!' or
                   lower(coalesce(p.category, '')) like :pattern escape '!')
              and (:category = '' or
                   (:category = 'Uncategorized' and (p.category is null or trim(p.category) = '')) or
                   p.category = :category)
              and (:stock = 'all' or
                   (:stock = 'low' and p.stockKnown = true and p.quantity <= p.reorderLevel) or
                   (:stock = 'out' and p.stockKnown = true and p.quantity <= 0) or
                   (:stock = 'unknown' and p.stockKnown = false) or
                   (:stock = 'attention' and (p.stockKnown = false or p.quantity <= p.reorderLevel)))
            """,
            countQuery = """
            select count(p) from Product p
            where p.store.id = :storeId and p.active = true
              and (:query = '' or lower(p.name) like :pattern escape '!' or
                   lower(coalesce(p.barcode, '')) like :pattern escape '!' or
                   lower(coalesce(p.brand, '')) like :pattern escape '!' or
                   lower(coalesce(p.category, '')) like :pattern escape '!')
              and (:category = '' or
                   (:category = 'Uncategorized' and (p.category is null or trim(p.category) = '')) or
                   p.category = :category)
              and (:stock = 'all' or
                   (:stock = 'low' and p.stockKnown = true and p.quantity <= p.reorderLevel) or
                   (:stock = 'out' and p.stockKnown = true and p.quantity <= 0) or
                   (:stock = 'unknown' and p.stockKnown = false) or
                   (:stock = 'attention' and (p.stockKnown = false or p.quantity <= p.reorderLevel)))
            """)
    Page<Product> searchActiveCatalog(@Param("storeId") Long storeId, @Param("query") String query,
            @Param("pattern") String pattern, @Param("stock") String stock,
            @Param("category") String category, Pageable pageable);

    @Query("select distinct coalesce(nullif(trim(p.category), ''), 'Uncategorized') from Product p where p.store.id=:storeId and p.active=true order by coalesce(nullif(trim(p.category), ''), 'Uncategorized')")
    List<String> findActiveCategories(@Param("storeId") Long storeId, Pageable pageable);

    @Query(value = "select count(distinct coalesce(nullif(trim(category), ''), 'Uncategorized')) from products where store_id = :storeId and active = true", nativeQuery = true)
    long countActiveCategories(@Param("storeId") Long storeId);

    @Query("select count(p) from Product p where p.store.id = :storeId and p.active = true")
    long countActiveByStoreId(@Param("storeId") Long storeId);

    @Query("select count(p) from Product p where p.store.id = :storeId and p.active = true and p.stockKnown = true and p.quantity <= p.reorderLevel")
    long countLowStockByStoreId(@Param("storeId") Long storeId);

    @Query("select count(p) from Product p where p.store.id = :storeId and p.active = true and p.stockKnown = true and p.quantity > 0")
    long countStockedByStoreId(@Param("storeId") Long storeId);

    @Query("select count(p) from Product p where p.store.id = :storeId and p.active = true and p.stockKnown = false")
    long countUnknownStockByStoreId(@Param("storeId") Long storeId);

    @Query("select coalesce(sum(p.quantity * p.unitCost), 0) from Product p where p.store.id = :storeId and p.active = true and p.stockKnown = true and p.unitCost is not null and p.quantity > 0")
    BigDecimal sumInventoryValueByStoreId(@Param("storeId") Long storeId);

    @Query("select case when count(p) > 0 then true else false end from Product p where p.store.id = :storeId and p.active = true and p.source = com.aieyaan.splynt.product.ProductSource.CLOVER")
    boolean hasImportedProductsByStoreId(@Param("storeId") Long storeId);

    @Query("select case when count(p) > 0 then true else false end from Product p where p.store.id = :storeId and p.active = true and (p.unitCost is null or p.stockKnown = false or p.quantity < 0)")
    boolean hasPartialInventoryValueByStoreId(@Param("storeId") Long storeId);
}
