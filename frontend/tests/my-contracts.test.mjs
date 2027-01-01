import assert from "node:assert/strict";
import { test } from "node:test";
import { myContractDetail, myContracts, personalContractKey, personalStatuses } from "../src/api/contracts.ts";

test("UI-08 loads personal terms with no employee selector, document or cached request", async t => {
  assert.deepEqual([...personalStatuses].sort(), ["ACTIVE", "EXPIRED", "PENDING_EFFECTIVE", "TERMINATED"]);
  const controller = new AbortController();
  const paths = [];
  t.mock.method(globalThis, "fetch", async (url, options) => {
    assert.equal(options.cache, "no-store");
    assert.equal(options.signal, controller.signal);
    assert.equal(options.method ?? "GET", "GET");
    const target = new URL(url);
    paths.push(target.pathname + target.search);
    return Response.json({});
  });
  const code = "HĐ/214";
  const key = personalContractKey(code);
  assert.equal(key, "~" + Buffer.from(code).toString("base64url"));
  await myContracts("", controller.signal);
  await myContracts("type=FIXED_TERM&page=1", controller.signal);
  await myContractDetail(key, controller.signal);
  await myContractDetail("214", controller.signal);
  assert.deepEqual(paths, ["/api/contracts/me", "/api/contracts/me?type=FIXED_TERM&page=1",
    "/api/contracts/me/" + key, "/api/contracts/me/214"]);
});

test("personal detail rejects invalid direct links before fetching and propagates cancellation", async t => {
  const controller = new AbortController();
  const fetch = t.mock.method(globalThis, "fetch", async (_, { signal }) => {
    signal.throwIfAborted();
    return Response.json({});
  });
  for (const key of ["", "0", "-1", "../201", "201?employeeId=5", "201/document", "~%2f"]) {
    await assert.rejects(myContractDetail(key, controller.signal), /Liên kết/);
  }
  assert.equal(fetch.mock.callCount(), 0);
  controller.abort();
  await assert.rejects(myContractDetail("201", controller.signal), { name: "AbortError" });
  await assert.rejects(myContracts("", controller.signal), { name: "AbortError" });
});
