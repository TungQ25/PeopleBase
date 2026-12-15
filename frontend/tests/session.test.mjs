import assert from "node:assert/strict";
import { beforeEach, test } from "node:test";
import { ApiRequestError, errorMessage, request, setUnauthorizedHandler } from "../src/api/client.ts";
import { authApi } from "../src/api/peoplebase.ts";
import { readSession, removeSession, saveSession, SESSION_KEY } from "../src/api/session.ts";
import { postLoginPath } from "../src/routes/navigation.ts";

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

test("late rejection of the former token cannot log out a new session", () => {
  saveSession(session("old"));
  saveSession(session("current"));
  assert.equal(removeSession("old"), false);
  assert.equal(readSession().accessToken, "current");
  assert.equal(removeSession("current"), true);
  assert.equal(readSession(), null);
});

test("malformed and expired sessions are not restored", () => {
  localStorage.setItem(SESSION_KEY, "{");
  assert.equal(readSession(), null);
  saveSession(session("old", new Date(0).toISOString()));
  assert.equal(readSession(), null);
});

test("post-login redirects reject external, unknown and unauthorized destinations", () => {
  const staff = [{ permission:"employee.view_self", scope:"SELF" }];
  assert.equal(postLoginPath("/profile", staff), "/profile");
  for (const path of ["/accounts", "/accounts/2", "//example.test", "/unknown", "/\\example.test"]) {
    assert.equal(postLoginPath(path, staff), "/dashboard");
  }
  assert.equal(postLoginPath("/accounts/2", [{permission:"account.view",scope:"ORGANIZATION"}]), "/accounts/2");
});
