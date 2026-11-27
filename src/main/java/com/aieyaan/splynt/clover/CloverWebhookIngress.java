package com.aieyaan.splynt.clover;
import org.springframework.web.bind.annotation.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import tools.jackson.databind.JsonNode;
@RestController
public class CloverWebhookIngress {
 private final CloverWebhookQueue queue; private final String auth,app; private final boolean verification;
 public CloverWebhookIngress(CloverWebhookQueue queue,@Value("${splynt.integrations.clover.webhook-auth-code:}")String auth,@Value("${splynt.integrations.clover.client-id:}")String app,@Value("${splynt.integrations.clover.webhook-verification-enabled:false}")boolean verification){this.queue=queue;this.auth=auth;this.app=app;this.verification=verification;}
 @PostMapping("/api/integrations/clover/webhooks") public Map<String,String> receive(@RequestHeader(value="X-Clover-Auth",required=false)String supplied,@RequestBody JsonNode body){
  if(verification&&auth.isBlank()&&body.isObject()&&body.size()==1&&body.path("verificationCode").asText("").matches("[A-Za-z0-9-]{16,80}")){
   String code=body.path("verificationCode").asText();
   org.slf4j.LoggerFactory.getLogger(getClass()).info("Clover webhook setup verification code: {}",code);
   return Map.of("verificationCode",code);
  }
  if(auth.isBlank()||app.isBlank()||supplied==null||!MessageDigest.isEqual(auth.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8)))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
  if(!app.equals(body.path("appId").asText())||!body.path("merchants").isObject())throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  var events=new ArrayList<CloverWebhookQueue.Event>();
  for(var merchant:body.path("merchants").properties()){
   if(!merchant.getKey().matches("[A-Za-z0-9_-]{1,64}")||!merchant.getValue().isArray())throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
   for(var event:merchant.getValue()){
    String object=event.path("objectId").asText("");String type=event.path("type").asText("");long time=event.path("ts").asLong(0);
    if(object.matches("[A-Z]{1,2}:[A-Za-z0-9_-]{1,64}")) org.slf4j.LoggerFactory.getLogger(getClass()).info("Clover webhook event category: {}",object.substring(0,object.indexOf(':')));
    if(!object.matches("[A-Z]{1,2}:[A-Za-z0-9_-]{1,64}")||!Set.of("CREATE","UPDATE","DELETE").contains(type)||time<=0||time>System.currentTimeMillis()+300000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    if(events.size()>=1000)throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
    if(object.startsWith("IS:")||object.startsWith("I:")||object.startsWith("IC:")||object.startsWith("IG:")||object.startsWith("IM:")||object.startsWith("O:")||object.equals("A:"+app))events.add(new CloverWebhookQueue.Event(merchant.getKey(),object,type,time));
   }
  }
  queue.enqueue(events); // Durable receipt only; REST calls run in the worker, never in this request.
  return Map.of();
 }
}
