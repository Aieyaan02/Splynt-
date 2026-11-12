package com.aieyaan.splynt.clover;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
@Configuration @EnableScheduling
@ConditionalOnProperty(name="splynt.integrations.clover.webhook-worker-enabled",havingValue="true",matchIfMissing=true)
public class CloverWebhookWorker {
 private final CloverWebhookQueue queue;
 public CloverWebhookWorker(CloverWebhookQueue queue){this.queue=queue;}
 @Scheduled(initialDelayString="${splynt.integrations.clover.webhook-delay:5000}",fixedDelayString="${splynt.integrations.clover.webhook-delay:5000}") public void process(){
  for(String id:queue.due())try{queue.process(id);}catch(RuntimeException e){queue.failed(id);}
 }
}
