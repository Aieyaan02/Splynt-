import { useState } from "react";
import type { RestockOrder } from "../src/lib/restock";
import { ProductMatchReview } from "./ProductMatchReview";
import { request } from "./monitoringClient";

export interface ShoppingPlanData {
    items: {
        productId: number; name: string; barcode: string; quantity: number; review: boolean;
        allocations: { orderId: string; storeId: number; storeName: string; quantity: number }[];
    }[];
    orders: RestockOrder[];
    itemTotal: number;
    itemPage: number;
    itemHasMore: boolean;
}

export interface FulfillmentBatch {
    id: string | null;
    startedAt: string | null;
    plan: ShoppingPlanData;
    waiting: number;
    workerEmail: string | null;
    planOrderTotal: number;
    planPage: number;
    planHasMore: boolean;
}

export function ShoppingPlan({ path }: { path: string }) {
    const [batch, setBatch] = useState<FulfillmentBatch | null>(null);
    const [view, setView] = useState<"shop" | "pack">("shop");
    const [search, setSearch] = useState("");
    const [reviewOnly, setReviewOnly] = useState(false);
    const [batchPage, setBatchPage] = useState(0);
    const [linePage, setLinePage] = useState(0);
    const plan = batch?.plan;
    const [queue, setQueue] = useState<RestockOrder[] | null>(null);
    const [deliveryPage, setDeliveryPage] = useState(0);
    const [deliveryHasMore, setDeliveryHasMore] = useState(false);
    const [deliveryTotal, setDeliveryTotal] = useState(0);
    const [loading, setLoading] = useState(false);
    const [error, setError] = useState("");

    async function load(requestedPage = batchPage, requestedLinePage = linePage) {
        setLoading(true);
        setError("");
        try {
            const [shopping, delivery] = await Promise.all([
                request<FulfillmentBatch>(`${path}/batch?page=${requestedPage}&itemPage=${requestedLinePage}`),
                request<import("../src/types").PageResult<RestockOrder>>(`${path}/delivery-queue?page=${deliveryPage}`)
            ]);
            setBatch(shopping);
            setQueue(delivery.items); setDeliveryHasMore(delivery.hasMore); setDeliveryTotal(delivery.totalItems);
        } catch {
            setError("Could not load the shopping list and delivery queue.");
        } finally {
            setLoading(false);
        }
    }

    async function loadMoreQueued() {
        const nextPage = batchPage + 1;
        setLinePage(0);
        await load(nextPage, 0);
        setBatchPage(nextPage);
    }

    async function loadMoreShoppingItems() {
        if (!batch?.plan.itemHasMore) return;
        const nextPage = linePage + 1;
        const result = await request<FulfillmentBatch>(`${path}/batch?page=${batchPage}&itemPage=${nextPage}`);
        setBatch(current => current ? { ...result, plan: { ...result.plan,
            items: [...current.plan.items, ...result.plan.items] } } : result);
        setLinePage(nextPage);
    }

    async function loadMoreDelivery() {
        const nextPage = deliveryPage + 1;
        const result = await request<import("../src/types").PageResult<RestockOrder>>(`${path}/delivery-queue?page=${nextPage}`);
        setQueue(current => [...(current ?? []), ...result.items]); setDeliveryPage(nextPage);
        setDeliveryHasMore(result.hasMore); setDeliveryTotal(result.totalItems);
    }

    async function change(route: string, method: "POST" | "PUT", body?: object) {
        setLoading(true);
        setError("");
        try {
            await request(route, { method, body: body ? JSON.stringify(body) : undefined });
            if (route === `${path}/batch`) { setBatchPage(0); setLinePage(0); }
            await load(route === `${path}/batch` ? 0 : batchPage, route === `${path}/batch` ? 0 : linePage);
        } catch (failure) {
            setError(failure instanceof Error ? failure.message : "Could not update the batch.");
        } finally {
            setLoading(false);
        }
    }

    const items = plan?.items.filter(item => (!reviewOnly || item.review) &&
        `${item.name} ${item.barcode}`.toLowerCase().includes(search.trim().toLowerCase()));
    return <section>
        <div className="section-heading">
            <h3>Shopping and packing</h3>
            <button className="button secondary" disabled={loading} onClick={() => void load()}>
                {batch ? "Refresh lists" : "Load fulfillment lists"}
            </button>
        </div>
        {error && <p role="alert">{error}</p>}
        {batch && plan && <>
            {batch.id ? <div className="section-actions">
                <p>Batch {batch.id.slice(0, 8)} · {plan.orders.length} of {batch.planOrderTotal} orders · {batch.waiting} waiting for the next batch</p>
                {batch.planHasMore && <div className="section-actions">
                    <button className="button secondary" disabled={loading || batchPage === 0}
                        onClick={() => { const previous = batchPage - 1; setBatchPage(previous); setLinePage(0); void load(previous, 0); }}>Previous 100 orders</button>
                    <button className="button secondary" disabled={loading}
                        onClick={() => { const next = batchPage + 1; setBatchPage(next); setLinePage(0); void load(next, 0); }}>Next 100 orders</button>
                </div>}
                <button className="button secondary" disabled={loading || plan.orders.some(order =>
                    order.status === "APPROVED" || order.status === "SHOPPING")}
                    onClick={() => void change(`${path}/batch/${batch.id}/finish`, "POST")}>Finish shopping batch</button>
            </div> : <div className="section-actions">
                <p>Showing {plan.orders.length.toLocaleString()} of {batch.planOrderTotal.toLocaleString()} ready orders.</p>
                {batch.planHasMore && <div className="section-actions"><button className="button secondary" disabled={loading || batchPage === 0} onClick={() => { const previous = batchPage - 1; setBatchPage(previous); void load(previous); }}>Previous</button><button className="button secondary" disabled={loading} onClick={() => void loadMoreQueued()}>Next 100 ready orders</button></div>}
                <button className="button primary" disabled={loading || batch.waiting === 0}
                    onClick={() => void change(`${path}/batch`, "POST")}>Start shopping batch</button>
            </div>}
            {batch.id && <form className="section-actions" key={`${batch.id}-${batch.workerEmail ?? ""}`} onSubmit={event => {
                event.preventDefault();
                const email = String(new FormData(event.currentTarget).get("email")).trim();
                void change(`${path}/batch/${batch.id}/worker`, "PUT", { email });
            }}>
                <label>Assign to a verified worker
                    <input type="email" name="email" defaultValue={batch.workerEmail ?? ""} required maxLength={255} />
                </label>
                <button className="button secondary" disabled={loading}>Save assignment</button>
                {batch.workerEmail && <button type="button" className="button secondary" disabled={loading}
                    onClick={() => void change(`${path}/batch/${batch.id}/worker`, "PUT", { email: null })}>Remove assignment</button>}
            </form>}
            <div className="section-actions" aria-label="Batch views">
                <button className="button secondary" aria-pressed={view === "shop"} onClick={() => setView("shop")}>Shop</button>
                <button className="button secondary" aria-pressed={view === "pack"} onClick={() => setView("pack")}>Pack by store</button>
            </div>
            {view === "shop" ? <>
                <ProductMatchReview path={`${path}/product-matches`} orders={plan.orders} refresh={load} />
                <div className="section-actions">
                    <label>Search products <input type="search" value={search} onChange={event => setSearch(event.target.value)} /></label>
                    <label className="checkbox-option"><input type="checkbox" checked={reviewOnly}
                        onChange={event => setReviewOnly(event.target.checked)} /> Needs review only</label>
                </div>
                <p>Showing {plan.items.length.toLocaleString()} of {plan.itemTotal.toLocaleString()} shopping items.</p>
                {!items?.length ? <p>No matching products.</p> : <div className="table-wrapper"><table>
                    <thead><tr><th>Product</th><th>Total to buy</th><th>Store quantities</th></tr></thead>
                    <tbody>{items.map(item => <tr key={item.productId}>
                        <td><strong>{item.name}</strong>{item.barcode && <small>{item.barcode}</small>}
                            {item.review && <small>Verify brand and pack size</small>}</td>
                        <td>{item.quantity}</td>
                        <td><details><summary>{new Set(item.allocations.map(row => row.storeId)).size} stores</summary>
                            <ul>{item.allocations.map((row, index) => <li key={`${row.orderId}-${index}`}>
                                {row.storeName} (#{row.storeId}) · {row.quantity} · {row.orderId.slice(0, 8)}
                            </li>)}</ul>
                        </details></td>
                    </tr>)}</tbody>
                </table></div>}
                {plan.itemHasMore && <button className="button secondary" disabled={loading}
                    onClick={() => void loadMoreShoppingItems()}>Load more shopping items</button>}
            </> : <div className="table-wrapper"><table>
                <thead><tr><th>Store</th><th>Products to pack</th><th>Status</th></tr></thead>
                <tbody>{plan.orders.map(order => <tr key={order.id}>
                    <td><strong>{order.storeName} (#{order.storeId})</strong><small>Order {order.id.slice(0, 8)}</small>
                        {order.preferredWholesaler && <small>Preferred wholesaler: {order.preferredWholesaler}</small>}
                        {order.wholesalerAccountReference && <small>Account reference: {order.wholesalerAccountReference}</small>}
                        {order.spendingCap != null && <small>Maximum total: {order.currencyCode} {order.spendingCap.toFixed(2)}</small>}</td>
                    <td><ul>{order.items.map(item => <li key={item.productId}>{item.name} · {item.quantity}</li>)}</ul></td>
                    <td>{batch.id && (order.status === "APPROVED" || order.status === "SHOPPING")
                        ? <label className="checkbox-option"><input type="checkbox" checked={!!order.packedAt} disabled={loading}
                            onChange={event => void change(`${path}/batch/${batch.id}/orders/${order.id}/packing`,
                                "PUT", { packed: event.target.checked })} /> Packed</label>
                        : order.status.toLowerCase()}</td>
                </tr>)}</tbody>
            </table></div>}
        </>}
        {queue && <>
            <h3>Delivery queue</h3>
            <p>Showing {queue.length.toLocaleString()} of {deliveryTotal.toLocaleString()} orders.</p>
            <p>Priority deliveries first, then earliest submitted within each group.</p>
            {queue.length === 0 && <p>No requests are out for delivery.</p>}
            <ol>{queue.map(order => <li key={order.id}>
                <details>
                    <summary>{order.storeName} · {order.id.slice(0, 8)}
                        {order.priorityDelivery && " · Priority"}{order.shelfStocking && " · Stocking"}
                    </summary>
                    <ul>{order.items.map(item => <li key={item.productId}>{item.name} · {item.quantity}</li>)}</ul>
                    {order.arrivedAt && <p>Arrival reported {new Date(order.arrivedAt).toLocaleString()}</p>}
                    {order.batchId && order.batchId !== batch?.id && <button className="button secondary" disabled={loading}
                        onClick={() => void change(`${path}/batch/${order.batchId}/worker`, "PUT", { email: null })}>
                        Remove worker access for this batch
                    </button>}
                </details>
            </li>)}</ol>
            {deliveryHasMore && <button className="button secondary" disabled={loading} onClick={() => void loadMoreDelivery()}>Load more delivery orders</button>}
        </>}
    </section>;
}
