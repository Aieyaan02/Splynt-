# Phase 0 sandbox webhook test

Do not point a sandbox test service at a real-store database. Use the existing free
sandbox/test resources where possible; do not buy or upgrade anything for this test.

## Before deployment

Deploy the Phase 0 commit only after its documented checks pass. Choose Docker and
Free compute, and use separate test PostgreSQL credentials. Retain the application's
existing JWT and token-encryption configuration, with distinct test secrets.

Set the normal Clover OAuth settings to the sandbox app and endpoints. In Clover,
request Read Inventory, Read Orders and the already required Read Merchant access.
Changing permissions can require reinstalling the app on the test merchant.
Set `SPLYNT_SALES_ENABLED=true` and ensure
`SPLYNT_INTEGRATIONS_CLOVER_BACKGROUND_SYNC=true` (Spring relaxed binding) for fallback.
Set `CLOVER_WEBHOOK_WORKER_ENABLED=true`, `STOCK_SNAPSHOTS_ENABLED=true`, and
`CLOVER_RECONCILIATION_INTERVAL_MS=3600000`.

## Register the endpoint

1. Set `CLOVER_WEBHOOK_URL=https://YOUR-TEST-HOST/api/integrations/clover/webhooks`.
   This is setup metadata: also paste that exact URL into Clover App Settings > Webhooks.
2. Temporarily set `CLOVER_WEBHOOK_VERIFICATION_ENABLED=true` and leave
   `CLOVER_WEBHOOK_AUTH_CODE` empty. Deploy/restart, then request Clover's verification code.
3. Read the setup code from the private service log and enter it in Clover's Verify field.
   Splynt also echoes the code in the response. The endpoint does not authorize sync in setup mode.
4. Store Clover's issued **webhook auth code**, not its OAuth app secret, in
   `CLOVER_WEBHOOK_AUTH_CODE`. Set verification mode false and redeploy.
5. Subscribe to Inventory and Orders. Retain Apps events for uninstall handling.
6. Connect the sandbox merchant through Splynt and perform the initial sync.

## Acceptance checks

- Missing or incorrect X-Clover-Auth returns 401 without queuing work.
- Change a sandbox item's stock/name, then observe the updated inventory after processing.
- Complete a paid test order. Verify the line snapshots and unchanged local stock until
  inventory reconciliation reads the provider's stock. Order ingestion does not decrement stock itself.
- Deliver the same event twice: one queue identity and no duplicated sales or movements.
- Disconnect the merchant: previously queued events must not import further data.
- Simulate a temporary provider error in a controlled test environment; the job remains
  retryable. Confirm recovery after the provider responds again.
- Temporarily withhold a webhook and confirm manual sync/hourly reconciliation finds the change.
- Check daily stock recording on consecutive local dates and that retries do not duplicate a date.
- Sign in as another store's user and confirm no access to this store's inventory/history.

No test sends a supplier order or writes inventory back to Clover. A sleeping free
service delays webhooks and cannot run scheduled reconciliation while asleep.
Live Clover delivery remains unverified until these steps are actually performed.
