package com.aieyaan.splynt.insights;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import com.aieyaan.splynt.tenant.StoreRepository;
import java.time.Instant;
@Configuration @EnableScheduling
@ConditionalOnProperty(name="splynt.stock-snapshots.enabled",havingValue="true",matchIfMissing=true)
public class StockSnapshotScheduler {
 private final StoreRepository stores; private final StockSnapshotService snapshots;
 public StockSnapshotScheduler(StoreRepository s,StockSnapshotService p){stores=s;snapshots=p;}
 // Hourly sweep handles each store's local date and late starts; uniqueness makes it once per day.
 @Scheduled(cron="${splynt.stock-snapshots.cron:0 0 * * * *}") public void recordDaily(){
  Instant now=Instant.now();
  for(var store:stores.findAll()) if(store.isActive()) {
   try{snapshots.record(store.getId(),now);}catch(RuntimeException e){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Stock snapshot failed for store {}",store.getId());}
  }
 }
}
