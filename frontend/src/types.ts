export type MembershipRole =
    | "OWNER"
    | "ADMIN"
    | "MANAGER"
    | "EMPLOYEE";

export type SubscriptionPlan =
    | "FREE"
    | "STARTER"
    | "PROFESSIONAL"
    | "ENTERPRISE";

export type SubscriptionStatus =
    | "TRIALING"
    | "ACTIVE"
    | "PAST_DUE"
    | "CANCELED";

export interface LoginRequest {
    email: string;
    password: string;
}

export interface LoginResponse {
    accessToken: string;
    tokenType: "Bearer";
    expiresInSeconds: number;
    expiresAt: string;
    userId: number;
    email: string;
    firstName: string;
    lastName: string;
}

export interface RegisterRequest {
    email: string;
    password: string;
    firstName: string;
    lastName: string;
    organizationName: string;
    organizationSlug: string;
    storeName: string;
    storeSlug: string;
}

export interface RegisterResponse {
    userId: number;
    email: string;
    firstName: string;
    lastName: string;
    organizationId: number;
    organizationName: string;
    organizationSlug: string;
    storeId: number;
    storeName: string;
    storeSlug: string;
    role: MembershipRole;
}

export interface StoreSummary {
    id: number;
    name: string;
    slug: string;
    timezone: string;
    currencyCode: string;
    countryCode: string;
}

export interface OrganizationAccess {
    id: number;
    name: string;
    slug: string;
    role: MembershipRole;
    subscriptionPlan: SubscriptionPlan;
    subscriptionStatus: SubscriptionStatus;
    trialEndsAt: string | null;
    stores: StoreSummary[];
}

export interface Account {
    id: number;
    email: string;
    firstName: string;
    lastName: string;
    fullName: string;
    emailVerified: boolean;
    lastLoginAt: string | null;
    organizations: OrganizationAccess[];
}

export type ProductSource =
    | "MANUAL"
    | "CLOVER"
    | "SYSTEM";

export interface Product {
    id: number;
    version: number;
    storeId: number;
    barcode: string;
    name: string;
    brand: string | null;
    category: string | null;
    quantity: number | null;
    stockKnown: boolean;
    reorderLevel: number;
    targetStock: number;
    unitCost: number | null;
    cloverItemId: string | null;
    cloverDetails: { sku: string | null; alternateName: string | null; unitName: string | null; priceType: string | null;
        available: boolean | null; hidden: boolean | null; categories: string[] | null; money?: { currency: string | null; price: string | null; cost: string | null; matchesStoreCurrency: boolean | null } | null } | null;
    source: ProductSource;
    active: boolean;
    lowStock: boolean;
    suggestedReorderQuantity: number;
    createdAt: string;
    updatedAt: string;
}

export interface ProductCatalogPage {
    items: Product[];
    page: number;
    size: number;
    totalItems: number;
    totalPages: number;
    hasMore: boolean;
    categories: string[];
    totalCategories: number;
    categoriesHasMore: boolean;
    summary: {
        activeProducts: number;
        lowStockProducts: number;
        stockedProducts: number;
        unknownStockProducts: number;
        inventoryValue: number;
        hasImportedProducts: boolean;
        partialInventoryValue: boolean;
    };
}

export interface PageResult<T> {
    items: T[];
    page: number;
    size: number;
    totalItems: number;
    hasMore: boolean;
}

export interface CreateProductRequest {
    barcode: string;
    name: string;
    brand: string | null;
    category: string | null;
    quantity: number;
    reorderLevel: number;
    targetStock: number;
    unitCost: number | null;
}

export interface InventoryChangeRequest {
    requestId?: string;
    quantity: number;
    note: string | null;
}

export interface ApiError {
    timestamp?: string;
    status?: number;
    error?: string;
    message?: string;
    path?: string;
    validationErrors?: Record<string, string>;
}
export interface InventoryMovement {
    id: number; productId: number; movementType: "SALE" | "RESTOCK" | "ADJUSTMENT";
    quantityChange: number; quantityBefore: number; quantityAfter: number;
    source: "MANUAL" | "CLOVER" | "SYSTEM"; note: string | null; createdAt: string;
}
export interface ProductSettings {
    version: number; name: string; brand: string | null; category: string | null;
    reorderLevel: number; targetStock: number; unitCost: number | null;
}
