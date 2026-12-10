import { useState } from "react";
import { restockApi } from "../lib/api";
import type { DamageClaim, RestockOrder } from "../lib/restock";

export function DamageClaimForm({ order }: { order: RestockOrder }) {
    const [claims, setClaims] = useState<DamageClaim[] | null>(null);
    const [error, setError] = useState("");
    const [busy, setBusy] = useState(false);
    const [page, setPage] = useState(0);
    const [hasMore, setHasMore] = useState(false);
    const [total, setTotal] = useState(0);

    async function load(form?: HTMLFormElement) {
        setBusy(true);
        setError("");
        try {
            if (form) {
                await restockApi.fileClaim(order.storeId, order.id, new FormData(form));
                form.reset();
            }
            const result = await restockApi.claims(order.storeId, order.id, 0);
            setClaims(result.items); setPage(0); setHasMore(result.hasMore); setTotal(result.totalItems);
        } catch (failure) {
            setError(failure instanceof Error ? failure.message : "Could not load damage claims.");
        } finally {
            setBusy(false);
        }
    }

    const available = order.items.filter(item => !claims?.some(claim => claim.productId === item.productId));
    return <section aria-label="Damage claims">
        <h3>Damage claims</h3>
        {error && <p role="alert">{error}</p>}
        {claims === null && <button className="button secondary" disabled={busy}
            onClick={() => void load()}>Report a damaged product or view claims</button>}
        {claims?.map(claim => <p key={claim.id}>{order.items.find(item => item.productId === claim.productId)?.name}
            {" · "}{claim.quantity} damaged · {claim.status.toLowerCase()}</p>)}
        {claims && <p>Showing {claims.length.toLocaleString()} of {total.toLocaleString()} claims.</p>}
        {hasMore && <button className="button secondary" disabled={busy} onClick={() => void restockApi.claims(order.storeId, order.id, page + 1).then(result => {
            setClaims(current => [...(current ?? []), ...result.items]); setPage(result.page); setHasMore(result.hasMore); setTotal(result.totalItems);
        }).catch(() => setError("Could not load more claims."))}>Load more claims</button>}
        {claims !== null && available.length > 0 && <form onSubmit={event => {
            event.preventDefault();
            void load(event.currentTarget);
        }}>
            <fieldset disabled={busy}>
                <legend>Report a damaged product</legend>
                <label>Product <select required name="productId" defaultValue="">
                    <option value="">Choose a product</option>
                    {available.map(item => <option key={item.productId} value={item.productId}>{item.name}</option>)}
                </select></label>
                <label>Damaged quantity <input required type="number" name="quantity" min="0.000001" step="0.000001" /></label>
                <label>What was damaged? <textarea required name="description" maxLength={1000} /></label>
                <label>Photos (up to 3 JPEG or PNG files, 1 MB each) <input required type="file" multiple name="photo" accept="image/jpeg,image/png" /></label>
                <button className="button primary">Submit claim for review</button>
            </fieldset>
        </form>}
    </section>;
}
