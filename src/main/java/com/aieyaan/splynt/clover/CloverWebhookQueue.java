package com.aieyaan.splynt.clover;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import com.aieyaan.splynt.tenant.StoreRepository;
import com.aieyaan.splynt.insights.CloverSalesSyncService;
import java.time.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
@Service
public class CloverWebhookQueue {
 private final org.springframework.transaction.support.TransactionTemplate syncBoundary;
 private final JdbcTemplate db; private final StoreRepository stores;
 private final CloverOAuthCredentialRepository credentials; private final CloverSyncJobs inventory;
 private final CloverSalesSyncService sales; private final CloverWebhookController lifecycle;
 @org.springframework.beans.factory.annotation.Value("${splynt.integrations.clover.webhook-auth-code:}") private String auth;
 @org.springframework.beans.factory.annotation.Value("${splynt.integrations.clover.client-id:}") private String app;
 @org.springframework.beans.factory.annotation.Value("${splynt.sales.enabled:false}") private boolean salesEnabled;
 public CloverWebhookQueue(JdbcTemplate db,StoreRepository stores,CloverOAuthCredentialRepository credentials,CloverSyncJobs inventory,CloverSalesSyncService sales,CloverWebhookController lifecycle,org.springframework.transaction.PlatformTransactionManager transactionManager){this.syncBoundary=new org.springframework.transaction.support.TransactionTemplate(transactionManager);this.syncBoundary.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_NOT_SUPPORTED);this.db=db;this.stores=stores;this.credentials=credentials;this.inventory=inventory;this.sales=sales;this.lifecycle=lifecycle;}
 public record Event(String merchant,String object,String type,long time) {}
 public void enqueue(List<Event> events){
  // Stable lock order for batches spanning merchants.
  var sorted=new ArrayList<>(events); sorted.sort(Comparator.comparing(Event::merchant));
  for(var event:sorted){
   var connection=credentials.findByMerchantId(event.merchant()).orElse(null);
   if(connection==null||connection.getStoreId()==null||!connection.isConnected())continue;
   Long store=connection.getStoreId();
   String id=key(store,event);
   if(db.queryForObject("select count(*) from clover_webhook_jobs where id=?",Integer.class,id)>0)continue;
   var now=OffsetDateTime.now();
   try { db.update("insert into clover_webhook_jobs(id,store_id,merchant_id,object_id,event_type,event_time,state,attempts,available_at,created_at) values(?,?,?,?,?,?,'PENDING',0,?,?)",id,store,event.merchant(),event.object(),event.type(),event.time(),now,now); } catch(org.springframework.dao.DuplicateKeyException duplicate) { /* Concurrent receipt already persisted the same event. */ }
  }
 }
 private static String key(Long store,Event event){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((store+"|"+event.merchant()+"|"+event.object()+"|"+event.type()+"|"+event.time()).getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
 public List<String> due(){return db.queryForList("select id from clover_webhook_jobs where state='PENDING' and available_at<=? order by created_at limit 25",String.class,OffsetDateTime.now());}
 @Transactional public void process(String id){
  var rows=db.queryForList("select store_id from clover_webhook_jobs where id=?",id);if(rows.isEmpty())return;
  Long store=((Number)rows.getFirst().get("store_id")).longValue();if(stores.findById(store).isEmpty())return;
  var jobs=db.queryForList("select * from clover_webhook_jobs where id=? and state='PENDING' and available_at<=? for update",id,OffsetDateTime.now());if(jobs.isEmpty())return;
  var job=jobs.getFirst(); var c=credentials.findByStoreId(store).orElse(null);
  String object=(String)job.get("object_id");String merchant=(String)job.get("merchant_id");long ts=((Number)job.get("event_time")).longValue();
  if(c!=null&&c.isConnected()&&merchant.equals(c.getMerchantId())&&(c.getAuthorizedAt()==null||!Instant.ofEpochMilli(ts).isBefore(c.getAuthorizedAt().toInstant()))){
   // Keep only the inbox row locked. Importers own their store transactions;
   // token rotation must commit independently without waiting on our credential locks.
   syncBoundary.executeWithoutResult(ignored -> {
   if(object.startsWith("A:")){
    var json=new tools.jackson.databind.json.JsonMapper();var body=json.createObjectNode();body.put("appId",app);
    var event=body.putObject("merchants").putArray(merchant).addObject();event.put("objectId",object);event.put("type",(String)job.get("event_type"));event.put("ts",ts);
    lifecycle.receive(auth,body);
   }else if(object.startsWith("O:")){
    if(salesEnabled)sales.synchronizeOrder(store,object.substring(2),(String)job.get("event_type"));
   }else inventory.run(store); // Existing reconciliation; replay is safe if completion recording fails.
   });
  }
  db.update("update clover_webhook_jobs set state='DONE' where id=?",id);
 }
 @Transactional public void failed(String id){db.update("update clover_webhook_jobs set attempts=attempts+1, state=case when attempts>=9 then 'FAILED' else 'PENDING' end, available_at=? where id=? and state='PENDING'",OffsetDateTime.now().plusMinutes(1),id);}
}
