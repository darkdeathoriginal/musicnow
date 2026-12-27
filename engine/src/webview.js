// Runs the engine inside the app's hidden WebView. `NativeHost` is the Kotlin side
// (EngineHost.kt); the page itself has no network access, everything goes through it.
//
// Part of MusicNow, GPL-3.0-or-later. See the LICENSE and NOTICE files.

import { createEngine } from "./engine.js";

const native = globalThis.NativeHost;
const NULL_BODY_STATUS = new Set([101, 204, 205, 304]);

function toBase64(bytes) {
  if (bytes.toBase64) return bytes.toBase64();
  let binary = "";
  for (let i = 0; i < bytes.length; i += 0x8000) binary += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(binary);
}

// ---- fetch: OkHttp makes the request, the response body is streamed back through /bridge/<id> ----

let nextRequest = 1;
const waiting = new Map();

async function hostFetch(input, init = {}) {
  const request = input instanceof Request ? input : null;
  const url = request ? request.url : String(input);
  const method = init.method || request?.method || "GET";
  const headers = Object.fromEntries(new Headers(init.headers || request?.headers));
  const signal = init.signal || request?.signal;
  let body = init.body ?? null;
  if (body === null && request && !["GET", "HEAD"].includes(method)) body = await request.arrayBuffer();
  const encoded = body === null ? null : toBase64(new Uint8Array(await new Response(body).arrayBuffer()));
  signal?.throwIfAborted();

  const id = nextRequest++;
  const abort = () => {
    native.abortRequest(id);
    waiting.get(id)?.reject(signal.reason);
    waiting.delete(id);
  };
  signal?.addEventListener("abort", abort, { once: true });
  const head = await new Promise((resolve, reject) => {
    waiting.set(id, { resolve, reject });
    native.request(id, url, method, JSON.stringify(headers), encoded);
  });

  let stream = null;
  if (!NULL_BODY_STATUS.has(head.status)) stream = (await fetch(`/bridge/${id}`, { signal })).body;
  const response = new Response(stream, { status: head.status, headers: head.headers });
  Object.defineProperty(response, "url", { value: head.url });
  return response;
}

// ---- files ----

function openSink(name) {
  native.openFile(name);
  return {
    write: (chunk) => native.writeFile(name, toBase64(chunk)),
    close: () => native.closeFile(name),
  };
}

const engine = createEngine({
  fetch: hostFetch,
  openSink,
  removeFile: (name) => native.removeFile(name),
  loadCredentials: () => JSON.parse(native.loadCredentials() || "null"),
  saveCredentials: (credentials) => native.saveCredentials(credentials ? JSON.stringify(credentials) : null),
});

globalThis.MusicNow = {
  async call(id, method, argsJson) {
    try {
      const onEvent = (event) => native.event(id, JSON.stringify(event));
      const args = JSON.parse(argsJson);
      const value = await (method === "download" || method === "login"
        ? engine[method](...args, onEvent)
        : engine[method](...args));
      native.resolve(id, JSON.stringify(value ?? null));
    } catch (err) {
      native.reject(id, String(err?.code || "FAILED"), String(err?.message || err));
    }
  },
  onResponse(id, head) {
    waiting.get(id)?.resolve(head);
    waiting.delete(id);
  },
  onRequestFailed(id, message) {
    waiting.get(id)?.reject(new TypeError(`network: ${message}`));
    waiting.delete(id);
  },
};

native.ready();
