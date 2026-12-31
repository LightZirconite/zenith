import {WebData, WebDrive, audioOptions, weatherUrl, skyLook} from './core.mjs'
import {sources} from './data.js'

const data = new WebData()
let drive, run, options, suspended, battery = false, interval, heartbeat, speaking = false
let online = false, missed = 0, islandTimer
function send(event) { postMessage({...event, run}) }
function report(message) { send({type:'warning',message}) }
function refresh(force) {
    db.refresh(force).finally(() => postMessage({type:'refreshed'}))
}
setInterval(() => {
    if (drive && !suspended && !options.demoText && db.retry) refresh(false)
},60000)
const db = sources(data, stats => {
    drive?.refresh()
    postMessage({type:'radars', stats})
}, (message,roads) => postMessage({type:'dataError', message,roads}), () => {
    if (drive && !suspended) { drive.refreshMap(); draw() }
})

let nextWeather = 0
async function weather(d, lat, lon) {
    if (Date.now() < nextWeather) return
    nextWeather = Date.now() + 600000
    try {
        const response = await fetch(weatherUrl(lat, lon), {signal: AbortSignal.timeout(15000)})
        if (!response.ok) throw new Error()
        const text = await response.text()
        if (d !== drive || suspended) return
        d?.weather(text,Date.now())
        send({type:'weather', look:skyLook(text)})
    } catch { if (d === drive) send({type:'weather',look:null}) }
}
function draw() {
    clearTimeout(islandTimer)
    if (!drive || suspended) return
    const state = drive.view(Date.now(), battery)
    send({type:'state',state})
    if (state.refreshMs > 0 && state.refreshMs < 1000) islandTimer = setTimeout(draw,state.refreshMs)
}
function stop() {
    clearTimeout(islandTimer)
    clearInterval(interval)
    clearInterval(heartbeat)
    db.stop()
    options = suspended = null
    drive = null
}
function begin(checkpoint) {
    nextWeather = 0
    speaking = false
    missed = 0
    suspended = null
    drive = new WebDrive(data, options.settings, options.demoText, options.practice, Date.now(), checkpoint, send)
    drive.online(online)
    interval = setInterval(tick, 1000)
    heartbeat = setInterval(() => { if (!speaking) drive.beep(Date.now()) }, audioOptions().tick)
    tick()
}
function suspend() {
    if (suspended) return
    clearTimeout(islandTimer)
    clearInterval(interval)
    clearInterval(heartbeat)
    suspended = drive.checkpoint(options.recording)
    send({type:'suspended', checkpoint:suspended})
}
function tick() {
    try {
        const now = Date.now()
        drive.tick(now)
        if (options.auto && options.update && !speaking && drive.remindUpdate(now,options.update.late,options.said)) {
            options.said = now
            send({type:'reminded',at:now})
        }
        draw()
        missed = 0
    } catch {
        if (++missed >= 2) { stop(); send({type:'failed'}) }
        else report('Une mise à jour de la conduite a échoué.')
    }
}
self.onmessage = ({data:m}) => {
    try {
        if (m.type === 'sky') {
            if (!drive) weather(drive,m.lat,m.lon)
            return
        }
        if (m.type === 'refresh') {
            refresh(m.force)
            return
        }
        if (m.type === 'start') {
            stop()
            run = m.run
            online = false
            options = m
            battery = m.charging
            begin(m.resume)
            if (m.hidden) suspend()
            return
        }
        if (!drive || run !== m.run) return
        switch (m.type) {
            case 'suspend': suspend(); break
            case 'visible':
                // Start a new GPS segment. Never coast or replay missed alerts while hidden.
                if (suspended) begin(suspended)
                break
            case 'frame': {
                const now = Date.now()
                const frame = drive.frame(now,m.width,m.height,m.wide,false,m.essential)
                const small = m.small ? drive.frame(now,m.small.width,m.small.height,false,true,m.essential) : null
                send({type:'frame',frame,small,windowId:m.small?.id})
                break
            }
            case 'online': online = m.value; drive.online(online); break
            case 'newWindow': drive.online(online); break
            case 'live': drive.live(m.speed,m.at); break
            case 'charging': battery = m.value; break
            case 'update': options.update = m.value; break
            case 'speaking': speaking = m.value; break
            case 'touch': drive.touch(Date.now()); break
            case 'ignore': drive.ignore(m.id); draw(); break
            case 'fix':
                drive.fix(m.at,m.lat,m.lon,m.accuracy,m.speed,m.heading,battery)
                draw()
                if (!m.rough) {
                    db.around(m.lat,m.lon,m.heading)
                    weather(drive,m.lat,m.lon)
                }
                break
            case 'end':
                send({type:'ended',checkpoint:m.pause ? drive.checkpoint(m.recording) : null,summary:drive.summary()})
                stop()
                break
        }
    } catch {
        if (['start','end','suspend','visible'].includes(m.type)) {
            stop()
            send({type:'failed'})
        } else if (m.type === 'frame') send({type:'frame',frame:null,failed:true})
        else report('Une donnée de conduite est illisible.')
    }
}
