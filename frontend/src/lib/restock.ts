export interface RestockOrder {
    id: string;
    storeId: number;
    storeName: string;
    submittedAt: string | null;
    packedAt?: string | null;
    arrivedAt?: string | null;
    batchId?: string | null;
    estimatedArrival: string | null;
    status: string;
    shelfStocking: boolean;
    quoteRequested: boolean;
    priorityDelivery?: boolean;
    preferredWholesaler?: string | null;
    wholesalerAccountReference?: string | null;
    spendingCap?: number | null;
    currencyCode: string;
    quotedTotal: number | null;
    receipt: { items: { productId: number; usable: number; damaged: number }[] } | null;
    items: { productId: number; name: string; barcode: string; quantity: number }[];
}

export interface RestockDraft {
    shelfStocking: boolean;
    quoteRequested: boolean;
    priorityDelivery?: boolean;
    preferredWholesaler?: string | null;
    wholesalerAccountReference?: string | null;
    spendingCap?: number | null;
    items: { productId: number; quantity: string }[];
}

export interface DamageClaim {
    id: string;
    productId: number;
    quantity: number;
    description: string;
    photoCount: number;
    status: string;
}

export interface DeliveryInvoice {
    orderId: string;
    deliveredAt: string;
    issuedAt: string;
    paymentStatus: keyof typeof paymentLabel;
    checkAmount: number | null;
    checkReceivedOn: string | null;
    checkClearedAt: string | null;
    checkReference: string | null;
    driverName: string;
    stockingMinutes: number | null;
    total: number;
    currencyCode: string;
}

export const paymentLabel = {
    DUE: "Due",
    CHECK_RECEIVED: "Check received",
    PAID: "Paid"
};

export interface RestockTarget {
    type: "CATEGORY" | "PRODUCT";
    key: string;
    target: number;
}

export interface RestockTargetPage {
    items: RestockTarget[]; page: number; size: number; totalItems: number; hasMore: boolean;
}

export interface RestockForecast {
    leadDays: number;
    historyDays: number;
    status: "NO_SALES" | "STALE_STOCK" | "LIMITED_SALES" | "READY";
    suggestions: { productId: number; dailySales: number; expectedUnits: number }[];
    page: number; size: number; totalItems: number; hasMore: boolean;
}
