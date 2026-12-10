# Pilot list pagination audit

This audit covers list responses changed or newly bounded for the pilot.

| API / data | Limit and continuation | Screen behavior | Aggregation / reconciliation |
| --- | --- | --- | --- |
| Store products: `/products`, `/catalog`, `/attention`, `/low-stock`, `/archived`, `/categories` | Product and category pages are at most 100 rows. Responses include `totalItems` and `hasMore` (catalog also reports category metadata). | Catalog, dashboard attention, archive, category filters load more pages. | Dashboard/catalog summary counts and inventory value come from repository aggregate SQL across the full active catalog; they are not computed from the visible page. Dashboard attention is a priority-sorted subset and is not used to derive inventory totals. |
| Restock forecast: `/restock/forecast` | 100 suggestions per page; response includes `totalItems` and `hasMore`. | Store restock suggestions load more pages. | Candidate eligibility, sales sums, and count are computed in SQL across eligible products. Urgency order is out of stock, lowest estimated stock cover, then unknown stock. The UI does not reconcile totals from the current suggestion page. |
| Restock targets: `/restock/targets` | At most 100 target rules; response includes `totalItems` and `hasMore`. | Restock settings load additional rules. | No page-level summing. |
| Store restock requests: `/restock` | 50 requests per page; `PageResult` includes `totalItems` and `hasMore`. | Request history loads more pages. | Status and request counts are not inferred from a loaded page. |
| Platform fulfillment: `/platform/fulfillment` | 50 requests per page; `PageResult` metadata. | Admin fulfillment list loads more pages. | The shopping plan is explicitly batch-scoped; starting a batch claims at most 100 ready requests. It does not sum requests outside that batch. |
| Ready-order batch and plan: `/platform/fulfillment/batch` | Waiting requests page by 100 with order total/has-more metadata. Shopping-plan product lines page by 100 with item total/has-more metadata. A started batch contains at most 100 orders. | Admin can page waiting requests and load more shopping-plan lines. | Product quantities are combined only from the orders currently in the batch/order page; the batch has a hard 100-order bound. |
| Worker batch: `/api/fulfillment/batch` | Shopping-plan lines page by 100 with item total/has-more metadata. Assigned orders come from a batch capped at 100 requests. | Worker can load more shopping-plan lines. | Packing/delivery actions operate on assigned batch orders only. |
| Delivery queue: `/platform/fulfillment/delivery-queue` | 50 requests per page; `PageResult` metadata. | Admin delivery queue loads more pages. | No totals are summed from the loaded page. |
| Invoices and payment/check details: store recent invoices and invoice-by-order endpoints | At most 100 invoices per page; `PageResult` metadata and exact count. Payment/check status is part of each invoice row; there is no separate payments list endpoint. | Invoice history loads more pages; individual invoice detail is scoped to its order. | Financial totals are not presented as all-time totals calculated from a page. |
| Damage claims: store and admin endpoints | At most 100 claims per page; `PageResult` metadata and exact count. Photos are fetched individually by claim/photo position. | Claim screens load more pages. | No page-based reconciliation. |
| Inventory movement history | At most 100 movements per page; `PageResult` metadata and exact count. | Product history loads more pages. | No page-based reconciliation. |
| Platform audit, stores, users, organizations; operations inbox | These use fixed 25-row pages with exact totals and `hasMore` (Spring `Page` also reports continuation). | Screens follow page navigation. | Overview statistics are separate aggregate queries. |
| Sales insight leaders and historical product comparison | The insights response intentionally returns the top 10 and includes exact qualifying-product totals plus a `hasMore` flag. | Screens label the top-10 summary and count of additional qualifying products; this analytical summary is not an all-products catalog view. | No totals are calculated from this top-10 slice. |

## Screens that calculate from bounded data

- The dashboard's catalog-wide active, low-stock, stocked, unknown-stock, and inventory-value figures come only from SQL summary aggregates. It does not use the loaded attention/catalog page as a substitute while that summary is loading.
- The restock forecast suggestions are individually aggregated in SQL and paged. The UI displays the current page of suggestions and loads additional pages; it does not sum the suggestion page to show catalog totals.
- The combined shopping plan sums allocations only for the requests assigned to the active fulfillment batch. A batch has a hard cap of 100 requests, and its product-line result is separately paged with total/continuation metadata.
- Invoice and damage-claim screens display page records and payment status fields; neither computes an all-time financial reconciliation from only the loaded page. There is currently no standalone payment-history list endpoint: a check is recorded on its invoice and read with that invoice.

## Full-catalog reads

- Dashboard product totals and value use SQL aggregates over all active catalog rows.
- The product dashboard, attention, low-stock, archive, and catalog list paths use bounded repository queries.
- Insights loads product details only for product IDs present in its sales window; it no longer reads the whole product catalog.
- Clover reconciliation and stock snapshot jobs are background workflows, not list endpoints. Clover reconciliation must examine stored items to identify changes. The snapshot job requests deterministic pages of 500 until the final short page.

## Verification coverage

- HTTP test: 150 low-stock products, first and second pages, total counts, continuation flag, and urgent items first.
- HTTP test: 10,000 bulk products plus the existing fixture; checks page size and SQL summary totals.
- Unit regression: bounded product list repository methods are called; full-catalog repository methods are not called by dashboard list services.
- Insights regression: only sales-referenced product IDs are queried.
- Snapshot batch test: 501 products are saved from two batches.
- Financial list integration test: invoices and claims exceed one page and preserve totals across continuation pages.
