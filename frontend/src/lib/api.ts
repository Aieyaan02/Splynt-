import { providerCopy } from "./providerCopy.ts";
import type {
    Account,
    InventoryMovement,
    ProductSettings,
    ApiError,
    CreateProductRequest,
    InventoryChangeRequest,
    LoginRequest,
    LoginResponse,
    Product,
    ProductCatalogPage,
    PageResult,
    RegisterRequest,
    RegisterResponse
} from "../types";

export const SESSION_EXPIRED_EVENT = "splynt:session-expired";

const TOKEN_KEY = "splynt.accessToken";

export class ApiRequestError extends Error {
    readonly status: number;
    readonly validationErrors: Record<string, string>;

    constructor(
        message: string,
        status: number,
        validationErrors: Record<string, string> = {}
    ) {
        super(message);

        this.name = "ApiRequestError";
        this.status = status;
        this.validationErrors = validationErrors;
    }
}

export function getAccessToken(): string | null {
    return sessionStorage.getItem(TOKEN_KEY);
}

export function setAccessToken(token: string): void {
    sessionStorage.setItem(TOKEN_KEY, token);
}

export function clearAccessToken(): void {
    sessionStorage.removeItem(TOKEN_KEY);
}

async function request<T>(
    path: string,
    options: RequestInit = {},
    authenticated = true
): Promise<T> {
    const headers = new Headers(options.headers);

    headers.set("Accept", "application/json");

    if (options.body !== undefined && !(options.body instanceof FormData)) {
        headers.set("Content-Type", "application/json");
    }

    const requestToken = authenticated ? getAccessToken() : null;
    if (authenticated) {
        const token = requestToken;

        if (token) {
            headers.set(
                "Authorization",
                `Bearer ${token}`
            );
        }
    }

    const response = await fetch(path, {
        ...options,
        headers
    });

    // A late failure from an older session must not clear a newer login.
    if (response.status === 401 && authenticated && requestToken
        && getAccessToken() === requestToken) {
        clearAccessToken();
        window.dispatchEvent(new Event(SESSION_EXPIRED_EVENT));
    }

    const contentType =
        response.headers.get("content-type") ?? "";

    let responseBody: unknown = null;

    if (contentType.includes("application/json")) {
        try {
            responseBody = await response.json();
        } catch {
            // Keep HTTP status semantics even when a proxy sends malformed JSON.
            if (response.ok) throw new ApiRequestError("The server returned an unreadable response. Try again.", response.status);
        }
    } else if (response.status !== 204) {
        const text = await response.text();
        responseBody = text || null;
    }

    if (!response.ok) {
        const apiError = isApiError(responseBody)
            ? responseBody
            : null;

        throw new ApiRequestError(
            providerCopy(apiError?.message
                ?? `Request failed with status ${response.status}`),
            response.status,
            apiError?.validationErrors ?? {}
        );
    }

    return responseBody as T;
}

function isApiError(value: unknown): value is ApiError {
    return (
        typeof value === "object"
        && value !== null
        && (
            "message" in value
            || "status" in value
            || "validationErrors" in value
        )
    );
}

export const authApi = {
    login(requestBody: LoginRequest): Promise<LoginResponse> {
        return request<LoginResponse>(
            "/api/auth/login",
            {
                method: "POST",
                body: JSON.stringify(requestBody)
            },
            false
        );
    },

    register(
        requestBody: RegisterRequest
    ): Promise<RegisterResponse> {
        return request<RegisterResponse>(
            "/api/auth/register",
            {
                method: "POST",
                body: JSON.stringify(requestBody)
            },
            false
        );
    }
};

export const accountApi = {
    deleteOrganization(id: number, password: string, confirmation: string): Promise<void> {
        return request(`/api/me/organizations/${id}`, { method: "DELETE", body: JSON.stringify({ password, confirmation }) });
    },
    deleteAccount(password: string, confirmation: string): Promise<void> {
        return request("/api/me", { method: "DELETE", body: JSON.stringify({ password, confirmation }) });
    },
    changePassword(currentPassword: string, newPassword: string): Promise<void> {
        return request("/api/me/password", { method: "POST", body: JSON.stringify({ currentPassword, newPassword }) });
    },
    getCurrent(): Promise<Account> {
        return request<Account>("/api/me");
    }
};

export const productApi = {
    getAttention(storeId: number, page = 0, size = 50): Promise<PageResult<Product>> {
        return request<PageResult<Product>>(`/api/stores/${storeId}/products/attention?page=${page}&size=${Math.min(100, Math.max(1, size))}`);
    },
    getCatalog(storeId: number, options: { page?: number; size?: number; query?: string; stock?: string; category?: string } = {}): Promise<ProductCatalogPage> {
        const params = new URLSearchParams();
        params.set("page", String(options.page ?? 0));
        params.set("size", String(options.size ?? 50));
        if (options.query) params.set("query", options.query);
        if (options.stock && options.stock !== "all") params.set("stock", options.stock);
        if (options.category) params.set("category", options.category);
        return request<ProductCatalogPage>(`/api/stores/${storeId}/products/catalog?${params.toString()}`);
    },
    getCategories(storeId: number, page: number, size = 100): Promise<PageResult<string>> {
        return request<PageResult<string>>(`/api/stores/${storeId}/products/categories?page=${page}&size=${Math.min(100, Math.max(1, size))}`);
    },
    settings(storeId: number, productId: number, body: ProductSettings): Promise<Product> {
        return request(`/api/stores/${storeId}/products/${productId}/settings`, { method: "PATCH", body: JSON.stringify(body) });
    },
    getAll(storeId: number, page = 0, size = 50): Promise<PageResult<Product>> {
        return request<PageResult<Product>>(
            `/api/stores/${storeId}/products?page=${page}&size=${Math.min(100, Math.max(1, size))}`
        );
    },

    getArchived(storeId: number, page = 0, size = 50): Promise<PageResult<Product>> {
        return request<PageResult<Product>>(
            `/api/stores/${storeId}/products/archived?page=${page}&size=${Math.min(100, Math.max(1, size))}`
        );
    },

    getLowStock(storeId: number, page = 0, size = 50): Promise<PageResult<Product>> {
        return request<PageResult<Product>>(
            `/api/stores/${storeId}/products/low-stock?page=${page}&size=${Math.min(100, Math.max(1, size))}`
        );
    },

    create(
        storeId: number,
        requestBody: CreateProductRequest
    ): Promise<Product> {
        return request<Product>(
            `/api/stores/${storeId}/products`,
            {
                method: "POST",
                body: JSON.stringify(requestBody)
            }
        );
    },

    archive(
        storeId: number,
        productId: number
    ): Promise<void> {
        return request<void>(
            `/api/stores/${storeId}/products/${productId}`,
            {
                method: "DELETE"
            }
        );
    },

    restore(
        storeId: number,
        productId: number
    ): Promise<Product> {
        return request<Product>(
            `/api/stores/${storeId}`
                + `/products/${productId}/restore`,
            {
                method: "POST"
            }
        );
    }
};

export const inventoryApi = {
    history(storeId: number, productId: number): Promise<InventoryMovement[]> {
        return request(`/api/stores/${storeId}/products/${productId}/inventory/movements`);
    },
    recordSale(
        storeId: number,
        productId: number,
        requestBody: InventoryChangeRequest
    ): Promise<unknown> {
        return request<unknown>(
            `/api/stores/${storeId}`
                + `/products/${productId}/inventory/sales`,
            {
                method: "POST",
                body: JSON.stringify(requestBody)
            }
        );
    },

    recordRestock(
        storeId: number,
        productId: number,
        requestBody: InventoryChangeRequest
    ): Promise<unknown> {
        return request<unknown>(
            `/api/stores/${storeId}`
                + `/products/${productId}/inventory/restocks`,
            {
                method: "POST",
                body: JSON.stringify(requestBody)
            }
        );
    }
};
export interface CloverConnection {
    salesCoverageStart: string | null;
    salesBackfillTarget: string | null;
    salesBackfillError: string | null;
    connected: boolean;
    merchantId: string | null;
    lastSyncedAt: string | null;
    lastSyncError: string | null;
    issueCount: number;
    issues: { itemId: string | null; name: string | null; barcode: string | null; reason: string; nextStep: string }[];
}

export const cloverApi = {
    disconnect(storeId: number): Promise<void> { return request(`/api/stores/${storeId}/integrations/clover`, { method: "DELETE" }); },
    requestHistory(storeId: number): Promise<void> { return request(`/api/stores/${storeId}/integrations/clover/history`, { method: "POST" }); },
    cancelHistory(storeId: number): Promise<void> { return request(`/api/stores/${storeId}/integrations/clover/history`, { method: "DELETE" }); },
    status(storeId: number): Promise<CloverConnection> {
        return request(`/api/stores/${storeId}/integrations/clover`);
    },
    connect(storeId: number): Promise<{ authorizationUrl: string }> {
        return request(`/api/stores/${storeId}/integrations/clover/connect`, { method: "POST" });
    },
    sync(storeId: number): Promise<unknown> {
        return request(`/api/stores/${storeId}/integrations/clover/sync`, { method: "POST" });
    }
};

export interface ContactInquiry { id: number; name: string; email: string; business: string | null; message: string; createdAt: string; }
export const operationsApi = {
    inquiries(page: number): Promise<{ content: ContactInquiry[]; totalPages: number; number: number }> {
        return request(`/api/operations/inquiries?page=${page}`);
    }
};

export interface SalesInsights {
    storeName: string; location: string; timezone: string; lastSyncedAt: string | null; syncError: string | null;
    from: string; untilExclusive: string; methodology: string; seasonalStatus: string;
    history: { metric?: string; completeMonths: number; sufficientForRecurringPatterns: boolean; status: string; methodology: string;
        months: { month: string; complete: boolean; days: number; orders: number | null; ordersPerDay?: number | null; units?: number | null; unitsPerDay?: number | null }[];
        comparisons: { month: string; previousMonth: string; sufficient: boolean; dailyOrdersChangePercent?: number | null; dailyUnitsChangePercent?: number | null }[];
        recurringPatterns: { calendarMonth: number; direction: string; earlierIndex: number; latestIndex: number }[];
        productComparisons: { unit?: string; productId: number; name: string; month: string; previousMonth: string; units: number | null; previousUnits: number | null; orders: number; previousOrders: number; sufficient: boolean; dailyUnitsChangePercent: number | null }[];
        totalProductComparisons: number; productComparisonsHasMore: boolean;
    };
    summary: { completeDays: number; orders: number; units: number; sufficientForVelocity: boolean;
        topProducts: { productId: number; name: string; units: number | null; unitsPerDay: number | null; estimatedDaysRemaining: number | null; currentStock: number | null; orders: number; unit: string }[];
        totalTopProducts: number; topProductsHasMore: boolean;
        hourlyUnits: number[]; weekdayUnits: number[]; hourlyOrders: number[]; weekdayOrders: number[]; };
}
export const insightsApi = {
    read(storeId: number): Promise<SalesInsights> { return request(`/api/stores/${storeId}/insights`); }
};

export interface StoreSettings {
    id?: number; version?: number; name: string; city: string | null; state: string | null;
    addressLine1?: string | null; addressLine2?: string | null; postalCode?: string | null;
    countryCode: string; timezone: string; currencyCode: string;
}
export const storeApi = {
    read(id: number): Promise<StoreSettings> { return request(`/api/stores/${id}/settings`); },
    update(id: number, data: StoreSettings): Promise<StoreSettings> { return request(`/api/stores/${id}/settings`, { method: "PATCH", body: JSON.stringify(data) }); },
    create(organizationId: number, data: StoreSettings): Promise<StoreSettings> { return request(`/api/organizations/${organizationId}/stores`, { method: "POST", body: JSON.stringify(data) }); }
};

export interface AdviceView {
    configured: boolean; canGenerate: boolean; message: string | null; generatedAt: string | null;
    nextGenerationAt: string | null; model: string | null; error: string | null;
    report: { summary: string; actions: { title: string; rationale: string; nextStep: string; evidenceIds: string[] }[];
        productExperiments: { productIdea: string; hypothesis: string; smallTest: string; measure: string; evidenceIds: string[] }[]; limitations: string[] } | null;
    evidence: Record<string, unknown> | null;
}
export const adviceApi = {
    read(storeId: number): Promise<AdviceView> { return request(`/api/stores/${storeId}/advice`); },
    generate(storeId: number): Promise<AdviceView> { return request(`/api/stores/${storeId}/advice`, { method: "POST" }); }
};

export const recoveryApi = {
    status(): Promise<{ available: boolean }> { return request("/api/auth/recovery/status", {}, false); },
    requestEmail(email: string, purpose: "reset" | "verify"): Promise<{ message: string }> {
        const action = purpose === "reset" ? "password-reset" : "email-verification";
        return request(`/api/auth/${action}/request`, { method: "POST", body: JSON.stringify({ email }) }, false);
    },
    reset(token: string, password: string): Promise<void> {
        return request("/api/auth/password-reset/confirm", { method: "POST", body: JSON.stringify({ token, password }) }, false);
    },
    verify(token: string): Promise<void> {
        return request("/api/auth/email-verification/confirm", { method: "POST", body: JSON.stringify({ token }) }, false);
    }
};

export const restockApi = {
    forecast: (store: number, page = 0) => request<import("./restock").RestockForecast>(`/api/stores/${store}/restock/forecast?page=${page}`),
    saveLeadDays: (store: number, leadDays: number) =>
        request<void>(`/api/stores/${store}/restock/forecast`, { method: "PUT", body: JSON.stringify({ leadDays }) }),
    targets: (store: number, page = 0, size = 50) => request<import("./restock").RestockTargetPage>(`/api/stores/${store}/restock/targets?page=${page}&size=${Math.min(100, Math.max(1, size))}`),
    saveTarget: (store: number, type: "CATEGORY" | "PRODUCT", key: string, target: string | null) =>
        request<void>(`/api/stores/${store}/restock/targets`, { method: "PUT", body: JSON.stringify({ type, key, target }) }),
    invoices: (store: number, page = 0) => request<PageResult<import("./restock").DeliveryInvoice>>(`/api/stores/${store}/restock/invoices?page=${page}&size=50`),
    list: (store: number, page = 0) => request<PageResult<import("./restock").RestockOrder>>(`/api/stores/${store}/restock?page=${page}`),
    save: (store: number, id: string | null, draft: import("./restock").RestockDraft) =>
        request<import("./restock").RestockOrder>(`/api/stores/${store}/restock${id ? "/" + id : ""}`, {
            method: id ? "PUT" : "POST",
            body: JSON.stringify(draft)
        }),
    action: (store: number, id: string, action: "submit" | "approve") =>
        request<void>(`/api/stores/${store}/restock/${id}/${action}`, { method: "POST" }),
    receive: (store: number, id: string) =>
        request<void>(`/api/stores/${store}/restock/${id}/receive`, { method: "POST" }),
    claims: (store: number, id: string, page = 0) =>
        request<PageResult<import("./restock").DamageClaim>>(`/api/stores/${store}/restock/${id}/damage-claims?page=${page}&size=50`),
    fileClaim: (store: number, id: string, body: FormData) =>
        request<void>(`/api/stores/${store}/restock/${id}/damage-claims`, { method: "POST", body })
};
