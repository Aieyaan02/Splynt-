# Splynt MVP build — in progress

## Baseline and safety

The original pilot at bf0c6d8 is preserved by the pushed `pre-mvp-backup` tag.
Local main was fast-forwarded to that pilot. Nothing has been deployed by this work.
The unchanged baseline passed 251 backend tests and Maven packaging in 49 seconds
from `/private/tmp/splynt-mvp-local-baseline`. Earlier Documents-folder failures
included offloaded (`dataless`) class files; no tests were weakened to resolve them.
Frontend baseline: 17 tests, lint, store build and admin build passed.

## Phase 0 — implemented; live Clover test pending

- V29 adds `sale_line_items` and `stock_snapshots`; previous migrations untouched.
- Sales snapshots are ingested in the existing orders importer, matched within the
  store by Clover item ID. Unmatched products retain a nullable local product ID.
  Only line-level historical name/SKU/price values are used. Missing historical
  values remain null; current catalog metadata is never substituted.
- Re-import replaces one changed order atomically, preserving existing sales-event
  behavior and removing refunded/nonpaid sales. Existing 90-day initialization and
  incremental cursor/retry behavior are reused.
- V31 adds a one-time sales snapshot backfill marker for stores with existing cursors.
- Daily stock snapshots use each store's timezone. An hourly sweep records at most
  one observation per product/local date, with the store lock and unique constraint
  protecting concurrent runs. Unknown stock is null, not zero. Historical snapshots
  cannot be fabricated for dates before installation.
- V30 adds a durable authenticated webhook inbox. New public endpoint:
  `POST /api/integrations/clover/webhooks`. The legacy singular endpoint remains.
- Receipt validates app ID and the `X-Clover-Auth` header, persists jobs and returns
  200 without calling Clover. A separate worker retries failures; duplicate event
  identities are unique and completed jobs are not processed again.
- Inventory notifications trigger the existing complete catalog/stock reconciliation
  (including categories and missing-item behavior), rather than a second importer.
  Order notifications fetch the latest order by ID and call the existing ingestion
  method. They never advance the full-history cursor. Provider 404 removes prior
  sales through the same importer. Deleted/changed events therefore read latest
  provider state instead of blindly applying deltas.
- Reconciliation defaults to hourly. Manual sync remains available. Browser status
  refresh is once per minute/on focus; it does not fetch Clover data itself.

### Configuration and external steps

`CLOVER_WEBHOOK_AUTH_CODE` is Clover's separate webhook secret, **not** the OAuth
client secret. `CLOVER_WEBHOOK_URL` records the public HTTPS callback URL for setup;
register that value in Clover's dashboard (configuration alone cannot subscribe).
Temporarily enable `CLOVER_WEBHOOK_VERIFICATION_ENABLED` with auth code unset to
receive/echo the verification code, then enter it in Clover's dashboard. Disable
setup mode and configure the issued auth code. Subscribe to Inventory and Orders,
and retain Apps notifications for uninstall handling. Order payment-state changes
are read via Orders UPDATE events; there is no separate `PAID` operation in Clover's
documented event format. Read orders permission is required alongside existing
permissions; merchants may need to reinstall when permissions change.

Enable `SPLYNT_SALES_ENABLED` for order ingestion. Webhook worker can be disabled by
`CLOVER_WEBHOOK_WORKER_ENABLED=false`; polling still works independently when the
existing background-sync option is enabled. `CLOVER_RECONCILIATION_INTERVAL_MS`
defaults to 3600000. `STOCK_SNAPSHOTS_ENABLED` controls daily recording.
Webhook delivery and scheduled jobs require a running server; free hosting sleep
prevents any promise of continuously current inventory. Actual dashboard setup and
sandbox/production event delivery remain external verification steps.
Reference: https://docs.clover.com/dev/docs/webhooks

## Remaining phases

PostgreSQL 17 migration/schema and integration verification: 34 tests passed.
Final backend: 265 tests passed, no failures/errors/skips; Maven packaging passed.
Frontend: 17 tests passed, lint passed, store and admin builds passed.
Docker deployment image built successfully. Local production-profile smoke checks
against PostgreSQL: landing 200, health 200, unauthenticated webhook 401.
These are local checks, not proof of real Clover event delivery.
Phase 1 smart thresholds, Phase 2 draft orders, and Phase 3 read-only assistant have
not been implemented. Phase 0 commit is prepared after its checks. Final whole-MVP completion audit
remains pending; the full MVP is not complete.
