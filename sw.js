/* ASI Install Calendar — app shell cache. Data always comes live from monday; only the app files are cached. */
const CACHE = "asi-cal-shell-v22";
const SHELL = ["./", "./index.html", "./pdf.min.js", "./pdf.worker.min.js", "./msal-browser.min.js", "./icon-192.png", "./manifest.webmanifest"];
self.addEventListener("install", e => { e.waitUntil(caches.open(CACHE).then(c => c.addAll(SHELL)).then(() => self.skipWaiting())); });
self.addEventListener("activate", e => { e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k !== CACHE).map(k => caches.delete(k)))).then(() => self.clients.claim())); });
self.addEventListener("fetch", e => {
  const u = new URL(e.request.url);
  if (e.request.method !== "GET" || u.origin !== location.origin) return;        // monday / Microsoft calls go straight to the network
  // network first so new builds show up right away; cached copy when offline
  e.respondWith(fetch(e.request).then(r => { const c = r.clone(); caches.open(CACHE).then(k => k.put(e.request, c)); return r; })
    .catch(() => caches.match(e.request, { ignoreSearch: true })));
});
