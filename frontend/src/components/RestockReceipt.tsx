import type { RestockOrder } from "../lib/restock";

export function RestockReceipt({ order }: { order: RestockOrder }) {
    if (!order.receipt) return null;

    return <ul aria-label="Received quantities">
        {order.receipt.items.map(item => {
            const requested = order.items.find(row => row.productId === item.productId);
            const missing = Number(((requested?.quantity ?? 0) - item.usable - item.damaged).toFixed(6));
            return <li key={item.productId}>
                {requested?.name} · {item.usable} usable · {item.damaged} damaged · {missing} missing
            </li>;
        })}
    </ul>;
}
