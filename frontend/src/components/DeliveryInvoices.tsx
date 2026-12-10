import { useEffect, useState } from "react";
import { restockApi } from "../lib/api";
import { paymentLabel, type DeliveryInvoice } from "../lib/restock";

export function DeliveryInvoices({ store }: { store: number }) {
    const [invoices, setInvoices] = useState<DeliveryInvoice[] | null>(null);
    const [page, setPage] = useState(0);
    const [hasMore, setHasMore] = useState(false);
    const [total, setTotal] = useState(0);
    const [refresh, setRefresh] = useState(0);
    const [error, setError] = useState("");

    useEffect(() => {
        let active = true;
        restockApi.invoices(store, 0).then(result => {
            if (active) {
                setInvoices(result.items);
                setPage(0);
                setHasMore(result.hasMore);
                setTotal(result.totalItems);
                setError("");
            }
        }).catch(() => {
            if (active) setError("Could not load delivery invoices.");
        });
        return () => { active = false; };
    }, [store, refresh]);

    return <section className="content-card workflow-card" aria-labelledby="delivery-invoices-heading">
        <div className="section-heading">
            <div><h2 id="delivery-invoices-heading">Delivery invoices</h2><p>Issued in the last month</p></div>
            <button className="button secondary" onClick={() => setRefresh(value => value + 1)}>Refresh invoices</button>
        </div>
        {error && <p role="alert">{error}</p>}
        {!error && invoices === null && <p role="status">Loading invoices…</p>}
        {invoices && <p>Showing {invoices.length.toLocaleString()} of {total.toLocaleString()} invoices from the last month.</p>}
        {invoices?.length === 0 && <p>No invoices in the last month.</p>}
        {invoices?.map(invoice => <details key={invoice.orderId}>
            <summary>{new Date(invoice.deliveredAt).toLocaleString()} · {invoice.currencyCode} {invoice.total.toFixed(2)} · {paymentLabel[invoice.paymentStatus]}</summary>
            <dl>
                <dt>Order reference</dt><dd>{invoice.orderId}</dd>
                <dt>Delivered</dt><dd>{new Date(invoice.deliveredAt).toLocaleString()}</dd>
                <dt>Driver</dt><dd>{invoice.driverName}</dd>
                {invoice.stockingMinutes !== null && <><dt>Shelf stocking</dt><dd>{invoice.stockingMinutes} minutes</dd></>}
                <dt>Issued</dt><dd>{new Date(invoice.issuedAt).toLocaleString()}</dd>
                <dt>Payment</dt><dd>{paymentLabel[invoice.paymentStatus]}</dd>
                {invoice.checkReceivedOn && <><dt>Check received</dt><dd>{invoice.checkReceivedOn}</dd></>}
                <dt>Total</dt><dd>{invoice.currencyCode} {invoice.total.toFixed(2)}</dd>
            </dl>
        </details>)}
        {hasMore && <button className="button secondary" onClick={() => void restockApi.invoices(store, page + 1).then(result => {
            setInvoices(current => [...(current ?? []), ...result.items]); setPage(result.page); setHasMore(result.hasMore); setTotal(result.totalItems);
        }).catch(() => setError("Could not load more invoices."))}>Load more invoices</button>}
    </section>;
}
