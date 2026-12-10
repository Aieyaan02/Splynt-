export class ApiRequestError extends Error {
    readonly status: number;

    constructor(status: number, message = "Request failed") {
        super(message);
        this.status = status;
    }
}

function workspaceSession(key: string, expiredEvent: string) {
    let revision = 0;
    const getAccessToken = () => sessionStorage.getItem(key);
    function clearAccessToken() {
        revision++;
        sessionStorage.removeItem(key);
    }

    async function response(path: string, init: RequestInit = {}, authenticate = true): Promise<Response> {
        const requestRevision = revision;
        const token = authenticate ? getAccessToken() : null;
        const headers = new Headers(init.headers);
        headers.delete("Authorization");
        if (token) headers.set("Authorization", `Bearer ${token}`);
        if (init.body && !(init.body instanceof FormData) && !headers.has("Content-Type")) {
            headers.set("Content-Type", "application/json");
        }

        const result = await fetch(path, { ...init, credentials: "omit", cache: "no-store", headers });
        if (token && (requestRevision !== revision || token !== getAccessToken())) {
            throw new ApiRequestError(401, "The session has changed. Please try again.");
        }
        if (result.status === 401 && token) {
            clearAccessToken();
            window.dispatchEvent(new Event(expiredEvent));
        }
        if (!result.ok) throw await requestError(path, result);
        return result;
    }

    async function request<T>(path: string, init?: RequestInit): Promise<T> {
        const result = await response(path, init);
        return result.status === 204 ? undefined as T : result.json();
    }

    async function replaceAccessToken<T extends { accessToken: string }>(
        obtain: () => Promise<T>
    ): Promise<T> {
        const requestRevision = ++revision;
        const priorToken = getAccessToken();
        const result = await obtain();
        if (requestRevision !== revision || priorToken !== getAccessToken()) {
            throw new ApiRequestError(401, "The sign-in attempt is no longer active.");
        }
        if (!result.accessToken) throw new ApiRequestError(502, "The sign-in service returned no token.");
        sessionStorage.setItem(key, result.accessToken);
        return result;
    }

    async function login(email: string, password: string) {
        clearAccessToken();
        await replaceAccessToken(async () => {
            const result = await response("/api/auth/login", {
                method: "POST", body: JSON.stringify({ email, password })
            }, false);
            return result.json() as Promise<{ accessToken: string }>;
        });
    }

    return { getAccessToken, clearAccessToken, login, request, response, replaceAccessToken };
}

export const PLATFORM_SESSION_EXPIRED = "platform:expired";
export const WORKER_SESSION_EXPIRED = "fulfillment:expired";
const platformSession = workspaceSession("splynt.platform.accessToken", PLATFORM_SESSION_EXPIRED);
const fulfillmentSession = workspaceSession("splynt.fulfillment.accessToken", WORKER_SESSION_EXPIRED);
export const workerSession = {
    getAccessToken: fulfillmentSession.getAccessToken,
    clearAccessToken: fulfillmentSession.clearAccessToken,
    login: fulfillmentSession.login,
    request: fulfillmentSession.request
};
export const { getAccessToken, clearAccessToken, login, request } = platformSession;

export async function requestPlatformFile(path: string): Promise<Blob> {
    const token = getAccessToken();
    const file = await (await platformSession.response(path)).blob();
    if (token !== getAccessToken()) throw new ApiRequestError(401, "The session has changed. Please sign in again.");
    return file;
}

async function requestError(path: string, response: Response): Promise<ApiRequestError> {
    let message: string | undefined;
    if (path.endsWith("/estimate")) {
        if (response.status === 404 || response.status === 405) {
            message = "Delivery estimates are unavailable. Refresh the order or contact support.";
        }
        if (response.status === 400) message = "Choose an estimated arrival time later than now.";
        if (response.status === 409) message = "Estimates can be changed while shopping or out for delivery.";
    }
    if (response.status === 400 && path.endsWith("/invoice")) {
        const body = await response.json().catch(() => ({}));
        const fields = body?.validationErrors ?? {};
        if (fields.deliveredAt) message = "Choose a delivery time in the past, or leave it blank to use the server time.";
        else if (fields.driverName) message = "Enter the driver’s name.";
        else if (fields.stockingMinutes) message = "Enter stocking minutes as a whole number from 0 to 1440.";
        else if (fields.total) message = "Enter a valid invoice total.";
    }
    return new ApiRequestError(response.status, message);
}
export interface PlatformOverview { organizations:number; activeOrganizations:number; stores:number; activeStores:number; users:number; newOrganizations7Days:number; newUsers7Days:number; storesNeedingAttention:number; checkedAt:string; applicationHealth:string; databaseHealth:string; uptimeSeconds:number; }
export interface PlatformStore { id:number; name:string; organization:string; active:boolean; connectionStatus:string; lastSuccessfulSync:string|null; lastFailedSync:string|null; safeErrorSummary:string|null; lastReceivedProducts:number|null; lastImportedProducts:number|null; activeImportedProducts:number; importIssues:number; attention:string[]; }
export interface PlatformUser { id:number; email:string; name:string; enabled:boolean; moderationStatus:"SUSPENDED"|"BANNED"|null; registeredAt:string; lastLoginAt:string|null; lastActivityAt:string|null; }
export interface PlatformOrganization { id:number; name:string; active:boolean; registeredAt:string; stores:number; members:number; }
export interface PlatformPage<T> {items:T[];page:number;size:number;total:number;hasMore:boolean;}
export const platformApi = {
    access():Promise<{allowed:boolean}> {return request("/api/platform/access");},
    overview():Promise<PlatformOverview> {return request("/api/platform/overview");},
    stores(page:number,attentionOnly:boolean):Promise<PlatformPage<PlatformStore>> {return request(`/api/platform/stores?page=${page}&attentionOnly=${attentionOnly}`);},
    users(page:number):Promise<PlatformPage<PlatformUser>> {return request(`/api/platform/users?page=${page}`);},
    organizations(page:number):Promise<PlatformPage<PlatformOrganization>> {return request(`/api/platform/organizations?page=${page}`);}
};

export const mfaApi = {
 status:()=>request<{enabled:boolean}>("/api/platform/mfa"),
 enroll:()=>request<{secret:string}>("/api/platform/mfa/enroll",{method:"POST"}),
 verify: async (code: string) => {
    const result = await platformSession.replaceAccessToken(() => request<{ accessToken: string; recoveryCodes: string[] }>(
        "/api/platform/mfa/verify", { method: "POST", body: JSON.stringify({ code }) }
    ));
    return result.recoveryCodes;
 }
};
