# Pilot staging verification evidence

Record the commit SHA, UTC/local time, operator, and redacted screenshot/log path for every row. Never paste passwords, OAuth tokens, webhook codes, database URLs, or private customer data into this file.

| Check | Status | Evidence / notes |
| --- | --- | --- |
| Rate-limit buckets from two independent networks (Wi-Fi and cellular) | Not run | Requires a deployed non-production host and two networks. Confirm each network receives an independent bucket; test retries without revealing whether an account exists. |
| Clover sandbox inventory update with browser closed | Not run | Change stock from Clover, close Splynt/browser, wait for webhook worker, reopen and compare. Record event receipt time and resulting quantity. |
| Duplicate Clover event | Not run | Redeliver the same event; verify one effective inventory update and no duplicate sale/inventory movement. |
| Missed event and reconciliation | Not run | Temporarily stop webhook processing, change Clover stock, resume processing/reconciliation, verify eventual convergence. |
| Worker restart recovery | Not run | Restart the non-production service with pending webhook work; verify leases expire/reclaim and work completes once. |
| Neon backup restore | Not run | Restore into a fresh, separate database; run migrations/schema validation and core sign-in, inventory, restock, invoice, and audit flows against it. |
| Render deployment rollback | Not run | Deploy a known-good prior image on staging; verify app health and schema compatibility, then restore the intended build. |
| Alerts | Not run | Configure and trigger alerts for failed background jobs, oldest webhook queue age, and stale inventory. Record alert delivery and recovery. |
| Render always-on plan and startup configuration | Not run | Confirm service plan does not sleep. Restart with intentionally missing required production configuration in staging and verify startup fails with a safe, actionable log. |
