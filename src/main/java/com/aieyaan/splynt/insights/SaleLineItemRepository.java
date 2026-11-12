package com.aieyaan.splynt.insights;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.time.OffsetDateTime;
public interface SaleLineItemRepository extends JpaRepository<SaleLineItem,Long> {
 void deleteByStoreIdAndOrderId(Long storeId,String orderId);
 List<SaleLineItem> findAllByStoreIdAndSoldAtGreaterThanEqualOrderBySoldAtAsc(Long storeId,OffsetDateTime since);
}
