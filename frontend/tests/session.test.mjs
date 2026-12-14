import assert from "node:assert/strict";
import { beforeEach, test } from "node:test";
import { ApiRequestError, request, setUnauthorizedHandler } from "../src/api/client.ts";
import { authApi } from "../src/api/peoplebase.ts";
import { readSession, removeSession, saveSession } from "../src/api/session.ts";

const now = Date.parse("2026-12-14T00:00:00Z");

beforeEach((context) => {
  const previous = Object.getOwnPropertyDescriptor(globalThis, "localStorage");
  const storage = new Map();
  context.mock.method(Date, "now", () => now);
  Object.defineProperty(globalThis, "localStorage", {
    configurable: true,
    value: {
      getItem: (key) => storage.get(key) ?? null,
      setItem: (key, value) => storage.set(key, value),
      removeItem: (key) => storage.delete(key),
    },
  });
  setUnauthorizedHandler(removeSession);
  context.after(() => {
    setUnauthorizedHandler(undefined);
    if (previous) Object.defineProperty(globalThis, "localStorage", previous);
    else delete globalThis.localStorage;
  });
});

function session(accessToken, expiresAt = new Date(now + 60_000).toISOString()) {
  return { accessToken, expiresAt, account: { accountId: 88 } };
}

test("a delayed 401 cannot remove the replacement session", async (context) => {
  saveSession(session("previous"));
  const response = Promise.withResolvers();
  const fetch = context.mock.method(globalThis, "fetch", () => response.promise);

  const pending = request("/api/employees");
  saveSession(session("replacement"));
  response.resolve(new Response(null, { status: 401 }));

  await assert.rejects(pending, (error) => error instanceof ApiRequestError && error.status === 401);
  assert.equal(fetch.mock.calls[0].arguments[1].headers.get("Authorization"), "Bearer previous");
  assert.equal(readSession().accessToken, "replacement");
});

test("a 401 clears the matching session", async (context) => {
  saveSession(session("current"));
  const fetch = context.mock.method(globalThis, "fetch", async () => new Response(null, { status: 401 }));

  await assert.rejects(request("/api/accounts"), { status: 401 });

  assert.equal(fetch.mock.calls[0].arguments[1].headers.get("Authorization"), "Bearer current");
  assert.equal(readSession(), null);
});

test("an expired session is never sent or cleared by an anonymous 401", async (context) => {
  saveSession(session("expired", new Date(now - 1_000).toISOString()));
  const fetch = context.mock.method(globalThis, "fetch", async () => new Response(null, { status: 401 }));

  assert.equal(readSession(), null);
  await assert.rejects(request("/api/accounts"), { status: 401 });

  assert.equal(fetch.mock.calls[0].arguments[1].headers.get("Authorization"), null);
  assert.equal(removeSession("expired"), true);
});

test("a malformed expiry invalidates the session", () => {
  saveSession(session("bad-format", "invalid-date"));

  assert.equal(readSession(), null);
});

test("public authentication calls never attach an existing bearer token", async (context) => {
  saveSession(session("current"));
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

test("change password preserves spaces and the current session on input error", async (context) => {
  saveSession(session("current"));
  const fetch = context.mock.method(globalThis, "fetch", async () =>
    Response.json({ message: "Current password is incorrect." }, { status: 400 }));

  await assert.rejects(authApi.changePassword("current", " old password ", " new password "), { status: 400 });

  const [url, options] = fetch.mock.calls[0].arguments;
  assert.equal(new URL(url).pathname, "/api/auth/change-password");
  assert.equal(options.method, "POST");
  assert.equal(options.headers.get("Authorization"), "Bearer current");
  assert.deepEqual(JSON.parse(options.body), { currentPassword: " old password ", password: " new password " });
  assert.equal(readSession().accessToken, "current");
});
