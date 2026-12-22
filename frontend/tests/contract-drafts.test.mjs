import assert from "node:assert/strict";
import { test } from "node:test";
import { draftEmployees, saveDraft } from "../src/api/contracts.ts";

const terms = { code: "HĐ/a-1", startDate: "2026-01-01", endDate: null, type: "INDEFINITE_TERM", signedDate: null };

test("draft commands only send editable terms and the key for this action", async t => {
  const calls = [];
  t.mock.method(globalThis, "fetch", async (url, { method, body }) => {
    calls.push([new URL(url).pathname, method, JSON.parse(body)]);
    return Response.json({ id: 12, version: 0 });
  });
  const input = { ...terms, code: " HĐ/a-1 ", status: "ACTIVE", employeeId: 101, previousContractId: 77 };
  await saveDraft(input, { employeeId: 9 });
  await saveDraft(input, { id: 12, version: 0 });
  assert.deepEqual(calls, [
    ["/api/contracts", "POST", { ...terms, employeeId: 9 }],
    ["/api/contracts/12", "PATCH", { ...terms, version: 0 }],
  ]);
});

test("selector requests the eligible page for the proposed period without caching", async t => {
  const controller = new AbortController();
  const query = "startDate=2026-01-01&endDate=2026-03-01&page=1&search=A%26B";
  t.mock.method(globalThis, "fetch", async (url, options) => {
    const path = new URL(url);
    assert.equal(path.pathname + path.search, "/api/contracts/draft-employees?" + query);
    assert.equal(options.cache, "no-store");
    assert.equal(options.signal, controller.signal);
    return Response.json({ items: [], total: 0 });
  });
  assert.equal((await draftEmployees(query, controller.signal)).total, 0);
});

test("stale version and uncertain command results never cause automatic resubmission", async t => {
  for (const status of [409, 503, 0]) {
    const fetch = t.mock.method(globalThis, "fetch", async () => {
      if (!status) throw new TypeError();
      return Response.json({}, { status });
    });
    await assert.rejects(saveDraft(terms, { id: 12, version: 0 }), { status });
    assert.equal(fetch.mock.callCount(), 1);
    fetch.mock.restore();
  }
});
