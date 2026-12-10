# Splynt Pilot Launch Readiness

This is the operational gate for the first real store pilot. A passing local test suite is necessary, but it does not prove production hosting, Clover delivery, recovery email, or disaster recovery.

## Current engineering evidence

- Backend automated suite: 284 tests passed locally on 2026-12-04 (0 failures, 0 errors).
- GitHub Actions workflow includes secret checks, Maven verification, frontend dependency audit/tests/lint/builds, a PostgreSQL 17 migration/workflow job, and a Docker image build.
- No production deployment, Clover production event, Neon restore, or load test was performed as part of this review.

## Must be completed before a real store uses the pilot

### Hosting and configuration

- [ ] Confirm the Render pilot service uses the intended production Clover app and production OAuth/API base URL.
- [ ] Confirm the service is always on and its health check passes after restart.
- [ ] Confirm Neon production database is separate from sandbox and has automated backups/PITR enabled.
- [ ] Perform a restore into a separate database and verify migrations and core workflows against it.
- [ ] Check every production secret is set in Render environment configuration, absent from Git history, and rotated if it has ever been exposed.
- [ ] Confirm HTTPS, allowed origins, webhook verification/auth values, and security headers on the live host.

### Clover and inventory

- [ ] Install the production app on a test merchant with only required read scopes.
- [ ] Confirm OAuth callback stores credentials for the correct merchant and disconnect/reconnect works.
- [ ] Deliver inventory and order events to the permanent HTTPS webhook; confirm auth rejection for invalid events and asynchronous processing for valid events.
- [ ] Verify repeated event delivery does not duplicate sales or inventory movements.
- [ ] Verify reconciliation catches a deliberately missed event and that manual sync reports failures clearly.
- [ ] Check products with variants, disabled stock tracking, large quantities, deleted items, and duplicate names/SKUs.

### Accounts, roles, and notifications

- [ ] Test separate store-owner, worker, and platform-admin sessions; verify workers cannot reach owner/admin APIs.
- [ ] Test account lockout/rate limits through Render's proxy and confirm logs do not contain passwords, OAuth tokens, email tokens, or webhook secrets.
- [ ] Decide and configure a verified email delivery provider before relying on password reset or verification. Until then, keep these capabilities visibly marked unavailable.
- [ ] Public registration currently reveals whether an email is already registered; see `ACCOUNT_SECURITY.md`. Replace this with the email-confirmed, uniform-response flow before opening signup broadly.
- [ ] Phone/SMS notifications are not a launch dependency unless a provider, consent flow, opt-out, and delivery monitoring are deliberately added.

### Data retention and support

- [ ] Decide how long delivery invoices, payment/check references, damage-claim photos, sales events, audit records, and account data are retained.
- [ ] Workspace deletion currently removes the workspace's stores and related operational data; invoices are tied to restock requests with cascading deletion. Document this clearly, or change deletion to retain/archive records according to the chosen policy before onboarding paying stores.
- [ ] The accountant-approved retention period remains a founder decision. No automatic damage-photo expiry or financial archive is configured until that period and export requirements are chosen.
- [ ] Publish the support, privacy, and terms pages with accurate operator identity and contact details; have legal counsel review liability and retention wording before charging customers.
- [ ] Set a support process for Clover disconnects, webhook backlog, failed syncs, privacy requests, and suspected account compromise.

### Reliability and rollout

- [ ] Run the GitHub PostgreSQL job and container build on the exact commit intended for deployment.
- [ ] Run a controlled load test against a non-production database at expected pilot concurrency and catalog size.
- [ ] Verify database connection/pool limits and webhook queue retry/dead-letter behavior under worker restart and database outage.
- [ ] Define a rollback procedure and confirm the previous Render image can be redeployed without destructive schema rollback.
- [ ] Start with one consenting test store, monitor sync errors and support feedback, and expand only after the pilot passes its agreed observation period.

The current evidence log is `PILOT_STAGING_EVIDENCE.md`; every live-environment row is still marked **Not run** until someone performs it and records redacted evidence.

## Current non-goals / not yet proven

- No design can guarantee 100% security or unlimited scale. This pilot is not yet proven for thousands or millions of stores.
- Current tests do not establish real-world Clover delivery latency, Render/Neon uptime, email delivery, backup restorability, or peak throughput.
- Do not treat a green CI check alone as approval to onboard a production merchant.
