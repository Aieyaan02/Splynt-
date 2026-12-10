import { useEffect, useMemo, useState } from "react";
import type { RestockOrder } from "../src/lib/restock";
import { ApiRequestError, request } from "./monitoringClient";

type Product = RestockOrder["items"][number] & { store: string };
const suggestions = {
    SAME: "The model suggests these may be the same product. Verify the size and pack count.",
    DIFFERENT: "The model suggests these are different products.",
    UNCERTAIN: "The model could not determine a match from these descriptions."
};

export function ProductMatchReview({ path, orders, refresh }: {
    path: string; orders: RestockOrder[]; refresh: () => Promise<void>;
}) {
    const [open, setOpen] = useState(false);
    const [ai, setAi] = useState(false);
    const [first, setFirst] = useState(0);
    const [second, setSecond] = useState(0);
    const [search, setSearch] = useState("");
    const [message, setMessage] = useState("");
    const [error, setError] = useState("");
    const [busy, setBusy] = useState(false);

    const products = useMemo(() => {
        const entries = new Map<number, Product>();
        for (const order of orders) {
            for (const item of order.items) {
                const current = entries.get(item.productId);
                entries.set(item.productId, {
                    ...item,
                    store: order.storeName,
                    quantity: item.quantity + (current?.quantity ?? 0)
                });
            }
        }
        return [...entries.values()].sort((a, b) => a.name.localeCompare(b.name));
    }, [orders]);
    const selected = [products.find(item => item.productId === first), products.find(item => item.productId === second)];
    const options = products.filter(item => item.productId === first || item.productId === second ||
        `${item.name} ${item.barcode || ""} ${item.store}`.toLowerCase().includes(search.trim().toLowerCase()));
    const canCompare = !!selected[0] && !!selected[1] && first !== second;

    useEffect(() => {
        if (!open) return;
        let active = true;
        void request<{ suggestionsAvailable: boolean }>(path).then(result => {
            if (active) setAi(result.suggestionsAvailable);
        }).catch(() => { if (active) setAi(false); });
        return () => { active = false; };
    }, [open, path]);

    async function review(same?: boolean) {
        if (!canCompare) return;
        setBusy(true);
        setMessage("");
        setError("");
        try {
            if (same === undefined) {
                const result = await request<{ suggestion: keyof typeof suggestions }>(`${path}/suggest`, {
                    method: "POST", body: JSON.stringify({ first, second })
                });
                setMessage(suggestions[result.suggestion]);
            } else {
                await request(path, { method: "PUT", body: JSON.stringify({ first, second, same }) });
                await refresh();
                setMessage(same ? "Saved as the same product." : "Saved as separate products.");
            }
        } catch (failure) {
            setError(same === undefined ? "AI suggestions are unavailable. You can still save a decision." :
                failure instanceof ApiRequestError && failure.status === 409
                    ? "This conflicts with a saved match or the batch changed. Refresh and review the related products."
                    : "Could not save this match decision.");
        } finally {
            setBusy(false);
        }
    }

    if (products.length < 2) return null;
    return <section>
        <button type="button" className="button secondary" aria-expanded={open} disabled={busy}
            onClick={() => setOpen(value => !value)}>Review product matches</button>
        {open && <div className="form-stack">
            <label>Find products by name, barcode or store
                <input type="search" value={search} onChange={event => setSearch(event.target.value)} />
            </label>
            <div className="section-actions">
                {["First product", "Second product"].map((label, index) => <label key={label}>{label}
                    <select value={index === 0 ? first : second} disabled={busy} onChange={event => {
                        (index === 0 ? setFirst : setSecond)(Number(event.target.value));
                        setMessage("");
                        setError("");
                    }}>
                        <option value={0}>Choose product</option>
                        {options.map(item => <option value={item.productId} key={item.productId}>
                            {item.name} · {item.store}{item.barcode ? ` · ${item.barcode}` : ""}
                        </option>)}
                    </select>
                </label>)}
            </div>
            {canCompare && <div className="table-wrapper"><table>
                <thead><tr><th>Product</th><th>Barcode</th><th>Requested</th></tr></thead>
                <tbody>{selected.map(item => item && <tr key={item.productId}>
                    <td>{item.name}<small>{item.store}</small></td>
                    <td>{item.barcode || "Unavailable"}</td><td>{item.quantity}</td>
                </tr>)}</tbody>
            </table></div>}
            {canCompare && <div className="section-actions">
                <button type="button" className="button primary" disabled={busy} onClick={() => void review(true)}>Same product</button>
                <button type="button" className="button secondary" disabled={busy} onClick={() => void review(false)}>Keep separate</button>
                {ai && <button type="button" className="button secondary" disabled={busy} onClick={() => void review()}>Ask AI to compare</button>}
            </div>}
            {message && <p role="status">{message}</p>}
            {error && <p role="alert">{error}</p>}
        </div>}
    </section>;
}
