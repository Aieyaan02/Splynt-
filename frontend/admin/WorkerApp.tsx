import { useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import { Brand } from "../src/components/Brand";
import type { RestockOrder } from "../src/lib/restock";
import type { ShoppingPlanData } from "./ShoppingPlan";
import { ApiRequestError, WORKER_SESSION_EXPIRED, workerSession } from "./monitoringClient";
import "../src/index.css";
import "../src/brand.css";
import "../src/polish.css";

type WorkerOrder = Pick<RestockOrder, "id" | "storeName" | "storeId" | "status" | "shelfStocking" |
    "priorityDelivery" | "preferredWholesaler" | "wholesalerAccountReference" | "spendingCap" | "items" | "packedAt" | "arrivedAt"> & { address: string };
type WorkerBatch = { id: string; items: ShoppingPlanData["items"]; orders: WorkerOrder[];
    itemTotal: number; itemPage: number; itemHasMore: boolean;
    orderTotal: number; orderPage: number; orderHasMore: boolean };
const path = "/api/fulfillment/batch";
const { clearAccessToken, getAccessToken, login, request } = workerSession;

export function WorkerApp() {
    const [signedIn, setSignedIn] = useState(() => !!getAccessToken());
    const [batch, setBatch] = useState<WorkerBatch | null>(null);
    const [view, setView] = useState<"shop" | "pack" | "deliver">("shop");
    const [search, setSearch] = useState("");
    const [itemPage, setItemPage] = useState(0);
    const [orderPage, setOrderPage] = useState(0);
    const [error, setError] = useState("");
    const session = useRef(0);
    const latestRefresh = useRef(0);
    const [busy, setBusy] = useState(false);
    const invalidatePending = useCallback(() => { session.current++; }, []);

    const signOut = useCallback(() => {
        invalidatePending();
        clearAccessToken();
        setSignedIn(false);
        setBatch(null);
        setError("");
        setBusy(false);
        setSearch("");
        setItemPage(0);
        setOrderPage(0);
        setView("shop");
    }, [invalidatePending]);

    const refresh = useCallback(async (requestedOrderPage = 0, requestedItemPage = 0) => {
        const current = session.current;
        const refreshId = ++latestRefresh.current;
        try {
            const updated = await request<WorkerBatch>(`${path}?orderPage=${requestedOrderPage}&itemPage=${requestedItemPage}`);
            if (current !== session.current || refreshId !== latestRefresh.current) return;
            setBatch(updated);
            setItemPage(requestedItemPage);
            setOrderPage(requestedOrderPage);
            setError("");
        } catch (failure) {
            if (current !== session.current || refreshId !== latestRefresh.current) return;
            setBatch(null);
            if (failure instanceof ApiRequestError && failure.status === 401) {
                signOut();
                setError("Your session expired. Sign in again.");
                return;
            }
            setError(failure instanceof ApiRequestError && failure.status === 403
                ? "A verified account with an assigned batch is required." : "Could not load your batch.");
        }
    }, [signOut]);

    async function loadMoreItems() {
        if (!batch?.itemHasMore) return;
        const nextPage = itemPage + 1;
        try {
            const updated = await request<WorkerBatch>(`${path}?orderPage=${orderPage}&itemPage=${nextPage}`);
            setBatch(current => current ? { ...updated, items: [...current.items, ...updated.items] } : updated);
            setItemPage(nextPage);
        } catch {
            setError("Could not load more shopping items.");
        }
    }

    async function changeOrderPage(requestedPage: number) {
        await refresh(requestedPage, 0);
    }

    useEffect(() => {
        if (!signedIn) return;
        const expired = () => {
            signOut();
            setError("Your session expired. Sign in again.");
        };
        window.addEventListener(WORKER_SESSION_EXPIRED, expired);
        const initial = window.setTimeout(() => void refresh(orderPage, itemPage), 0);
        const timer = window.setInterval(() => void refresh(orderPage, itemPage), 30000);
        return () => {
            invalidatePending();
            window.clearTimeout(initial);
            window.clearInterval(timer);
            window.removeEventListener(WORKER_SESSION_EXPIRED, expired);
        };
    }, [signedIn, refresh, signOut, invalidatePending, orderPage, itemPage]);

    async function signIn(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        const fields = new FormData(event.currentTarget);
        setBusy(true);
        setError("");
        try {
            await login(String(fields.get("email")).trim(), String(fields.get("password")));
            setSignedIn(true);
        } catch {
            setError("Could not sign in. Check your email and password.");
        } finally {
            setBusy(false);
        }
    }

    async function update(order: WorkerOrder, action: "pack" | "dispatch" | "arrive") {
        if (!batch) return;
        const current = session.current;
        setBusy(true);
        setError("");
        try {
            await request(`${path}/${batch.id}/orders/${order.id}/${action}`, { method: "POST" });
            if (current === session.current) await refresh(orderPage, 0);
        } catch (failure) {
            if (current !== session.current) return;
            if (failure instanceof ApiRequestError && (failure.status === 401 || failure.status === 403)) {
                await refresh();
            } else {
                setError("Could not save the update. Refresh your batch and try again.");
            }
        } finally {
            if (current === session.current) setBusy(false);
        }
    }

    if (!signedIn) return <main className="loading-screen"><section className="auth-card">
        <Brand />
        <h1>Fulfillment sign-in</h1>
        <p>Use the verified account your platform admin assigned to a batch.</p>
        <form className="form-stack" onSubmit={signIn}>
            <label>Email <input name="email" type="email" autoComplete="username" required /></label>
            <label>Password <input name="password" type="password" autoComplete="current-password" required /></label>
            <button className="button primary" disabled={busy}>Sign in</button>
        </form>
        {error && <p role="alert">{error}</p>}
    </section></main>;

    const orders = batch?.orders.filter(order => view === "deliver" ? order.status === "DELIVERING" : order.status !== "DELIVERING") ?? [];
    return <main className="platform-admin">
        <header className="platform-header"><Brand /><strong>Fulfillment</strong>
            <button className="button secondary" onClick={signOut}>Sign out</button>
        </header>
        <section className="content-card">
            <div className="section-heading">
                <h1>{batch ? `Batch ${batch.id.slice(0, 8)}` : "Assigned batch"}</h1>
                <button className="button secondary" disabled={busy} onClick={() => void refresh()}>Refresh</button>
            </div>
            {error && <p role="alert">{error}</p>}
            {batch && <>
                <nav className="section-actions" aria-label="Fulfillment views">
                    <button className="button secondary" aria-pressed={view === "shop"} onClick={() => setView("shop")}>Shop</button>
                    <button className="button secondary" aria-pressed={view === "pack"} onClick={() => setView("pack")}>Pack</button>
                    <button className="button secondary" aria-pressed={view === "deliver"} onClick={() => setView("deliver")}>Deliver</button>
                </nav>
                {view === "shop" ? <>
                    <label>Search products <input type="search" value={search} onChange={event => setSearch(event.target.value)} /></label>
                    <p>Showing {batch.items.length.toLocaleString()} of {batch.itemTotal.toLocaleString()} shopping items.</p>
                    <div className="table-wrapper"><table>
                        <thead><tr><th>Product</th><th>Quantity</th></tr></thead>
                        <tbody>{batch.items.filter(item => `${item.name} ${item.barcode}`.toLowerCase().includes(search.trim().toLowerCase()))
                            .map(item => <tr key={item.productId}>
                                <td>{item.name}{item.barcode && <small>{item.barcode}</small>}
                                    {item.review && <small>Verify brand and pack size</small>}</td>
                                <td>{item.quantity}</td>
                            </tr>)}</tbody>
                    </table></div>
                    {batch.itemHasMore && <button className="button secondary" disabled={busy}
                        onClick={() => void loadMoreItems()}>Load more shopping items</button>}
                </> : <>
                    <p>Showing {batch.orders.length.toLocaleString()} of {batch.orderTotal.toLocaleString()} assigned orders.</p>
                    {batch.orderHasMore && <div className="section-actions">
                        <button className="button secondary" disabled={busy || orderPage === 0}
                            onClick={() => void changeOrderPage(orderPage - 1)}>Previous 100 orders</button>
                        <button className="button secondary" disabled={busy}
                            onClick={() => void changeOrderPage(orderPage + 1)}>Next 100 orders</button>
                    </div>}
                    {!orders.length && <p>{view === "deliver" ? "No stops out for delivery." : "No orders to pack."}</p>}
                    {orders.map(order => <article key={order.id}>
                        <h2>{order.storeName} <small>#{order.storeId}</small></h2>
                        {order.priorityDelivery && <p>Priority delivery</p>}
                        {view === "deliver" && <p>{order.address || "Ask your admin for the delivery address."}</p>}
                        {view === "pack" && order.preferredWholesaler && <p>Preferred wholesaler: {order.preferredWholesaler}</p>}
                        {view === "pack" && order.wholesalerAccountReference && <p>Account reference: {order.wholesalerAccountReference}</p>}
                        {order.spendingCap != null && <p>Maximum total including fees: {order.spendingCap.toFixed(2)}</p>}
                        <ul>{order.items.map(item => <li key={item.productId}>{item.name} · {item.quantity}</li>)}</ul>
                        {order.shelfStocking && <p>Shelf stocking requested</p>}
                        {view === "pack" ? order.packedAt
                            ? <button className="button secondary" disabled={busy} onClick={() => void update(order, "dispatch")}>Mark out for delivery</button>
                            : <button className="button primary" disabled={busy} onClick={() => void update(order, "pack")}>Mark packed</button>
                            : order.arrivedAt ? <p>Arrival reported {new Date(order.arrivedAt).toLocaleString()}</p>
                                : <button className="button primary" disabled={busy} onClick={() => void update(order, "arrive")}>Report arrival</button>}
                    </article>)}
                </>}
            </>}
        </section>
    </main>;
}
