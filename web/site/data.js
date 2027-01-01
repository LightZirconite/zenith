import {maintenance, outdated} from './core.mjs'

// A separate cache for data survives application upgrades. Only public, fixed file names
// are requested. The original release URLs are not readable cross-origin by a browser.
const day = 86400000
const base = new URL('./data/', import.meta.url)
const url = name => new URL(name, base).href
const storage = self.caches?.open('zenith-data-v1').catch(() => null)
const age = entry => Date.now() - Number(entry.headers.get('x-downloaded') || 0)

async function get(name, signal) {
    const response = await fetch(url(name), {cache:'no-store', signal})
    if (!response.ok) throw new Error('Données indisponibles (' + response.status + ')')
    const blob = await response.blob()
    return new Response(blob, {headers:{'x-downloaded':Date.now(), 'x-bytes':blob.size}})
}

async function unpack(entry) {
    const blob = await entry.blob()
    const bytes = new Uint8Array(await blob.slice(0, 2).arrayBuffer())
    if (bytes[0] !== 31 || bytes[1] !== 139) return blob // already decoded by HTTP
    return new Response(blob.stream().pipeThrough(new DecompressionStream('gzip'))).blob()
}

async function keep(cache, name, entry) {
    try { await cache?.put(url(name), entry) }
    catch { postMessage({type:'warning', message:'Espace insuffisant pour garder les données hors connexion.'}) }
}

export function sources(data, changed, report, roadsReady) {
    let manifest, loaded = false, foreign = false, updating, abroad, retry = false
    let retryAbroadAt = null
    const applied = new Map()
    async function read(name, maxAge, apply, force = false) {
        const cache = await storage
        const local = await cache?.match(url(name)).catch(() => null)
        let usable = applied.has(name)
        if (local) {
            try {
                const stamp = local.headers.get('x-downloaded')
                if (stamp !== applied.get(name)) {
                    await apply(local.clone())
                    applied.set(name, stamp)
                }
                usable = true
                if (!force && age(local) >= 0 && age(local) < maxAge) return true
            } catch { await cache.delete(url(name)) }
        }
        try {
            const fresh = await get(name, AbortSignal.timeout(60000))
            await apply(fresh.clone())
            applied.set(name, fresh.headers.get('x-downloaded'))
            await keep(cache, name, fresh)
            return true
        } catch (error) {
            if (!usable) throw error
            report('Hors connexion · dernière copie conservée')
            return false
        }
    }

    async function radars(away, force) {
        const name = away ? 'radars_abroad.json.gz' : 'radars.json.gz'
        return read(name, away ? 7*day : day/6, async response => {
            const result = data.radars(await (await unpack(response)).text(), away)
            changed(result)
        }, force)
    }
    function loadAbroad(force) {
        foreign = true
        if (!force && retryAbroadAt !== null && Date.now() < retryAbroadAt) return
        abroad ??= radars(true,force).then(fresh => {
            // A stale but usable copy can wait ten minutes, even if the home list needs a retry.
            retryAbroadAt = fresh ? null : Date.now() + 600000
        }).catch(() => {
            retryAbroadAt = 0 // No usable copy. Try again on the next one-minute tick.
            report('Radars étrangers indisponibles')
        }).finally(() => { abroad = null })
        return abroad
    }
    function refresh(force) {
        if (updating) return updating
        updating = Promise.all([
            read('manifest.json', day/24, async response => {
                const value = await response.json()
                if (!value.tiles || !Object.keys(value.tiles).length) throw new Error('Liste des routes vide')
                manifest = value.tiles
            }, force).catch(() => report('Liste des routes indisponible',true)),
            radars(false, force).catch(() => report('Impossible de charger les radars.')),
            foreign && loadAbroad(force),
        ]).then(([roads, home]) => { retry = !roads || !home }).finally(() => { updating = null })
        return updating
    }

    let current, pending, busy = false, controller = new AbortController()
    const inMemory = new Set(), retries = new Map()
    async function tile(cache, name, load, signal, localOnly = false) {
        const expected = manifest?.[name] ?? null
        if (!localOnly && (manifest && expected === null || (retries.get(name) || 0) > Date.now())) return
        const local = await cache?.match(url(name)).catch(() => null)
        const size = local && Number(local.headers.get('x-bytes'))
        async function open(entry) {
            const start = performance.now()
            const blob = await unpack(entry)
            if (signal.aborted || !current?.near.includes(name)) return
            const reader = new FileReaderSync(), decoder = new TextDecoder()
            let offset = 0
            data.tile(name, () => {
                const end = Math.min(blob.size, offset + 65536)
                const chunk = reader.readAsArrayBuffer(blob.slice(offset, end))
                offset = end
                return decoder.decode(chunk, {stream:end < blob.size})
            })
            inMemory.add(name)
            roadsReady()
            postMessage({type:'read', ms:performance.now()-start})
        }
        if (load && local && !inMemory.has(name)) {
            try { await open(local.clone()) }
            catch { await cache.delete(url(name)) }
        }
        if (localOnly || local && (!load || inMemory.has(name)) && !outdated(size, expected, age(local))) return
        if (signal.aborted) return
        const timeout = AbortSignal.timeout(120000)
        const fresh = await get(name, AbortSignal.any ? AbortSignal.any([signal, timeout]) : timeout)
        if (signal.aborted) return
        if (expected !== null && Number(fresh.headers.get('x-bytes')) !== expected) throw new Error('Taille de tuile incorrecte')
        if (load) await open(fresh.clone())
        await keep(cache, name, fresh)
    }
    async function updateUsage(cache, names) {
        if (!cache) return
        const usage = await cache.match(url('usage'))
        const record = usage ? await usage.json() : {}
        const {remove, kept, changed} = maintenance(record, names, Date.now())
        if (!changed) return
        await Promise.all(remove.map(name => cache.delete(url(name))))
        await cache.put(url('usage'), new Response(JSON.stringify(kept)))
    }
    async function drain() {
        busy = true
        try {
            const cache = await storage
            while (pending) {
                const signal = controller.signal
                const region = pending
                pending = null
                // A slow connection at the border must not delay a cached road in the next tile.
                for (const name of new Set([region.here, ...region.near])) {
                    if (signal.aborted) break
                    if (!inMemory.has(name)) await tile(cache,name,true,signal,true)
                }
                if (signal.aborted) continue
                if (!foreign && manifest && !manifest[region.here]) loadAbroad(false)
                const names = [...new Set([region.here, ...region.near, ...region.ahead])].filter(name => !manifest || manifest[name])
                await updateUsage(cache, names).catch(() => report('Le stockage des routes est indisponible.'))
                for (const name of names) {
                    if (signal.aborted || pending && pending.here !== region.here) break
                    try { await tile(cache, name, region.near.includes(name), signal) }
                    catch {
                        if (signal.aborted) break
                        retries.set(name, Date.now()+60000)
                        if (region.near.includes(name)) report('Certaines routes sont indisponibles.',true)
                    }
                }
            }
        } finally { busy = false }
    }
    let next = 0
    function around(lat, lon, heading) {
        const region = data.around(lat, lon, heading)
        for (const key of inMemory) if (!region.keep.includes(key)) inMemory.delete(key)
        if (loaded && Date.now() < next && current.here === region.here) return
        loaded = true
        next = Date.now()+15000
        current = pending = region
        if (!busy) drain().catch(() => report('La carte locale est indisponible.',true))
    }
    function stop() {
        controller.abort()
        controller = new AbortController()
        loaded = false
        foreign = false
        retryAbroadAt = null
        current = pending = null
        retries.clear()
        inMemory.clear()
        data.clearRoads()
    }
    return {refresh, around, stop, get retry() {
        return retry || (foreign && retryAbroadAt !== null && Date.now() >= retryAbroadAt)
    }}
}
