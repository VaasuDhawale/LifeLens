import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { fileURLToPath } from "node:url";
import react from "@vitejs/plugin-react";
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createServer } from "vite";

let server;
let App;
let api;

before(async () => {
  server = await createServer({
    root: fileURLToPath(new URL("../", import.meta.url)),
    configFile: false,
    envFile: false,
    plugins: [react()],
    server: { middlewareMode: true, hmr: false, watch: null, ws: false },
  });
  ({ default: App } = await server.ssrLoadModule("/src/App.tsx"));
  api = await server.ssrLoadModule("/src/services/api.ts");
});

after(async () => {
  await server?.close();
});

function installWindow(t) {
  globalThis.window = {
    location: { origin: "http://127.0.0.1:5173" },
    setTimeout,
    clearTimeout,
  };
  t.after(() => delete globalThis.window);
}

test("the React entry point renders the restored dashboard and real search controls", () => {
  const markup = renderToStaticMarkup(createElement(App));
  assert.match(markup, /Everything, in its place/);
  assert.match(markup, /aria-label="Search your files" maxLength="500"/);
  assert.match(markup, /<option value="exact">Exact<\/option>/);
  assert.match(markup, /aria-label="Sort files"/);
  assert.match(markup, /aria-label="Search by image"[^>]+disabled/);
  assert.match(markup, /Connecting/);
});

test("search sends the original Unicode query, mode, threshold and category", async (t) => {
  installWindow(t);
  const request = t.mock.method(globalThis, "fetch", async () => Response.json({
    query: "\u732b",
    results: [],
    count: 0,
  }));

  await api.searchFiles("\u732b", undefined, 0.65, "keyword", 24, ["document"]);

  assert.equal(request.mock.callCount(), 1);
  const [url, init] = request.mock.calls[0].arguments;
  assert.equal(url, "/api/v1/search");
  assert.equal(init.method, "POST");
  assert.deepEqual(JSON.parse(init.body), {
    query: "\u732b",
    threshold: 0.65,
    mode: "keyword",
    limit: 24,
    file_types: ["document"],
  });
});

test("preview and download keep the indexed filename intact in an encoded query", (t) => {
  installWindow(t);
  const path = "P:\\\\New project 2\\\\notes\\\\\u092e\u0930\u093e\u0920\u0940 # &.docx";
  const preview = new URL(api.getPreviewUrl(path));
  const download = new URL(api.getPreviewUrl(path, true));

  assert.equal(preview.origin, "http://127.0.0.1:5173");
  assert.equal(preview.pathname, "/api/v1/files/preview");
  assert.equal(preview.searchParams.get("path"), path);
  assert.equal(preview.searchParams.has("download"), false);
  assert.equal(download.searchParams.get("path"), path);
  assert.equal(download.searchParams.get("download"), "true");
});

test("an HTML response from a misrouted API is reported as an unexpected response", async (t) => {
  installWindow(t);
  t.mock.method(globalThis, "fetch", async () => new Response("<!doctype html>"));

  await assert.rejects(api.getHealth(), {
    name: "ApiError",
    kind: "http",
    message: "The backend returned an unexpected response.",
  });
});
