import assert from "node:assert/strict";
import { test } from "node:test";
import { contractHistory } from "../src/api/contracts.ts";
import { changedTerms, eventTime, evidenceLabels } from "../src/pages/contractHistory.ts";

test("contract history uses a read-only request and preserves a BIGINT cursor without rounding", async t => {
  const controller = new AbortController();
  const fetch = t.mock.method(globalThis, "fetch", async (url, options) => {
    const target = new URL(url);
    assert.equal(target.pathname, "/api/contracts/202/history");
    assert.equal(target.searchParams.get("before"), "9223372036854775806");
    assert.equal(target.searchParams.get("size"), "20");
    assert.equal(options.method, undefined);
    assert.equal(options.body, undefined);
    assert.equal(options.cache, "no-store");
    assert.equal(options.signal, controller.signal);
    return Response.json({ items: [], nextCursor: null, warnings: ["MISSING_ORIGIN"] });
  });
  const result = await contractHistory("202/9223372036854775806", controller.signal);
  assert.deepEqual(result.warnings, ["MISSING_ORIGIN"]);
  assert.equal(fetch.mock.callCount(), 1);
});

test("history keeps recorded time to seconds in UTC and distinguishes it from effective dates", () => {
  assert.match(eventTime("2026-12-24T00:01:02Z"), /00:01:02/);
  assert.match(eventTime("2026-12-24T07:01:02+07:00"), /00:01:02/);
  assert.deepEqual(changedTerms({ before: { status: "PENDING_EFFECTIVE", startDate: "2026-12-20" },
    after: { status: "ACTIVE", startDate: "2026-12-20" } }), ["status"]);
});

test("legacy history does not fill missing snapshots and explains absent or ambiguous reasons", () => {
  assert.deepEqual(changedTerms({ before: null, after: null }), []);
  assert.match(evidenceLabels.MISSING_ORIGIN, /Chưa/);
  assert.match(evidenceLabels.INVALID_REASON, /Không xác minh/);
  assert.match(evidenceLabels.SNAPSHOT_GAP, /chưa khớp/);
});
