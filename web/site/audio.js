import {audioOptions, flightAudio, shapeVoice, soundRules} from './core.mjs'

const options = audioOptions(), rules = soundRules()
const read = async url => {
    const response = await fetch(url,{signal:AbortSignal.timeout(5000)})
    if (!response.ok) throw new Error('Sons indisponibles')
    return response
}

// The same module runs in a dedicated worker. Never synthesize the flight or filter
// a multi-second sentence on the animation or GPS thread when a worker is available.
function samples(input) {
    if (typeof input === 'number') return flightAudio(input)
    shapeVoice(input)
    return input
}
if (typeof WorkerGlobalScope !== 'undefined' && self instanceof WorkerGlobalScope) {
    self.onmessage = ({data:{id,input}}) => {
        const output = samples(input)
        self.postMessage({id,output},[output.buffer])
    }
}
function processor() {
    let worker, serial = 0, unavailable = false
    const pending = new Map()
    function fallback() {
        unavailable = true
        worker?.terminate()
        for (const job of pending.values()) job(null)
        pending.clear()
    }
    return async input => {
        if (!worker && !unavailable && typeof Worker !== 'undefined') {
            try {
                worker = new Worker(new URL('./audio.js',import.meta.url),{type:'module'})
                worker.onmessage = ({data:{id,output}}) => {
                    pending.get(id)?.(output)
                    pending.delete(id)
                }
                worker.onerror = worker.onmessageerror = fallback
            } catch { fallback() }
        }
        if (!worker || unavailable) return samples(input)
        const id = ++serial
        const result = await new Promise(resolve => {
            pending.set(id,resolve)
            worker.postMessage({id,input})
        })
        return result ?? samples(input)
    }
}

export function createAudio(app, music, speaking) {
    let context, bank, appleVoice, epoch = 0, queue = Promise.resolve(), playing = 0
    const sources = new Set(), decoded = new Map(), flight = new Set(), beeps = new Set()
    const process = processor()
    function load() {
        return bank ??= Promise.all([read('sounds.json').then(r=>r.json()),read('sounds.bin').then(r=>r.arrayBuffer())])
            .catch(error => { bank = null; throw error })
    }
    function unlock() {
        if (!context) {
            context = new AudioContext({sampleRate:rules.voiceRate})
            prepare()
            // A failed preload is retried on demand, with an explanation if still unavailable.
            Promise.allSettled(rules.tones.map(name=>buffer('tones/'+name)))
        }
        if (context.state !== 'running') {
            if (typeof navigator !== 'undefined' && navigator.userActivation?.hasBeenActive === false) {
                app.toast('Touche l’écran pour activer le son.')
            }
            context.resume().catch(() => app.toast('Touche l’écran pour activer le son.'))
        }
    }
    // Let the browser request access to the chosen speaker. Never request the microphone.
    const output = navigator.mediaDevices?.selectAudioOutput && window.AudioContext?.prototype.setSinkId ? {
        label:null,
        async choose() {
            unlock()
            const speaker = output.label ? null : await navigator.mediaDevices.selectAudioOutput()
            await context.setSinkId(speaker?.deviceId ?? '')
            output.label = speaker ? speaker.label || 'Haut-parleur choisi' : null
            ui('success')
        },
    } : null
    function buffer(name) {
        if (decoded.has(name)) return decoded.get(name)
        const ready = load().then(async ([keys, bytes]) => {
            const range = keys[name]
            if (!range) throw new Error('Son absent')
            try { return await context.decodeAudioData(bytes.slice(...range)) }
            catch (error) {
                if (!name.startsWith('voice/')) throw error
                appleVoice ??= read('voice.caf.bin').then(r=>r.arrayBuffer())
                    .catch(e => { appleVoice = null; throw e })
                const data = await appleVoice
                return context.decodeAudioData(data.slice(...keys[name.replace('voice/','caf/')]))
            }
        }).catch(e => { if (decoded.get(name) === ready) decoded.delete(name); throw e })
        if (decoded.size >= 48) decoded.delete(decoded.keys().next().value)
        decoded.set(name,ready)
        return ready
    }
    function mono(input, rate) {
        const clip = context.createBuffer(1,input.length,rate)
        clip.copyToChannel(input,0)
        return clip
    }
    async function sentence(names, id) {
        const clips = await Promise.allSettled(names.map(name=>buffer('voice/'+name)))
        if (id !== epoch) return null
        const parts = clips.filter(c=>c.status === 'fulfilled').map(c=>c.value.getChannelData(0))
        if (parts.length !== clips.length) app.toast('Une partie de la voix est indisponible sur ce navigateur.')
        if (!parts.length) return null
        // A single gain and de-esser for the entire phrase, including its exact silent gaps.
        const gap = Math.round(options.gap * rules.voiceRate / 1000)
        const pcm = new Float32Array(parts.reduce((n,part)=>n+part.length,0)+gap*(parts.length-1))
        let offset = 0
        for (const part of parts) {
            pcm.set(part,offset)
            offset += part.length+gap
        }
        return mono(await process(pcm),rules.voiceRate)
    }
    function play(clip, gain, when = context.currentTime, group = sources, loop = false, offset = 0) {
        const node = context.createBufferSource(), level = context.createGain()
        level.gain.value = app.settings.volume * gain
        node.buffer = clip
        node.loop = loop
        node.connect(level).connect(context.destination)
        const item = {node, level}
        group.add(item)
        node.start(when,offset)
        return new Promise(resolve => {
            node.onended = () => { group.delete(item); node.disconnect(); level.disconnect(); resolve() }
        })
    }
    function fade(group, seconds) {
        if (!context) return
        const at = context.currentTime
        for (const {node,level} of group) {
            level.gain.setValueAtTime(level.gain.value,at)
            level.gain.linearRampToValueAtTime(0,at+seconds)
            node.stop(at+seconds)
        }
        group.clear()
    }

    let releaseTimer, holdUntil = 0, beeping
    function acquire() {
        clearTimeout(releaseTimer)
        music.under(true,'alert')
    }
    function releaseAfter(ms) {
        holdUntil = Math.max(holdUntil,performance.now()+ms)
        clearTimeout(releaseTimer)
        releaseTimer = setTimeout(()=>music.release('alert'),holdUntil-performance.now())
    }
    function stopBeep() {
        if (!beeping) return
        beeping = null
        fade(beeps,.02)
        if (!playing) releaseAfter(rules.beepHold)
    }
    function interrupt() {
        ++epoch
        queue = Promise.resolve()
        playing = 0
        fade(sources,.02)
    }
    function hush() {
        interrupt()
        stopBeep()
        speaking(false)
        clearTimeout(releaseTimer)
        holdUntil = 0
        music.release('alert')
    }
    function say(plan) {
        if (!plan.cue && !plan.clips?.length) return
        if (plan.urgent) interrupt()
        stopBeep()
        const id = epoch
        if (!playing++) { speaking(true); acquire() }
        queue = queue.then(async () => {
            if (epoch !== id) return
            // Start the tone without waiting for Opus, and keep the voice if only the tone fails.
            const voice = plan.clips?.length ? sentence(plan.clips,id).catch(() => {
                if (epoch === id) app.toast('La voix est indisponible sur ce navigateur.')
            }) : null
            const cue = plan.cue ? await buffer('tones/'+plan.cue).catch(() => {
                if (epoch === id) app.toast('Le son des alertes est indisponible.')
            }) : null
            if (epoch !== id) return
            const start = context.currentTime
            const sounds = cue ? [play(cue, plan.gain, start)] : []
            if (voice) {
                const delay = cue ? plan.delay || 0 : 0
                let timer
                const timeout = new Promise(resolve => {
                    timer = setTimeout(()=>resolve(null),5000+delay)
                })
                const clip = await Promise.race([voice,timeout])
                clearTimeout(timer)
                if (epoch !== id) return
                if (clip) sounds.push(play(clip,plan.voiceGain ?? 1,Math.max(start+delay/1000,context.currentTime)))
            }
            await Promise.all(sounds)
        }).catch(() => {
            if (epoch === id) app.toast('Le son des alertes est indisponible.')
        }).finally(() => {
            if (epoch === id && !--playing) { speaking(false); releaseAfter(900) }
        })
    }
    async function beep(plan) {
        if (playing || beeping) return
        const id = beeping = {}
        try {
            const tone = await buffer('tones/'+plan.tone)
            if (id !== beeping || playing) return
            acquire()
            await play(tone,plan.gain,context.currentTime,beeps)
        } catch { if (id === beeping) app.toast('Les bips sont indisponibles.') }
        finally {
            if (id === beeping) { beeping = null; releaseAfter(rules.beepHold) }
        }
    }
    function ui(name, big = false) {
        if (!app.settings.uiSounds || !context) return
        buffer('ui/'+name).then(clip => play(clip,big ? options.big : options.small,context.currentTime,new Set()))
            .catch(() => app.toast('Son des boutons indisponible.'))
    }

    const waves = []
    let phase, serial = 0, releaseFlight, heardLocks = 0
    function prepare() {
        if (!context || !app.settings.flight || app.level !== 'full' || waves.length) return
        for (let i=0; i<8; i++) {
            waves.push(process(i).then(pcm=>mono(pcm,app.timing.rate)).catch(()=>null))
        }
    }
    function wave(index, at, loop = false) {
        const generation = serial
        waves[index].then(clip => {
            if (generation !== serial || !clip) return
            // A cold start may finish building a wave after its cue. Catch up to the picture.
            const offset = Math.max(0,context.currentTime-at)
            if (!loop && offset >= clip.duration) return
            play(clip,rules.flightGain*(loop ? .55 : 1),Math.max(at,context.currentTime),flight,loop,offset%clip.duration)
        })
    }
    function back() {
        clearTimeout(releaseFlight)
        releaseFlight = null
        music.release('flight')
    }
    function warp(name) {
        if (typeof name === 'number') {
            if (!app.demo && phase === 'engage' && Number.isInteger(name) && name > heardLocks && name <= 4) {
                heardLocks = name
                wave(3+name,context.currentTime)
            }
            return
        }
        if (name === 'lock' && phase !== 'engage') return
        ++serial
        fade(flight,name === 'lock' ? .4 : .25)
        phase = null
        if (!context || name === 'cancel' || !app.settings.flight || app.level !== 'full') { back(); return }
        prepare()
        const start = context.currentTime
        const lag = Math.min(350,1000*((context.baseLatency || 0)+(context.outputLatency || 0)))
        phase = name
        clearTimeout(releaseFlight)
        if (name === 'engage') {
            heardLocks = 0
            music.under(false,'flight')
            releaseFlight = setTimeout(back,12000)
            wave(0,start)
            wave(1,start+(rules.engage-600)/1000,true)
            if (app.demo) for (let i=0;i<4;i++) wave(4+i,start+.65*(i+1))
        } else if (name === 'lock') {
            wave(2,start)
            if (releaseFlight != null) releaseFlight = setTimeout(back,app.timing.impact+lag+800)
        } else if (name === 'home') {
            music.under(false,'flight')
            wave(3,start)
            releaseFlight = setTimeout(back,app.timing.home+lag+500)
        }
        // Earliest audible frame, on the same clock as requestAnimationFrame.
        return performance.now()+lag
    }
    return {unlock,ui,beep,stopBeep,say,hush,warp,prepare,output, sample:()=>say({clips:options.sample})}
}
