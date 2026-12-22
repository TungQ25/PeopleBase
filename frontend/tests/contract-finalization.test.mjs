import assert from "node:assert/strict";
import { test } from "node:test";
import { finalizeContract } from "../src/api/contracts.ts";

test("finalize sends only the expected version, including zero, and returns the server decision", async t => {
  const receipt = { id: 301, version: 1, status: "ACTIVE" };
  t.mock.method(globalThis, "fetch", async (url, { method, body }) => {
    assert.equal(new URL(url).pathname, "/api/contracts/301/finalize");
    assert.equal(method, "POST");
    assert.deepEqual(JSON.parse(body), { version: 0 });
    return Response.json(receipt);
  });
  assert.deepEqual(await finalizeContract(301, 0), receipt);
});

test("finalize never retries conflicts, timeouts or unknown outcomes", async t => {
  for (const status of [409, 408, 503, 0]) {
    const fetch = t.mock.method(globalThis, "fetch", async () => {
      if (!status) throw new TypeError();
      return Response.json({}, { status });
    });
    await assert.rejects(finalizeContract(301, 3), { status });
    assert.equal(fetch.mock.callCount(), 1);
    fetch.mock.restore();
  }
});
