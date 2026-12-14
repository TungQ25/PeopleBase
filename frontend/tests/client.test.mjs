import test from "node:test";
import assert from "node:assert/strict";
import { request, setUnauthorizedHandler, ApiRequestError } from "../src/api/client.ts";

test("anonymous JSON and multipart bodies preserve their respective headers", async t => {
  const fetch = t.mock.method(globalThis, "fetch", async () => new Response(null, {status:204}));
  for (const body of ["{}", new FormData()]) {
    await request("/api/test", {body, method:"POST", accessToken:null});
    const headers = fetch.mock.calls.at(-1).arguments[1].headers;
    assert.equal(headers.has("Authorization"), false);
    assert.equal(headers.get("Content-Type"), typeof body === "string" ? "application/json" : null);
  }
});

test("accepted responses may include a receipt or no content", async t => {
  const data = [null, '{"id":1}', "<html>"];
  t.mock.method(globalThis, "fetch", async () => new Response(data.shift(), {status:202}));
  assert.equal(await request("/api/test"), undefined);
  assert.deepEqual(await request("/api/test"), {id:1});
  await assert.rejects(request("/api/test"), ApiRequestError);
});

test("field errors, retry interval and rejected token belong to the original request", async t => {
  const tokens = [];
  setUnauthorizedHandler(token => tokens.push(token));
  t.after(() => setUnauthorizedHandler());
  t.mock.method(globalThis, "fetch", async () => Response.json({fieldErrors:{name:"required"}},
    {status:401, headers:{"Retry-After":"12"}}));
  for (const accessToken of [null, "old"]) {
    await assert.rejects(request("/api/test", {accessToken}), e =>
      e.status === 401 && e.retryAfterSeconds === 12 && e.fieldErrors.name === "required");
  }
  assert.deepEqual(tokens, ["old"]);
});

test("cancelled requests are not connectivity failures", async t => {
  const signal = AbortSignal.abort();
  t.mock.method(globalThis, "fetch", async () => { throw signal.reason; });
  await assert.rejects(request("/api/test", {signal}), {name:"AbortError"});
});
