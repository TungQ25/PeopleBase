import assert from "node:assert/strict";
import { test } from "node:test";
import { activateContract, decideContract, finalizeContract, terminateContract } from "../src/api/contracts.ts";

test("activation sends only version, reason and confirmation and never retries an unknown outcome", async t => {
  for (const status of [200, 409, 0]) {
    const fetch = t.mock.method(globalThis, "fetch", async (url, { method, body }) => {
      assert.equal(new URL(url).pathname, "/api/contracts/801/activate");
      assert.equal(method, "POST");
      assert.deepEqual(JSON.parse(body), { version: 0, reason: "Đã đối chiếu", confirmed: true });
      if (!status) throw new TypeError();
      return Response.json({ id: 801, version: 1, status: "ACTIVE" }, { status });
    });
    const result = activateContract(801, 0, "  Đã đối chiếu  ");
    if (status === 200) assert.equal((await result).status, "ACTIVE");
    else await assert.rejects(result, { status });
    assert.equal(fetch.mock.callCount(), 1);
    fetch.mock.restore();
  }
});

test("termination sends the entered last day and evidence without actor, status or automatic retries", async t => {
  for (const status of [200, 409, 0]) {
    const fetch = t.mock.method(globalThis, "fetch", async (url, { method, body }) => {
      assert.equal(new URL(url).pathname, "/api/contracts/202/terminate");
      assert.equal(method, "POST");
      assert.deepEqual(JSON.parse(body), { version: 0, terminationDate: "2026-12-22", confirmed: true, reason: "Thỏa thuận" });
      if (!status) throw new TypeError();
      return Response.json({ id: 202, version: 1 }, { status });
    });
    const result = terminateContract(202, 0, "2026-12-22", "  Thỏa thuận  ");
    if (status === 200) assert.deepEqual(await result, { id: 202, version: 1 });
    else await assert.rejects(result, { status });
    assert.equal(fetch.mock.callCount(), 1);
    fetch.mock.restore();
  }
});

test("return and cancel send only version, trimmed reason and confirmation", async t => {
  const requests = [];
  t.mock.method(globalThis, "fetch", async (url, { method, body }) => {
    requests.push([new URL(url).pathname, method, JSON.parse(body)]);
    return Response.json({ id: 208, version: 1 });
  });
  for (const command of ["return-to-draft", "cancel"]) {
    await decideContract(208, command, 0, "  Sai thời hạn  ");
  }
  const data = { version: 0, reason: "Sai thời hạn", confirmed: true };
  assert.deepEqual(requests, [
    ["/api/contracts/208/return-to-draft", "POST", data],
    ["/api/contracts/208/cancel", "POST", data],
  ]);
});

test("return and cancel do not retry stale versions or lost responses", async t => {
  for (const command of ["return-to-draft", "cancel"]) {
    for (const status of [409, 0]) {
      const fetch = t.mock.method(globalThis, "fetch", async () => {
        if (status === 0) throw new TypeError();
        return Response.json({}, { status });
      });
      await assert.rejects(decideContract(208, command, 1, "Sai thời hạn"), { status });
      assert.equal(fetch.mock.callCount(), 1);
      fetch.mock.restore();
    }
  }
});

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
