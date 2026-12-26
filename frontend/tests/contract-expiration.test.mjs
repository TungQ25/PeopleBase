import assert from "node:assert/strict";
import { test } from "node:test";
import { expireContract } from "../src/api/contracts.ts";

test("natural Expire sends only version, trimmed basis and confirmation without backdated fields or retries", async t => {
  for (const status of [200, 409, 0]) {
    const fetch = t.mock.method(globalThis, "fetch", async (url, { method, body }) => {
      assert.equal(new URL(url).pathname, "/api/contracts/901/expire");
      assert.equal(method, "POST");
      assert.deepEqual(JSON.parse(body), { version: 0, reason: "Hết hạn tự nhiên", confirmed: true });
      if (!status) throw new TypeError();
      return Response.json({ id: 901, version: 1, status: "EXPIRED" }, { status });
    });
    const result = expireContract(901, 0, "  Hết hạn tự nhiên  ");
    if (status === 200) assert.equal((await result).status, "EXPIRED");
    else await assert.rejects(result, { status });
    assert.equal(fetch.mock.callCount(), 1);
    fetch.mock.restore();
  }
});
