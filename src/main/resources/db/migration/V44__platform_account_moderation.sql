ALTER TABLE app_users ADD COLUMN moderation_status VARCHAR(16)
    CHECK (moderation_status IN ('SUSPENDED', 'BANNED'));
ALTER TABLE security_audit ADD COLUMN target_user_id BIGINT;
