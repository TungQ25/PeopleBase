import assert from "node:assert/strict";
import { test } from "node:test";
import { contractDocument, downloadContractDocument, uploadContractDocument } from "../src/api/contractDocuments.ts";

test("document metadata is an explicit private GET and retains BIGINT revision strings", async t => {
  const controller = new AbortController();
  t.mock.method(globalThis, "fetch", async (url, options) => {
    assert.equal(new URL(url).pathname, "/api/contracts/202/document");
    assert.equal(new URL(url).search, "?metadata=true");
    assert.equal(options.cache, "no-store"); assert.equal(options.signal, controller.signal);
    return Response.json({ current: { revision: "9223372036854775806" }, ready: false });
  });
  assert.equal((await contractDocument(202, controller.signal)).current.revision, "9223372036854775806");
});

test("document upload uses one multipart file with a revision and leaves the boundary to fetch", async t => {
  const file = new File(["%PDF-1.7\n%%EOF"], "contract.pdf", { type: "application/pdf" });
  t.mock.method(globalThis, "fetch", async (url, options) => {
    assert.equal(new URL(url).search, ""); assert.equal(options.method, "PUT");
    assert.equal(options.headers.has("Content-Type"), false);
    assert.deepEqual([...options.body.keys()], ["file", "revision"]);
    assert.equal(options.body.get("revision"), "9223372036854775806");
    assert.equal(await options.body.get("file").text(), await file.text());
    return new Response(null, { status: 204 });
  });
  await uploadContractDocument(202, file, "9223372036854775806");
});

test("upload-only callers send no guessed revision or borrowed file metadata", async t => {
  t.mock.method(globalThis, "fetch", async (_url, options) => {
    assert.deepEqual([...options.body.keys()], ["file"]);
    return new Response(null, { status: 204 });
  });
  await uploadContractDocument(202, new File(["test"], "test.pdf"));
});

test("download requires PDF and never accepts a JSON or HTML error as a document", async t => {
  const controller = new AbortController();
  const fetch = t.mock.method(globalThis, "fetch", async () => new Response("%PDF-1.7", { headers: { "Content-Type": "application/pdf" } }));
  assert.equal((await downloadContractDocument(202, controller.signal)).type, "application/pdf");
  fetch.mock.mockImplementation(async () => Response.json({ current: null }));
  await assert.rejects(downloadContractDocument(202, controller.signal), /PDF/);
  fetch.mock.mockImplementation(async () => Response.json({ message: "Unavailable" }, { status: 503 }));
  await assert.rejects(downloadContractDocument(202, controller.signal), error => error.status === 503);
});
