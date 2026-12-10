import { ShoppingPlan } from "./ShoppingPlan";
import { InvoicePayment } from "./InvoicePayment";
import { DeliveryInvoiceForm } from "./DeliveryInvoiceForm";
import { DamageClaimReview } from "./DamageClaimReview";
import { RestockReceipt } from "../src/components/RestockReceipt";
import { useEffect, useState } from "react";
import type { RestockOrder } from "../src/lib/restock";
import { ApiRequestError, request } from "./monitoringClient";

const path = "/api/platform/fulfillment";
const nextAction: Record<string, string> = {
    APPROVED: "Start shopping or packing",
    SHOPPING: "Mark out for delivery"
};

export function Fulfillment() {
    const [orders, setOrders] = useState<RestockOrder[]>([]);
    const [page, setPage] = useState(0);
    const [hasMore, setHasMore] = useState(false);
    const [total, setTotal] = useState(0);
    const [error, setError] = useState("");
    const [listRevision, setListRevision] = useState(0);
    const [busy, setBusy] = useState(false);

    useEffect(() => {
        let active = true;
        request<import("../src/types").PageResult<RestockOrder>>(`${path}?page=${page}`).then(result => {
            if (active) { setOrders(result.items); setHasMore(result.hasMore); setTotal(result.totalItems); }
        }).catch(() => {
            if (active) setError("Could not load fulfillment requests.");
        });
        return () => { active = false; };
    }, [page]);

    async function update(id: string, action: string, body: object, method: "POST" | "PUT" = "POST") {
        setBusy(true);
        setError("");
        try {
            await request(`${path}/${id}/${action}`, { method, body: JSON.stringify(body) });
            setListRevision(revision => revision + 1);
            const result = await request<import("../src/types").PageResult<RestockOrder>>(`${path}?page=${page}`);
            setOrders(result.items); setHasMore(result.hasMore); setTotal(result.totalItems);
        } catch (failure) {
            const message = failure instanceof ApiRequestError && failure.message !== "Request failed"
                ? failure.message : "Could not update this request. Refresh and try again.";
            setError(message);
        } finally {
            setBusy(false);
        }
    }

    return <section className="content-card workflow-card">
        <div className="section-heading"><h2>Restock fulfillment</h2>
            <button className="button secondary" disabled={busy} onClick={async () => {
                setError("");
                try { const result = await request<import("../src/types").PageResult<RestockOrder>>(`${path}?page=${page}`); setOrders(result.items); setHasMore(result.hasMore); setTotal(result.totalItems); }
                catch { setError("Could not load fulfillment requests."); }
            }}>Refresh orders</button>
        </div>
        {error && <p role="alert" className="message error-message">{error}</p>}
        <ShoppingPlan key={listRevision} path={path} />
        <p>Showing page {page + 1} · {total.toLocaleString()} requests total.</p>
        {!orders.length && <p>No requests on this page.</p>}
        {orders.map(order => <details key={order.id}>
            <summary>{order.storeName} (#{order.storeId}) · {order.submittedAt && new Date(order.submittedAt).toLocaleString()} · {order.status === "APPROVED" && !order.quoteRequested ? "ready for fulfillment" : order.status.toLowerCase()} · {order.shelfStocking ? "Delivery + stocking" : "Delivery"}</summary>
            <details>
                <summary>Shopping list · {order.items.length} products</summary>
                <div className="table-wrapper"><table>
                    <thead><tr><th>Product</th><th>Barcode</th><th>Quantity</th></tr></thead>
                    <tbody>{order.items.map(item => <tr key={item.productId}>
                        <td>{item.name}</td><td>{item.barcode}</td><td>{item.quantity}</td>
                    </tr>)}</tbody>
                </table></div>
            </details>
            {order.preferredWholesaler && <p>Preferred wholesaler: {order.preferredWholesaler}</p>}
            {order.wholesalerAccountReference && <p>Wholesaler account reference: {order.wholesalerAccountReference}</p>}
            {order.spendingCap != null && <p>Maximum total, including all fees: {order.currencyCode} {order.spendingCap.toFixed(2)}. Check prices before buying; reduce quantities or omit products if the full list does not fit.</p>}
            {order.spendingCap != null && order.status === "APPROVED" && !order.batchId && <details>
                <summary>Reduce this list to fit the budget</summary>
                <p>Enter whole units to supply. Enter 0 to remove a product. Quantities can only go down, and at least one product must remain. The store will see the revised list.</p>
                <form onSubmit={event => {
                    event.preventDefault();
                    const values = new FormData(event.currentTarget);
                    const items = order.items.flatMap(item => {
                        const quantity = Number(values.get(String(item.productId)));
                        return quantity > 0 ? [{ productId: item.productId, quantity }] : [];
                    });
                    void update(order.id, "items", items, "PUT");
                }}>
                    {order.items.map(item => <label key={item.productId}>{item.name} · requested {item.quantity}
                        <input name={String(item.productId)} type="number" min="0" max={item.quantity} step="1" defaultValue={item.quantity} required />
                    </label>)}
                    <button className="button secondary" disabled={busy}>Save reduced list</button>
                </form>
            </details>}
            {order.priorityDelivery && <p>Priority delivery requested</p>}
            <p>{order.quoteRequested ? "Quote requested" : "Direct order"}</p>
            <RestockReceipt order={order} />
            {order.quotedTotal !== null && <p>Quoted total: {order.currencyCode} {order.quotedTotal.toFixed(2)}</p>}
            {order.status === "SUBMITTED" && <form className="section-actions" onSubmit={event => {
                event.preventDefault();
                const total = new FormData(event.currentTarget).get("total");
                void update(order.id, "quote", { total });
            }}>
                {(order.priorityDelivery || order.shelfStocking) && <p>Include the requested service fees in the total.</p>}
                <label>Total quote ({order.currencyCode}) <input name="total" type="number" inputMode="decimal" required min="0" step="0.01" /></label>
                <button className="button primary" disabled={busy}>Send quote for approval</button>
            </form>}
            {(order.status === "SHOPPING" || order.status === "DELIVERING") && <form onSubmit={event => {
                event.preventDefault();
                const value = String(new FormData(event.currentTarget).get("estimatedArrival"));
                void update(order.id, "estimate", { estimatedArrival: new Date(value).toISOString() });
            }}>
                <fieldset disabled={busy}>
                    <legend>Estimated arrival</legend>
                    {order.estimatedArrival && <p>Around {new Date(order.estimatedArrival).toLocaleString()}</p>}
                    <label>Approximate delivery date and time
                        <input type="datetime-local" name="estimatedArrival" required />
                    </label>
                    <button className="button secondary">Save estimate</button>
                </fieldset>
            </form>}
            {order.status === "DELIVERING" && <DeliveryInvoiceForm order={order} busy={busy}
                issue={fields => void update(order.id, "invoice", fields)} />}
            {nextAction[order.status] && <button className="button secondary" disabled={busy}
                onClick={() => void update(order.id, "advance", { status: order.status })}>{nextAction[order.status]}</button>}
            {(order.status === "DELIVERED" || order.status === "RECEIVED") && <DamageClaimReview order={order} />}
            {(order.status === "DELIVERED" || order.status === "RECEIVED") && <InvoicePayment orderId={order.id} />}
        </details>)}
        <div className="section-actions">
            <button className="button secondary" disabled={busy || page === 0} onClick={() => setPage(page - 1)}>Previous</button>
            <button className="button secondary" disabled={busy || !hasMore} onClick={() => setPage(page + 1)}>Next</button>
        </div>
    </section>;
}
