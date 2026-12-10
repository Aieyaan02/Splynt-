package com.aieyaan.splynt.restock;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.aieyaan.splynt.security.AccountTokenValidator;

@RestController
@RequestMapping("/api/fulfillment")
public class WorkerFulfillmentController {
    private final RestockService service;
    private final JdbcTemplate db;

    public WorkerFulfillmentController(RestockService service, JdbcTemplate db) {
        this.service = service;
        this.db = db;
    }

    @GetMapping("/batch")
    public RestockService.WorkerBatch batch(JwtAuthenticationToken authentication,
            @RequestParam(defaultValue = "0") int orderPage,
            @RequestParam(defaultValue = "0") int itemPage) {
        return service.workerBatch(verifiedWorker(authentication), orderPage, itemPage);
    }

    @PostMapping("/batch/{batchId}/orders/{orderId}/{action}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(JwtAuthenticationToken authentication, @PathVariable String batchId,
            @PathVariable String orderId, @PathVariable String action) {
        service.workerUpdate(verifiedWorker(authentication), batchId, orderId, action);
    }

    private long verifiedWorker(JwtAuthenticationToken authentication) {
        long id;
        try {
            id = Long.parseLong(authentication.getName());
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (db.queryForList("""
            select id from app_users where id=? and enabled=true and email_verified=true and credential_version=?
            """, Long.class, id, AccountTokenValidator.credentialVersion(authentication.getToken())).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A verified account is required.");
        }
        return id;
    }
}
