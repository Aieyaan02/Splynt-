package com.aieyaan.splynt.insights;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.time.LocalDate;
public interface StockSnapshotRepository extends JpaRepository<StockSnapshot,Long> {
 boolean existsByStoreIdAndProductIdAndSnapshotDate(Long storeId,Long productId,LocalDate date);
 List<StockSnapshot> findAllByStoreIdAndSnapshotDateGreaterThanEqual(Long storeId,LocalDate since);
}
