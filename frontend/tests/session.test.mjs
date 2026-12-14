import test from "node:test";
import assert from "node:assert/strict";
import { readSession, removeSession, saveSession, SESSION_KEY } from "../src/api/session.ts";
import { postLoginPath } from "../src/routes/navigation.ts";

function storage(t) {
  const original = Object.getOwnPropertyDescriptor(globalThis, "localStorage");
  const values = new Map();
  Object.defineProperty(globalThis, "localStorage", { configurable: true, value: {
    setItem: (key, value) => values.set(key, value),
    getItem: key => values.get(key) ?? null,
    removeItem: key => values.delete(key),
  }});
  t.after(() => {
    if (original) Object.defineProperty(globalThis, "localStorage", original);
    else delete globalThis.localStorage;
  });
}

test("late rejection of the former token cannot log out a new session", t => {
  storage(t);
  const session = {account:{}, expiresAt:new Date(Date.now()+60000).toISOString()};
  saveSession({...session, accessToken:"old"});
  saveSession({...session, accessToken:"current"});
  assert.equal(removeSession("old"), false);
  assert.equal(readSession().accessToken, "current");
  assert.equal(removeSession("current"), true);
  assert.equal(readSession(), null);
});

test("malformed and expired sessions are not restored", t => {
  storage(t);
  localStorage.setItem(SESSION_KEY, "{");
  assert.equal(readSession(), null);
  saveSession({account:{}, accessToken:"old", expiresAt:new Date(0).toISOString()});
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
