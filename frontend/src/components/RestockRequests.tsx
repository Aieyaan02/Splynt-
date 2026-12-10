import { DamageClaimForm } from "./DamageClaimForm";
import { RestockReceipt } from "./RestockReceipt";
import { MenuSelect } from "./MenuSelect";
import { useEffect, useMemo, useState, type FormEvent } from "react";
import { restockApi } from "../lib/api";
import type { RestockDraft, RestockOrder, RestockTarget, RestockForecast } from "../lib/restock";
import type { Product } from "../types";

const categoryName = (product: Product) => product.category?.trim() || "Uncategorized";

function suggestedQuantity(product: Product, target?: number) {
    if (target === undefined || product.quantity === null) return Math.ceil(product.suggestedReorderQuantity);
    return Math.ceil(Math.max(0, target - product.quantity));
}

export function RestockRequests({ store, products }: { store: number; products: Product[] }) {
    const [orders, setOrders] = useState<RestockOrder[] | null>(null);
    const [ordersPage, setOrdersPage] = useState(0);
    const [ordersHasMore, setOrdersHasMore] = useState(false);
    const [ordersTotal, setOrdersTotal] = useState(0);
    const [ordersError, setOrdersError] = useState("");
    const [suggestionsError, setSuggestionsError] = useState(false);
    const [suggestionsLoaded, setSuggestionsLoaded] = useState(false);
    const [loadAttempt, setLoadAttempt] = useState(0);
    const [historyId, setHistoryId] = useState("");
    const [id, setId] = useState<string | null>(null);
    const [items, setItems] = useState<RestockDraft["items"]>([]);
    const [quoteRequested, setQuoteRequested] = useState(false);
    const [priorityDelivery, setPriorityDelivery] = useState(false);
    const [preferredWholesaler, setPreferredWholesaler] = useState("");
    const [wholesalerAccountReference, setWholesalerAccountReference] = useState("");
    const [spendingCap, setSpendingCap] = useState("");
    const [shelfStocking, setShelfStocking] = useState(false);
    const [editing, setEditing] = useState(false);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState("");

    const draft = orders?.find(order => order.status === "DRAFT");
    const history = orders?.filter(order => order.id !== draft?.id) ?? [];
    const productById = useMemo(() => new Map(products.map(product => [product.id, product])), [products]);
    const [rules, setRules] = useState<RestockTarget[] | null>(null);
    const [targetPage, setTargetPage] = useState(0);
    const [targetHasMore, setTargetHasMore] = useState(false);
    const [targetsTotal, setTargetsTotal] = useState(0);
    const targets = new Map(rules?.filter(rule => rule.type === "CATEGORY").map(rule => [rule.key, rule.target]));
    const overrides = new Map(rules?.filter(rule => rule.type === "PRODUCT").map(rule => [rule.key, rule.target]));
    const [overrideId, setOverrideId] = useState("");
    const [overrideTarget, setOverrideTarget] = useState("");
    const [forecast, setForecast] = useState<RestockForecast | null>(null);
    const [leadDays, setLeadDays] = useState("");
    const estimated = new Map(forecast?.suggestions.map(row => [row.productId, row]));
    const forecastMessage = forecast?.status === "STALE_STOCK" ? "POS stock is stale. Review quantities against your current stock."
        : forecast?.status === "LIMITED_SALES" ? "Sales history is limited or stale. Suggestions use saved stock targets."
        : forecast?.status === "NO_SALES" ? "Sales history is unavailable. Suggestions use saved stock targets." : null;

    function recommendation(product: Product) {
        const override = overrides.get(String(product.id));
        const prediction = estimated.get(product.id);
        if (override !== undefined) return suggestedQuantity(product, override);
        if (prediction && product.quantity !== null) {
            return Math.ceil(Math.max(0, prediction.expectedUnits - product.quantity));
        }
        return product.lowStock ? suggestedQuantity(product, targets.get(categoryName(product))) : 0;
    }

    const [category, setCategory] = useState("");
    const [target, setTarget] = useState("");
    const [reviewOnly, setReviewOnly] = useState(false);
    const categories = [...new Set(products.map(categoryName))].sort();
    function reviewReason(item: RestockDraft["items"][number]) {
        const product = productById.get(item.productId);
        const quantity = Number(item.quantity);
        if (!Number.isFinite(quantity) || quantity <= 0) return "Check requested quantity";
        if (!product || product.quantity === null) return "Confirm current stock";
        if (product.source === "CLOVER" && forecast?.status === "STALE_STOCK") return "POS stock needs a fresh sync";
        if (forecast?.status !== "NO_SALES" && product.source === "CLOVER" && !estimated.has(product.id))
            return "Check quantity: limited sales history";
        if (product.suggestedReorderQuantity > 0 && quantity >= product.suggestedReorderQuantity * 2) return "Above usual suggestion";
        return "";
    }
    const reviewCount = items.filter(item => reviewReason(item)).length;

    function updateTarget(type: RestockTarget["type"], key: string, value: string | null) {
        if (!key || (value !== null && (!value.trim() || !Number.isSafeInteger(Number(value))
            || Number(value) <= 0 || Number(value) > 99999999))) return;
        void run(async () => {
            await restockApi.saveTarget(store, type, key, value);
            const updated = [...(rules ?? []).filter(rule => rule.type !== type || rule.key !== key),
                ...(value === null ? [] : [{ type, key, target: Number(value) }])];
            setRules(updated);
            const categoryTargets = new Map(updated.filter(rule => rule.type === "CATEGORY").map(rule => [rule.key, rule.target]));
            const productTargets = new Map(updated.filter(rule => rule.type === "PRODUCT").map(rule => [rule.key, rule.target]));
            setItems(current => current.flatMap(item => {
                const product = productById.get(item.productId);
                if (!product || (type === "CATEGORY"
                    ? categoryName(product) !== key || productTargets.has(String(product.id))
                    : String(product.id) !== key)) return [item];
                const quantity = suggestedQuantity(product, productTargets.get(String(product.id))
                    ?? categoryTargets.get(categoryName(product)));
                return quantity > 0 ? [{ ...item, quantity: String(quantity) }] : [];
            }));
            if (value === null) {
                if (type === "CATEGORY") setTarget("");
                else setOverrideTarget("");
            }
        });
    }

    const selectedIds = new Set(items.map(item => item.productId));
    const addable = products.filter(product => !selectedIds.has(product.id));
    const savedItems = new Map(orders?.find(order => order.id === id)?.items.map(item => [item.productId, item]) ?? []);

    useEffect(() => {
        let active = true;
        void restockApi.list(store, 0).then(result => {
            if (active) {
                setOrders(result.items); setOrdersPage(0); setOrdersHasMore(result.hasMore); setOrdersTotal(result.totalItems);
                setOrdersError("");
            }
        }).catch(() => {
            if (active) setOrdersError("Could not load restock requests.");
        });
        void Promise.allSettled([restockApi.targets(store, 0, 50), restockApi.forecast(store, 0)]).then(([targetsResult, forecastResult]) => {
            if (!active) return;
            if (targetsResult.status === "fulfilled") {
                setRules(targetsResult.value.items);
                setTargetPage(0);
                setTargetHasMore(targetsResult.value.hasMore);
                setTargetsTotal(targetsResult.value.totalItems);
            }
            if (forecastResult.status === "fulfilled") {
                setForecast(forecastResult.value);
                setLeadDays(String(forecastResult.value.leadDays));
            }
            setSuggestionsError(targetsResult.status === "rejected" || forecastResult.status === "rejected");
            setSuggestionsLoaded(true);
        });
        return () => { active = false; };
    }, [store, loadAttempt]);

    async function loadMoreTargets() {
        const nextPage = targetPage + 1;
        const next = await restockApi.targets(store, nextPage, 50);
        setRules(current => [...(current ?? []), ...next.items]);
        setTargetPage(nextPage);
        setTargetHasMore(next.hasMore);
        setTargetsTotal(next.totalItems);
    }

    async function loadMoreForecast() {
        if (!forecast?.hasMore) return;
        const next = await restockApi.forecast(store, forecast.page + 1);
        setForecast(current => current ? { ...next, suggestions: [...current.suggestions, ...next.suggestions] } : next);
    }

    async function run(operation: () => Promise<void>) {
        setBusy(true);
        setError("");
        try {
            await operation();
            try {
                const result = await restockApi.list(store, 0);
                setOrders(result.items); setOrdersPage(0); setOrdersHasMore(result.hasMore); setOrdersTotal(result.totalItems);
                setOrdersError("");
            } catch {
                // Avoid repeating a confirmed write against an out-of-date order list.
                setOrders(null);
                setOrdersError("Changes saved. Refresh the restock list to continue.");
            }
        } catch (failure) {
            setError(failure instanceof Error ? failure.message : "Could not update the request.");
        } finally {
            setBusy(false);
        }
    }

    async function loadMoreOrders() {
        const next = await restockApi.list(store, ordersPage + 1);
        setOrders(current => [...(current ?? []), ...next.items]);
        setOrdersPage(next.page); setOrdersHasMore(next.hasMore); setOrdersTotal(next.totalItems);
    }

    function edit(order?: RestockOrder) {
        setId(order?.id ?? null);
        setItems(order?.items.map(item => ({ productId: item.productId, quantity: String(Math.ceil(Number(item.quantity))) })) ?? products.flatMap(product => {
            const quantity = recommendation(product);
            return quantity > 0 ? [{ productId: product.id, quantity: String(quantity) }] : [];
        }));
        setQuoteRequested(order?.quoteRequested ?? false);
        setPriorityDelivery(order?.priorityDelivery ?? false);
        setPreferredWholesaler(order?.preferredWholesaler ?? "");
        setWholesalerAccountReference(order?.wholesalerAccountReference ?? "");
        setSpendingCap(order?.spendingCap == null ? "" : String(order.spendingCap));
        setShelfStocking(order?.shelfStocking ?? false);
        setReviewOnly(false);
        setEditing(true);
    }

    function save(event: FormEvent) {
        event.preventDefault();
        if (items.some(item => !Number.isSafeInteger(Number(item.quantity)) || Number(item.quantity) <= 0)) {
            setError("Enter a whole-number quantity for each product or remove it.");
            setReviewOnly(true);
            return;
        }
        void run(async () => {
            await restockApi.save(store, id, { items, shelfStocking, priorityDelivery, preferredWholesaler,
                wholesalerAccountReference, spendingCap: spendingCap === "" ? null : Number(spendingCap), quoteRequested });
            setEditing(false);
        });
    }

    return <section className="content-card workflow-card" aria-label="Restock requests">
        <div className="section-heading">
            <h2>Restock list</h2>
            <button className="button secondary" disabled={busy || editing || orders === null || (!draft &&
                (!suggestionsLoaded || !products.some(product => recommendation(product) > 0)))}
                onClick={() => edit(draft)}>{draft ? "Edit restock list" : "Review suggested restock list"}</button>
        </div>
        {error && <p className="message error-message" role="alert">{error}</p>}
        {orders === null && !ordersError && <p role="status">Loading restock requests…</p>}
        {ordersError && <p className="message error-message" role="alert">{ordersError}</p>}
        {suggestionsError && <p className="message" role="status">Some suggestion data is unavailable. Review quantities before sending an order.</p>}
        {(ordersError || suggestionsError) && <button className="button secondary compact" type="button" disabled={busy || editing}
            onClick={() => {
                setOrders(null);
                setOrdersError("");
                setSuggestionsError(false);
                setSuggestionsLoaded(false);
                setLoadAttempt(attempt => attempt + 1);
            }}>Refresh restock data</button>}
        {forecast && <form className="lead-time-settings" onSubmit={event => {
            event.preventDefault();
            void run(async () => {
                await restockApi.saveLeadDays(store, Number(leadDays));
                const refreshed = await restockApi.forecast(store);
                setForecast(refreshed);
                setLeadDays(String(refreshed.leadDays));
            });
        }}>
            <div><label htmlFor="restock-lead-days">Expected delivery time in days</label>
                <p>How long your next restock usually takes to arrive. Splynt uses this to suggest how much to order; it does not schedule a delivery.</p></div>
            <input id="restock-lead-days" required type="number" min="1" max="30" step="1"
                value={leadDays} onChange={event => setLeadDays(event.target.value)} />
            <button className="button secondary compact" disabled={busy || editing || Number(leadDays) === forecast.leadDays}>Save delivery time</button>
            {editing && <small>Close the editor to change the lead time for new lists.</small>}
        </form>}
        {forecastMessage && <p>{forecastMessage}</p>}
        {forecast?.hasMore && <p className="catalog-pagination">Showing {forecast.suggestions.length.toLocaleString()} of {forecast.totalItems.toLocaleString()} sales-based suggestions. <button className="button secondary compact" type="button" onClick={() => void loadMoreForecast()}>Load more suggestions</button></p>}
        {rules !== null && targetsTotal > 0 && <p className="catalog-pagination">Showing {rules.length.toLocaleString()} of {targetsTotal.toLocaleString()} saved targets. {targetHasMore && <button className="button secondary compact" type="button" onClick={() => void loadMoreTargets()}>Load more saved product targets</button>}</p>}
        {editing && <form onSubmit={save}>
            <fieldset className="restock-editor" disabled={busy}>
                <legend>Review your restock list</legend>
                <p className="restock-intro">Splynt suggests whole-unit quantities using your stock and saved targets. Edit this list before sending it for shopping.</p>
                <div className="restock-view-actions">
                    <button type="button" className="button secondary compact" aria-pressed={!reviewOnly}
                        onClick={() => setReviewOnly(false)}>Show all ({items.length})</button>
                    <button type="button" className="button secondary compact" aria-pressed={reviewOnly}
                        onClick={() => setReviewOnly(true)}>Needs a check ({reviewCount})</button>
                    <button type="button" className="button secondary compact" disabled={!items.some(
                        item => productById.get(item.productId)?.quantity === 0
                    )} onClick={() => setItems(current => current.filter(
                        item => productById.get(item.productId)?.quantity === 0
                    ))}>Remove items that are still in stock</button>
                </div>
                <p className="restock-filter-help">“Needs a check” shows uncertain or unusually large suggestions. “Remove items that are still in stock” changes this draft to include only products currently at zero.</p>
                {rules !== null && categories.length > 0 && <section className="restock-category-panel" aria-label="Category stock target">
                    <div className="restock-category-intro"><h3>Category stock target</h3>
                        <p>Set how many units of each product in a category you want on hand. For example, a target of 12 for Drinks suggests enough units to bring each Drinks product toward 12. This only changes suggestions; it does not order anything.</p></div>
                    <div className="restock-target-row">
                    <div className="menu-field"><span>Product category</span><MenuSelect ariaLabel="Product category" value={category} options={[{value:"", label:"Choose a category"}, ...categories.map(value => ({value, label:value}))]} onChange={value => {
                        setCategory(value);
                        setTarget(targets.has(value) ? String(Math.ceil(targets.get(value)!)) : "");
                    }} /></div>
                    <label>Target stock per product <input type="number" min="1" step="1" inputMode="numeric"
                        value={target} onChange={event => setTarget(event.target.value)} /></label>
                    </div>
                    <div className="restock-target-buttons">
                    <button type="button" className="button secondary compact" onClick={() => updateTarget("CATEGORY", category, target)}
                        disabled={!category || !target || !Number.isSafeInteger(Number(target)) || Number(target) <= 0 || Number(target) > 99999999}>Save category target</button>
                    {targets.has(category) && <button type="button" className="button secondary compact"
                        onClick={() => updateTarget("CATEGORY", category, null)}>Clear saved category target</button>}
                    <button type="button" className="button secondary compact" disabled={!category}
                        onClick={() => setItems(current => current.filter(item => {
                            const product = productById.get(item.productId);
                            return !product || categoryName(product) !== category;
                        }))}>Remove category from list</button>
                    </div>
                </section>}
                {rules !== null && products.length > 0 && <details className="restock-overrides">
                    <summary>Set a target for one product <span aria-hidden="true">+</span></summary>
                    <p>This replaces the category target for the selected product.</p>
                    <div className="restock-target-row">
                        <div className="menu-field"><span>Product</span><MenuSelect ariaLabel="Product" value={overrideId} options={[{value:"", label:"Choose a product"}, ...products.map(product => ({value:String(product.id), label:product.name}))]} onChange={value => {
                            setOverrideId(value);
                            setOverrideTarget(overrides.has(value) ? String(Math.ceil(overrides.get(value)!)) : "");
                        }} /></div>
                        <label>Target stock <input type="number" min="1" step="1" inputMode="numeric"
                            value={overrideTarget} onChange={event => setOverrideTarget(event.target.value)} /></label>
                        <button type="button" className="button secondary compact" disabled={!overrideId || !Number.isSafeInteger(Number(overrideTarget)) || Number(overrideTarget) <= 0}
                            onClick={() => updateTarget("PRODUCT", overrideId, overrideTarget)}>Save product target</button>
                        {overrides.has(overrideId) && <button type="button" className="button secondary compact"
                            onClick={() => updateTarget("PRODUCT", overrideId, null)}>Clear product override</button>}
                    </div>
                </details>}
                {reviewOnly && reviewCount === 0 && <p>No products flagged for review.</p>}
                {addable.length > 0 &&
                    <div className="menu-field restock-add-product"><span>Add a product to this list</span><MenuSelect ariaLabel="Add a product" value="" options={[{value:"",label:"Choose a product"}, ...addable.map(product => ({value:String(product.id),label:product.name}))]} onChange={value => {
                        const product = products.find(candidate => candidate.id === Number(value));
                        if (product) setItems(current => [...current, {
                            productId: product.id,
                            quantity: String(recommendation(product) || 1)
                        }]);
                    }} /></div>}
                <ul className="restock-product-list">{items.filter(item => !reviewOnly || reviewReason(item)).map(item => {
                    const product = productById.get(item.productId) ?? savedItems.get(item.productId);
                    const currentProduct = productById.get(item.productId);
                    const prediction = estimated.get(item.productId);
                    const explanation = currentProduct && currentProduct.quantity !== null
                        && prediction && !overrides.has(String(item.productId))
                        ? `${Number(prediction.dailySales.toFixed(2))} sold per day · ${forecast?.leadDays} days to delivery · ${currentProduct.quantity} in stock`
                        : null;
                    return <li className="restock-product-row" key={item.productId}>
                        <div className="restock-product-copy"><strong>{product?.name ?? "Product"}</strong>
                        {explanation && <small>{explanation}</small>}
                        {reviewReason(item) && <span>{reviewReason(item)}</span>}</div>
                        <div className="restock-product-actions"><label>Units to order <input type="number" inputMode="numeric"
                            required min="1" step="1" value={item.quantity}
                            onChange={event => setItems(current => current.map(row => row.productId === item.productId
                                ? { ...row, quantity: event.target.value } : row))} /></label>
                        <button type="button" className="button secondary compact"
                            onClick={() => setItems(current => current.filter(row => row.productId !== item.productId))}>Remove</button></div>
                    </li>;
                })}</ul>
                <div className="restock-options">
                    <label className="checkbox-option"><input type="checkbox" checked={shelfStocking}
                        onChange={event => setShelfStocking(event.target.checked)} /><span>Shelf stocking <small>Additional fee</small></span></label>
                    <label className="checkbox-option"><input type="checkbox" checked={priorityDelivery} onChange={event => setPriorityDelivery(event.target.checked)} />
                        <span>Priority delivery <small>Additional fee</small></span></label>
                </div>
                <div className="restock-preferences">
                    <label><span>Preferred wholesaler <small>Optional</small></span>
                        <input maxLength={200} value={preferredWholesaler} onChange={event => setPreferredWholesaler(event.target.value)} placeholder="Wholesaler name" />
                    </label>
                    <label><span>Account reference with this wholesaler</span>
                        <input maxLength={120} value={wholesalerAccountReference} onChange={event => setWholesalerAccountReference(event.target.value)} placeholder="Account name or number — never a password" />
                    </label>
                    <small>We use this reference when shopping at your preferred wholesaler. Do not enter a password, payment card, or login code.</small>
                    <label>Maximum total to spend (optional)
                        <input type="number" min="0.01" max="9999999999.99" step="0.01" inputMode="decimal" value={spendingCap}
                            onChange={event => setSpendingCap(event.target.value)} placeholder="No cap" />
                    </label>
                    <small>Includes products, delivery, stocking, and other service fees. If the full list does not fit, you authorize us to reduce quantities or omit products before shopping. Your final invoice cannot exceed this amount.</small>
                    <label className="checkbox-option"><input type="checkbox" checked={quoteRequested} onChange={event => setQuoteRequested(event.target.checked)} />
                        <span>Send me a quote before shopping <small>You approve the total first</small></span>
                    </label>
                </div>
                <div className="section-actions">
                    <button className="button primary" disabled={!items.length || (spendingCap !== "" && (!Number.isFinite(Number(spendingCap)) || Number(spendingCap) <= 0)) || (!!wholesalerAccountReference.trim() && !preferredWholesaler.trim())}>Save draft</button>
                    <button className="button secondary" type="button" onClick={() => setEditing(false)}>Cancel</button>
                </div>
            </fieldset>
        </form>}
        {!editing && draft && <div className="section-actions">
            <p>Draft · {draft.items.length} products · {draft.quoteRequested ? "Quote requested" : "Send directly to fulfillment"}</p>
            <button className="button primary" disabled={busy}
                onClick={() => void run(async () => {
                    await restockApi.action(store, draft.id, "submit");
                    setHistoryId(draft.id);
                })}>Send restock list</button>
        </div>}
        {history.length > 0 && <div className="menu-field order-history-menu"><span>Order history</span>
            <MenuSelect ariaLabel="Order history" value={historyId} onChange={setHistoryId} options={[
                { value: "", label: "Choose a request" },
                ...history.map(order => ({ value: order.id, label: `${order.status === "APPROVED" && !order.quoteRequested ? "ready for fulfillment" : order.status.toLowerCase()} · ${order.items.length} products · ${order.id.slice(0, 8)}` }))
            ]} />
        </div>}
        {ordersHasMore && <p>Showing {orders?.length.toLocaleString()} of {ordersTotal.toLocaleString()} requests. <button className="button secondary compact" type="button" onClick={() => void loadMoreOrders()}>Load more requests</button></p>}
        {history.filter(order => order.id === historyId).map(order => <details key={order.id} open>
            <summary>{order.status === "APPROVED" && !order.quoteRequested ? "ready for fulfillment" : order.status.toLowerCase()} · {order.items.length} items · {order.shelfStocking ? "Delivery + stocking" : "Delivery"}</summary>
            <ul>{order.items.map(item => <li key={item.productId}>{item.name} · {item.quantity}</li>)}</ul>
            {order.preferredWholesaler && <p>Preferred wholesaler: {order.preferredWholesaler}</p>}
            {order.wholesalerAccountReference && <p>Wholesaler account reference: {order.wholesalerAccountReference}</p>}
            {order.spendingCap != null && <p>Maximum total: {order.currencyCode} {order.spendingCap.toFixed(2)}</p>}
            {order.priorityDelivery && <p>Priority delivery requested</p>}
            <RestockReceipt order={order} />
            {order.estimatedArrival && (order.status === "SHOPPING" || order.status === "DELIVERING") &&
                <p>Estimated delivery around {new Date(order.estimatedArrival).toLocaleString()}</p>}
            {order.quotedTotal !== null && <p>Quoted total: {order.currencyCode} {order.quotedTotal.toFixed(2)}</p>}
            <div className="section-actions">
                {order.status === "DRAFT" && <>
                    <button className="button secondary" disabled={busy || editing} onClick={() => edit(order)}>Edit draft</button>
                    <button className="button primary" disabled={busy || editing}
                        onClick={() => void run(() => restockApi.action(store, order.id, "submit"))}>Send restock request</button>
                </>}
                {order.status === "QUOTED" && <button className="button primary" disabled={busy}
                    onClick={() => void run(() => restockApi.action(store, order.id, "approve"))}>Approve quoted total</button>}
                {order.status === "DELIVERED" && <button className="button primary" disabled={busy}
                    onClick={() => void run(() => restockApi.receive(store, order.id))}>Confirm delivery</button>}
            </div>
            {(order.status === "DELIVERED" || order.status === "RECEIVED") && <DamageClaimForm order={order} />}

        </details>)}
    </section>;
}
