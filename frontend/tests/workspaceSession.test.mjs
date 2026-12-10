import { afterEach, beforeEach, test } from "node:test";
import assert from "node:assert/strict";
import {
    clearAccessToken, getAccessToken, login, mfaApi, platformApi,
    PLATFORM_SESSION_EXPIRED, WORKER_SESSION_EXPIRED, workerSession
} from "../admin/monitoringClient.ts";

let originalFetch;
beforeEach(() => {
    originalFetch = globalThis.fetch;
    const storage = new Map();
    globalThis.sessionStorage = {
        getItem: key => storage.get(key) ?? null,
        setItem: (key, value) => storage.set(key, value),
        removeItem: key => storage.delete(key)
    };
    globalThis.window = new EventTarget();
    globalThis.location = { hash: "#/admin" };
});

afterEach(() => {
    globalThis.fetch = originalFetch;
    delete globalThis.sessionStorage;
    delete globalThis.window;
    delete globalThis.location;
});

const platformLogin = () => login("admin@example.com", "test-password");
const workerLogin = () => workerSession.login("worker@example.com", "test-password");

test("switching workspace routes during MFA keeps each credential in its own scope", async () => {
    globalThis.fetch = async () => Response.json({ accessToken: "worker-session" });
    await workerLogin();
    globalThis.fetch = async () => Response.json({ accessToken: "admin-challenge" });
    await platformLogin();
    let finish;
    globalThis.fetch = (_path, options) => {
        assert.equal(options.headers.get("Authorization"), "Bearer admin-challenge");
        return new Promise(resolve => { finish = resolve; });
    };
    const verification = mfaApi.verify("123456");
    location.hash = "#/worker";
    finish(Response.json({ accessToken: "admin-session", recoveryCodes: [] }));
    await verification;
    assert.equal(workerSession.getAccessToken(), "worker-session");
    assert.equal(getAccessToken(), "admin-session");
    globalThis.fetch = async (_path, options) => Response.json(options.headers.get("Authorization"));
    assert.equal(await workerSession.request("/api/fulfillment/batch"), "Bearer worker-session");
});

test("signing out while MFA completes leaves the admin session cleared", async () => {
    globalThis.fetch = async () => Response.json({ accessToken: "admin-challenge" });
    await platformLogin();
    let finish;
    globalThis.fetch = () => new Promise(resolve => { finish = resolve; });
    const verification = mfaApi.verify("123456");
    clearAccessToken();
    finish(Response.json({ accessToken: "admin-session", recoveryCodes: [] }));
    await assert.rejects(verification, error => error.status === 401);
    assert.equal(getAccessToken(), null);
});

test("expired worker requests leave the active platform session signed in", async () => {
    globalThis.fetch = async () => Response.json({ accessToken: "admin-session" });
    await platformLogin();
    globalThis.fetch = async () => Response.json({ accessToken: "worker-session" });
    await workerLogin();
    let adminExpirations = 0;
    let workerExpirations = 0;
    window.addEventListener(PLATFORM_SESSION_EXPIRED, () => adminExpirations++);
    window.addEventListener(WORKER_SESSION_EXPIRED, () => workerExpirations++);
    globalThis.fetch = async () => new Response(null, { status: 401 });
    await assert.rejects(workerSession.request("/api/fulfillment/batch"), error => error.status === 401);
    assert.equal(getAccessToken(), "admin-session");
    assert.equal(workerSession.getAccessToken(), null);
    assert.equal(adminExpirations, 0);
    assert.equal(workerExpirations, 1);
});

test("a late unauthorized response cannot revoke a newer platform login", async () => {
    globalThis.fetch = async () => Response.json({ accessToken: "old-session" });
    await platformLogin();
    let finish;
    globalThis.fetch = () => new Promise(resolve => { finish = resolve; });
    const earlier = platformApi.access();
    globalThis.fetch = async () => Response.json({ accessToken: "new-session" });
    await platformLogin();
    finish(new Response(null, { status: 401 }));
    await assert.rejects(earlier, error => error.status === 401);
    assert.equal(getAccessToken(), "new-session");
});
