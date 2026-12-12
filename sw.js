// Vela moved to https://vela-money.github.io/. This replaces the old service worker at this address:
// it removes the saved copy of the old app and reloads open Vela pages, which then show the "moved" page.
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', (event) => {
  event.waitUntil((async () => {
    for (const k of await caches.keys()) await caches.delete(k);
    await self.registration.unregister();
    const open = await self.clients.matchAll({ type: 'window' });
    open.forEach((c) => { try { c.navigate(c.url); } catch (e) { /* closed */ } });
  })());
});
