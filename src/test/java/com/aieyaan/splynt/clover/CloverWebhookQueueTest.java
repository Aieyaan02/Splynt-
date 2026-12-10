package com.aieyaan.splynt.clover;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.jdbc.core.JdbcTemplate;
import com.aieyaan.splynt.tenant.*;
import com.aieyaan.splynt.insights.CloverSalesSyncService;
import tools.jackson.databind.json.JsonMapper;
import java.util.*;
@SpringBootTest(properties={"splynt.integrations.clover.client-id=queue-test-app","splynt.integrations.clover.webhook-auth-code=queue-test-auth"})
class CloverWebhookQueueTest {
 @Autowired CloverWebhookIngress ingress;
 @Autowired CloverWebhookQueue queue;
 @Autowired CloverOAuthCredentialRepository credentials;
 @Autowired StoreRepository stores;
 @Autowired OrganizationRepository organizations;
 @Autowired JdbcTemplate db;
 @MockitoBean CloverSyncJobs inventory;
 @MockitoBean CloverSalesSyncService sales;
 private CloverOAuthCredential connection(){
  String id=UUID.randomUUID().toString();var org=organizations.saveAndFlush(new Organization("Queue",id));var store=stores.saveAndFlush(new Store(org,"Queue",id));
  var c=new CloverOAuthCredential(id,"unused-encrypted","unused-refresh",null,null);c.assignStore(store.getId());c.markAuthorized();return credentials.saveAndFlush(c);
 }
 private tools.jackson.databind.JsonNode payload(String merchant,String object){return new JsonMapper().readTree("{\"appId\":\"queue-test-app\",\"merchants\":{\""+merchant+"\":[{\"objectId\":\""+object+"\",\"type\":\"UPDATE\",\"ts\":"+(System.currentTimeMillis()+1000)+"}]}}");}
 private List<String> jobs(Long store){return db.queryForList("select id from clover_webhook_jobs where store_id=?",String.class,store);}
 @Test void verificationOnlyWorksInExplicitSetupMode(){
  var body=new JsonMapper().readTree("{\"verificationCode\":\"01234567-89ab-cdef-0123-456789abcdef\"}");
  var mocked=mock(CloverWebhookQueue.class);
  var setup=new CloverWebhookIngress(mocked,"","app",true);
  assertEquals(body.path("verificationCode").asText(),setup.receive(null,body).get("verificationCode"));verifyNoInteractions(mocked);
  assertEquals(401,assertThrows(ResponseStatusException.class,()->ingress.receive(null,body)).getStatusCode().value());
 }
 @Test void wrongAuthCannotQueueAnything(){var c=connection();assertEquals(401,assertThrows(ResponseStatusException.class,()->ingress.receive("wrong",payload(c.getMerchantId(),"I:item"))).getStatusCode().value());assertTrue(jobs(c.getStoreId()).isEmpty());verifyNoInteractions(inventory,sales);}
 @Test void receiptDoesNotSyncAndRepeatedDeliveryRunsExistingInventoryPathOnce(){
  var c=connection();var body=payload(c.getMerchantId(),"I:item");
  ingress.receive("queue-test-auth",body);ingress.receive("queue-test-auth",body);
  verifyNoInteractions(inventory,sales);var ids=jobs(c.getStoreId());assertEquals(1,ids.size());
  queue.process(ids.getFirst());queue.process(ids.getFirst());
  verify(inventory,times(1)).run(c.getStoreId());verifyNoInteractions(sales);
 }
 @Test void stockChangeReceiptQueuesExistingInventoryPathAndDeduplicates(){
  var c=connection();var body=payload(c.getMerchantId(),"IS:stock123");
  ingress.receive("queue-test-auth",body);ingress.receive("queue-test-auth",body);
  verifyNoInteractions(inventory,sales);var ids=jobs(c.getStoreId());assertEquals(1,ids.size());
  queue.process(ids.getFirst());queue.process(ids.getFirst());
  verify(inventory,times(1)).run(c.getStoreId());verifyNoInteractions(sales);
  assertEquals("DONE",db.queryForObject("select state from clover_webhook_jobs where id=?",String.class,ids.getFirst()));
 }
 @Test void importerDoesNotInheritInboxTransactionAndMerchantsStayIsolated(){
  var first=connection();var second=connection();
  when(inventory.run(first.getStoreId())).thenAnswer(call -> {
   assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive(),
    "Importer must own its transaction so OAuth refresh cannot wait on inbox locks");
   return null;
  });
  ingress.receive("queue-test-auth",payload(first.getMerchantId(),"IS:sharedItem"));
  ingress.receive("queue-test-auth",payload(second.getMerchantId(),"IS:sharedItem"));
  queue.process(jobs(first.getStoreId()).getFirst());
  verify(inventory).run(first.getStoreId());verify(inventory,never()).run(second.getStoreId());
  assertEquals("PENDING",db.queryForObject("select state from clover_webhook_jobs where store_id=?",String.class,second.getStoreId()));
  queue.process(jobs(second.getStoreId()).getFirst());verify(inventory).run(second.getStoreId());
 }
 @Test void inventoryBurstSharesOneSyncAndAnEventDuringSyncGetsAnotherPass() {
  var c = connection();
  var merchant = c.getMerchantId();
  ingress.receive("queue-test-auth", payload(merchant, "I:first"));
  var first = jobs(c.getStoreId()).getFirst();
  assertFalse(queue.due().contains(first));
  ingress.receive("queue-test-auth", payload(merchant, "IS:second"));
  when(inventory.run(c.getStoreId())).thenAnswer(call -> {
   ingress.receive("queue-test-auth", payload(merchant, "I:arrived-during-sync"));
   return null;
  }).thenReturn(null);
  queue.process(first);
  verify(inventory, times(1)).run(c.getStoreId());
  var pending = db.queryForList(
    "select id from clover_webhook_jobs where store_id=? and state='PENDING'",
    String.class, c.getStoreId());
  assertEquals(1, pending.size());
  queue.process(pending.getFirst());
  verify(inventory, times(2)).run(c.getStoreId());
 }

 @Test void orderUsesExistingSalesImporterWithoutTriggeringInventory(){
  var c=connection();var body=payload(c.getMerchantId(),"O:order123");ingress.receive("queue-test-auth",body);
  var id=jobs(c.getStoreId()).getFirst();queue.process(id);queue.process(id);
  verify(sales,times(1)).synchronizeOrder(c.getStoreId(),"order123","UPDATE");verifyNoInteractions(inventory);
 }
 @Test void disconnectedStoreCannotBeSyncedByQueuedEvent(){
  var c=connection();ingress.receive("queue-test-auth",payload(c.getMerchantId(),"I:item"));c.disconnect();credentials.saveAndFlush(c);
  queue.process(jobs(c.getStoreId()).getFirst());verifyNoInteractions(inventory,sales);
 }
 @Test void failedWorkRemainsRetryable(){
  var c=connection();ingress.receive("queue-test-auth",payload(c.getMerchantId(),"I:item"));var id=jobs(c.getStoreId()).getFirst();
  when(inventory.run(c.getStoreId())).thenThrow(new IllegalStateException("test failure"));assertThrows(IllegalStateException.class,()->queue.process(id));
  assertEquals("PENDING",db.queryForObject("select state from clover_webhook_jobs where id=?",String.class,id));assertEquals(1,db.queryForObject("select attempts from clover_webhook_jobs where id=?",Integer.class,id));
 }

 @Test void activeClaimPreventsDuplicateWorkAndExpiredClaimCanBeRecovered() {
  var connection = connection();
  ingress.receive("queue-test-auth", payload(connection.getMerchantId(), "I:item"));
  var id = jobs(connection.getStoreId()).getFirst();
  db.update("update clover_webhook_jobs set claim_token='stopped-worker', available_at=? where id=?",
      java.time.OffsetDateTime.now().plusMinutes(1), id);
  queue.process(id);
  verifyNoInteractions(inventory);

  db.update("update clover_webhook_jobs set available_at=? where id=?", java.time.OffsetDateTime.now().minusMinutes(1), id);
  when(inventory.run(connection.getStoreId())).thenAnswer(call -> {
   queue.process(id);
   return null;
  });
  queue.process(id);
  verify(inventory, times(1)).run(connection.getStoreId());
  assertEquals("DONE", db.queryForObject("select state from clover_webhook_jobs where id=?", String.class, id));
 }

 @Autowired org.springframework.web.context.WebApplicationContext context;
 @Test void publicHttpRouteUsesWebhookAuthInsteadOfUserLogin() throws Exception {
  var http=org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(context).apply(org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity()).build();
  var c=connection();String body=payload(c.getMerchantId(),"I:item").toString();
  http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/integrations/clover/webhooks").contentType("application/json").content(body)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
  http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/integrations/clover/webhooks").header("X-Clover-Auth","queue-test-auth").contentType("application/json").content(body)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
  assertEquals(1,jobs(c.getStoreId()).size());verifyNoInteractions(inventory,sales);
 }
 @Test void pollingFallbackStillRunsWithoutWebhookConfiguration(){
  var repo=mock(CloverOAuthCredentialRepository.class);var jobs=mock(CloverSyncJobs.class);var c=connection();
  when(repo.findAllByStoreIdIsNotNull()).thenReturn(List.of(c));new CloverSyncScheduler(repo,jobs).synchronizeConnectedStores();verify(jobs).run(c.getStoreId());
 }
}
