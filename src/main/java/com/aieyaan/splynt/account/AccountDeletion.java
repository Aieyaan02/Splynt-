package com.aieyaan.splynt.account;

import com.aieyaan.splynt.tenant.AppUserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountDeletion {
    private final JdbcTemplate db;
    private final AppUserRepository users;

    public AccountDeletion(JdbcTemplate db, AppUserRepository users) {
        this.db = db;
        this.users = users;
    }

    @Transactional
    public void delete(long userId) {
        var user = users.findLockedById(userId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if(db.queryForObject("SELECT count(*) FROM platform_admin WHERE user_id=?",Long.class,userId)>0)
            throw new IllegalArgumentException("The platform operator account requires a separate administrative handover");
        if(db.queryForObject("SELECT count(*) FROM organization_memberships WHERE user_id=? AND role='OWNER'",Long.class,userId)>0)
            throw new IllegalArgumentException("Delete or transfer owned workspaces before deleting your account");
        db.update("DELETE FROM clover_oauth_attempts WHERE user_id=?",userId);
        db.update("DELETE FROM organization_memberships WHERE user_id=?",userId);
        db.update("DELETE FROM account_email_jobs WHERE user_id=?",userId);
        db.update("DELETE FROM account_action_tokens WHERE user_id=?",userId);
        db.update("DELETE FROM platform_recovery_code WHERE user_id=?",userId);
        db.update("DELETE FROM platform_mfa WHERE user_id=?",userId);
        db.update("UPDATE security_audit SET actor_id=NULL WHERE actor_id=?",userId);
        // Public inquiries have unverified sender emails; handle those through verified support requests.
        users.delete(user); users.flush();
    }
}
