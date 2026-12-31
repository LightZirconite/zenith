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
    async function render(scene, island={state:'NONE'}, music=song, pip=false) {
        const {width,height} = page.viewportSize()
        await page.evaluate(s=>{app.canPip=s.pip; drive.render(s)},{scene,layout:layout(width,height,scene,pip),island,music,pip,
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
    // Safari keeps the system status bar. Only the black background may reach the camera.
    async function safeArea(width,height,top=0,side=0,foot=0) {
        await page.setViewportSize({width,height})
        await get('#drive').evaluate((el,insets)=>{
            for (const [key,value] of Object.entries(insets)) el.style.setProperty('--'+key,value+'px')
            window.dispatchEvent(new Event('resize'))
        },{'safe-top':top,left:side,right:side,foot})
    }
    for (const width of [320,375,393,768]) {
        await safeArea(width,width===768 ? 1024 : 852,59,0,34)
        for (const scene of ['STOPPED','ROAD','FAST','ALERT']) {
            for (const pip of [false,true]) {
                await render(scene,undefined,null,pip)
                const bar = await get('.d-actions').boundingBox()
                const pause = await get('.d-bottom .d-suspend').boundingBox()
                const stop = await get('.d-actions .d-stop').boundingBox()
                assert.ok(await get('.d-bottom .d-suspend svg').isVisible())
                assert.ok(pause.width>=44 && pause.width===pause.height)
                assert.ok(Math.abs((bar.y+bar.height/2)-(pause.y+pause.height/2))<1)
                assert.ok(Math.abs(pause.x - bar.x - bar.width - 8)<1)
                assert.ok(pause.x+pause.width<=width-20 && stop.width>=74)
                if (scene==='ROAD' || scene==='STOPPED') {
                    assert.equal(bar.x,Math.max(20,(width-560)/2)+(pip?52:0))
                    assert.equal(pause.y+pause.height,page.viewportSize().height-34-12)
                }
            }
        }
    }
    await safeArea(393,852,59,0,34)
    await render('ROAD')
    const idle = await get('.d-island').boundingBox()
    assert.equal(idle.y,11)
    assert.ok(await get('.d-corner time').isHidden())
    assert.ok((await get('.d-idle > b').boundingBox()).y>=59)
    assert.ok((await get('.d-chip').boundingBox()).y>=idle.y+idle.height)
    for (const island of [slow,{...slow,state:'APPROACH'},{state:'SECTION',title:'Tronçon',average:85},
        {state:'NOTE',title:'GPS perdu'},{state:'PASSED',title:'Radar passé'},
        {state:'HAZARD',title:'Danger',distance:'320 m'},{state:'IGNORED',title:'Radar ignoré'}]) {
        await render('ALERT',island)
        const box = await get('.d-island').boundingBox()
        assert.equal(box.y,idle.y,island.state)
        assert.equal(box.x+box.width/2,393/2)
        assert.ok((await get('.d-row').boundingBox()).y>=59,island.state)
        if (island.id) {
            const ignore = await get('.d-ignore').boundingBox()
            assert.ok(ignore.y>=box.y+box.height && ignore.y+ignore.height<=(await get('.d-street').boundingBox()).y)
        }
        if (island.state==='IGNORED') assert.ok((await get('[data-action="undo"]').boundingBox()).y>=59)
    }
    await safeArea(852,393,0,59,21)
    await render('ALERT',slow)
    const wide = await get('.d-island').boundingBox()
    assert.ok(wide.x>=59+96 && wide.x+wide.width<=(await get('.d-gauge').boundingBox()).x)
    assert.ok(wide.x+wide.width<=(await get('.d-street').boundingBox()).x)
    await safeArea(375,812,44,0,34)
    await render('ROAD')
    assert.ok(await get('.d-idle').isHidden())
    assert.ok(await get('.d-corner time').isHidden())
    await render('ALERT',slow)
    assert.ok((await get('.d-island').boundingBox()).y>=44)
    await safeArea(375,667)
    await render('ROAD')
    assert.ok(await get('.d-idle').isHidden())
    assert.ok(await get('.d-corner time').isVisible())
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
