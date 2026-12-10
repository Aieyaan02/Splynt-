import { useState } from "react";
import { paymentLabel, type DeliveryInvoice } from "../src/lib/restock";
import { request } from "./monitoringClient";

export function InvoicePayment({ orderId }: { orderId: string }) {
    const path = `/api/platform/fulfillment/${orderId}/invoice`;
    const [invoice, setInvoice] = useState<DeliveryInvoice | null>(null);
    const [loaded, setLoaded] = useState(false);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState("");

    async function run(action?: () => Promise<unknown>) {
        setBusy(true);
        setError("");
        try {
            await action?.();
            const result = await request<import("../src/types").PageResult<DeliveryInvoice>>(path + "?page=0&size=50");
            setInvoice(result.items[0] ?? null);
            setLoaded(true);
        } catch {
            setError("Could not update payment. Check the amount or reload the invoice status.");
        } finally {
            setBusy(false);
        }
    }

    return <section aria-label="Invoice payment">
        <button className="button secondary" disabled={busy} onClick={() => void run()}>
            {loaded ? "Refresh invoice payment" : "View invoice payment"}
        </button>
        {error && <p role="alert">{error}</p>}
        {loaded && !invoice && <p>No invoice was issued for this delivery.</p>}
        {invoice && <p>{invoice.currencyCode} {invoice.total.toFixed(2)} · {paymentLabel[invoice.paymentStatus]}
            {invoice.checkReceivedOn && ` · Received ${invoice.checkReceivedOn}`}
            {invoice.checkReference && ` · Ref ${invoice.checkReference}`}</p>}
        {invoice?.paymentStatus === "DUE" && <form onSubmit={event => {
            event.preventDefault();
            const values = new FormData(event.currentTarget);
            void run(() => request(`${path}/check`, {
                method: "POST",
                body: JSON.stringify({ amount: values.get("amount"), receivedOn: values.get("date"), reference: values.get("reference") })
            }));
        }}>
            <fieldset disabled={busy}>
                <legend>Record full invoice payment by check</legend>
                <label>Amount ({invoice.currencyCode}) <input required name="amount" type="number" step="0.01"
                    min={invoice.total} max={invoice.total} defaultValue={invoice.total} /></label>
                <label>Date received <input required name="date" type="date" /></label>
                <label>Check reference (optional) <input name="reference" maxLength={80} /></label>
                <button className="button primary">Record check received</button>
            </fieldset>
        </form>}
        {invoice?.paymentStatus === "CHECK_RECEIVED" && <button className="button primary" disabled={busy}
            onClick={() => void run(() => request(`${path}/check/clear`, { method: "POST" }))}>
            Mark check cleared
        </button>}
    </section>;
}
