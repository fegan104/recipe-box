// Keeps a copy of the app's own files so the page opens at once, even while
// the server is asleep or the device is offline. The recipes themselves live
// in the app's local database; this only covers the page, scripts and Wasm.
//
// - Files with a content hash in the name (the .wasm files) never change, so
//   they come straight from the copy.
// - Everything else (index.html, the scripts, fonts) also comes from the copy,
//   and is re-checked with the server in the background. After a deploy, the
//   first visit shows the old version and fetches the new one; the next visit
//   shows it.
// - The API is never stored here.

const CACHE = "recipe-box-app";
const hashedFile = /(^|\/)[0-9a-f]{16,}\.\w+$/;

self.addEventListener("install", () => self.skipWaiting());
self.addEventListener("activate", (event) => event.waitUntil(self.clients.claim()));

self.addEventListener("fetch", (event) => {
  const request = event.request;
  const url = new URL(request.url);
  if (request.method !== "GET" || url.origin !== self.location.origin || !isAppFile(request, url)) return;
  event.respondWith(hashedFile.test(url.pathname) ? fromCopy(request) : fromCopyThenRefresh(event, request));
});

/** The page and its files, as opposed to API calls. */
function isAppFile(request, url) {
  return request.mode === "navigate" ||
    url.pathname.startsWith("/composeResources/") ||
    /\.(js|wasm|css|svg|html|png|webmanifest)$/.test(url.pathname);
}

async function fromCopy(request) {
  const cache = await caches.open(CACHE);
  const copy = await cache.match(request);
  if (copy) return copy;
  const response = await fetch(request);
  if (response.ok) await cache.put(request, response.clone());
  return response;
}

async function fromCopyThenRefresh(event, request) {
  const cache = await caches.open(CACHE);
  // "no-cache" asks the server (a cheap 304 when unchanged) instead of
  // trusting the browser's own HTTP cache, which may hold an older copy.
  const fresh = fetch(request, { cache: "no-cache" });
  const keep = (response) => {
    if (response.ok) event.waitUntil(store(cache, request, response.clone()).catch(() => {}));
    return response;
  };
  const copy = await cache.match(request);
  if (copy) {
    event.waitUntil(fresh.then(keep).catch(() => {}));
    return copy;
  }
  return keep(await fresh);
}

/**
 * Stores a fresh file. A script is stored only once the hashed files it names
 * are, so the copy never has a new script without its Wasm. Then hashed files
 * from old builds, which no stored script names any more, are deleted.
 */
async function store(cache, request, response) {
  if (!request.url.endsWith(".js")) return cache.put(request, response);
  const text = await response.clone().text();
  const needed = text.match(/[0-9a-f]{16,}\.wasm/g) ?? [];
  await Promise.all(needed.map((name) => fromCopy(new Request(new URL(name, request.url)))));
  await cache.put(request, response);

  const requests = await cache.keys();
  const scripts = requests.filter((r) => r.url.endsWith(".js"));
  const inUse = (await Promise.all(scripts.map((r) => cache.match(r).then((res) => res.text())))).join("\n");
  for (const r of requests) {
    const name = new URL(r.url).pathname.split("/").pop();
    if (hashedFile.test(name) && !inUse.includes(name)) await cache.delete(r);
  }
}
