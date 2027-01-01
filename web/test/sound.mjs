import assert from 'node:assert/strict'
import {registerHooks} from 'node:module'
import {setImmediate as settle} from 'node:timers/promises'
import {audioOptions, flightTiming, shapeVoice, soundRules, WebFluid} from '../build/site/core.mjs'

// Exercise the source modules with the packaged Kotlin code and no account or network.
const site = new URL('../site/',import.meta.url)
registerHooks({resolve(specifier,context,next) {
    if (context.parentURL?.startsWith(site.href)) {
        if (specifier === './core.mjs') return next(new URL('../build/site/core.mjs',import.meta.url).href,context)
        if (specifier === './config.js') return {shortCircuit:true,url:'data:text/javascript,export default {client:"test"}'}
    }
    return next(specifier,context)
}})
globalThis.location = {href:'https://example.invalid/'}
globalThis.localStorage = {
    getItem:()=>JSON.stringify({access:'test',refresh:'test',expires:9e15}),setItem(){},removeItem(){},
}
const {createMusic} = await import('../site/music.js')
const {createAudio} = await import('../site/audio.js')

// A manual clock lets network work settle between timer callbacks.
let now = 10000, id = 0
const timers = new Map()
Date.now = () => now
globalThis.performance = {now:()=>now}
globalThis.setTimeout = (run,ms) => { timers.set(++id,{run,at:now+ms}); return id }
globalThis.clearTimeout = key => timers.delete(key)
async function advance(ms=0) {
    const target = now+ms
    await settle()
    while (true) {
        const first = [...timers.entries()].sort((a,b)=>a[1].at-b[1].at)[0]
        if (!first || first[1].at > target) break
        timers.delete(first[0])
        now = first[1].at
        first[1].run()
        await settle()
    }
    now = target
}

const notices = []
const app = {
    settings:{volume:1,pauseMusic:true,lowerMusic:true,spotifyCanvas:false,flight:true},
    get level(){return this.fluid.level},fluid:new WebFluid('full',false,null,now),timing:flightTiming(),toast:text=>notices.push(text),
}
const device = {id:'car',type:'Speaker',volume_percent:80,supports_volume:true}
const item = {id:'a'.repeat(22),name:'Test',type:'track',duration_ms:120000}
const state = {device,item,is_playing:true,progress_ms:3000}
let failPlay = 0, rejectNext = false, rejectLike = false, offline = false, reads = 0, rateLimit = false
let expired = false, renewals = 0, downloads = 0
const writes = []
function reply(status,body) {
    return {ok:status<300,status,json:async()=>body,headers:{get:()=> '12'}}
}
globalThis.fetch = async (url,{method}) => {
    const u = new URL(url)
    if (u.hostname === 'sample.scdn.co') {
        downloads++
        return new Response(new Uint8Array([0]))
    }
    if (u.pathname.includes('canvaslist')) {
        return new Response(JSON.stringify({data:{[item.id]:{url:'https://sample.scdn.co/clip.mp4'}}}))
    }
    if (u.pathname === '/api/token') {
        renewals++
        return reply(200,{access_token:'test',expires_in:3600})
    }
    if (expired) { expired = false; return reply(401) }
    if (method === 'GET') {
        if (u.pathname.endsWith('/contains')) return reply(200,[false])
        reads++
        if (offline) throw new Error('offline')
        if (rateLimit) return reply(429)
        return reply(200,structuredClone(state))
    }
    const verb = u.pathname.split('/').at(-1)
    if (verb === 'volume') {
        device.volume_percent = Number(u.searchParams.get('volume_percent'))
        writes.push(device.volume_percent)
    } else {
        writes.push(verb)
        if (verb === 'pause') state.is_playing = false
        if (verb === 'play') {
            if (failPlay-- > 0) return reply(503)
            state.is_playing = true
        }
        if (verb === 'next' && rejectNext) return reply(403,{error:{reason:'PREMIUM_REQUIRED'}})
        if (verb === 'library' && rejectLike) return reply(403,{})
    }
    return reply(204)
}
const music = createMusic(app,()=>{})
// The view starts its animation before polling. A voice can interrupt the flight.
music.under(false,'flight')
music.start()
await advance()
assert.equal(device.volume_percent,20)
assert.equal(music.current.liked,false)
await advance(1000)
assert.equal(music.current.positionMs,4000)
music.under(true)
await advance()
assert.equal(state.is_playing,false)
music.release('alert')
await advance()
assert.equal(state.is_playing,true)
assert.equal(device.volume_percent,20)
music.release('flight')
await advance(400)
assert.deepEqual(writes.splice(0),[20,'pause','play',47,65,75,80])

// Repeated positions are one dip. A real alert may pause, then resumes at the lower volume.
music.roadMusic(true,6000)
await advance(4000)
music.roadMusic(true,6000)
await advance(3000)
assert.deepEqual(writes.splice(0),[20])
music.under(true)
await advance(660)
music.release('alert')
await advance()
assert.equal(device.volume_percent,20)
assert.deepEqual(writes.splice(0),['pause','play'])
music.roadMusic(false)
await advance(500)
assert.deepEqual(writes.splice(0),[47,65,75,80])

// Missing GPS cannot strand a speaker at low volume. A manual volume change wins.
music.roadMusic(true,6000)
await advance(6500)
assert.deepEqual(writes.splice(0),[20,47,65,75,80])
music.roadMusic(true,6000)
await advance(500)
device.volume_percent = 43
music.roadMusic(false)
await advance(500)
assert.deepEqual(writes.splice(0),[20])
device.volume_percent = 80
app.settings.lowerMusic = false
music.roadMusic(true,6000)
await advance()
assert.deepEqual(writes,[])
app.settings.lowerMusic = true
state.is_playing = false
music.roadMusic(true,6000)
await advance(1000)
music.roadMusic(false)
await advance(1000)
assert.deepEqual(writes,[])
assert.equal(state.is_playing,false)
state.is_playing = true

// An interrupted fade keeps the original volume. Failed starts are retried while low.
music.under(true)
await advance(650)
failPlay = 2
music.release()
await advance(2000)
assert.equal(device.volume_percent,47)
music.under(false)
await advance()
assert.equal(device.volume_percent,20)
music.release()
await advance(400)
assert.deepEqual(writes.splice(0),[20,'pause','play','play','play',47,20,47,65,75,80])

// A transient failed device read must not leave the speaker at low volume.
music.under(false)
await advance()
offline = true
music.release()
await advance()
offline = false
await advance(1400)
assert.deepEqual(writes.splice(0),[20,47,65,75,80])

// Leave manual changes alone, even on an output without a volume command.
music.under(true)
await advance(650)
device.volume_percent = 43
assert.ok(music.control('pause'))
music.release()
await advance(500)
assert.deepEqual(writes.splice(0),[20,'pause','pause'])
device.type = 'Smartphone'
state.is_playing = true
music.under(true)
await advance(650)
state.device = {...device,id:'other'}
music.release()
await advance()
assert.deepEqual(writes.splice(0),['pause'])
state.device = device
state.is_playing = true
music.under(true)
await advance(200)
music.release()
await advance(1000)
assert.deepEqual(writes,[])

// Optimistic controls roll back when refused. Premium is learned again next drive.
rejectLike = true
assert.ok(music.control('like'))
assert.equal(music.current.liked,true)
await advance()
assert.equal(music.current.liked,false)
rejectNext = true
music.control('next')
await advance()
assert.equal(music.current.canControl,false)
assert.equal(music.control('previous'),false)
rejectLike = false
assert.ok(music.control('like'))
await advance()
assert.equal(music.current.liked,true)
music.stop()
expired = true
state.is_playing = false
music.start()
await advance()
assert.equal(renewals,1)
assert.equal(music.current,null)
state.is_playing = true
await advance(10000)
assert.equal(music.current.canControl,true)
offline = true
await advance(3000)
assert.equal(music.current.title,'Test')
offline = false
rateLimit = true
await advance(10000)
const limitedAt = reads
rateLimit = false
await advance(11999)
assert.equal(reads,limitedAt)
await advance(1)
assert.equal(reads,limitedAt+1)
app.settings.spotifyCanvas = true
app.fluid = new WebFluid('essential',false,null,now)
await advance(3000)
assert.equal(downloads,0)
assert.equal(music.current.canControl,true)
app.fluid = new WebFluid('full',false,null,now)
await advance(3000)
const movie = music.current.canvas
assert.ok(movie.startsWith('blob:'))
state.item = {type:'episode',name:'Episode'}
await advance(3000)
assert.ok(music.current.canvas == null && music.current.liked == null)
state.item = item
await advance(3000)
assert.equal(music.current.canvas,movie)
assert.equal(downloads,1)
music.stop()
assert.equal(notices.length,2)
notices.length = 0

// Use synthetic samples. Verify the actual Web Audio scheduling and the shared filter.
const options = audioOptions(), rules = soundRules()
const names = [...rules.tones.map(name=>'tones/'+name),'voice/one','voice/two','voice/slow']
const index = Object.fromEntries(names.map((name,i)=>[name,[i,i+1]]))
const raw = new Uint8Array(names.map((_,i)=>i))
globalThis.fetch = async path => {
    if (path === 'sounds.json') return {ok:true,json:async()=>index}
    if (path === 'sounds.bin') return {ok:true,arrayBuffer:async()=>raw.buffer}
    throw new Error('Unexpected request')
}
const starts = [], focus = [], speech = []
globalThis.AudioContext = class {
    state = 'running'
    baseLatency = .01
    outputLatency = .04
    get currentTime() { return now/1000 }
    createBuffer(channels,length,rate) {
        const data = new Float32Array(length)
        return {getChannelData:()=>data,copyToChannel:pcm=>data.set(pcm),duration:length/rate}
    }
    async decodeAudioData(bytes) {
        const name = names[new Uint8Array(bytes)[0]]
        if (name === 'voice/slow') await new Promise(resolve=>setTimeout(resolve,6000))
        const clip = this.createBuffer(1,name.startsWith('voice/') ? 4800 : 16320,48000)
        clip.name = name
        clip.getChannelData()[0] = name === 'voice/one' ? .4 : -.3
        return clip
    }
    createGain() { return {gain:{setValueAtTime(){},linearRampToValueAtTime(){}},connect(){},disconnect(){}} }
    createBufferSource() {
        return {
            connect(level){ this.level = level; return level }, disconnect(){},
            start(at) {
                this.at = at
                starts.push(this)
                if (!this.loop) this.end = setTimeout(()=>this.onended(),Math.round((at+this.buffer.duration)*1000-now))
            },
            stop() { this.stopped = true; clearTimeout(this.end); this.onended() },
        }
    }
}
const audio = createAudio(app,{
    under:(pause,kind)=>focus.push([kind,pause]),release:kind=>focus.push([kind]),
},value=>speech.push(value))
audio.unlock()
const plan = {cue:'approach',gain:.65,delay:700,clips:['one','two'],voiceGain:.8}
audio.say(plan)
audio.say(plan)
await advance()
assert.equal(starts.length,2)
assert.ok(Math.abs(starts[1].at-starts[0].at-.7)<1e-6)
const expected = new Float32Array(9600+48*options.gap)
expected[0] = .4
expected[4800+48*options.gap] = -.3
shapeVoice(expected)
assert.deepEqual(starts[1].buffer.getChannelData(),expected)
audio.say({cue:'brake',urgent:true,gain:1})
audio.beep({tone:'danger',gain:1})
await advance(500)
assert.ok(starts[0].stopped && starts[1].stopped)
assert.equal(starts.length,3)
assert.equal(starts[2].buffer.name,'tones/brake')
assert.equal(speech.at(-1),false)
assert.ok(!focus.some(entry=>entry.length===1))
await advance(740)
assert.deepEqual(focus.at(-1),['alert'])
focus.length = 0
audio.beep({tone:'danger_far',gain:.7})
audio.beep({tone:'danger_far',gain:.7})
await advance(1200)
audio.beep({tone:'danger_near',gain:.85})
await advance(340+rules.beepHold-1)
assert.deepEqual(starts.slice(3).map(node=>node.level.gain.value),[.7,.85])
assert.ok(!focus.some(entry=>entry.length===1))
await advance(1)
assert.deepEqual(focus.at(-1),['alert'])
audio.say({clips:['slow']})
audio.say({cue:'brake',gain:1})
await advance(4999)
assert.equal(speech.at(-1),true)
const before = starts.length
await advance(1100)
assert.equal(starts.length,before+1)
assert.equal(starts.at(-1).buffer.name,'tones/brake')
assert.equal(speech.at(-1),false)
audio.hush()
audio.warp('engage')
await advance(2000)
assert.equal(audio.warp('lock'),now+50)
await advance(app.timing.impact+50+799)
assert.deepEqual(focus.at(-1),['flight',false])
await advance(1)
assert.deepEqual(focus.at(-1),['flight'])
audio.warp('engage')
await advance(12000)
assert.deepEqual(focus.at(-1),['flight'])
audio.warp('cancel')
assert.ok(starts.filter(node=>node.loop).every(node=>node.stopped))
audio.warp('home')
await advance(app.timing.home+550)
assert.deepEqual(focus.slice(-2),[['flight',false],['flight']])
assert.deepEqual(notices,[])
console.log('Spotify, alertes, voix et décollage vérifiés hors ligne.')
