import assert from "node:assert/strict";
import { after, afterEach, test } from "node:test";
import { ApiRequestError, errorMessage, request, setUnauthorizedHandler } from "../src/api/client.ts";
import { authApi } from "../src/api/peoplebase.ts";
import { readSession, removeSession, saveSession } from "../src/api/session.ts";

const storageDescriptor = Object.getOwnPropertyDescriptor(globalThis, "localStorage");
const storage = new Map();
Object.defineProperty(globalThis, "localStorage", {
  configurable: true,
  value: {
    getItem: (key) => storage.get(key) ?? null,
    setItem: (key, value) => storage.set(key, value),
    removeItem: (key) => storage.delete(key),
  },
});

afterEach(() => {
  storage.clear();
  setUnauthorizedHandler(undefined);
});

after(() => {
  if (storageDescriptor) Object.defineProperty(globalThis, "localStorage", storageDescriptor);
  else delete globalThis.localStorage;
});

function session(accessToken, expiresAt = new Date(Date.now() + 60_000).toISOString()) {
  return { accessToken, expiresAt, account: { accountId: 88 } };
}

test("authentication throttle and unavailable responses preserve the existing session", async (context) => {
  saveSession(session("existing"));
  setUnauthorizedHandler(removeSession);
  let responseStatus = 429;
  context.mock.method(globalThis, "fetch", async () => new Response(null, {
    status: responseStatus,
    headers: { "Retry-After": "900" },
  }));
  await assert.rejects(request("/api/accounts/88/reset-password", { method: "POST" }), (error) => {
    assert.equal(error.status, 429);
    assert.equal(error.retryAfterSeconds, 900);
    assert.match(errorMessage(error), /Thử lại sau 900 giây/);
    return true;
  });
  responseStatus = 503;
  await assert.rejects(request("/api/accounts/88/reset-password", { method: "POST" }), { status: 503 });
  assert.equal(readSession().accessToken, "existing");
});

test("invalid Retry-After metadata is ignored and generic Forgot 202 remains empty", async (context) => {
  let retryAfter = "1.5";
  context.mock.method(globalThis, "fetch", async () => new Response(null, {
    status: 429, headers: { "Retry-After": retryAfter },
  }));
  for (const value of ["1.5", "-1", "0", "9007199254740992", "Wed, 01 Jan 2030 00:00:00 GMT"]) {
    retryAfter = value;
    await assert.rejects(request("/api/auth/login", { accessToken: null }), (error) => {
      assert.equal(error.retryAfterSeconds, undefined);
      return true;
    });
  }
  context.mock.method(globalThis, "fetch", async () => new Response(null, { status: 202 }));
  assert.equal(await authApi.requestReset("unknown@peoplebase.test"), undefined);
});

test("a delayed unauthorized response cannot remove a newer session", async (context) => {
  saveSession(session("previous"));
  setUnauthorizedHandler(removeSession);
  let finishRequest;
  context.mock.method(globalThis, "fetch", (_url, { headers }) => {
    assert.equal(headers.get("Authorization"), "Bearer previous");
    return new Promise((resolve) => { finishRequest = resolve; });
  });

  const pending = request("/api/employees");
  saveSession(session("replacement"));
  finishRequest(new Response(null, { status: 401 }));

  await assert.rejects(pending, (error) => error instanceof ApiRequestError && error.status === 401);
  assert.equal(readSession().accessToken, "replacement");
});

test("a current unauthorized request removes its session and an expired session is never sent", async (context) => {
  const tokens = [];
  context.mock.method(globalThis, "fetch", async (_url, { headers }) => {
    tokens.push(headers.get("Authorization"));
    return new Response(null, { status: 401 });
  });
  saveSession(session("current"));
  setUnauthorizedHandler(removeSession);
  await assert.rejects(request("/api/accounts"), { status: 401 });
  assert.equal(readSession(), null);

  saveSession(session("expired", new Date(Date.now() - 1_000).toISOString()));
  assert.equal(readSession(), null);
  await assert.rejects(request("/api/accounts"), { status: 401 });
  assert.deepEqual(tokens, ["Bearer current", null]);
  assert.equal(removeSession("expired"), true);

  saveSession(session("bad-format", "invalid-date"));
  assert.equal(readSession(), null);
});

test("public authentication calls never attach an existing bearer token", async (context) => {
  saveSession(session("current"));
  setUnauthorizedHandler(removeSession);
  const calls = [];
  context.mock.method(globalThis, "fetch", async (url, { headers }) => {
    calls.push([new URL(url).pathname, headers.get("Authorization")]);
    return new Response(null, { status: 401 });
  });

  await assert.rejects(authApi.login("fixture", "fixture password"), { status: 401 });
  await assert.rejects(authApi.requestReset("fixture"), { status: 401 });
  await assert.rejects(authApi.resetPassword("fixture-reset", "fixture password"), { status: 401 });
  await assert.rejects(authApi.activate("fixture-activation", "fixture password"), { status: 401 });

  assert.deepEqual(calls, [
    ["/api/auth/login", null],
    ["/api/auth/password/reset/request", null],
    ["/api/auth/password/reset", null],
    ["/api/auth/activate", null],
  ]);
  assert.equal(readSession().accessToken, "current");
});

test("change password uses the M01 endpoint, preserves spaces and keeps a valid session on input error", async (context) => {
  saveSession(session("current"));
  setUnauthorizedHandler(removeSession);
  context.mock.method(globalThis, "fetch", async (url, options) => {
    assert.equal(new URL(url).pathname, "/api/auth/change-password");
    assert.equal(options.method, "POST");
    assert.equal(options.headers.get("Authorization"), "Bearer current");
    assert.deepEqual(JSON.parse(options.body), { currentPassword: " old password ", password: " new password " });
    return Response.json({ message: "Current password is incorrect." }, { status: 400 });
  });
  await assert.rejects(authApi.changePassword("current", " old password ", " new password "), { status: 400 });
  assert.equal(readSession().accessToken, "current");
});
