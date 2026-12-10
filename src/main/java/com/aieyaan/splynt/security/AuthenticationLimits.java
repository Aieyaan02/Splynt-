package com.aieyaan.splynt.security;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
@Service
public class AuthenticationLimits {
 private final JdbcTemplate db;
 public AuthenticationLimits(JdbcTemplate db){this.db=db;}
 // Separate committed transaction: failed credentials cannot roll back the attempt count.
 @Transactional(propagation=Propagation.REQUIRES_NEW)
 public boolean consume(String category,String identity,int maximum,int minutes){
  db.queryForObject("select id from authentication_guard where id=1 for update",Integer.class);
  var now=OffsetDateTime.now();
  String bucketIdentity=category.endsWith("-ip")?ClientAddressResolver.rateLimitAddress(identity):identity;
  String key=hash(category+":"+bucketIdentity);
  var counts=db.queryForList("select attempts from authentication_limit where bucket=?",Integer.class,key);
  if(counts.isEmpty()){
   db.update("insert into authentication_limit(bucket,attempts,expires_at) values (?,1,?)",key,now.plusMinutes(minutes));return true;
  }
  if(counts.getFirst()>=maximum)return false;
  db.update("update authentication_limit set attempts=attempts+1 where bucket=?",key);return true;
 }
 @Scheduled(fixedDelayString="${splynt.security.authentication-limit-purge-interval:300000}")
 @Transactional
 public void purgeExpired(){db.update("delete from authentication_limit where expires_at <= ?",OffsetDateTime.now());}
 private static String hash(String value){
  try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
  catch(Exception e){throw new IllegalStateException(e);}
 }
 @Transactional(propagation=Propagation.REQUIRES_NEW)
 public void check(String category,String identity,int maximum,int minutes){if(!consume(category,identity,maximum,minutes))throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Too many attempts. Try again later.");}
}
