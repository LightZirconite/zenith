import {WebMusic, canvasServices, canvasVideo, playbackPosition, soundRules, spotifyTrackId} from './core.mjs'
import config from './config.js'

// Remote control only. Audio stays in the driver's own player. No secret on the site.
const callback = new URL('./', location.href).href
const session = 'zenith.spotify'
const pending = session + '.pending'
const player = 'me/player'
const scopes = 'user-read-currently-playing user-read-playback-state user-modify-playback-state user-library-read user-library-modify'
const encode = bytes => btoa(String.fromCharCode(...bytes)).replaceAll('+','-').replaceAll('/','_').replace(/=+$/,'')
const random = () => encode(crypto.getRandomValues(new Uint8Array(48)))

async function connect() {
    const verifier = random(), state = random()
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier))
    sessionStorage.setItem(pending, JSON.stringify({state, verifier}))
    const query = new URLSearchParams({response_type:'code',client_id:config.client,scope:scopes,
        redirect_uri:callback,state,code_challenge_method:'S256',code_challenge:encode(new Uint8Array(digest))})
    location.assign('https://accounts.spotify.com/authorize?' + query)
}

const rules = soundRules()
const megabyte = 1024 * 1024
const day = 86400000

// Download a silent Canvas once. Keep only bounded local blobs, never loop over the network.
async function movie(url) {
    const res = await fetch(url,{credentials:'omit',redirect:'error',signal:AbortSignal.timeout(15000)})
    if (!res.ok || Number(res.headers.get('Content-Length')) > 16 * megabyte) {
        await res.body?.cancel()
        throw new Error('Vidéo indisponible')
    }
    const reader = res.body.getReader(), chunks = []
    let size = 0
    while (true) {
        const {done,value} = await reader.read()
        if (done) break
        size += value.byteLength
        if (size > 16 * megabyte) {
            await reader.cancel()
            throw new Error('Vidéo trop grande')
        }
        chunks.push(value)
    }
    return new Blob(chunks,{type:'video/mp4'})
}

function cover(item) {
    const images = (item.album?.images ?? item.images ?? item.show?.images ?? [])
        .filter(image => image.url?.startsWith('https://')).sort((a,b) => (a.width || 0)-(b.width || 0))
    return (images.find(image => image.width >= 200) ?? images.at(-1))?.url
}

export function createMusic(app, render) {
    let account, gate, current, timer, backoff = 0, refreshing, premium = null
    let command = 0, polling, nextRead
    try { account = JSON.parse(localStorage.getItem(session)) } catch { account = null }
    function forget() {
        account = null
        stop()
        localStorage.removeItem(session)
        render()
    }
    async function disconnect() {
        stop()
        // Finish restoring any device before forgetting how to reach it.
        await chain
        forget()
    }
    async function exchange(fields) {
        const owner = account
        const res = await fetch('https://accounts.spotify.com/api/token', {
            method:'POST', body:new URLSearchParams({client_id:config.client,...fields}), signal:AbortSignal.timeout(12000),
        })
        if (!res.ok) {
            if (res.status === 400 && owner === account) forget()
            throw new Error('Connexion Spotify refusée')
        }
        const value = await res.json()
        if (owner !== account || !value.access_token) throw new Error('Connexion annulée')
        account = {access:value.access_token,refresh:value.refresh_token || owner?.refresh,
            expires: Date.now()+1000*(value.expires_in-60)}
        localStorage.setItem(session, JSON.stringify(account))
    }
    async function finish() {
        const query = new URLSearchParams(location.search)
        if (!config.client || !(query.has('code') || query.has('error'))) return
        history.replaceState(null, '', callback)
        const login = JSON.parse(sessionStorage.getItem(pending))
        sessionStorage.removeItem(pending)
        if (!login || login.state !== query.get('state') || !query.has('code')) throw new Error('Connexion annulée')
        await exchange({grant_type:'authorization_code',code:query.get('code'),code_verifier:login.verifier,redirect_uri:callback})
    }
    async function request(path, method = 'GET', retry = true) {
        if (!account || Date.now() < backoff) throw new Error('Lecteur indisponible')
        if (Date.now() >= account.expires) {
            refreshing ??= exchange({grant_type:'refresh_token',refresh_token:account.refresh}).finally(() => { refreshing = null })
            await refreshing
        }
        const owner = account
        const res = await fetch('https://api.spotify.com/v1/'+path,{method,signal:AbortSignal.timeout(8000),
            headers:{Authorization:'Bearer '+owner.access}})
        if (res.status === 401 && account) {
            if (owner === account) owner.expires = 0
            if (retry) return request(path,method,false)
        }
        if (res.status === 429) {
            const seconds = Number(res.headers.get('Retry-After')) || 30
            backoff = Date.now() + 1000*Math.max(1,Math.min(3600,seconds))
        }
        if (!res.ok) {
            const error = new Error('Spotify indisponible')
            error.status = res.status
            if (res.status === 403 && path.startsWith(player+'/')) {
                const body = await res.json().catch(()=>null)
                if (body?.error?.reason === 'PREMIUM_REQUIRED') {
                    premium = false
                    if (current) { current.canControl = false; render() }
                }
            }
            throw error
        }
        return res.status === 204 || method !== 'GET' ? null : res.json()
    }

    const videos = new Map()
    let bytes = 0, pauseMs = 0, pausedUntil = 0
    function evict(id) {
        const entry = videos.get(id)
        if (entry.url) URL.revokeObjectURL(entry.url)
        bytes -= entry.size
        videos.delete(id)
    }
    async function canvas(song) {
        if (!app.settings.spotifyCanvas || !app.fluid.movingVideo || song.canvas !== undefined || song.loading) return
        const id = song.trackId
        const saved = videos.get(id)
        if (saved && Date.now() < saved.until) {
            song.canvas = saved.url
            return
        }
        if (saved) evict(id)
        if (Date.now() < pausedUntil) return
        song.loading = true
        try {
            for (const [i,url] of canvasServices(id).entries()) {
                if (current !== song) return
                try {
                    const res = await fetch(url,{credentials:'omit',signal:AbortSignal.timeout(5000)})
                    const video = canvasVideo(i,id,res.status,await res.text())
                    if (video === null) continue
                    if (current !== song) return
                    const data = video ? await movie(video) : null
                    if (current !== song) return
                    pauseMs = pausedUntil = 0
                    const size = data?.size ?? 0
                    while (bytes + size > 60 * megabyte || videos.size >= 128) evict(videos.keys().next().value)
                    song.canvas = data ? URL.createObjectURL(data) : null
                    videos.set(id,{url:song.canvas,size,until:Date.now()+(data ? 3 : 1)*day})
                    bytes += size
                    render()
                    return
                } catch { /* The other service or the cover remains available. */ }
            }
            pauseMs = Math.min(1800000,Math.max(60000,pauseMs*2))
            pausedUntil = Date.now()+pauseMs
        } finally { song.loading = false }
    }
    function extras(song) {
        if (!song.trackId) return
        if (song.liked == null && !song.readingLike) {
            song.readingLike = true
            request('me/library/contains?uris=spotify:track:'+song.trackId).then(result => {
                if (current === song && typeof result?.[0] === 'boolean') { song.liked = result[0]; render() }
            }).catch(() => { song.liked = null }).finally(() => { song.readingLike = false })
        }
        canvas(song)
    }

    // One poll in flight. A command brings the next read forward, even while a read is pending.
    function schedule(ms) {
        if (!gate) return
        nextRead = Math.max(backoff,Math.min(nextRead,Date.now()+ms))
        if (polling === gate) return
        clearTimeout(timer)
        timer = setTimeout(()=>poll(gate),Math.max(0,nextRead-Date.now()))
    }
    async function poll(owner) {
        const sent = performance.now(), before = command
        polling = owner
        nextRead = Infinity
        let delay = 10000
        try {
            const state = await request(player+'?additional_types=track,episode')
            if (owner !== gate || before !== command) return
            const item = state?.item, playing = state?.is_playing === true
            if (item?.name && owner.visible(playing)) {
                const key = item.uri || item.id || item.name
                if (current?.key !== key) {
                    const uri = item.uri || (item.type === 'track' ? 'spotify:track:'+item.id : null)
                    current = {key,id:item.id,trackId:spotifyTrackId(uri)}
                }
                Object.assign(current, {
                    title:item.name, artist:item.artists?.map(a => a.name).filter(Boolean).join(', ') || item.show?.name || '',
                    cover:cover(item),playing,positionMs:Number.isFinite(state.progress_ms) ? Math.max(0,state.progress_ms) : null,
                    readAt:(sent+performance.now())/2,durationMs:Math.max(0,item.duration_ms || 0),
                    canControl:premium !== false && !state.device?.is_restricted,
                })
                extras(current)
                if (playing) delay = 3000
            } else current = null
            render()
        } catch (error) {
            // A missing connection is not a stopped player. Keep its last good state.
            if (error.status) delay = error.status === 429 ? 0 : 30000
        } finally {
            if (owner === gate) { polling = null; schedule(delay) }
        }
    }
    function start() {
        if (account && config.client && !gate) {
            premium = null
            gate = new WebMusic()
            poll(gate)
        }
    }
    function stop() {
        clearTimeout(timer)
        clearTimeout(roadTimer)
        release()
        gate = current = null
        for (const id of videos.keys()) evict(id)
    }
    function snapshot() {
        if (!current) return null
        const {positionMs,readAt,durationMs,playing} = current
        return {...current,positionMs:positionMs == null ? null :
            playbackPosition(positionMs,readAt,durationMs,performance.now(),playing)}
    }
    function control(action) {
        if (action === 'open') { window.open('https://open.spotify.com/','_blank','noopener'); return true }
        const song = current
        if (!song || !account) return false
        if (action === 'like') {
            if (!song.trackId || song.liked == null || song.saving) return false
            song.saving = true
            song.liked = !song.liked
            render()
            request('me/library?uris=spotify:track:'+song.trackId, song.liked ? 'PUT' : 'DELETE').catch(() => {
                if (song !== current) return
                song.liked = !song.liked
                render()
                app.toast('Spotify n’a pas pu modifier tes favoris.')
            }).finally(()=>{ song.saving = false })
            return true
        }
        if (!song.canControl || !['play','pause','next','previous'].includes(action)) return false
        const version = ++command, was = song.playing
        const toggle = action === 'play' || action === 'pause'
        if (toggle) {
            if (held) { held.manual = true; held.paused = false }
            song.positionMs = snapshot().positionMs
            song.readAt = performance.now()
            song.playing = action === 'play'
            render()
        }
        request(player+'/'+action,toggle ? 'PUT' : 'POST').catch(() => {
            if (song !== current || version !== command) return
            if (toggle) song.playing = was
            render()
            app.toast(premium === false ? 'Spotify réserve les commandes à Premium.' : 'Spotify a refusé la commande. Vérifie ton lecteur.')
        }).finally(()=>{ if (song === current) schedule(600) })
        return true
    }

    // Keep ownership through the last volume step. If another alert interrupts a fade,
    // the same device goes down again, with its original volume still remembered.
    let chain = Promise.resolve(), held, pauseTimer, wake
    function wait(ms) {
        return new Promise(resolve => {
            const timer = setTimeout(finish,ms)
            function finish() { clearTimeout(timer); wake = null; resolve() }
            wake = finish
        })
    }
    const reasons = new Set()
    let roadTimer
    function roadMusic(on,timeoutMs) {
        clearTimeout(roadTimer)
        if (!on || !app.settings.lowerMusic) {
            release('road')
            return
        }
        // lower() checks live playback. The last poll can still show a just-ended pause.
        if (!reasons.has('road')) under(false,'road')
        if (reasons.has('road')) roadTimer = setTimeout(()=>release('road'),timeoutMs)
    }
    const device = id => '?device_id='+encodeURIComponent(id)
    const volume = (id,n) => request(player+'/volume'+device(id)+'&volume_percent='+n,'PUT')
    const playback = (id,action) => request(player+'/'+action+device(id),'PUT')
    function enqueue(job) {
        chain = chain.then(job).catch(() => app.toast('Vérifie la lecture et le volume sur Spotify.'))
    }
    async function active() {
        const state = await request(player), d = state?.device
        return d?.id && d.is_active !== false ? {...d,playing:state.is_playing === true} : null
    }
    async function lower(h) {
        if (!reasons.size || held !== h) return
        const d = h.device ?? await active()
        if (!reasons.size || !d || d.is_restricted || !d.playing || h.manual) return
        h.device = d
        const before = d.volume_percent
        if (!Number.isInteger(before)) return
        const to = h.rules.duck(d.type,before,!!d.supports_volume,d.playing,premium)
        if (to == null || to >= before || h.sent === to) return
        await volume(d.id,to)
        h.sent = to
    }
    function under(allowPause, reason = 'alert') {
        // The flight starts before the first poll, and the return follows stop().
        if (!account || !config.client || premium === false || (!gate && reason !== 'flight')) return
        if (!reasons.size) {
            wake?.()
            held ??= {rules:gate || new WebMusic()}
            const h = held
            h.since = performance.now()
            enqueue(()=>lower(h))
        }
        reasons.add(reason)
        const h = held
        if (!allowPause || !app.settings.pauseMusic || h.manual || h.paused || pauseTimer != null) return
        pauseTimer = setTimeout(()=>enqueue(async () => {
            const d = h.device
            if (held !== h || !reasons.has(reason) || !d || h.paused || h.manual ||
                !h.rules.pause(d.type,d.playing,premium)) return
            await playback(d.id,'pause')
            h.paused = !h.manual
            schedule(600)
        }), Math.max(0,650-(performance.now()-h.since)))
    }
    async function resume(h, activeId) {
        for (let attempt=0; attempt<4 && h.paused && !reasons.has('alert'); attempt++) {
            if (!h.rules.resume(h.device.id,activeId)) { h.paused = false; return }
            try {
                await playback(h.device.id,'play')
            } catch (error) {
                // A just-resumed device can already be playing when the command arrives.
                if (error.status !== 403 || premium === false) {
                    if (attempt === 3 || error.status === 429) throw error
                    await wait(1000)
                    if (h.paused && !reasons.has('alert')) activeId = (await active())?.id ?? null
                    continue
                }
            }
            h.paused = false
            schedule(600)
        }
    }
    async function restore(h, retry = true) {
        if (held !== h || reasons.has('alert')) return
        let deferred = false, failed
        try {
            if (!h.paused && h.sent == null) return
            const d = h.device, now = await active()
            if (reasons.has('alert')) return
            try { await resume(h,now?.id ?? null) } catch (error) { failed = error }
            // Even after a device switch, put the original speaker back, never start it.
            if (!reasons.size && h.sent != null) {
                const at = now?.id === d.id ? now.volume_percent ?? null : null
                for (const step of h.rules.restore(d.volume_percent,h.sent,at)) {
                    if (reasons.size) return
                    await volume(d.id,step)
                    h.sent = step
                    if (!reasons.size && step !== d.volume_percent) await wait(rules.rampStep)
                }
            }
            if (failed) throw failed
        } catch (error) {
            // A rate limit or a failed device read must not strand the speaker at 25%.
            // Re-read before any further changes, including after a partially completed fade.
            if (!retry || !account || reasons.size || premium === false ||
                (failed && failed.status !== 429)) throw error
            deferred = true
            setTimeout(()=>enqueue(()=>restore(h,false)),Math.max(1000,backoff-Date.now()))
        } finally {
            if (!deferred && !reasons.size && held === h) held = null
        }
    }
    function release(reason) {
        if (!held) return
        if (reason == null) reasons.clear()
        else if (!reasons.delete(reason)) return
        if (reasons.has('alert')) return
        clearTimeout(pauseTimer)
        pauseTimer = null
        const h = held
        enqueue(()=>restore(h))
    }
    return {start, stop, finish, control, under, release, roadMusic, get current(){return snapshot()},
        spotify:{available:!!config.client,get connected(){return !!account},connect,disconnect}}
}
