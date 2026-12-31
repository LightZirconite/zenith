import assert from 'node:assert/strict'
import {readFile} from 'node:fs/promises'
import {createRequire} from 'node:module'
import {layout} from '../build/site/core.mjs'

// Exercise the real controls without sending a command to a player or opening a map.
const {chromium} = createRequire(import.meta.url)('playwright-core')
const source = name => readFile(new URL('../site/'+name,import.meta.url),'utf8')
const browser = await chromium.launch({executablePath:process.env.CHROME_BIN || '/usr/bin/chromium'})
try {
    const page = await browser.newPage({viewport:{width:390,height:844},reducedMotion:'reduce'})
    page.setDefaultTimeout(4000)
    const errors = []
    page.on('pageerror',e => errors.push(e.message))
    await page.route('**/*',route => route.abort())
    await page.setContent('<section id="drive"></section>')
    for (const name of ['style.css','drive.css']) await page.addStyleTag({content:await source(name)})
    await page.evaluate(async code => {
        const {createDrive} = await import(URL.createObjectURL(new Blob([code],{type:'text/javascript'})))
        const events = window.events = []
        const app = window.app = {
            level:'full', fluid:{level:'full',movingVideo:true,movingWeather:true}, settings:{}, spotify:{connected:true}, touch(){}, haptic(){},
            music:action=>events.push(action), sound:name=>events.push('sound/'+name),
            ignore:id=>events.push('ignore/'+id), undo:()=>events.push('undo'),
            timing:{hold:250,dive:950,landing:.66,impact:877,recede:1200,home:1300},
            warp(name){ events.push(name); return performance.now()+100 },
        }
        const drive = window.drive = createDrive(document.querySelector('#drive'),app)
        drive.show()
    },await source('drive.js'))
    const song = {id:'one',title:'Titre',artist:'Artiste',playing:true,liked:false,positionMs:2000,durationMs:60000}
    const slow = {state:'SLOW_DOWN',title:'Radar autonome possible',distance:'130 m',id:'A',limit:70,
        color:'#ffd60a',detail:'18 km/h au-dessus',warn:true}
    async function render(scene, island={state:'NONE'}, music=song) {
        const {width,height} = page.viewportSize()
        await page.evaluate(s=>drive.render(s),{scene,layout:layout(width,height,scene),island,music,
            speed:88,limit:70,fill:.67,tick:.54,speedColor:'#ff3b30',roadName:'D 107',rainLowered:true,snow:true})
    }
    const drain = () => page.evaluate(()=>events.splice(0))
    const get = selector => page.locator(selector)
    const size = async selector => (await get(selector).boundingBox()).height
    for (const [scene,height] of [['STOPPED',148],['ROAD',58],['FAST',44]]) {
        await render(scene)
        assert.equal(await size('.d-strip'),height)
    }
    await render('STOPPED')
    assert.ok(await get('.d-gauge .d-flake').isVisible())
    await get('.d-strip .d-heart').click()
    assert.deepEqual(await drain(),['like','sound/like'])
    async function swipe(...path) {
        const {x,y,height} = await get('.d-strip').boundingBox()
        await page.mouse.move(x+230,y+height/2)
        await page.mouse.down()
        for (const dx of path) await page.mouse.move(x+230+dx,y+height/2,{steps:5})
        await page.mouse.up()
    }
    await swipe(-130,-40)
    assert.deepEqual(await drain(),[])
    await swipe(-130)
    await swipe(-130)
    assert.deepEqual(await drain(),['next'])
    await render('ROAD',undefined,{...song,canControl:false})
    assert.ok(await get('.d-strip .d-playback').isDisabled())
    await swipe(-130)
    assert.deepEqual(await drain(),[])
    for (const [width,height] of [[320,480],[390,844],[568,320],[844,390],[1024,768]]) {
        await page.setViewportSize({width,height})
        await render('ALERT',slow)
        const ignore = await get('.d-ignore').boundingBox()
        const ring = await get('.d-gauge').boundingBox()
        assert.ok(ignore.x+ignore.width<=ring.x || ignore.y+ignore.height<=ring.y, 'Ignorer chevauche la vitesse à '+width)
        assert.ok(await get('.d-row strong').isVisible())
        assert.equal(await get('.d-row strong').textContent(),'130 m')
        await get('.d-ignore').click()
        await render('ROAD',{state:'IGNORED',title:'Radar ignoré'})
        await get('[data-action="undo"]').click()
        assert.deepEqual(await drain(),['ignore/A','sound/tap','undo','sound/tap'])
    }
    await render('ROAD')
    await get('.d-tile').click()
    assert.ok(await get('.d-page').isVisible())
    await render('ALERT',slow)
    assert.ok(await get('.d-page').isHidden())
    await page.evaluate(()=>{
        drive.hide()
        drive.show({practice:true,demo:true})
        drive.render({practiceCue:'Priorité à droite · 80 m',practicePulses:2})
    })
    assert.equal(await get('.d-cue i').count(),2)
    assert.ok(await get('.d-gauge').isHidden())
    assert.ok(await get('.d-dock').isHidden())
    await page.emulateMedia({reducedMotion:'no-preference'})
    await page.clock.install()
    await page.clock.pauseAt(new Date(Date.now()+1000))
    await page.evaluate(()=>{
        drive.hide()
        app.settings.flight = true
        drive.show()
        drive.render({fixLevel:2})
    })
    await page.clock.runFor(200)
    assert.deepEqual(await drain(),['engage',2])
    await page.evaluate(()=>drive.render({hasFix:true,roadsReady:true,fixLevel:4,speed:0}))
    await page.clock.runFor(1950)
    assert.deepEqual(await drain(),[4,'lock'])
    await page.clock.runFor(875)
    assert.equal(await get('.d-scene').evaluate(el=>el.inert),true)
    await page.clock.runFor(150)
    assert.equal(await get('.d-scene').evaluate(el=>el.inert),false)
    await page.evaluate(()=>drive.hide())
    await page.clock.runFor(1350)
    assert.ok(await get('#drive').isVisible())
    await page.clock.runFor(100)
    assert.ok(await get('#drive').isHidden())
    assert.deepEqual(await drain(),['home'])
    assert.deepEqual(errors,[])
    console.log('Zenith Web · compteur, îlot, annulation, musique, gestes et entraînement vérifiés.')
} finally {
    await browser.close()
}
