package com.aieyaan.splynt.insights;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.aieyaan.splynt.tenant.StoreRepository;
import com.aieyaan.splynt.product.ProductRepository;
import java.time.*;
@Service
public class StockSnapshotService {
 private final StoreRepository stores; private final ProductRepository products; private final StockSnapshotRepository snapshots;
 public StockSnapshotService(StoreRepository s,ProductRepository p,StockSnapshotRepository snapshots){stores=s;products=p;this.snapshots=snapshots;}
 @Transactional public void record(Long storeId,Instant now){
  var store=stores.findLockedById(storeId).filter(s->s.isActive()).orElse(null); if(store==null)return;
  LocalDate day=now.atZone(ZoneId.of(store.getTimezone())).toLocalDate();
  for(var p:products.findAllByStoreId(storeId))
   if(!snapshots.existsByStoreIdAndProductIdAndSnapshotDate(storeId,p.getId(),day))
    snapshots.save(new StockSnapshot(storeId,p.getId(),p.isStockKnown()?p.getQuantity():null,day));
 }
}
