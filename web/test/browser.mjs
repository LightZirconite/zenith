import assert from 'node:assert/strict'
import {once} from 'node:events'
import {readdir, readFile} from 'node:fs/promises'
import {createServer} from 'node:http'
import {createRequire} from 'node:module'
import {extname, join} from 'node:path'
import {fileURLToPath} from 'node:url'

const {chromium} = createRequire(import.meta.url)('playwright-core')
const site = fileURLToPath(new URL('../build/site/', import.meta.url))
const scope = '/zenith/'
const mime = {
    '.html':'text/html; charset=utf-8', '.css':'text/css', '.js':'text/javascript',
    '.mjs':'text/javascript', '.json':'application/json', '.webmanifest':'application/manifest+json',
    '.png':'image/png', '.ttf':'font/ttf', '.gz':'application/gzip', '.txt':'text/plain',
}

// Keep the deployment prefix, including for the worker and its offline cache.
let updateAvailable = false
let testSpotify = false
const server = createServer(async (req, res) => {
    try {
        const path = new URL(req.url, 'http://127.0.0.1').pathname
        if (!path.startsWith(scope)) return res.writeHead(404).end()
        const file = path.slice(scope.length) || 'index.html'
        let body = await readFile(join(site, file))
        if (testSpotify && file === 'config.js') {
            const config = JSON.parse(body.toString().replace('export default ',''))
            body = 'export default ' + JSON.stringify({...config, client:'test'})
        }
        if (updateAvailable && file === 'sw.js') {
            body = body.toString().replace('zenith-shell-', 'zenith-shell-new-')
        }
        res.writeHead(200, {'Content-Type':mime[extname(file)] || 'application/octet-stream'}).end(body)
    } catch (error) {
        res.writeHead(error.code === 'ENOENT' ? 404 : 500).end()
    }
})

// The sample tile changes with each data release. Stay away from adjacent tiles.
const files = await readdir(join(site, 'data'))
const tile = files.map(name => /^roads_(-?\d+)_(-?\d+)\.json\.gz$/.exec(name)).find(Boolean)
assert.ok(tile, 'Une tuile de routes est nécessaire au test GPS.')
const geolocation = {latitude:Number(tile[1])/2 + .25, longitude:Number(tile[2])/2 + .25, accuracy:4}
const portrait = {width:390, height:844}
const errors = []

// Listen alongside the app, including for errors caught and reported as messages.
// Never log coordinates, GPX records, request URLs or other message payloads.
function observeWorker() {
    window.driveEvents = new Set()
    window.voiceStarted = false
    const play = AudioBufferSourceNode.prototype.start
    AudioBufferSourceNode.prototype.start = function(...args) {
        const result = play.apply(this,args)
        // Hugo's introduction is one recording. Exclude short UI sounds.
        if (this.buffer?.duration > 1 && this.context.state === 'running') window.voiceStarted = true
        return result
    }
    window.Worker = class extends Worker {
        constructor(...args) {
            super(...args)
            const fail = () => console.error('Erreur du moteur de conduite')
            this.addEventListener('error', fail)
            this.addEventListener('messageerror', fail)
            this.addEventListener('message', ({data}) => {
                if (data.failed || ['failed', 'warning', 'dataError'].includes(data.type)) fail()
                if (['point','read','suspended'].includes(data.type)) window.driveEvents.add(data.type)
                if (data.type === 'state' && data.state.roadsReady) window.driveEvents.add('roads')
            })
        }
    }
}

function button(page, name) {
    return page.getByRole('button', {name, exact:true})
}

async function home(page) {
    await button(page, 'Démarrer').waitFor()
    await page.locator('.radars').filter({hasText:/[1-9][\d\s]* radars/}).waitFor()
}

// A browser can deliver a real position while Permissions still reports "prompt",
// or grant permission long before the first GPS reading arrives.
async function locationWelcome(browser, url, origin, slowGps) {
    const context = await browser.newContext({
        geolocation, viewport:portrait, reducedMotion:'reduce', hasTouch:true,
        userAgent:slowGps ? undefined : 'Mozilla/5.0 (iPhone) AppleWebKit/605.1.15 FxiOS/145.0 Mobile/15E148',
    })
    try {
        await context.grantPermissions(slowGps ? [] : ['geolocation'], {origin})
        await context.route(target => target.origin !== origin, route => route.abort())
        const page = await context.newPage()
        page.setDefaultTimeout(5000)
        await page.addInitScript(slow => {
            if (slow) {
                navigator.geolocation.getCurrentPosition = () => { window.waitingForGps = true }
            } else {
                const query = navigator.permissions.query.bind(navigator.permissions)
                navigator.permissions.query = descriptor => descriptor.name === 'geolocation'
                    ? Promise.resolve({state:'prompt'}) : query(descriptor)
            }
        }, slowGps)
        await page.goto(url)
        await button(page, 'Continuer').tap()
        const heading = name => page.getByRole('heading', {name, exact:true}).waitFor()
        await heading('Ta position')
        await button(page, 'Continuer').tap()
        if (slowGps) {
            await page.waitForFunction(() => window.waitingForGps)
            await context.grantPermissions(['geolocation'], {origin})
        }
        const compass = await page.evaluate(() => typeof window.DeviceOrientationEvent?.requestPermission === 'function')
        await heading(slowGps ? 'Les notifications' : compass ? 'La boussole' : 'Zenith sur ton écran d’accueil')
        if (slowGps) {
            await context.clearPermissions()
            await context.grantPermissions([], {origin})
            assert.equal(await page.evaluate(async () =>
                (await navigator.permissions.query({name:'geolocation'})).state), 'denied')
            await heading('Ta position')
        }
    } finally {
        await context.close()
    }
}

// A Home Screen shortcut starts a new document even after a successful welcome.
// Simulate WebKit's incomplete permission descriptors, never an actual GPS fix.
async function returningShortcut(browser, url, origin) {
    const context = await browser.newContext({geolocation, viewport:portrait, hasTouch:true,
        reducedMotion:'reduce',userAgent:'Mozilla/5.0 (iPhone) AppleWebKit/605.1.15 Mobile/15E148'})
    try {
        await context.grantPermissions(['geolocation','notifications'],{origin})
        await context.route(target => target.origin !== origin, route => route.abort())
        await context.addInitScript(() => {
            Object.defineProperty(navigator,'standalone',{value:true})
            localStorage.setItem('zenith.home.welcomed','1')
            localStorage.setItem('zenith.settings',JSON.stringify({autoStart:false, weatherFx:false}))
            const query = navigator.permissions.query.bind(navigator.permissions)
            const geo = window.geo = {state:sessionStorage.getItem('geo') || 'prompt'}
            navigator.permissions.query = descriptor => {
                if (descriptor.name === 'geolocation') return Promise.resolve(geo)
                if (['accelerometer','gyroscope','magnetometer'].includes(descriptor.name))
                    return Promise.reject(new TypeError())
                return query(descriptor)
            }
            const get = navigator.geolocation.getCurrentPosition.bind(navigator.geolocation)
            window.requests = 0
            navigator.geolocation.getCurrentPosition = (...args) => {
                requests++
                if (sessionStorage.getItem('gps') !== 'silent') get(...args)
            }
            let tapped = false
            addEventListener('click', event => { tapped = event.isTrusted }, true)
            DeviceOrientationEvent.requestPermission = async () => {
                if (sessionStorage.getItem('compass') === 'ask' && !tapped)
                    throw new DOMException('Gesture required','NotAllowedError')
                return 'granted'
            }
        })
        const page = await context.newPage()
        page.setDefaultTimeout(7500)
        const heading = name => page.getByRole('heading',{name,exact:true}).waitFor()
        await page.goto(url)
        await home(page)
        assert.equal(await page.evaluate(()=>requests),1)
        await page.evaluate(()=>sessionStorage.setItem('compass','ask'))
        await page.reload()
        await heading('La boussole')
        await button(page,'Continuer').tap()
        await home(page)
        await page.evaluate(()=>{ geo.state='denied'; geo.onchange() })
        await heading('Ta position')
        await page.evaluate(()=>sessionStorage.setItem('geo','denied'))
        await page.reload()
        await heading('Ta position')
        assert.equal(await page.evaluate(()=>requests),0)
        await page.evaluate(()=>{ sessionStorage.clear(); sessionStorage.setItem('gps','silent') })
        await page.reload()
        await heading('Ta position')
        assert.equal(await page.evaluate(()=>requests),1)
    } finally {
        await context.close()
    }
}

// A configured build offers Spotify on home. Keep the entire sign-in on the
// local fixture, including the redirect, and never use a real account.
async function spotifyInvitation(browser, url, origin) {
    const context = await browser.newContext({
        viewport:portrait, reducedMotion:'reduce', geolocation,
    })
    try {
        await context.grantPermissions(['geolocation','notifications','accelerometer','gyroscope','magnetometer'], {origin})
        await context.addInitScript(() => {
            localStorage.setItem('zenith.home.welcomed','1')
            // Handle the exchange before it reaches the network, even if a
            // service worker controls the page on return from the provider.
            const fetch = window.fetch.bind(window)
            window.fetch = async (target, options) => {
                if (target !== 'https://accounts.spotify.com/api/token') return fetch(target, options)
                const form = options.body
                if (options.method !== 'POST' || form.get('client_id') !== 'test' || form.get('code') !== 'test' ||
                    form.get('redirect_uri') !== location.href || !form.get('code_verifier')) {
                    throw new Error('Retour Spotify incorrect')
                }
                return Response.json({access_token:'test',expires_in:3600})
            }
        })
        const page = await context.newPage()
        page.setDefaultTimeout(7500)
        testSpotify = true
        let requests = 0
        await context.route(target => target.origin !== origin, route => {
            const target = new URL(route.request().url())
            if (target.origin === 'https://accounts.spotify.com' && target.pathname === '/authorize') {
                requests++
                assert.equal(target.searchParams.get('redirect_uri'), url)
                assert.equal(target.searchParams.get('client_id'), 'test')
                assert.ok(target.searchParams.get('state'))
                return route.fulfill({contentType:'text/html',body:`<title>Spotify</title>
                    <a>Refuser</a><a>Accepter</a>
                    <script>
                        const request = new URLSearchParams(location.search)
                        const [deny, grant] = document.querySelectorAll('a')
                        for (const [link,answer] of [[deny,{error:'access_denied'}],[grant,{code:'test'}]]) {
                            const callback = new URL(request.get('redirect_uri'))
                            callback.search = new URLSearchParams({...answer,state:request.get('state')})
                            link.href = callback.href
                        }
                    </script>`})
            }
            return route.abort()
        })
        await page.goto(url)
        await home(page)
        const connect = button(page,'Se connecter')
        await connect.waitFor()
        assert.equal(requests,0)
        for (const viewport of [portrait,{width:844,height:390},{width:320,height:568},{width:568,height:320}]) {
            await page.setViewportSize(viewport)
            for (const control of [connect,button(page,'Pas de Spotify'),button(page,'Démarrer')]) {
                await control.click({trial:true})
                assert.ok(await control.evaluate(b => {
                    const box = b.getBoundingClientRect()
                    const label = document.createRange()
                    label.selectNodeContents(b)
                    const text = label.getBoundingClientRect()
                    return box.top >= 0 && box.bottom <= innerHeight && text.left >= box.left && text.right <= box.right
                }))
            }
        }
        await page.setViewportSize(portrait)
        async function authorize(control, answer) {
            await control.click()
            await page.waitForURL(target => target.hostname === 'accounts.spotify.com')
            // Return from the provider's page in the same tab, like a real acceptance or refusal.
            await page.getByRole('link',{name:answer}).click()
            await page.waitForURL(url)
        }
        await authorize(connect, 'Refuser')
        await page.getByText('La connexion à Spotify a échoué.',{exact:true}).waitFor()
        await button(page,'Pas de Spotify').click()
        await connect.waitFor({state:'hidden'})
        await page.reload()
        await home(page)
        await page.waitForTimeout(1200)
        assert.equal(await connect.count(),0)
        await button(page,'Réglages').click()
        await button(page,/^Musique/).click()
        await authorize(button(page,/Compte Spotify.*Connecter/), 'Accepter')
        await home(page)
        await button(page,'Réglages').click()
        await button(page,/^Musique.*Spotify/).waitFor()
        assert.equal(requests,2)
    } finally {
        testSpotify = false
        await context.close()
    }
}

async function welcome(page, context, origin) {
    const heading = name => page.getByRole('heading', {name, exact:true}).waitFor()
    await heading('Bienvenue')
    await page.waitForFunction(() => navigator.serviceWorker.controller?.state === 'activated')
    await button(page, 'Continuer').click()
    await heading('Ta position')
    await button(page, 'Continuer').click()
    await button(page, 'Réessayer').waitFor()
    await page.getByText(/^Autorise la position/).waitFor()
    await context.grantPermissions(['geolocation'], {origin})
    await heading('Les notifications')
    await button(page, 'Continuer').click()
    await button(page, 'Réessayer').waitFor()
    await page.getByText(/^Autorise les notifications/).waitFor()
    await context.grantPermissions(['geolocation', 'notifications'], {origin})
    if (await page.evaluate(() => typeof window.DeviceOrientationEvent?.requestPermission === 'function')) {
        await heading('La boussole')
        await context.grantPermissions(['geolocation', 'notifications', 'accelerometer', 'gyroscope', 'magnetometer'], {origin})
    }
    await heading('Zenith sur ton écran d’accueil')
    // Chromium can offer installation while this screen is already visible.
    await button(page, /^(Plus tard|Continuer)$/).click()
    await heading('Tout est prêt')
    await button(page, "C'est parti").click()
    await home(page)
    assert.equal(await button(page,/Mise à jour ·/).count(),0,'La première installation n’est pas une mise à jour.')
}

async function flight(page) {
    await page.emulateMedia({reducedMotion:'no-preference'})
    await button(page, 'Réglages').click()
    await button(page, 'Écran').click()
    await button(page, /^Fluidité/).click()
    await button(page, /^Complète/).click()
    await button(page.locator('.panel:not([inert])'), 'Retour').click()
    await page.getByRole('switch',{name:/Animations de départ/}).click()
    await page.reload()
    await home(page)
    await button(page,'Trajet de démo').click({delay:660})
    await page.locator('#drive.flying').waitFor({state:'attached'})
    await page.locator('#drive:not(.flying)').waitFor()
    await localMap(page)
    await page.setViewportSize({width:1060,height:730})
    await button(page.locator('.d-dock'), 'Arrêter').click()
    await page.locator('#drive.returning').waitFor({state:'attached'})
    await home(page)
    await page.locator('#drive').waitFor({state:'hidden'})
    await page.setViewportSize(portrait)
    await page.emulateMedia({reducedMotion:'reduce'})
}

async function automaticTheme(browser, url, origin) {
    const context = await browser.newContext({viewport:portrait, timezoneId:'Europe/Paris', colorScheme:'dark'})
    try {
        await context.route(target => target.origin !== origin, route => route.abort())
        await context.addInitScript(() => {
            localStorage.setItem('zenith.settings',JSON.stringify({autoStart:false, weatherFx:false}))
        })
        const page = await context.newPage()
        await page.clock.install({time:new Date('2026-07-14T18:59:15Z')}) // 20:59 in summer
        await page.goto(url)
        await page.locator('html[data-theme]').waitFor({state:'attached',timeout:5000})
        const scheme = () => page.evaluate(() => getComputedStyle(document.documentElement).colorScheme)
        assert.equal(await scheme(),'light')
        // Cross 21:00 with the page still visible and the phone's setting unchanged.
        await page.clock.fastForward(50000)
        assert.equal(await scheme(),'dark')
        await page.emulateMedia({colorScheme:'light'})
        await page.clock.setFixedTime(new Date('2026-12-14T19:00:00Z')) // 20:00 in winter
        await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')))
        assert.equal(await scheme(),'dark')
        await page.clock.setFixedTime(new Date('2026-12-15T11:00:00Z'))
        await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')))
        assert.equal(await scheme(),'light')
    } finally { await context.close() }
}

async function preferences(page) {
    await button(page, 'Réglages').click()
    await button(page, /^Ce qui est annoncé/).click()
    const brake = page.getByRole('switch',{name:/Alerte « Ralentis »/})
    assert.equal(await brake.getAttribute('aria-checked'),'true')
    await brake.click()
    await page.waitForFunction(() => JSON.parse(localStorage.getItem('zenith.settings')).brake === false)
    assert.equal(await page.getByRole('switch',{name:/Bips de danger/}).getAttribute('aria-checked'),'true')
    await button(page.locator('.panel:not([inert])'), 'Retour').click()
    await button(page, /^Ce qui est annoncé/).click()
    assert.equal(await brake.getAttribute('aria-checked'),'false')
    await brake.click()
    await button(page.locator('.panel:not([inert])'), 'Retour').click()
    await button(page, /^Son et voix/).click()
    const lowerMusic = page.getByRole('switch',{name:/Baisser la musique à l’approche/})
    assert.equal(await lowerMusic.getAttribute('aria-checked'),'true')
    await lowerMusic.click()
    await page.waitForFunction(() => JSON.parse(localStorage.getItem('zenith.settings')).lowerMusic === false)
    assert.equal(await page.evaluate(() => JSON.parse(localStorage.getItem('zenith.settings')).pauseMusic),true)
    await lowerMusic.click()
    await page.evaluate(() => { window.voiceStarted = false })
    await button(page, /Écouter/).click()
    await page.waitForFunction(() => window.voiceStarted)
    await button(page.locator('.panel:not([inert])'), 'Retour').click()
    await button(page, /^Apparence/).click()
    await button(page, /^Sombre/).click()
    assert.equal(await page.evaluate(() => getComputedStyle(document.documentElement).colorScheme), 'dark')
    await button(page, /^Clair/).click()
    assert.equal(await page.evaluate(() => getComputedStyle(document.documentElement).colorScheme), 'light')
    await button(page.locator('.panel:not([inert])'), 'Retour').click()
    await button(page, 'Écran').click()
    await button(page, /^Fluidité/).click()
    await button(page, /^Essentiel/).click()
    await page.emulateMedia({reducedMotion:'no-preference'})
    await page.reload()
    await home(page)
    await page.locator('html[data-level=essential] #home.still').waitFor()
    await button(page, 'Trajet de démo').click({delay:650})
    await page.locator('#drive[data-level=essential]:not(.flying)').waitFor()
    await localMap(page)
    assert.equal(await page.locator('.maplibregl-map').count(),0)
    if (await smallWindow(page)) {
        assert.equal(await page.evaluate(()=>documentPictureInPicture.window.document.documentElement.dataset.level),'essential')
        await closeSmallWindow(page)
    }
    await button(page, 'Arrêter').click()
    await home(page)
    await page.emulateMedia({reducedMotion:'reduce'})
    await button(page, 'Réglages').click()
    await button(page, 'Écran').click()
    await button(page, /^Fluidité/).click()
    assert.equal(await button(page, /^Essentiel/).getAttribute('aria-pressed'),'true')
    await button(page, /^Minimale/).click()
    await page.reload()
    await home(page)
    await page.locator('html[data-theme=light][data-level=minimal]').waitFor({state:'attached'})
}

async function localMap(page) {
    // Wait for paint, not just for the canvas created before the first frame.
    await page.waitForFunction(() => [...document.querySelectorAll('.d-map canvas')].some(canvas =>
        canvas.width && canvas.height && canvas.getContext('2d')?.getImageData(
            canvas.width / 2, canvas.height / 2, 1, 1).data[3] > 0))
}

async function smallWindow(page) {
    if (await page.evaluate(() => !!window.documentPictureInPicture)) {
        await button(page, 'Petite fenêtre').click()
        await page.waitForFunction(() => {
            const doc = documentPictureInPicture.window?.document
            return doc && /^\d+$/.test(doc.querySelector('#reading strong')?.textContent) &&
                [...doc.querySelectorAll('#map canvas')].some(canvas => canvas.width && canvas.height &&
                    canvas.getContext('2d')?.getImageData(canvas.width/2, canvas.height/2, 1, 1).data[3])
        })
        return true
    }
    return false
}
async function closeSmallWindow(page) {
    await page.evaluate(() => documentPictureInPicture.window.close())
    await page.waitForFunction(() => !documentPictureInPicture.window)
    await localMap(page)
}

async function demo(page) {
    const chip = page.getByText('Démo · trajet simulé', {exact:true})
    const speed = page.locator('.d-reading b').filter({hasText:/^\d+$/})
    await button(page, 'Trajet de démo').click()
    await button(page, 'Démarrer').waitFor()
    await button(page, 'Trajet de démo').click({delay:650})
    await chip.waitFor()
    await speed.waitFor()
    await localMap(page)
    await page.waitForFunction(()=>[...document.querySelectorAll('.d-nav img')].filter(i=>i.naturalWidth).length===4)
    if (await smallWindow(page)) await closeSmallWindow(page)
    assert.equal(await page.evaluate(() => driveEvents.has('point')), false, 'La démo a enregistré un trajet.')
    await button(page, 'Suspendre').click()
    await button(page, 'Reprendre').waitFor()
    await page.reload()
    await button(page, 'Reprendre').click()
    await chip.waitFor()
    await speed.waitFor()
    await page.setViewportSize({width:portrait.height, height:portrait.width})
    await button(page.locator('.d-dock'), 'Suspendre').waitFor()
    await localMap(page)
    await button(page.locator('.d-dock'), 'Arrêter').click()
    await home(page)
    await page.setViewportSize(portrait)
}

async function gps(page, offerUpdate = false) {
    let other
    assert.equal(await page.evaluate(() => driveEvents.has('point')), false, 'La démo a enregistré un trajet.')
    await page.context().setGeolocation(geolocation)
    await button(page, 'Démarrer').click()
    await button(page, 'Suspendre').waitFor()
    await page.waitForFunction(() => driveEvents.has('point') && driveEvents.has('read') && driveEvents.has('roads'))
    await page.getByText('Recherche du GPS…', {exact:true}).waitFor({state:'hidden'})
    await localMap(page)
    const pip = !offerUpdate && await smallWindow(page)
    if (!offerUpdate) await page.waitForFunction(()=>document.querySelector('.d-nav img')?.naturalWidth)
    if (offerUpdate) {
        // A second tab must prevent a silent switch even after this trip ends.
        other = await page.context().newPage()
        await other.goto(new URL('revision.txt',page.url()).href)
        await page.bringToFront()
        updateAvailable = true
        await page.evaluate(async () => (await navigator.serviceWorker.ready).update())
        await page.waitForFunction(async () => !!(await navigator.serviceWorker.ready).waiting)
        assert.equal(await page.getByRole('dialog').count(),0,'La mise à jour interrompt la conduite.')
    }
    // Simulate a hidden tab without depending on the window manager of the CI runner.
    await page.evaluate(() => {
        driveEvents.clear()
        Object.defineProperty(document,'hidden',{value:true,configurable:true})
        document.dispatchEvent(new Event('visibilitychange'))
    })
    await page.waitForFunction(() => driveEvents.has('suspended') && !!localStorage.getItem('zenith.paused'))
    if (pip) {
        assert.ok(await page.evaluate(() => {
            const doc = documentPictureInPicture.window.document
            return doc.querySelector('#reading strong').textContent === '--' &&
                doc.querySelector('#label').textContent.includes('GPS suspendu')
        }))
    }
    await page.evaluate(() => {
        delete document.hidden
        document.dispatchEvent(new Event('visibilitychange'))
    })
    // Chromium retains the timestamp of the last simulated fix until the position changes.
    await page.context().setGeolocation({...geolocation,latitude:geolocation.latitude+.0001})
    await page.waitForFunction(() => driveEvents.has('point') && driveEvents.has('roads'))
    if (pip) {
        await page.waitForFunction(()=>documentPictureInPicture.window.document.querySelector('#reading strong').textContent !== '--')
        await closeSmallWindow(page)
    }
    await button(page, 'Arrêter').click()
    await home(page)
    await page.waitForFunction(() => !!localStorage.getItem('zenith.trips') && !localStorage.getItem('zenith.paused'))
    if (offerUpdate) {
        await page.getByRole('dialog',{name:'Mise à jour prête'}).waitFor()
        await Promise.all([page.waitForEvent('load'),button(page,'Mettre à jour').click()])
        await home(page)
        assert.equal(await button(page,/Mise à jour ·/).count(),0)
        await other.close()
        // When alone and idle, the next complete shell activates without a dialog.
        updateAvailable = false
        const loaded = page.waitForEvent('load')
        await page.evaluate(async () => (await navigator.serviceWorker.ready).update())
        await loaded
        await home(page)
        assert.equal(await page.getByRole('dialog',{name:'Mise à jour prête'}).count(),0)
        assert.equal(await page.evaluate(async () => !!(await navigator.serviceWorker.ready).waiting),false)
    }
}

async function automatic(page) {
    // A real watchPosition subscription, with successive positions in the same road tile.
    await page.evaluate(() => driveEvents.clear())
    for (let i=0;i<9;i++) {
        await page.context().setGeolocation({...geolocation,latitude:geolocation.latitude+i*.00022})
        await page.waitForTimeout(1050)
    }
    await button(page,'Suspendre').waitFor()
    await page.waitForFunction(() => driveEvents.has('point'))
    await page.waitForFunction(() => Number(document.querySelector('.d-reading b')?.textContent)>50)
    await button(page,'Arrêter').click()
    await home(page)
    assert.ok(await page.evaluate(() => Number(localStorage.getItem('zenith.stop')) > 0))
    for (let i=0;i<5;i++) {
        await page.context().setGeolocation({...geolocation,latitude:geolocation.latitude-i*.00025})
        await page.waitForTimeout(150)
    }
    assert.ok(await button(page,'Démarrer').isVisible())
}

async function diagnostics(page) {
    await page.evaluate(() => window.dispatchEvent(new ErrorEvent('error',{
        error:new TypeError('private-test'), filename:location.href+'private-test/app.js', lineno:9,
    })))
    const report = await page.evaluate(() => localStorage.getItem('zenith.crash'))
    assert.ok(report.includes('TypeError') && report.includes('app.js ligne 9'))
    assert.ok(!report.includes('private-test'))
    await button(page,'Masquer le rapport de plantage').click()
    assert.equal(await page.evaluate(() => localStorage.getItem('zenith.crash')),null)
}

const browser = await chromium.launch({executablePath:process.env.CHROME_BIN || '/usr/bin/chromium'})
try {
    server.listen(0, '127.0.0.1')
    await once(server, 'listening')
    const origin = 'http://127.0.0.1:' + server.address().port
    const url = origin + scope
    await automaticTheme(browser, url, origin)
    await spotifyInvitation(browser, url, origin)
    await Promise.all([false, true].map(slow => locationWelcome(browser, url, origin, slow)))
    await returningShortcut(browser, url, origin)
    const context = await browser.newContext({
        locale:'fr-FR', colorScheme:'dark', reducedMotion:'reduce', viewport:portrait, geolocation,
    })
    context.setDefaultTimeout(15000)
    context.on('weberror', () => errors.push('Exception JavaScript'))
    context.on('console', message => {
        if (message.type() === 'error') errors.push(message.text() === 'Erreur du moteur de conduite'
            ? 'Erreur du moteur de conduite' : 'Erreur de console à la ligne ' + message.location().lineNumber)
    })
    await context.addInitScript(observeWorker)
    await context.route(target => target.origin !== origin, route => {
        const request = new URL(route.request().url())
        if (request.origin === 'https://itunes.apple.com' && request.pathname === '/lookup' &&
                ['323229106','585027354'].includes(request.searchParams.get('id'))) {
            return route.fulfill({json:{results:[{artworkUrl512:'https://test.mzstatic.com/image.png'}]},
                headers:{'Access-Control-Allow-Origin':'*'}})
        }
        if (request.href === 'https://test.mzstatic.com/image.png') {
            return route.fulfill({path:join(site,'icon.png'),contentType:'image/png',headers:{'Access-Control-Allow-Origin':'*'}})
        }
        if (request.origin === 'https://tiles.openfreemap.org') {
            // An empty online style must keep the actual local roads on screen.
            return route.fulfill({json:{version:8,sources:{},layers:[{id:'background',type:'background',
                paint:{'background-color':'#333333'}}]},headers:{'Access-Control-Allow-Origin':'*'}})
        }
        if (request.origin === 'https://api.open-meteo.com') {
            return route.fulfill({json:{current:{precipitation:0, weather_code:0}}, headers:{'Access-Control-Allow-Origin':'*'}})
        }
        errors.push('Requête externe inattendue')
        return route.abort()
    })
    await context.grantPermissions([], {origin})
    const page = await context.newPage()
    await page.goto(url)
    await welcome(page, context, origin)
    await flight(page)
    await preferences(page)
    await demo(page)
    await gps(page,true)

    // A fresh tab with the server shut down rules out both an in-memory page and a network fallback.
    await page.close()
    server.close()
    server.closeAllConnections()
    await context.setOffline(true)
    const offline = await context.newPage()
    const response = await offline.goto(url)
    assert.ok(response.fromServiceWorker(), 'La page doit provenir du service worker.')
    await home(offline)
    await offline.locator('html[data-theme=light][data-level=minimal]').waitFor({state:'attached'})
    await context.setGeolocation(geolocation)
    await gps(offline)
    await button(offline, 'Réglages').click()
    await button(offline, /^Application/).click()
    const [download] = await Promise.all([
        offline.waitForEvent('download'),button(offline,/Dernier trajet/).click(),
    ])
    const trip = await readFile(await download.path(),'utf8')
    assert.ok(download.suggestedFilename().endsWith('.gpx'))
    assert.ok(trip.includes('</gpx>') && (trip.match(/<trkseg>/g) ?? []).length === 2)
    assert.equal((trip.match(/<trkpt /g) ?? []).length,2)
    await download.delete()
    await button(offline, 'Entraînement au permis').click()
    await button(offline, 'Essayer sur un trajet simulé').click()
    await offline.getByText('Entraînement au permis · trajet simulé',{exact:true}).waitFor()
    await localMap(offline)
    await button(offline, "Arrêter l'entraînement").click()
    await home(offline)
    await automatic(offline)
    await diagnostics(offline)
    await context.close()
    assert.deepEqual(errors, [])
    console.log('Zenith Web · autorisations, réglages, voix, démo, reprise, rotation, GPS, retour au premier plan, mise à jour, conduite hors ligne, GPX, entraînement, départ automatique et diagnostic vérifiés.')
} catch (error) {
    if (errors.length) console.error([...new Set(errors)])
    throw error
} finally {
    if (server.listening) server.close()
    await browser.close()
}
