import assert from "node:assert/strict";
import test from "node:test";
import { readBoundedResponseText, ResponseTooLargeError } from "../src/http-utils.mjs";

test("bounded response reader accepts an exact byte limit and preserves UTF-8", async () => {
  const response = new Response("ORIÓN", { headers: { "content-type": "text/plain; charset=utf-8" } });
  assert.equal(await readBoundedResponseText(response, Buffer.byteLength("ORIÓN")), "ORIÓN");
});

test("bounded response reader rejects a declared oversized body before reading", async () => {
  const response = new Response("123456789", { headers: { "content-length": "9" } });
  await assert.rejects(
    readBoundedResponseText(response, 8),
    error => error instanceof ResponseTooLargeError && error.limitBytes === 8
  );
});

test("bounded response reader rejects a streamed oversized body without buffering it all", async () => {
  const response = new Response(new ReadableStream({
    start(controller) {
      controller.enqueue(new TextEncoder().encode("1234"));
      controller.enqueue(new TextEncoder().encode("5678"));
      controller.enqueue(new TextEncoder().encode("9"));
      controller.close();
    }
  }));
  await assert.rejects(
    readBoundedResponseText(response, 8),
    error => error instanceof ResponseTooLargeError
  );
});

test("bounded response reader validates its byte limit", async () => {
  await assert.rejects(readBoundedResponseText(new Response("x"), 0), RangeError);
});
