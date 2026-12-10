import { useState } from "react";
import type { DamageClaim, RestockOrder } from "../src/lib/restock";
import { request, requestPlatformFile } from "./monitoringClient";

const base = "/api/platform/fulfillment";

export function DamageClaimReview({ order }: { order: RestockOrder }) {
    const [claims, setClaims] = useState<DamageClaim[] | null>(null);
    const [error, setError] = useState("");
    const [busy, setBusy] = useState(false);
    const [page, setPage] = useState(0);
    const [hasMore, setHasMore] = useState(false);
    const [total, setTotal] = useState(0);

    async function loadClaims(nextPage = 0, append = false) {
        const result = await request<import("../src/types").PageResult<DamageClaim>>(`${base}/${order.id}/damage-claims?page=${nextPage}&size=50`);
        setClaims(current => append ? [...(current ?? []), ...result.items] : result.items);
        setPage(result.page); setHasMore(result.hasMore); setTotal(result.totalItems);
    }

    async function run(operation?: () => Promise<unknown>) {
        setBusy(true);
        setError("");
        try {
            await operation?.();
            await loadClaims();
        } catch {
            setError("Could not complete the claim action. Refresh and try again.");
        } finally {
            setBusy(false);
        }
    }

    async function download(id: string, position: number) {
        const blob = await requestPlatformFile(`${base}/damage-claims/${id}/photo?position=${position}`);
        if (blob.type !== "image/jpeg" && blob.type !== "image/png") throw new Error("Photo unavailable");
        const url = URL.createObjectURL(blob);
        const link = document.createElement("a");
        link.href = url;
        link.download = blob.type === "image/png" ? "damage-photo.png" : "damage-photo.jpg";
        link.click();
        window.setTimeout(() => URL.revokeObjectURL(url), 1000);
    }

    return <section aria-label="Damage claim review">
        <button className="button secondary" disabled={busy} onClick={() => void run()}>Check damage claims</button>
        {error && <p role="alert">{error}</p>}
        {claims && <p>Showing {claims.length.toLocaleString()} of {total.toLocaleString()} claims.</p>}
        {claims?.length === 0 && <p>No damage claims for this delivery.</p>}
        {claims?.map(claim => <article key={claim.id}>
            <h4>{order.items.find(item => item.productId === claim.productId)?.name} · {claim.quantity} damaged</h4>
            <p>{claim.description}</p>
            <p>Status: {claim.status.toLowerCase()}</p>
            <div className="section-actions">
                {Array.from({ length: claim.photoCount }, (_, index) => <button key={index}
                    className="button secondary" disabled={busy}
                    onClick={() => void run(() => download(claim.id, index + 1))}>Download photo {index + 1}</button>)}
                {claim.status === "PENDING" && [true, false].map(approve => <button key={String(approve)}
                    className="button secondary" disabled={busy} onClick={() => void run(() =>
                        request(`${base}/damage-claims/${claim.id}/review`, {
                            method: "POST", body: JSON.stringify({ approve })
                        }))}>{approve ? "Approve claim" : "Reject claim"}</button>)}
            </div>
        </article>)}
        {hasMore && <button className="button secondary" disabled={busy} onClick={() => void loadClaims(page + 1, true)}>Load more claims</button>}
    </section>;
}
