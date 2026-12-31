// The packager hashes every shell asset, including this script. An update waits until
// the last old client closes, or home applies it outside a drive.
const version = 'zenith-shell-__HASH__'
const files = __FILES__
const root = new URL('./',self.location.href)
const assets = new Set(files.map(path => new URL(path,root).href))
self.addEventListener('install', event => {
    event.waitUntil(caches.open(version).then(cache => cache.addAll(files.map(path =>
        new Request(new URL(path,root),{cache:'reload'})))))
})
self.addEventListener('activate',event => {
    event.waitUntil((async () => {
        for (const key of await caches.keys()) {
            if (key.startsWith('zenith-shell-') && key !== version) await caches.delete(key)
        }
        await self.clients.claim()
    })())
})
self.addEventListener('message',event => {
    if (event.data === 'apply') event.waitUntil(self.skipWaiting())
    if (event.data === 'applyIfAlone') event.waitUntil((async () => {
        // A second tab may be driving, including one running an older shell.
        const windows = await self.clients.matchAll({type:'window',includeUncontrolled:true})
        if (windows.some(w => w.id !== event.source.id && w.url.startsWith(root.href))) {
            event.source.postMessage({type:'otherWindow'})
        } else await self.skipWaiting()
    })())
})
self.addEventListener('fetch',event => {
    const url = new URL(event.request.url)
    if (event.request.method !== 'GET' || url.origin !== root.origin) return
    const target = url.pathname === root.pathname ? new URL('index.html',root).href : url.href
    if (assets.has(target)) event.respondWith(caches.open(version).then(async cache =>
        await cache.match(target) || fetch(event.request)))
})
self.addEventListener('notificationclick',event => {
    event.notification.close()
    event.waitUntil(self.clients.matchAll({type:'window'}).then(clients => {
        const data = event.notification.data
        if (event.action === 'ignore' && data?.id && data.recording) {
            for (const client of clients) client.postMessage({type:'ignore',id:data.id,recording:data.recording})
        }
        return clients[0]?.focus() || self.clients.openWindow(root.href)
    }))
})
