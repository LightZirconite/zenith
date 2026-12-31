import {sign, showLimit, weatherFor} from './drive.js'

// Share the drive screen's decoded, muted Canvas. A second player would download
// the same clip twice and could keep playing after the drive or the song ends.
function backdrop(doc, signal) {
    const source = document.querySelector('.d-backdrop video')
    const art = document.querySelector('.d-backdrop img')
    const scene = doc.querySelector('#scenery')
    const cover = doc.querySelector('#cover')
    const movie = doc.querySelector('#movie')
    const ctx = movie.getContext('2d')
    const reduced = matchMedia('(prefers-reduced-motion: reduce)')
    let frame, clip, image, playing, level, last = -Infinity

    function blend() {
        scene.classList.toggle('blended', !cover.hidden || !movie.hidden)
    }
    function drawCover() {
        if (!image || art?.getAttribute('src') !== image || !art.complete || !art.naturalWidth) return
        // PipGlow: downsample once, then let the compositor stretch the colours.
        cover.getContext('2d').drawImage(art, 0, 0, 12, 12)
        cover.hidden = false
        blend()
    }
    function drawFrame(now) {
        frame = null
        if (!clip || document.hidden || doc.hidden || !source.muted || source.getAttribute('src') !== clip) return
        if (playing && !source.paused) frame = source.requestVideoFrameCallback(drawFrame)
        if (source.readyState < 2 || !source.videoWidth || now - last < (level === 'full' ? 39 : 80)) return
        last = now
        // Keep the whole frame centred, even if the driver resizes the window.
        const {innerWidth, innerHeight} = doc.defaultView
        const scale = Math.min(1, 640 / Math.max(innerWidth, innerHeight))
        const w = Math.round(innerWidth * scale), h = Math.round(innerHeight * scale)
        if (movie.width !== w || movie.height !== h) {
            movie.width = w
            movie.height = h
        }
        const fit = Math.max(w / source.videoWidth, h / source.videoHeight)
        const width = source.videoWidth * fit, height = source.videoHeight * fit
        ctx.drawImage(source, (w - width) / 2, (h - height) / 2, width, height)
        if (movie.hidden) {
            movie.hidden = false
            blend()
        }
    }
    function stop() {
        if (frame != null) source.cancelVideoFrameCallback(frame)
        frame = null
    }
    function refresh() {
        stop()
        last = -Infinity
        if (clip && source?.requestVideoFrameCallback) drawFrame(performance.now())
    }
    art?.addEventListener('load', drawCover, {signal})
    source?.addEventListener('playing', refresh, {signal})
    source?.addEventListener('loadeddata', refresh, {signal})
    source?.addEventListener('error', () => { stop(); movie.hidden = true; blend() }, {signal})
    doc.defaultView.addEventListener('resize', refresh, {signal})
    doc.addEventListener('visibilitychange', refresh, {signal})
    signal.addEventListener('abort', stop)
    return (s, app, focus) => {
        const music = s?.music
        const url = music?.cover
        const video = app.level !== 'minimal' && !reduced.matches && app.settings.spotifyCanvas !== false
            ? music?.canvas : null
        if (image !== url) {
            image = url
            cover.hidden = true
            drawCover()
        }
        if (clip !== video || playing !== music?.playing || level !== app.level) {
            if (clip !== video) movie.hidden = true
            clip = video
            playing = music?.playing
            level = app.level
            refresh()
        }
        blend()
        scene.style.setProperty('--focus', focus)
        scene.classList.toggle('calm', s?.scene === 'ALERT')
        scene.classList.toggle('night', !!s?.night)
    }
}

function write(element, value) {
    const text = String(value ?? '')
    if (element.textContent !== text) element.textContent = text
}

function message(state, mode) {
    if (document.hidden) return 'GPS suspendu · Rouvre Zenith'
    if (mode === 'GPS') return state?.outage || (state?.lost ? 'GPS perdu' : 'Recherche du GPS…')
    const a = state.island
    switch (mode) {
        case 'UPCOMING': return state.upcoming
        case 'SLOW_DOWN':
        case 'APPROACH': return a.distance
        case 'SECTION': return a.average == null ? a.title : 'Moyenne ' + a.average + ' km/h'
        case 'HAZARD': return [a.title, a.distance].filter(Boolean).join(' · ')
        default: return a?.title || state.notice
    }
}

// The PiP document is about:blank. It does not always share the service worker that
// serves the app offline, so let the controlled window fetch its styles and fonts.
async function styleWindow(pip) {
    const load = async name => {
        const response = await fetch(new URL(name,import.meta.url))
        if (!response.ok) throw new Error('Ressource de la petite fenêtre indisponible')
        return response
    }
    const fonts = ['digits_semibold.ttf','digits_bold.ttf']
    const [sheets,files] = await Promise.all([
        Promise.all(['style.css','drive.css','pip.css'].map(async name => (await load(name)).text())),
        Promise.all(fonts.map(async name => (await load(name)).blob())),
    ])
    if (pip.closed) throw new Error('Petite fenêtre fermée')
    const urls = files.map(file => URL.createObjectURL(file))
    pip.addEventListener('pagehide',()=>urls.forEach(url=>URL.revokeObjectURL(url)),{once:true})
    const style = pip.document.createElement('style')
    style.textContent = fonts.reduce((text,name,i)=>text.replace(name,urls[i]),sheets.join('\n'))
    pip.document.head.append(style)
}

// Document PiP where offered. It cannot grant an invisible page access to the GPS.
export async function openPip(app) {
    const pip = await documentPictureInPicture.requestWindow({width:384, height:216})
    const doc = pip.document
    doc.documentElement.lang = 'fr'
    doc.title = 'Zenith'
    try { await styleWindow(pip) }
    catch (error) { pip.close(); throw error }
    doc.body.id = 'drive'
    doc.body.innerHTML = `
        <div id="scenery" aria-hidden="true">
            <canvas id="cover" width="12" height="12" hidden></canvas>
            <canvas id="movie" hidden></canvas>
            <div id="roads"><div id="map"></div></div>
            <canvas id="sky-fx" hidden></canvas>
        </div>
        <div id="top">
            <div id="pill" class="glass" hidden>
                <span id="badge" hidden></span>
                <div role="status"><span id="label"></span><small></small>
                    <div class="d-bar" hidden><i></i></div>
                </div>
                <button id="options" aria-label="Options du radar" aria-controls="action" hidden></button>
            </div>
            <button class="glass" id="action" hidden></button>
        </div>
        <div id="reading"><strong>--</strong>km/h</div>${sign}
        <div id="frame" hidden></div>`
    const lifetime = new AbortController()
    const {signal} = lifetime
    const get = selector => doc.querySelector(selector)
    const container = get('#map')
    const pill = get('#pill'), badge = get('#badge'), label = get('#label'), detail = get('small')
    const bar = get('.d-bar'), options = get('#options'), action = get('#action')
    const speed = get('strong'), limit = get('.d-limit')
    const reduced = pip.matchMedia('(prefers-reduced-motion: reduce)')
    const weather = weatherFor(get('#sky-fx'), signal)
    const media = backdrop(doc, signal)
    let radar, pressed, mode, actionTimer
    function menu(show) {
        clearTimeout(actionTimer)
        options.setAttribute('aria-expanded', String(show))
        action.hidden = !show
        if (show && radar) actionTimer = setTimeout(() => menu(false), 5000)
    }
    options.addEventListener('click', () => {
        app.haptic()
        menu(action.hidden)
    }, {signal})
    action.addEventListener('pointerdown', () => { pressed = radar }, {signal})
    action.addEventListener('click', event => {
        if (document.hidden || action.hidden || (event.detail && pressed !== radar)) return
        if (radar) app.ignore(radar)
        else if (mode === 'IGNORED') app.undo()
        else return
        app.sound('tap')
        menu(false)
    }, {signal})
    function render(s) {
        if (signal.aborted) return
        doc.documentElement.dataset.theme = document.documentElement.dataset.theme
        doc.documentElement.dataset.level = app.level
        const stale = document.hidden || !s?.hasFix || s.lost
        const live = stale ? null : s
        const island = live?.island
        const next = stale ? 'GPS' : island?.state && island.state !== 'NONE' ? island.state :
            live.upcoming ? 'UPCOMING' : 'NONE'
        const danger = next === 'SLOW_DOWN'
        const approach = danger || next === 'APPROACH'
        const section = next === 'SECTION'
        const upcoming = next === 'UPCOMING'
        const id = approach ? island.id : null
        const changed = next !== mode || radar !== id
        if (changed) {
            mode = next
            radar = id
            options.hidden = !radar
            action.textContent = radar ? 'Ignorer' : 'Annuler'
            menu(mode === 'IGNORED')
        }
        get('#scenery').style.visibility = stale ? 'hidden' : ''
        const focus = (app.level === 'minimal' ? live?.stillFocus : live?.musicFocus) ?? 0
        media(live, app, focus)
        weather(app.settings.weatherFx === false ? null : live?.weather, app.level, live?.speed,
            live?.music ? focus : 0, live?.scene === 'ALERT')
        get('#frame').hidden = !danger
        write(speed, live?.speed ?? '--')
        speed.style.color = live?.speedColor || 'var(--ink)'
        showLimit(limit, live?.limit, live?.guessed, live?.rainLowered, live?.snow ?? live?.weather?.kind === 'SNOW')
        if (!live?.limit) write(limit.querySelector('b'), '')

        // Keep the last words while a note leaves. Losing GPS replaces all
        // readings synchronously, including the previous radar and its progress.
        const text = message(s, mode)
        if (!text) {
            pill.inert = true
            if (!pill.hidden) pill.classList.add('leaving')
            return
        }
        const wasHidden = pill.hidden || pill.classList.contains('leaving')
        pill.hidden = false
        pill.inert = false
        pill.classList.remove('leaving')
        pill.dataset.mode = mode
        pill.classList.toggle('warn', !!island?.warn)
        write(label, text)
        write(detail, section ? island.distance : danger ? island.detail : '')
        badge.hidden = !(approach || upcoming || section)
        const value = upcoming ? live.upcomingLimit : island?.limit
        write(badge, badge.hidden ? '' : value ?? '!')
        badge.classList.toggle('triple', value >= 100)
        badge.style.borderColor = (upcoming ? live.upcomingColor : island?.color) || ''
        bar.hidden = !(approach || section)
        bar.style.setProperty('--progress', bar.hidden ? 0 : island.progress)
        if ((changed || wasHidden) && !reduced.matches && !stale) {
            pill.animate([{opacity:0, scale:.92}, {opacity:1, scale:1}], {duration:240, easing:'ease-out'})
        }
    }
    function destroy() {
        if (signal.aborted) return
        clearTimeout(actionTimer)
        weather(null)
        lifetime.abort()
    }
    document.addEventListener('visibilitychange', () => render(null), {signal})
    pip.addEventListener('pagehide', destroy, {once:true, signal})
    render(null)
    return {pip, container, render, destroy}
}
