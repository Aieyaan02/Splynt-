package com.aieyaan.splynt.platform;

import com.aieyaan.splynt.account.AccountDeletion;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/platform/users/{userId}/moderation")
@PreAuthorize("@platformAccess.allowed(authentication)")
public class PlatformModerationController {
    private final JdbcTemplate db;
    private final AccountDeletion deletion;

    public PlatformModerationController(JdbcTemplate db, AccountDeletion deletion) {
        this.db = db;
        this.deletion = deletion;
    }

    public enum Action { SUSPEND, BAN, RESTORE, DELETE }
    public record Change(@NotNull Action action, @Size(max = 255) String confirmation) {}

    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void change(JwtAuthenticationToken admin, @PathVariable long userId, @Valid @RequestBody Change change) {
        if (!db.queryForList("select user_id from platform_admin where user_id=?", Long.class, userId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The platform administrator account is protected.");
        }
        String email = db.queryForList("select email from app_users where id=? for update", String.class, userId)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (change.action() == Action.DELETE) {
            if (!email.equalsIgnoreCase(change.confirmation())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter the exact account email to confirm deletion.");
            }
            try {
                deletion.delete(userId);
            } catch (IllegalArgumentException ex) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, ex.getMessage());
            }
        } else if (change.action() == Action.RESTORE) {
            if (db.update("""
                update app_users
                set enabled=true, moderation_status=null, version=version+1, updated_at=current_timestamp
                where id=? and moderation_status is not null
                """, userId) != 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Only accounts disabled through moderation can be restored here.");
            }
        } else {
            String status = change.action() == Action.BAN ? "BANNED" : "SUSPENDED";
            db.update("""
                update app_users
                set enabled=false, moderation_status=?, credential_version=credential_version+1,
                    version=version+1, updated_at=current_timestamp
                where id=?
                """, status, userId);
            db.update("update fulfillment_batches set worker_id=null where worker_id=?", userId);
        }
        db.update("""
            insert into security_audit(occurred_at,actor_id,action,status,target_user_id)
            values (current_timestamp,?,?,204,?)
            """, Long.parseLong(admin.getName()), "ACCOUNT_" + change.action().name(), userId);
    }
}
