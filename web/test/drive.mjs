import assert from 'node:assert/strict'
import {defaults as settings} from '../build/site/defaults.mjs'
import {readFileSync} from 'node:fs'
import {WebData,WebDrive,WebConfirm,WebSpeed,WebNotice,WebFluid,layout,buzz,flightAudio,audioOptions,pauseAutoStart,
    autoDelay,weatherUrl,skyLook,updatePrompt,releaseText,gauge,maintenance} from '../build/site/core.mjs'

const read = file => readFileSync(new URL('../build/site/'+file,import.meta.url),'utf8')
const demo = read('demo.json'), sounds = JSON.parse(read('sounds.json'))
// A new native preference or a changed default needs a corresponding Web decision.
const source = path => readFileSync(new URL('../../'+path,import.meta.url),'utf8')
const android = source('app/src/main/kotlin/zenith/app/UserSettings.kt').split('data class SettingsState(')[1].split(') {')[0]
const ios = source('ios/Zenith/Core/SettingsStore.swift')
const entries = (text, pattern) => Object.fromEntries([...text.matchAll(pattern)].map(([,key,value])=>[key,value]))
const androidDefaults = entries(android,/^    val (\w+): [^=]+ = ([^,]+),/gm)
const iosDefaults = entries(ios,/^        (\w+) = bool\("[^"]+", (true|false)\)/gm)
const controls = new Set([...read('home.js').matchAll(/(?<!\.)(?:toggle|choice|app\.save)\('(\w+)'/g)].map(m=>m[1]))
assert.deepEqual(controls,new Set(Object.keys(settings)))
const platformOnly = new Set(['raining','carOnly','cars','soundChoice','raiseVolume','liveActivity','autoPip','containerTold','autoStartInvite'])
const shared = keys => new Set(keys.filter(k=>!platformOnly.has(k)))
assert.deepEqual(shared(Object.keys(androidDefaults)),new Set(Object.keys(settings).filter(k=>k!=='volume')))
assert.deepEqual(shared(Object.keys(iosDefaults)),new Set(Object.keys(settings).filter(k=>typeof settings[k]==='boolean')))
for (const [key,value] of Object.entries(iosDefaults)) {
    if (platformOnly.has(key)) continue
    assert.equal(androidDefaults[key],value,key)
    assert.equal(String(settings[key]),value,key)
}
assert.equal(settings.autoStart,true)
assert.equal(androidDefaults.appearance,settings.appearance === 'auto' ? 'Appearance.SYSTEM' : 'Appearance.'+settings.appearance.toUpperCase())
assert.equal(androidDefaults.fluidity,'Fluidity.Choice.'+settings.fluidity.toUpperCase())
const strengths = JSON.parse(ios.match(/let buzzNames = (\[.*\])/)[1])
assert.equal(androidDefaults.buzzStrength,'BuzzStrength.'+strengths[settings.buzzStrength])
assert.equal(Number(ios.match(/buzzStrength = .*\?\? (\d+)/)[1]),settings.buzzStrength)
assert.equal(pauseAutoStart(false,false),false)
assert.equal(pauseAutoStart(true,false),true)
assert.equal(pauseAutoStart(false,true),true)
const start = Date.UTC(2026,11,1,12)
const essential = new WebFluid('essential',false,null,start)
assert.deepEqual(essential.choices.map(c=>c.key),['auto','full','light','minimal','essential'])
assert.equal(essential.label,'Essentiel')
assert.ok(essential.simpleMap && essential.essential && !essential.idleMoves && !essential.movingVideo && !essential.movingWeather)
assert.equal(essential.gap,100)
assert.equal(essential.smallGap,100)
const minimal = new WebFluid('minimal',false,null,start)
const automatic = new WebFluid('auto',false,'MINIMAL;0;'+start+';5;0',start)
automatic.battery(100,true,start)
const stages = []
for (let i=0;i<300;i++) {
    assert.equal(minimal.frame(80,false),false)
    if (automatic.frame(80,false)) stages.push(automatic.gap)
}
assert.equal(minimal.gap,48)
assert.equal(minimal.smallGap,66)
assert.deepEqual(stages,[66,100])
assert.ok(automatic.essential && automatic.simpleMap)
assert.equal(automatic.smallGap,100)
for (let i=0;i<300;i++) automatic.frame(100,true)
assert.equal(automatic.finish(start+120000,true),'MINIMAL;0;'+start+';5;0')
assert.match(automatic.report(null,'test'),/Essentiel/)
assert.match(automatic.report(null,'test'),/Images de la carte en retard : Presque aucune/)
assert.equal(automatic.gap,48)
const saved = {recent:start-5000,old:start-91*86400000}
const plan = maintenance(saved,['recent','new'],start)
assert.deepEqual(plan.remove,['old'])
assert.deepEqual(plan.kept,{recent:saved.recent,new:start})
assert.equal(maintenance(plan.kept,['recent'],start+1000).changed,false)
assert.equal(autoDelay(start,start+3600000),11*3600000)
assert.equal(autoDelay(start,start+43200000),0)
assert.equal(autoDelay(start,start-1),0)
const dial = new WebSpeed()
assert.equal(dial.update(start,45,5,120,null,null).rough,true)
assert.deepEqual(dial.update(start,45,5,4,0,null),{speed:0,due:true})
assert.deepEqual(dial.update(start+4000,45,5,4,10,0),{speed:36,due:true})
assert.deepEqual(dial.update(start+4500,45,5,4,20,36),{speed:72,due:false})
assert.deepEqual(dial.update(start+4900,45,5,4,25,36),{speed:90,due:true})
assert.equal(gauge(72,70).speedColor,'#ff3b30')
const notice = new WebNotice()
assert.equal(notice.update('demo-1',true),'NONE')
assert.equal(notice.update('demo-1',false),'POST')
assert.equal(notice.text(90,'D 107'),'Devant toi, D 107. Limite 90.')
assert.equal(notice.update('demo-1',false),'NONE')
assert.equal(notice.update(null,false),'REMOVE')
assert.equal(notice.update('demo-1',false),'NONE')
assert.equal(releaseText('## Corrections\n- bips\n## Nouveautés\n- essai\n- essai'),'Nouveautés\n• Essai\n\nCorrections\n• Bips')
assert.equal(releaseText('- voir [le guide](https://example.org/)'),'Nouveautés\n• Voir le guide')
const data = new WebData()
const cached = new WebData()
const radarList = (day, count) => JSON.stringify({
    generated:'2026-12-' + day + 'T09:00:00+00:00',
    radars:Array.from({length:count}, (_,i) => ({id:'a'+i,type:'FIXED',lat:45+i*.001,lon:3})),
})
assert.equal(cached.radars(radarList(15,10),false).count,10)
assert.throws(() => cached.radars(radarList(16,0),false))
assert.throws(() => cached.radars(radarList(16,1),false))
assert.throws(() => cached.radars(radarList(14,10),false))
assert.equal(cached.radars(radarList(12,2).replaceAll('"id":"a','"id":"b'),true).count,12)
assert.equal(cached.radars(radarList(16,10),false).count,12)
assert.equal(cached.radars(radarList(16,2),true).count,10, 'Une caméra déplacée dans l’autre liste reste unique')
// Drive across the border without a foreign list, then with a usable but stale one.
{
    const fetch = globalThis.fetch, now = Date.now
    let time = now(), requests = 0, online = false, count
    try {
        globalThis.self = globalThis
        const {sources} = await import('../build/site/data.js')
        Date.now = () => time
        globalThis.fetch = async url => {
            if (url.endsWith('manifest.json')) return Response.json({tiles:{home:1}})
            if (url.endsWith('radars.json.gz')) return new Response(radarList(15,10))
            assert.ok(url.endsWith('radars_abroad.json.gz'))
            requests++
            return online ? new Response(radarList(15,2).replaceAll('"id":"a','"id":"b')) : Response.error()
        }
        const db = sources(new WebData(), stats => { count = stats.count }, () => {})
        await db.refresh(false)
        db.around(41.38,2.1,45)
        await new Promise(resolve => setImmediate(resolve))
        assert.ok(db.retry, 'Une liste étrangère manquante doit être redemandée')
        online = true
        time += 60000
        await db.refresh(false)
        assert.equal(count,12)
        assert.equal(db.retry,false)
        online = false
        time += 8*86400000
        await db.refresh(false)
        assert.equal(count,12)
        assert.equal(db.retry,false, 'La liste étrangère reste disponible après une panne')
        time += 60000
        await db.refresh(false)
        assert.equal(requests,3, 'Ne pas recharger une copie de secours à chaque minute')
        time += 9*60000
        assert.ok(db.retry)
        online = true
        await db.refresh(false)
        assert.equal(requests,4)
        assert.equal(db.retry,false)
    } finally {
        globalThis.fetch = fetch
        Date.now = now
        delete globalThis.self
    }
}
const unit = (practice=false, resume=null, events=[]) => new WebDrive(data,settings,demo,practice,start,resume,e=>events.push(e))

assert.equal(layout(390,844,'STOPPED').ring,118)
assert.equal(layout(844,390,'ALERT').player,'MINI')
assert.equal(buzz(3,0).length,5)
assert.equal(flightAudio(1).length,88200)
for (const name of audioOptions().sample) assert.ok(sounds['voice/'+name])

// Drive the actual Kotlin/JS build through the same D 107 as DemoDriveTest.
function replay(practice, prefs=settings) {
    const events = [], views = [], session = new WebDrive(data,prefs,demo,practice,start,null,e=>events.push(e))
    for (let second=0;second<280;second++) {
        const now = start+second*1000
        session.tick(now)
        if (events.at(-1)?.type === 'stop') break
        session.beep(now)
        const view = session.view(now,false)
        views.push(view)
        if (second % 10 === 0) structuredClone(session.frame(now,390,640,false,false))
    }
    assert.ok(views.length >= 150 && views.length <= 275)
    assert.ok(session.summary().headline.length)
    return {views,events}
}
const {views,events} = replay(false)
assert.ok(views.filter(s=>s.roadName === 'D 107').length > views.length*.85)
assert.deepEqual([...new Set(views.map(s=>s.island.id).filter(Boolean))],['demo-1','demo-2','demo-3>start','demo-3'])
for (const state of ['APPROACH','SLOW_DOWN','SECTION','PASSED','HAZARD','NOTE']) {
    assert.ok(views.some(s=>s.island.state === state),state)
}
assert.equal(events.filter(e=>e.cue === 'passed').length,3)
assert.ok(events.some(e=>e.type === 'beep'))
assert.ok(events.some(e=>e.cue === 'brake'))
const dips = events.filter(e=>e.type === 'roadMusic')
assert.ok(dips.length > 1 && dips.slice(0,-1).every(e=>e.on && e.timeout === 6000))
assert.equal(dips.at(-1).on,false)
const regular = replay(false,{...settings,lowerMusic:false})
assert.deepEqual(regular.events,events.filter(e=>e.type !== 'roadMusic'))
const quiet = replay(false,{...settings,brake:false})
assert.ok(!quiet.events.some(e=>e.cue === 'brake'))
assert.ok(quiet.events.some(e=>e.type === 'beep'))
assert.deepEqual(quiet.events.filter(e=>e.cue === 'approach'),events.filter(e=>e.cue === 'approach'))
assert.deepEqual(quiet.views.map(s=>s.island.state),views.map(s=>s.island.state))
for (const evt of events.filter(e=>e.type === 'say')) {
    assert.ok(sounds['tones/'+evt.cue])
    for (const name of evt.clips || []) assert.ok(sounds['voice/'+name],name)
}
const lesson = replay(true)
assert.ok(!lesson.events.some(e=>e.type === 'roadMusic'))
assert.ok(!lesson.events.some(e=>e.type === 'say' || e.type === 'beep'))
for (const pulses of [1,2,3]) assert.ok(lesson.events.some(e=>e.pulses === pulses))
const drive = unit()
const first = views.findIndex(s=>s.island.id === 'demo-1')
const time = start+first*1000
drive.tick(time)
drive.online(true)
const main = drive.frame(time,390,640,false,false)
assert.equal(main.local,undefined)
const mini = drive.frame(time,384,216,false,true)
assert.ok(mini.local)
assert.equal(mini.y,.5)
drive.online(false)
const local = drive.frame(time+1,390,640,false,false)
assert.ok(local.local)
// No new fix between sketches. The route and radar must stay in place.
const lighter = drive.frame(time+1,390,640,false,false,true)
assert.ok(lighter.local.minorEnd > local.local.minorEnd)
assert.deepEqual(lighter.local.ahead,local.local.ahead)
assert.equal(lighter.local.majorEnd,local.local.majorEnd)
assert.deepEqual(lighter.pins,local.pins)
assert.ok(lighter.pins.some(pin=>pin.active))
const small = drive.frame(time+1,384,216,false,true,true)
assert.ok(small.local.minorEnd > mini.local.minorEnd)
assert.ok(small.pins.some(pin=>pin.active))
drive.ignore('demo-1')
assert.equal(drive.view(time,false).island.state,'IGNORED')
const resume = unit(false,drive.checkpoint(''))
resume.tick(start)
assert.notEqual(resume.view(start,false).island.id,'demo-1')
drive.ignore(null)
drive.tick(time+1000)
assert.equal(drive.view(time+1000,false).island.id,'demo-1')

const confirm = new WebConfirm(start)
for (let i=0;i<6;i++) assert.equal(confirm.fix(start+i*1000,45,5,20,5),false)
assert.equal(confirm.fix(start+6000,45.0005,5,20,5),true)
const live = new WebDrive(data,settings,null,false,start,null,()=>{})
const noDoppler = new WebDrive(data,settings,null,false,start,null,()=>{})
for (let i=0;i<8;i++) {
    noDoppler.live(null,start+i*1000)
    noDoppler.fix(start+i*1000,45+i*.0002,5,4,null,null,false)
}
assert.ok(noDoppler.view(start+7000,false).speed > 50)
live.tick(start+61000)
assert.equal(live.view(start+61000,false).lost,true)
live.fix(start+62000,45,5,4,0,null,false)
assert.ok(live.view(start+62000,false).chips.includes('GPS ±4 m'))
assert.ok(!live.view(start+65000,false).chips.includes('GPS ±4 m'))
assert.ok(weatherUrl(45.12345,5.23456).includes('latitude=45.1&longitude=5.2'))
assert.equal(skyLook('{"current":{"weather_code":71,"precipitation":1}}').kind,'SNOW')
assert.equal(updatePrompt(start,1,start,start+3600000).due,false)
assert.equal(updatePrompt(start,1,start,start+14*86400000).later,null)
assert.equal(live.weather('{"current":{"weather_code":63,"precipitation":1}}',start),'RAIN')
console.log('Zenith Web · parité des réglages, démo, alertes, sons, entraînement, suspension, GPS et météo vérifiés.')
