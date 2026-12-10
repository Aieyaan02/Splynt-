package com.aieyaan.splynt.clover;

import com.aieyaan.splynt.insights.CloverSalesSyncService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Service
public class CloverWebhookQueue {
    private static final Duration CLAIM_LEASE = Duration.ofMinutes(15);
    private static final Duration RETRY_DELAY = Duration.ofMinutes(1);
    private final TransactionTemplate transactions;
    private final JdbcTemplate db;
    private final CloverOAuthCredentialRepository credentials;
    private final CloverSyncJobs inventory;
    private final CloverSalesSyncService sales;
    private final CloverWebhookController lifecycle;
    private final JsonMapper json = new JsonMapper();

    @Value("${splynt.integrations.clover.webhook-auth-code:}")
    private String auth;
    @Value("${splynt.integrations.clover.client-id:}")
    private String app;
    @Value("${splynt.sales.enabled:false}")
    private boolean salesEnabled;

    public CloverWebhookQueue(JdbcTemplate db, CloverOAuthCredentialRepository credentials,
            CloverSyncJobs inventory, CloverSalesSyncService sales, CloverWebhookController lifecycle,
            PlatformTransactionManager transactionManager) {
        this.db = db;
        this.credentials = credentials;
        this.inventory = inventory;
        this.sales = sales;
        this.lifecycle = lifecycle;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public record Event(String merchant, String object, String type, long time) {}
    private record Job(String id, long storeId, Event event) {}
    private record BatchEntry(String id, long time) {}
    private record Claim(Job primary, List<String> ids, String token, long latestEventTime) {}

    public void enqueue(List<Event> events) {
        var byMerchant = new HashMap<String, Optional<CloverOAuthCredential>>();
        var now = OffsetDateTime.now();
        for (var event : events) {
            var connection = byMerchant.computeIfAbsent(event.merchant(), credentials::findByMerchantId).orElse(null);
            if (connection == null || connection.getStoreId() == null || !connection.isConnected()) continue;
            Long store = connection.getStoreId();
            String id = key(store, event);
            if (db.queryForObject("select count(*) from clover_webhook_jobs where id=?", Integer.class, id) > 0)
                continue;
            try {
                db.update("""
                    insert into clover_webhook_jobs
                    (id,store_id,merchant_id,object_id,event_type,event_time,state,attempts,available_at,created_at)
                    values(?,?,?,?,?,?,'PENDING',0,?,?)
                    """, id, store, event.merchant(), event.object(), event.type(), event.time(), now, now);
            } catch (DuplicateKeyException duplicate) {
                // Concurrent receipt already persisted the same event.
            }
        }
    }

    public List<String> due() {
        var now = OffsetDateTime.now();
        return db.queryForList("""
            select id from clover_webhook_jobs
            where state='PENDING' and available_at<=?
              and (object_id like 'A:%' or object_id like 'O:%' or created_at<=?)
            order by created_at, id limit 25
            """, String.class, now, now.minusSeconds(20));
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void process(String id) {
        Claim claim = transactions.execute(tx -> claim(id));
        if (claim == null) return;

        try {
            // Commit the claim before calling Clover. The import has its own transaction.
            dispatch(claim.primary(), claim.latestEventTime());
        } catch (RuntimeException failure) {
            try {
                transactions.executeWithoutResult(tx -> retry(claim));
            } catch (RuntimeException retryFailure) {
                // Expiry makes the claim available again if the database is unreachable.
                failure.addSuppressed(retryFailure);
            }
            throw failure;
        }

        transactions.executeWithoutResult(tx -> db.batchUpdate("""
            update clover_webhook_jobs set state='DONE', claim_token=null
            where id=? and state='PENDING' and claim_token=?
            """, claim.ids().stream().map(jobId -> new Object[]{jobId, claim.token()}).toList()));
    }

    private Claim claim(String id) {
        var now = OffsetDateTime.now();
        var jobs = db.query("""
            select id, store_id, merchant_id, object_id, event_type, event_time
            from clover_webhook_jobs where id=? and state='PENDING' and available_at<=?
            for update skip locked
            """, (rs, row) -> new Job(rs.getString("id"), rs.getLong("store_id"),
                new Event(rs.getString("merchant_id"), rs.getString("object_id"),
                    rs.getString("event_type"), rs.getLong("event_time"))), id, now);
        if (jobs.isEmpty()) return null;

        Job primary = jobs.getFirst();
        Event event = primary.event();
        var ids = new ArrayList<String>();
        ids.add(id);
        long latestEventTime = event.time();
        // Capture the batch before fetching inventory. Later arrivals need another pass.
        if (!event.object().startsWith("A:") && !event.object().startsWith("O:")) {
            var batch = db.query("""
                select id, event_time from clover_webhook_jobs
                where store_id=? and merchant_id=? and id<>? and state='PENDING' and available_at<=?
                  and object_id not like 'A:%' and object_id not like 'O:%'
                order by created_at, id limit 1000 for update skip locked
                """, (rs, row) -> new BatchEntry(rs.getString("id"), rs.getLong("event_time")),
                primary.storeId(), event.merchant(), id, now);
            for (var entry : batch) {
                ids.add(entry.id());
                latestEventTime = Math.max(latestEventTime, entry.time());
            }
        }
        String token = UUID.randomUUID().toString();
        var expiresAt = now.plus(CLAIM_LEASE);
        db.batchUpdate("""
            update clover_webhook_jobs set claim_token=?, available_at=? where id=?
            """, ids.stream().map(jobId -> new Object[]{token, expiresAt, jobId}).toList());
        return new Claim(primary, ids, token, latestEventTime);
    }

    private void dispatch(Job job, long latestEventTime) {
        Event event = job.event();
        var connection = credentials.findByStoreId(job.storeId()).orElse(null);
        if (connection == null || !connection.isConnected() || !event.merchant().equals(connection.getMerchantId()))
            return;
        if (connection.getAuthorizedAt() != null
                && Instant.ofEpochMilli(latestEventTime).isBefore(connection.getAuthorizedAt().toInstant())) {
            return;
        }

        if (event.object().startsWith("A:")) {
            var body = json.createObjectNode().put("appId", app);
            body.putObject("merchants").putArray(event.merchant()).addObject()
                .put("objectId", event.object()).put("type", event.type()).put("ts", event.time());
            lifecycle.receive(auth, body);
        } else if (event.object().startsWith("O:")) {
            if (salesEnabled) sales.synchronizeOrder(job.storeId(), event.object().substring(2), event.type());
        } else {
            inventory.run(job.storeId());
        }
    }

    private void retry(Claim claim) {
        var retryAt = OffsetDateTime.now().plus(RETRY_DELAY);
        db.batchUpdate("""
            update clover_webhook_jobs
            set attempts=attempts+1, state=case when attempts>=9 then 'FAILED' else 'PENDING' end,
                available_at=?, claim_token=null
            where id=? and state='PENDING' and claim_token=?
            """, claim.ids().stream().map(id -> new Object[]{retryAt, id, claim.token()}).toList());
    }

    private static String key(Long store, Event event) {
        String identity = store + "|" + event.merchant() + "|" + event.object() + "|" + event.type() + "|" + event.time();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(identity.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
