import {WebFluid, WebConfirm, WebSpeed, WebNotice, WebTheme, autoDelay, pauseAutoStart, layout, gauge, buzz,
    audioOptions, flightTiming, updatePrompt, releaseText} from './core.mjs'
import config from './config.js'
import {createHome} from './home.js'
import {createDrive,weatherFor} from './drive.js'
import {createMap} from './map.js'
import {createAudio} from './audio.js'
import {createMusic} from './music.js'
import {createSky} from './sky.js'
import {record,read,write,shareTrip,shareFile} from './storage.js'
import {openPip} from './pip.js'
import {defaults} from './defaults.mjs'

const settings = {...defaults,...read('settings',{})}
function newFeatures() {
    const saved = read('notes',null)
    if (saved?.version === config.version) return saved.text
    const installed = read('installed',null)
    const since = config.history.findIndex(([version])=>version === installed)
    const notes = config.history.slice(0,since+1).map(([,entry])=>entry).join('\n').trim()
    const text = releaseText(notes || config.notes)
    write('notes',{version:config.version,text})
    return text
}
const status = {version:config.version,notes:newFeatures(),loading:true,count:0,generatedMs:null,
    crash:read('crash',null)}
const slow = (navigator.deviceMemory ?? 8) <= 2 || (navigator.hardwareConcurrency ?? 8) <= 2
const sky = createSky(document.querySelector('#sky'))
const weather = weatherFor(document.querySelector('#weather'))
const theme = new WebTheme()
let themeTimer
let fluid, readMs, drive, last, worker, workerId = 0, watch, wake, battery, hidden = false, autoWatch
let home, view, map, mini, miniMap, frame, waiting, lastFrame, lastMap, registration, updating
let manualUpdate, reloadOnReturn
let windowId = 0, mapStarted
let paused = read('paused',null)
let toastTimer, mapTimer, autoTimer
const haptic = () => navigator.vibrate?.(9)
function toast(text) {
    if (drive && !drive.ending) {
        const owner = drive
        clearTimeout(owner.noticeTimer)
        owner.notice = text
        render()
        owner.noticeTimer = setTimeout(()=>{ owner.notice = null; render() },4000)
        return
    }
    const el = document.querySelector('#toast')
    el.textContent = text
    el.hidden = false
    clearTimeout(toastTimer)
    toastTimer = setTimeout(()=> { el.hidden = true },4000)
}
const app = {
    get paused(){return !!paused}, get level(){return fluid.level}, get fluid(){return fluid}, get demo(){return !!drive?.demo},
    get hasTrip(){return read('trips',[]).length > 0},
    settings,status,haptic,toast,save,start,update,updateAtHome,deferUpdate,authorized:watchHome,timing:flightTiming(),
    shareCrash,dismissCrash,mapFailure,
    get simpleMap(){ return fluid.simpleMap || mapFailures >= 2 },
    layout:(w,h)=>layout(w,h,'STOPPED'), canPip:!!window.documentPictureInPicture, pip,
    music:action=>music.control(action),sound:name=>{ haptic(); if (!drive?.practice) audio.ui(name) },
    warp:name=>audio.warp(name),testVoice:()=>{haptic(); audio.sample()},
    buzz:pulses=>{ if (!navigator.vibrate?.(buzz(pulses,settings.buzzStrength))) toast('Ce navigateur ne permet pas de vibrer.') },
    mapMode:value=>send('online',{value}), touch:()=>send('touch'),
    ignore:id=>{ audio.hush(); send('ignore',{id}) }, undo:()=>send('ignore',{id:null}),
    stop:()=>end(false), pause:()=>end(true), resume:()=>start(paused,true),
    discard:()=>{ paused=null; write('paused',null); home.show() },
    refreshData:()=>refresh(true),
    shareTrip:()=>shareTrip().catch(e=>{ if(e.name !== 'AbortError') toast('Le trajet ne peut pas être partagé.') }),
}
// Never persist a stack, URL, error message or browser identifier. A report stays on
// the device until the driver shares it, even when the error comes from a worker.
let mapFailures = read('mapVersion',null) === config.version ? read('mapFailures',0) : 0
function failure(stage,event) {
    const type = event?.error?.name || event?.reason?.name
    const kind = ['TypeError','RangeError','ReferenceError','SyntaxError','DOMException'].includes(type) ? type : 'Erreur'
    const file = event?.filename?.split('/').pop()
    const place = /^(app|worker|home|drive|map|audio|music|storage|sky|pip|data|core)\.m?js$/.test(file)
        ? ' · '+file+' ligne '+Number(event.lineno) : ''
    status.crash = ['Zenith Web '+config.version,stage+' · '+kind+place,
        drive ? drive.demo ? 'Démo' : drive.practice ? 'Entraînement' : 'Conduite' : 'Accueil',
        'Radars chargés · '+status.count].join('\n')
    write('crash',status.crash)
    if (stage !== 'Carte') write('crashedAt',Date.now())
    home?.refresh()
}
window.addEventListener('error',event=>failure('Interface',event))
window.addEventListener('unhandledrejection',event=>failure('Traitement',event))
function mapFailure() {
    write('mapVersion',config.version)
    write('mapFailures',++mapFailures)
    if (mapFailures === 2) {
        failure('Carte')
        toast('Zenith garde la carte simple jusqu’à la prochaine version.')
    }
}
function dismissCrash() {
    status.crash = null
    write('crash',null)
    home.refresh()
}
async function shareCrash() {
    if (!status.crash) return
    try {
        if (navigator.share) await navigator.share({title:'Rapport de Zenith',text:status.crash})
        else await shareFile(new File([status.crash],'Zenith.txt',{type:'text/plain'}))
        dismissCrash()
    } catch (e) { if (e.name !== 'AbortError') toast('Le rapport ne peut pas être partagé.') }
}
const music = createMusic(app,render)
const audio = createAudio(app,music,value=>send('speaking',{value}))
app.spotify = music.spotify
app.output = audio.output
function unlock() {
    try { audio.unlock() }
    catch { toast('Le navigateur n’a pas activé le son.') }
}
document.addEventListener('pointerdown',unlock,{capture:true})
document.addEventListener('keydown',unlock,{capture:true})
function selectTheme(force = true) {
    clearTimeout(themeTimer)
    let day = settings.appearance === 'light'
    if (settings.appearance === 'auto') {
        const now = new Date(), year = now.getFullYear()
        const standard = Math.max(new Date(year,0,1).getTimezoneOffset(),new Date(year,6,1).getTimezoneOffset())
        day = !theme.dark(now.getTime(),now.getHours(),now.getTimezoneOffset() < standard)
        if (!document.hidden) themeTimer = setTimeout(() => selectTheme(false),60000 - now.getTime() % 60000)
    }
    const name = day ? 'light' : 'dark'
    if (!force && document.documentElement.dataset.theme === name) return
    document.documentElement.dataset.theme = name
    document.querySelector('meta[name=theme-color]').content = day ? '#f2f2f7' : '#000000'
    sky(!drive,fluid)
    homeWeather()
}
function quality() {
    fluid = new WebFluid(settings.fluidity,slow,read('fluid',null),Date.now())
    document.documentElement.dataset.level = app.level
    const saved = read('report',null)
    status.report = saved?.version === config.version && saved.choice === settings.fluidity ?
        saved.text : fluid.report(readMs ?? null,config.version)
}
function save(key,value) {
    if (key === 'fluidity' && value !== settings.fluidity) write('fluid',null)
    settings[key] = value
    if (!write('settings',settings)) toast('Le navigateur n’a pas gardé ce réglage.')
    if (key === 'fluidity') quality()
    if (key === 'appearance' || key === 'fluidity') selectTheme()
    if (key === 'autoStart') watchHome()
    if (key === 'lowerMusic' && !value) music.roadMusic(false)
    if (key === 'weatherFx') homeWeather()
    if (settings.flight && (key === 'fluidity' || key === 'flight')) setTimeout(audio.prepare,audioOptions().settle)
}

function send(type,fields = {}) {
    worker?.postMessage({type,run:workerId,...fields})
}
function refresh(force = false) {
    if (!worker) return toast(status.error)
    homeWeather()
    status.loading = true
    status.error = ''
    home.refresh()
    send('refresh',{force})
}
function bootWorker() {
    try {
        if (!window.DecompressionStream) throw new Error('DecompressionStream')
        worker = new Worker(new URL('./worker.js',import.meta.url),{type:'module'})
    } catch {
        status.loading = false
        status.error = 'Utilise un navigateur plus récent pour charger les routes et les alertes.'
        return
    }
    worker.onmessage = ({data:m}) => {
        if (m.type === 'radars') Object.assign(status,m.stats)
        else if (m.type === 'dataError') {
            status.error = m.message
            if (m.roads) status.roadError = m.message
        }
        else if (m.type === 'refreshed') status.loading = false
        else if (m.type === 'weather') {
            const names = {CLEAR:'Pas de pluie',FOG:'Brouillard',RAIN:m.look?.intensity >= .65 ? 'Forte pluie' : 'Pluie',
                STORM:'Orage',SNOW:'Neige'}
            status.weather = m.look ? names[m.look.kind]+' · relevé à '+new Date().toLocaleTimeString('fr-FR',{hour:'2-digit',minute:'2-digit'})
                : 'Météo indisponible'
            if (m.look) {
                status.look = m.look
                status.weatherAt = Date.now()
            }
            homeWeather()
        }
        else {
            if (!drive || m.run !== workerId) return
            switch (m.type) {
                case 'state':
                    if (!hidden) { last = m.state; render(); radarNotice() }
                    break
                case 'suspended':
                    if (hidden) write('paused',snapshot(drive,m.checkpoint))
                    break
                case 'read': readMs = m.ms; status.roadError = null; break
                case 'frame':
                    waiting = false
                    if (m.failed) {
                        if (!drive.mapFailed) toast('La carte est momentanément indisponible.')
                        drive.mapFailed = true
                    } else {
                        try {
                            if (m.frame && map) {
                                map.draw(m.frame)
                                // Time only a real projection and paint, never the gap between requests.
                                if (mapStarted != null && judging()) measure(performance.now()-mapStarted,true)
                            }
                            if (m.small && m.windowId === windowId) miniMap?.draw(m.small)
                        }
                        catch { toast('La carte n’a pas pu être dessinée.') }
                    }
                    break
                case 'stop': end(false,true); break
                case 'point': drive.track?.point(m.point); break
                case 'ended': finish(m); break
                case 'failed': failure('Conduite'); finish({}); toast('Impossible de poursuivre la conduite. Les alertes sont arrêtées.'); break
                case 'warning': toast(m.message); break
                case 'roadMusic':
                    if (!drive.ending && !hidden && !drive.practice) music.roadMusic(m.on,m.timeout)
                    break
                case 'say':
                    if (!drive.ending && !hidden) {
                        audio.say(m)
                    }
                    break
                case 'beep': if (!drive.ending && !hidden) audio.beep(m); break
                case 'stopBeep': audio.stopBeep(); break
                case 'buzz': if (!drive.ending && !hidden) app.buzz(m.pulses); break
                case 'reminded': write('reminded',m.at); break
            }
            return
        }
        home.refresh()
    }
    worker.onerror = event => {
        failure('Moteur',event)
        worker.terminate()
        worker = null
        if (drive) finish({})
        status.loading = false
        status.error = 'Le moteur de conduite s’est arrêté.'
        home.refresh()
        toast('Zenith s’est arrêté. Plus d’alertes. Rouvre la page.')
        notify('Zenith s’est arrêté. Plus d’alertes.')
    }
    refresh()
}
function render() {
    if (!drive || !last || drive.ending) return
    const state = {...last,layout:layout(innerWidth,innerHeight,last.scene,app.canPip),music:music.current,battery,notice:drive.notice}
    if (drive.speed != null && !state.lost && !state.estimated && state.hasFix) {
        Object.assign(state,gauge(drive.speed,state.limit ?? null))
    }
    if (!drive.demo && !last.roadsReady) state.roadError = status.roadError
    view.map.style.visibility = state.hasFix ? '' : 'hidden'
    view.render(state)
    mini?.render(state)
}
window.addEventListener('resize',render)

function judging() {
    return !document.hidden && document.hasFocus() && !mini && !drive.opening && !drive.ending
}
function measure(ms,isMap) {
    if (fluid.frame(ms,isMap)) document.documentElement.dataset.level = app.level
}
window.addEventListener('blur',()=>{ lastFrame = 0; mapStarted = null })

function draw(now) {
    if (!drive || drive.ending || document.hidden) return
    frame = requestAnimationFrame(draw)
    const watch = judging()
    if (watch && lastFrame) measure(now-lastFrame,false)
    lastFrame = watch ? now : 0
    const gap = mini || last?.rest ? fluid.smallGap : fluid.gap
    // Six refreshes at 60 Hz can fall just short of 100 ms on a rounded browser clock.
    if (!map || waiting || !last?.hasFix || Math.round(now-lastMap) < gap) return
    const box = view.map
    if (!box.clientWidth || !box.clientHeight) return
    lastMap = now
    mapStarted = watch ? performance.now() : null
    waiting = true
    let small
    if (mini) {
        small = {width:mini.container.clientWidth,height:mini.container.clientHeight,id:windowId}
    }
    send('frame',{width:box.clientWidth,height:box.clientHeight,wide:innerWidth>innerHeight,small,essential:fluid.essential})
}

function closeMini(leaving=false) {
    const window = mini
    if (!window) return
    mini = null
    miniMap?.destroy()
    miniMap = null
    window.destroy?.()
    if (!leaving && !window.pip.closed) window.pip.close()
    radarNotice()
}
async function pip() {
    if (mini || !drive || drive.practice || drive.opening) return
    const owner = drive
    owner.opening = true
    try {
        const window = await openPip(app)
        if (drive !== owner || owner.ending) { window.destroy?.(); window.pip.close(); return }
        mini = window
        ++windowId
        miniMap = createMap(mini.container,{...app,simpleMap:true,mapMode:()=>{}})
        send('newWindow')
        render()
        radarNotice()
        mini.pip.addEventListener('pagehide',()=>{
            if (mini !== window) return
            closeMini(true)
            map?.resize()
        },{once:true})
    } catch {
        closeMini()
        toast('Le navigateur a refusé la petite fenêtre.')
    } finally { owner.opening = false }
}
async function awake() {
    if (!navigator.wakeLock || document.hidden || !drive || wake) return
    try {
        const hold = await navigator.wakeLock.request('screen')
        if (!drive || drive.ending || document.hidden) { await hold.release(); return }
        wake = hold
        hold.addEventListener('release',()=>{ if (wake === hold) wake = null })
    } catch { toast('Le navigateur peut éteindre l’écran et suspendre les alertes.') }
}
async function notify(body) {
    if (window.Notification?.permission !== 'granted' || !registration?.active || drive?.practice) return
    try { await registration.showNotification('Zenith',{body,tag:'zenith-drive',icon:'icon.png',silent:true}) }
    catch { if (!document.hidden) toast('Les notifications sont indisponibles.') }
}
// Serialize replacement and removal. A late click can only affect the radar and
// the drive whose notification the user actually saw.
let notices = Promise.resolve()
function radarNotice() {
    const owner = drive
    if (!owner || !registration?.active || window.Notification?.permission !== 'granted') return
    const island = last?.island
    const id = ['APPROACH','SLOW_DOWN'].includes(island?.state) ? island.id : null
    const step = owner.noticeGate.update(id,!!(owner.ending || owner.demo || owner.practice || document.hidden || document.hasFocus() || mini))
    if (step === 'NONE') return
    const tag = 'zenith-radar'
    notices = notices.then(async () => {
        if (step === 'REMOVE') {
            const list = await registration.getNotifications({tag})
            for (const n of list) if (n.data?.recording === owner.recording) n.close()
        } else if (owner === drive && !owner.ending && !hidden && !mini && last?.island?.id === id && !document.hasFocus()) {
            await registration.showNotification(island.title || 'Radar',{
                body:owner.noticeGate.text(island.limit ?? null,island.road ?? null),
                tag,icon:'icon.png',silent:true,data:{id,recording:owner.recording},
                actions:Notification.maxActions ? [{action:'ignore',title:'Ignorer'}] : [],
            })
        }
    }).catch(()=>{ if (!document.hidden) toast('Les notifications sont indisponibles.') })
}
window.addEventListener('focus',radarNotice)
window.addEventListener('blur',radarNotice)
navigator.serviceWorker?.addEventListener('message',({data,source})=>{
    if (data?.type === 'otherWindow' && source === registration?.waiting && updating === 'auto') {
        manualUpdate = source
        updating = null
        home.refresh()
        return
    }
    if (data?.type !== 'ignore' || !drive || drive.ending || document.hidden || drive.recording !== data.recording ||
        !data.id || last?.island?.id !== data.id || !['APPROACH','SLOW_DOWN'].includes(last.island.state)) return
    app.ignore(data.id)
})

function stopGps() {
    if (watch != null) navigator.geolocation.clearWatch(watch)
    watch = null
}
function gps() {
    if (!drive || drive.ending || drive.demo || document.hidden || watch != null) return
    const owner = drive
    const dial = new WebSpeed()
    const watchId = watch = navigator.geolocation.watchPosition(pos => {
        if (drive !== owner || owner.ending || document.hidden || watch !== watchId || pos.timestamp === owner.at) return
        if (Date.now() - pos.timestamp > 10000) return
        owner.at = pos.timestamp
        const c = pos.coords
        const fix = {at:pos.timestamp,lat:c.latitude,lon:c.longitude,accuracy:c.accuracy,
            speed:Number.isFinite(c.speed) && c.speed>=0 ? c.speed : null,
            heading:Number.isFinite(c.heading) && c.heading>=0 ? c.heading : null}
        const sample = dial.update(fix.at,fix.lat,fix.lon,fix.accuracy,fix.speed,last?.speed ?? null)
        if (!sample.rough) {
            theme.locate(fix.at,fix.lat,fix.lon)
            if (!owner.hasSun) {
                owner.hasSun = true
                selectTheme(false)
            }
            // Some browsers omit Doppler speed. Keep the session's filtered estimate in
            // that case, or the previous digit would feed back into itself indefinitely.
            owner.speed = fix.speed == null ? null : sample.speed
            send('live',{speed:owner.speed,at:fix.at})
            render()
        }
        if (sample.rough || sample.due) send('fix',{...fix,rough:!!sample.rough})
    },error => {
        if (drive !== owner || watch !== watchId || owner.ending) return
        if (error.code === 1) { owner.denied = true; end(true) }
        else toast('Position indisponible. Zenith réessaie.')
    },{enableHighAccuracy:true,maximumAge:0,timeout:15000})
}

let checkedWeather = 0
function homeWeather() {
    const show = !drive && settings.weatherFx && !document.hidden && home?.active
    weather(show && Date.now()-status.weatherAt < 2400000 ? status.look : null,fluid,0,0,false)
    if (!show || Date.now()-Math.max(checkedWeather,status.weatherAt || 0) < 600000) return
    // Like the native SkyWatch, use only a recent cached position. Never start the GPS for decoration.
    checkedWeather = Date.now()
    navigator.geolocation.getCurrentPosition(({coords})=>{
        if (!drive && !document.hidden && settings.weatherFx) send('sky',{lat:coords.latitude,lon:coords.longitude})
    },()=>{}, {maximumAge:600000,timeout:0})
}

// Only the visible home with all permissions may listen for the start of a trip.
// The exact same multi-fix confirmation as Android and iPhone guards the transition.
function watchHome() {
    homeWeather()
    if (autoWatch != null) navigator.geolocation.clearWatch(autoWatch)
    autoWatch = null
    clearTimeout(autoTimer)
    if (!settings.autoStart || drive || paused || document.hidden || !home?.active || !worker) return
    const now = Date.now(), age = now - read('crashedAt',0)
    const delay = Math.max(autoDelay(read('stop',0),now),age < 0 ? 0 : 120000 - age)
    if (delay > 0) { autoTimer = setTimeout(watchHome,delay); return }
    let confirm = new WebConfirm(Date.now())
    const watchId = autoWatch = navigator.geolocation.watchPosition(pos => {
        if (autoWatch !== watchId || drive || document.hidden || !home.active || Date.now()-pos.timestamp > 10000) return
        const c = pos.coords
        if (confirm.expired(pos.timestamp)) confirm = new WebConfirm(pos.timestamp)
        if (confirm.fix(pos.timestamp,c.latitude,c.longitude,c.speed,c.accuracy)) start({auto:true})
    },e=>{ if (e.code === 1 && autoWatch === watchId) home.permissionLost() },{enableHighAccuracy:false,maximumAge:0})
}

async function start({demo=false,practice=false,auto=false}={},resume=false) {
    if (!worker) return toast(status.error)
    if (drive) return
    const owner = drive = {demo,practice,auto,noticeGate:new WebNotice(),
        recording:resume ? paused.recording : String(Date.now())}
    watchHome()
    ++workerId
    last = null
    hidden = waiting = false
    lastMap = lastFrame = 0
    quality()
    if (battery) fluid.battery(battery.level,battery.charging,Date.now())
    unlock()
    audio.hush()
    if (!practice && !auto) {
        haptic()
        if (!settings.flight || app.level !== 'full') audio.ui('on',true)
    }
    const checkpoint = resume ? paused.checkpoint : null
    home.hide()
    view.show(owner)
    sky(false,fluid)
    awake()
    try {
        const demoText = demo ? await fetch('demo.json').then(r=>r.text()) : null
        if (drive !== owner) return
        if (owner.ending) { finish({}); return }
        hidden = document.hidden
        send('start',{demoText,practice,settings,resume:checkpoint,charging:!!battery?.charging,hidden,recording:owner.recording,
            auto,update:status.update,said:read('reminded',0)})
        if (!demo) owner.track = record(owner.recording,resume,toast)
        owner.active = true
        gps()
        if (auto && !resume) notify('Zenith a détecté le départ. Garde la page visible pour recevoir les alertes.')
        if (!practice && !hidden) music.start()
        if (!auto) write('stop',null)
        frame = requestAnimationFrame(draw)
        clearTimeout(mapTimer)
        mapTimer = setTimeout(() => {
            if (owner === drive && !owner.ending) map = createMap(view.map,app)
        },audioOptions().settle)
    } catch {
        finish({})
        toast('La conduite n’a pas pu démarrer.')
    }
}
function end(pause,automatic=false) {
    if (!drive || drive.ending) return
    drive.ending = true
    stopGps()
    if (!drive.practice && !pause && !automatic) {
        haptic()
        if (!settings.flight || app.level !== 'full') audio.ui('off',true)
    }
    if (!automatic && !pause && !drive.demo && pauseAutoStart(drive.auto,drive.practice)) write('stop',Date.now())
    audio.hush()
    if (drive.active) send('end',{pause,recording:drive.recording})
    else finish({})
}
function snapshot({demo,practice,auto,recording},checkpoint) {
    return {demo,practice,auto,recording,checkpoint}
}
function finish({checkpoint,summary}) {
    const old = drive
    if (!old) return
    old.ending = true
    radarNotice()
    clearTimeout(old.noticeTimer)
    if (old.auto && status.update && !checkpoint) notify(status.update.notice)
    stopGps()
    clearTimeout(mapTimer)
    cancelAnimationFrame(frame)
    if (wake) { wake.release(); wake = null }
    old.track?.close()
    music.stop()
    audio.hush()
    closeMini()
    const previous = map
    map = null
    setTimeout(()=>previous?.destroy(),audioOptions().settle)
    if (checkpoint) paused = snapshot(old,checkpoint)
    else if (old.active) paused = null
    if (!write('paused',paused) && paused) toast('Garde la page ouverte pour reprendre ce trajet.')
    write('fluid',fluid.finish(Date.now(),!old.demo))
    status.report = fluid.report(readMs ?? null,config.version)
    write('report',{version:config.version,choice:settings.fluidity,text:status.report})
    view.hide()
    drive = null
    document.documentElement.dataset.level = app.level
    sky(true,fluid)
    home.show(paused ? null : summary).then(()=>{
        if (old.denied) home.permissionLost()
    })
}

document.addEventListener('visibilitychange',()=>{
    if (document.hidden) clearTimeout(themeTimer)
    else selectTheme(false)
    watchHome()
    if (!drive || drive.ending) return
    hidden = document.hidden
    if (hidden) {
        mapStarted = null
        drive.speed = last = null
        radarNotice()
        cancelAnimationFrame(frame)
        send('suspend')
        drive.track?.interrupt()
        stopGps()
        audio.hush()
        audio.warp('cancel')
        music.stop()
        navigator.vibrate?.(0)
        mini?.render(null)
        notify('Zenith est masqué. Rouvre-le pour recevoir les alertes.')
    } else {
        lastFrame = lastMap = 0
        send('visible')
        if (!drive.practice && drive.active) music.start()
        registration?.getNotifications?.({tag:'zenith-drive'}).then(list => list.forEach(n => n.close()))
            .catch(()=>toast('La notification de conduite est encore visible.'))
        unlock()
        awake()
        gps()
        frame = requestAnimationFrame(draw)
    }
})
window.addEventListener('pagehide',()=>{ drive?.track?.flush(); music.stop() })
window.addEventListener('online',()=>refresh())
navigator.getBattery?.().then(b=>{
    function changed() {
        battery = {level:Math.round(b.level*100),charging:b.charging}
        fluid.battery(battery.level,b.charging,Date.now())
        if (drive) send('charging',{value:b.charging})
        render()
    }
    b.addEventListener('chargingchange',changed)
    b.addEventListener('levelchange',changed)
    changed()
}).catch(()=>{ battery = null })

function pendingUpdate() {
    if (!registration?.active || !registration.waiting) {
        status.update = false
        home?.refresh()
        return
    }
    const since = read('behind',0) || Date.now()
    write('behind',since)
    status.update = updatePrompt(since,read('deferrals',0),read('deferred',0),Date.now())
    if (drive) send('update',{value:status.update})
    home?.refresh()
}
function deferUpdate() {
    write('deferrals',read('deferrals',0)+1)
    write('deferred',Date.now())
    pendingUpdate()
}
function updateAtHome() {
    if (drive || !home?.canRefresh || !app.spotify.ready) return false
    if (reloadOnReturn) {
        location.reload()
        return true
    }
    if (!status.update?.due || !registration?.waiting || registration.waiting === manualUpdate) return false
    if (!updating) update(true)
    return true
}
async function update(automatic = false) {
    if (drive || !registration) return toast('La mise à jour est indisponible.')
    try {
        if (!registration.waiting) {
            await registration.update()
            if (!registration.installing && !registration.waiting) toast('Zenith est à jour.')
        } else {
            updating = automatic ? 'auto' : 'manual'
            registration.waiting.postMessage(automatic ? 'applyIfAlone' : 'apply')
        }
    } catch {
        manualUpdate = registration.waiting
        updating = null
        toast('Impossible de vérifier la mise à jour.')
    }
}
async function install() {
    if (!navigator.serviceWorker) return
    navigator.serviceWorker.addEventListener('controllerchange',()=>{
        if (!updating) return
        // A tap on Start or a Spotify redirect may have raced activation.
        if (!drive && (updating === 'manual' || home?.canRefresh)) location.reload()
        else reloadOnReturn = true
    })
    try {
        registration = await navigator.serviceWorker.register('./sw.js',{updateViaCache:'none'})
        if (read('installed',null) !== config.version) {
            for (const key of ['behind','deferrals','deferred','reminded']) write(key,null)
            write('installed',config.version)
        }
        const watch = () => registration.installing?.addEventListener('statechange',pendingUpdate)
        pendingUpdate()
        watch()
        registration.addEventListener('updatefound',watch)
        setInterval(()=>{
            if (document.hidden) return
            if (registration.waiting) pendingUpdate()
            else if (navigator.onLine) registration.update().catch(()=>{
                if (!drive) toast('Impossible de vérifier la mise à jour.')
            })
        },120000)
    } catch { toast('Le fonctionnement hors connexion est indisponible.') }
}

quality()
selectTheme()
install()
home = createHome(document.querySelector('#home'),app)
view = createDrive(document.querySelector('#drive'),app)
bootWorker()
music.finish().catch(()=>toast('La connexion à Spotify a échoué.')).finally(()=>{
    // Do not invite a second time while Spotify is confirming the sign-in.
    app.spotify.ready = true
    home.refresh()
})
home.show()
setInterval(()=>{ if (!document.hidden && !drive?.demo) refresh() },600000)
