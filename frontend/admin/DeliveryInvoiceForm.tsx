import type { RestockOrder } from "../src/lib/restock";

export function DeliveryInvoiceForm({ order, busy, issue }: {
    order: RestockOrder;
    busy: boolean;
    issue: (fields: object) => void;
}) {
    return <form onSubmit={event => {
        event.preventDefault();
        const fields = new FormData(event.currentTarget);
        const time = String(fields.get("deliveredAt"));
        issue({
            deliveredAt: time ? new Date(time).toISOString() : null,
            driverName: fields.get("driverName"),
            stockingMinutes: order.shelfStocking ? Number(fields.get("stockingMinutes")) : null,
            total: fields.get("total")
        });
    }}>
        <fieldset disabled={busy}>
            <legend>Issue delivery invoice</legend>
            <label>Actual arrival date and time <input type="datetime-local" name="deliveredAt" /></label>
            {order.arrivedAt && <p>Worker reported arrival at {new Date(order.arrivedAt).toLocaleString()}.</p>}
            <p>Leave the arrival time blank to record the current time.</p>
            <label>Driver name <input name="driverName" required maxLength={120} /></label>
            {order.shelfStocking && <label>Stocking minutes (enter 0 if no stocking was done)
                <input name="stockingMinutes" type="number" required min="0" max="1440" />
            </label>}
            <label>Invoice total ({order.currencyCode}) <input name="total" type="number" required min="0"
                max={order.quotedTotal == null && order.spendingCap == null ? undefined : Math.min(order.quotedTotal ?? Infinity, order.spendingCap ?? Infinity)} step="0.01" defaultValue={order.quotedTotal ?? undefined} /></label>
            <button className="button primary">Mark delivered and issue invoice</button>
        </fieldset>
    </form>;
}
