// Same 24-point paths as Glyphs.kt, with no external icon font.
const glyphs = {
  gear: ["M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z", 1.8],
  camera: ["M5 7h9a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2zM16 10.5L21 8v8l-5-2.5", 2.4],
  check: ["M5 12.5l4.5 4.5L19 7.5", 3.2],
  voice: ["M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3zM5 11a7 7 0 0 0 14 0M12 18v3", 2],
  volume: ["M4 9h4l5-4v14l-5-4H4zM16 9a4 4 0 0 1 0 6M19 6a8 8 0 0 1 0 12", 2],
  pause: ["M9 5v14M15 5v14", 2.6],
  learner: ["M12 3l9 4-9 4-9-4zM7 9v5c0 2 2.5 3 5 3s5-1 5-3V9", 2],
  rain: ["M7 15a4 4 0 1 1 1-7.9A5 5 0 0 1 18 9a3.5 3.5 0 0 1-1 6.8M8 19l-1 2M12 19l-1 2M16 19l-1 2", 2],
  auto: ["M12 3v4M12 17v4M3 12h4M17 12h4M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6", 2],
  car: ["M3.5 12l1.9-5.1A2 2 0 0 1 7.3 5.6h9.4a2 2 0 0 1 1.9 1.3L20.5 12v5h-17zM3.5 12h17M6.2 17v2M17.8 17v2M7 14.6h1M16 14.6h1", 2],
  park: ["M7 21V3h6a4 4 0 0 1 0 8H7", 2],
  navigate: ["M12 3l7.5 17.5L12 16.5l-7.5 4z", 2.2],
  music: ["M9 18V5l11-2v13M9 18a3 3 0 1 1-6 0a3 3 0 1 1 6 0M20 16a3 3 0 1 1-6 0a3 3 0 1 1 6 0", 2],
  canvas: ["M5 4h14v16H5zM10 9v6l5-3z", 2],
  update: ["M20 12a8 8 0 1 1-2.3-5.7M20 4v5h-5", 2],
  trip: ["M5 19c4-1 2-6 7-7s3-6 7-7M5 17.5a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3M19 3.5a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3", 2],
  sound: ["M3 12h2M7 8v8M11 5v14M15 8v8M19 11v2", 2],
  gauge: ["M4 17a8 8 0 1 1 16 0M12 17l4-5", 2],
  warning: ["M12 4L2.5 20h19zM12 10v4.5M12 17.2v.1", 2.2],
  globe: ["M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M3 12h18M12 3c3.5 3 3.5 15 0 18M12 3c-3.5 3-3.5 15 0 18", 2],
  appearance: ["M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M12 3v18M12 7h4M12 11h5M12 15h4", 2],
  screen: ["M7 3h10a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM10 18h4", 2],
  sun: ["M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8M12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M5.3 18.7l1.4-1.4M17.3 6.7l1.4-1.4", 2],
  moon: ["M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5z", 2],
  vibrate: ["M9 3h6a1.5 1.5 0 0 1 1.5 1.5v15A1.5 1.5 0 0 1 15 21H9a1.5 1.5 0 0 1-1.5-1.5v-15A1.5 1.5 0 0 1 9 3zM4 9v6M20 9v6", 2],
  touch: ["M9 12V5a1.8 1.8 0 0 1 3.6 0v5.5l5 1.2a2 2 0 0 1 1.5 2.3l-.8 4.3a3 3 0 0 1-3 2.7h-3a4 4 0 0 1-3.2-1.6L5.6 15a1.7 1.7 0 0 1 2.6-2.1z", 1.8],
  bell: ["M6 16V11a6 6 0 0 1 12 0v5l2 2H4zM10 20a2 2 0 0 0 4 0", 2],
  back: ["M16 4l-8 8 8 8", 2.8],
  share: ["M12 14V3m-4 4 4-4 4 4M7 10H4v11h16V10h-3", 2],
}

const logo = `<svg class="arc" viewBox="0 0 108 108" fill="none" stroke-width="7.5" stroke-linecap="round" aria-hidden="true">
  <path d="M38.44 69.56A22 22 0 0 1 69.06 37.96" stroke="currentColor"/>
  <path d="M75.96 52.62A22 22 0 0 1 69.56 69.56" stroke="#ff3b30"/></svg>`

function el(tag, classes, ...contents) {
  const node = document.createElement(tag)
  node.className = classes
  node.append(...contents.filter(value => value != null && value !== false))
  return node
}

function drawing(markup) {
  // Only for the fixed vector drawings. All data from the app goes into text nodes.
  const template = document.createElement('template')
  template.innerHTML = markup
  return template.content.firstElementChild
}

function icon(name) {
  const [path, width] = glyphs[name]
  return drawing(`<svg class="glyph" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="${width}"
    stroke-linejoin="round" stroke-linecap="round" aria-hidden="true"><path d="${path}"/></svg>`)
}

function button(classes, action, ...children) {
  const node = el('button', classes, ...children)
  node.type = 'button'
  node.onclick = action
  return node
}

// While a page is moving it remains drawn, but only the destination takes input or speaks.
function inactive(view, disabled = true) {
  view.inert = disabled
  if (disabled) view.setAttribute('aria-hidden', 'true')
  else view.removeAttribute('aria-hidden')
}

function backButton(action) {
  const back = button('back glass', action, icon('back'))
  back.setAttribute('aria-label', 'Retour')
  return back
}

function tile(name, color) {
  const node = el('span', 'tile', icon(name))
  node.style.setProperty('--tile', '#' + color)
  return node
}

const reduced = matchMedia('(prefers-reduced-motion: reduce)')
const wide = matchMedia('(min-width: 840px)')
const standalone = matchMedia('(display-mode: standalone)')
const ios = /iPad|iPhone|iPod/.test(navigator.userAgent) ||
  (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)
const installed = () => standalone.matches || navigator.standalone || installedHere
let installedHere = false
let installPrompt
window.addEventListener('beforeinstallprompt', event => {
  event.preventDefault()
  installPrompt = event
})
window.addEventListener('appinstalled', () => {
  installedHere = true
  installPrompt = null
})

function shortcutText() {
  if (ios) return 'Dans Safari, touche « Partager », puis « Sur l’écran d’accueil » et « Ajouter ». Ouvre Zenith depuis son icône pour activer les notifications.'
  if (/Android/.test(navigator.userAgent)) return 'Ouvre le menu ⋮ du navigateur, puis choisis « Ajouter à l’écran d’accueil » ou « Installer l’application ».'
  return 'Dans le menu du navigateur, choisis « Installer Zenith » ou ajoute cette page à tes favoris.'
}

function preference(key, value) {
  try {
    if (value !== undefined) localStorage.setItem('zenith.home.' + key, value)
    return localStorage.getItem('zenith.home.' + key)
  } catch {
    // Private browsing may disable storage. Never infer a permission from it.
    return null
  }
}

const numbers = new Intl.NumberFormat('fr-FR')
const clock = new Intl.DateTimeFormat('fr-FR', { hour: '2-digit', minute: '2-digit' })
const autoNotice = 'Le départ automatique utilise la position tant que l’accueil est visible. Tu peux le couper dans En voiture.'
function freshness(ms) {
  const day = new Date(ms).toDateString()
  const date = new Date()
  if (date.toDateString() === day) return 'à ' + clock.format(ms)
  date.setDate(date.getDate() - 1)
  if (date.toDateString() === day) return 'hier à ' + clock.format(ms)
  return 'le ' + new Date(ms).toLocaleDateString('fr-FR', { day: '2-digit', month: '2-digit' })
}

function scene(page, done) {
  const small = ['location', 'notifications', 'compass'].includes(page)
  const emblem = el('div', 'emblem' + (small ? ' small' : ''))
  emblem.setAttribute('aria-hidden', 'true')
  if (page === 'location') {
    const path = 'M185 158C196 105 266 93 246 45C241 24 224 12 224 -8'
    emblem.append(el('div', 'scene glass',
      drawing(`<svg viewBox="0 0 280 150" class="road">
        <path stroke-width="13" opacity=".22" d="${path}"/><path stroke-width="5" d="${path}"/>
        <g style="offset-path:path('${path}');offset-distance:72%">
          <circle class="beacon" r="8" fill="#ff453a" stroke="none"/>
          <circle r="6.75" fill="#ff453a" stroke="white" stroke-width="2.5"/>
        </g>
        <circle class="car" r="6.75" fill="#0a84ff" stroke="white" stroke-width="2.5" style="offset-path:path('${path}')"/>
      </svg>`),
      el('div', 'speed', el('b', '', '86'), el('span', 'sign', '80')),
      el('span', 'unit', 'km/h'),
      el('div', 'approach', icon('camera'), el('span', '', 'Radar · 400 m'))))
  }
  if (page === 'compass') {
    emblem.append(el('div', 'scene glass', drawing(`<svg viewBox="0 0 280 150" class="road">
      <path d="M-5 52L285 12M-5 108L285 68M63 -8L89 158M120 -8L160 158M185 -8L215 158"
        stroke="currentColor" opacity=".14" stroke-width="8"/>
      <path class="beam" d="M140 88L94 8A92 92 0 0 1 186 8Z" fill="#0a84ff" opacity=".3" stroke="none"/>
      <circle r="9" cx="140" cy="88" fill="#0a84ff" stroke="white" stroke-width="3"/>
    </svg>`)))
  }
  if (page === 'notifications') {
    emblem.append(el('div', 'scene glass', el('b', 'time', '14:32'),
      el('div', 'notice', drawing(logo),
        el('div', '', el('b', '', 'Zenith est masqué'), el('div', '', 'Rouvre-le pour recevoir les alertes.')))))
  }
  const symbol = { location: 'navigate', notifications: 'bell', compass: 'auto', shortcut: 'share', ready: 'check' }
  const disc = el('div', 'disc' + (done ? ' granted' : ''),
    el('i', ''), el('i', ''), el('i', ''),
    page === 'hello' ? drawing(logo) : el('div', 'disc-fill', icon(done ? 'check' : symbol[page])))
  emblem.append(disc)
  return emblem
}

const steps = {
  hello: ['Bienvenue', '#ff453a'],
  location: ['Ta position', '#0a84ff'],
  notifications: ['Les notifications', '#ff453a'],
  compass: ['La boussole', '#30b0c7'],
  shortcut: ['Zenith sur ton écran d’accueil', '#5e5ce6'],
  ready: ['Tout est prêt', '#30d158'],
}

function welcomeWords(page, returning, hint, autoStart) {
  const words = el('div', 'words',
    returning && page !== 'ready' && el('strong', 'missing', 'Il manque une autorisation'),
    el('h1', '', steps[page][0]))
  const texts = {
    location: 'Pour mesurer ta vitesse et trouver les radars de ta route. Tes trajets restent dans le téléphone.',
    notifications: 'Si Zenith reste visible à côté d’une autre appli, une notification te prévient des radars. Si Zenith est masqué, elle te rappelle de le rouvrir pour recevoir les alertes.',
    compass: 'À l’arrêt, le faisceau bleu sur la carte montre dans quelle direction regarde ton téléphone.',
    shortcut: 'Ajoute un raccourci pour retrouver Zenith d’un geste. Tu peux aussi continuer dans le navigateur.',
    ready: (autoStart ? 'Zenith démarre seul quand tu roules. Tu peux aussi toucher Démarrer.' : 'Touche Démarrer avant de partir.') +
      ' Garde Zenith à l’écran et le téléphone déverrouillé. Les alertes s’arrêtent quand Zenith est masqué.',
  }
  if (page === 'hello') {
    const promise = (name, color, text) => el('div', 'promise', tile(name, color), text)
    words.append(
      promise('sound', 'ff453a', 'Prévenu à temps par la voix et les bips, avec Zenith à l’écran'),
      promise('navigate', '0a84ff', 'Seulement les radars de la route que tu suis'),
      promise('check', '30d158', 'Gratuit, sans pub, sans compte. Tes trajets restent ici'))
  } else words.append(el('p', '', texts[page]))
  if (hint) words.append(el('div', 'hint glass', icon('touch'), hint))
  return words
}

// The welcome flag allows a fresh check on return. It is never proof of access.
export function createHome(root, app) {
  const settings = () => app.settings
  const level = () => app.level || settings().fluidity
  let visible = false
  let returning = preference('welcomed') === '1'
  let spotifyDeclined = preference('spotify_declined') === '1'
  let changingSpotify = false
  let located = false, retryLocation = false, acceptLocation
  let oriented = false
  let geoStatus, registration, notificationSupport = false
  let page, pages, asking, slideTimer, sceneTimer, confirmed
  let shortcutPassed = false
  let summary, tripTimer, counterFrame, windowTimer, hideTimer
  let main, stack, dialog, lastCount, lastDate, count = 0
  let revision = 0
  // The prompt is available before the offline files finish installing. A slow download
  // must not let the driver reach home without granting a supported permission.
  const canNotify = () => notificationSupport && (!ios || installed()) &&
    typeof window.Notification?.requestPermission === 'function'
  // The compass in map.js uses orientation only. Some browsers require a dedicated user gesture.
  const asksOrientation = typeof window.DeviceOrientationEvent?.requestPermission === 'function'
  const sensors = ['accelerometer', 'gyroscope', 'magnetometer']
  let sensorStatus = []
  // WebKit can keep reporting "prompt" even after returning a position.
  // A real fix proves access for this page, never across a denial or a reload.
  const hasLocation = () => !retryLocation && !!navigator.geolocation && window.isSecureContext &&
    geoStatus?.state !== 'denied' && (located || geoStatus?.state === 'granted')
  function granted(key) {
    if (key === 'location') return hasLocation()
    if (key === 'notifications') return window.Notification?.permission === 'granted'
    if (key === 'compass') return oriented
    return key === 'shortcut' && installed()
  }
  function missing() {
    if (!hasLocation()) return 'location'
    if (canNotify() && !granted('notifications')) return 'notifications'
    if (asksOrientation && !oriented) return 'compass'
    return null
  }

  async function observe(name) {
    if (!navigator.permissions) return
    try {
      const status = await navigator.permissions.query({ name })
      status.onchange = () => {
        if (name === 'geolocation') {
          located = status.state === 'granted'
          if (located) {
            retryLocation = false
            acceptLocation?.()
          }
        }
        if (sensors.includes(name)) oriented = sensorStatus.every(state => state?.state === 'granted')
        check()
      }
      return status
    } catch {
      // Some browsers support the prompt but not its Permissions API descriptor.
      return undefined
    }
  }

  async function inspect() {
    geoStatus = await observe('geolocation')
    if (asksOrientation) {
      sensorStatus = await Promise.all(sensors.map(observe))
      oriented = sensorStatus.every(state => state?.state === 'granted')
    }
    if (!window.Notification) return
    try {
      const worker = navigator.serviceWorker
      if (!worker) return
      notificationSupport = typeof window.ServiceWorkerRegistration?.prototype.showNotification === 'function'
      await observe('notifications')
      registration = await worker.getRegistration()
      notificationSupport ||= typeof registration?.showNotification === 'function'
      worker.ready.then(active => {
        registration = active
        check()
      })
    } catch {
      // Storage restrictions can disable service workers while GPS still works.
      registration = null
    }
  }
  async function restoreAccess() {
    await inspect()
    if (!returning || app.paused || document.hidden) return
    // WebKit can report "prompt" or omit a descriptor even while it supplies data.
    // Check once per document, including a return from Spotify. Never save a fix.
    if (!hasLocation() && navigator.geolocation && window.isSecureContext && geoStatus?.state !== 'denied') {
      try {
        await requestLocation(true)
        located = geoStatus?.state !== 'denied' && !retryLocation
      } catch (reason) {
        if (reason?.code === 1) retryLocation = true
      }
    }
    if (!hasLocation() || !asksOrientation || oriented || document.hidden ||
        sensorStatus.some(state => state?.state === 'denied')) return
    // An existing grant can resolve without a tap. When a gesture is required,
    // leave the real request to the compass step, including after a revocation.
    let timer
    try {
      const state = await Promise.race([
        DeviceOrientationEvent.requestPermission(true),
        new Promise(resolve => { timer = setTimeout(resolve, 900) }),
      ])
      if (state === 'granted' && !sensorStatus.some(s => s?.state === 'denied')) oriented = true
    } catch {
      // NotAllowedError is expected before the first user gesture.
    } finally {
      clearTimeout(timer)
    }
  }
  const inspected = restoreAccess()

  function check() {
    if (!visible || asking || !pages) return
    const needed = missing()
    if (needed && !pages.includes(needed)) {
      pages.push(needed)
      pages.sort((a, b) => Object.keys(steps).indexOf(a) - Object.keys(steps).indexOf(b))
    }
    if (needed && (!page || page === 'ready' || pages.indexOf(needed) < pages.indexOf(page))) {
      welcome(needed)
    } else if (needed && needed === page && confirmed) {
      welcome(needed)
    } else if (page && granted(page) && !confirmed) {
      success()
    }
  }

  function next() {
    clearTimeout(slideTimer)
    slideTimer = null
    const needed = missing()
    if (needed) {
      if (!pages.includes(needed)) pages.splice(pages.length - 1, 0, needed)
      welcome(needed)
    } else if (returning) enter()
    else if (!shortcutPassed && !installed()) welcome('shortcut')
    else welcome('ready')
  }

  function success() {
    app.sound('success')
    welcome(page, true)
    slideTimer = setTimeout(next, 1000)
  }

  async function install() {
    const prompt = installPrompt
    if (!prompt) return false
    installPrompt = null
    await prompt.prompt()
    return (await prompt.userChoice).outcome === 'accepted'
  }

  async function requestLocation(restoring = false) {
    // Permission and the first GPS reading can arrive in either order. The
    // browser's own position timeout does not cover waiting for the prompt.
    let timer
    try {
      await new Promise((resolve, reject) => {
        acceptLocation = resolve
        timer = setTimeout(() => reject({code: 3}), restoring ? 3000 : 16000)
        navigator.geolocation.getCurrentPosition(resolve, reject,
          restoring ? { enableHighAccuracy: false, timeout: 2800, maximumAge: 300000 }
            : { enableHighAccuracy: true, timeout: 15000, maximumAge: 0 })
      })
    } finally {
      clearTimeout(timer)
      acceptLocation = null
    }
  }

  async function request() {
    if (asking) return
    if (page === 'ready') {
      if (missing()) return next()
      returning = true
      preference('welcomed', '1')
      app.sound('success')
      return enter()
    }
    if (page === 'hello' || granted(page)) {
      app.haptic()
      return next()
    }
    const current = page
    const id = revision
    asking = true
    app.haptic()
    let error = ''
    const proceed = root.querySelector('.proceed')
    proceed.disabled = true
    proceed.textContent = current === 'location' ? 'Recherche de la position…' : 'En attente…'
    try {
      if (current === 'location') {
        if (!navigator.geolocation || !window.isSecureContext) {
          error = 'Ouvre Zenith dans un navigateur compatible, avec une connexion HTTPS et la localisation activée.'
        } else {
          await requestLocation()
          located = true
          retryLocation = false
        }
      } else if (current === 'notifications') {
        if (await Notification.requestPermission() !== 'granted') error = 'Autorise les notifications dans les réglages du site, puis reviens ici.'
      } else if (current === 'compass') {
        oriented = await DeviceOrientationEvent.requestPermission(true) === 'granted'
        if (!oriented) error = 'Autorise les mouvements et l’orientation dans les réglages du site, puis reviens ici.'
      } else {
        if (installPrompt) await install()
        shortcutPassed = true
      }
    } catch (reason) {
      if (current === 'location') {
        if (reason.code === 1) retryLocation = true
        error = reason.code === 1 ? locationDenied() :
          'Position introuvable. Active la localisation du téléphone et réessaie près d’une fenêtre ou dehors.'
      } else if (current === 'compass') {
        error = 'Vérifie l’accès aux mouvements et à l’orientation dans ton navigateur, puis réessaie.'
      } else error = current === 'shortcut' ? shortcutText() : 'Vérifie les notifications du site dans les réglages du navigateur.'
    } finally {
      if (id === revision) asking = false
    }
    if (!visible || id !== revision || page !== current) return
    if (granted(current)) success()
    else if (current === 'shortcut' && shortcutPassed) next()
    else welcome(current, false, error || (current === 'location' ? locationDenied() : ''))
  }

  function locationDenied() {
    return ios ? 'Dans Réglages, autorise la localisation pour ce site et active « Position exacte ». Reviens ici pour réessayer.'
      : 'Autorise la position dans les réglages du site et active la localisation du téléphone, puis reviens ici.'
  }

  function welcome(key, done = false, message = '') {
    leaveHistory()
    clearTimeout(slideTimer)
    clearInterval(sceneTimer)
    clearTimeout(windowTimer)
    windowTimer = slideTimer = null
    const previous = page
    page = key
    confirmed = done
    root.classList.remove('settings-open', 'resuming')
    dialog = stack = main = null
    const index = pages.indexOf(key)
    const hint = message || {
      location: geoStatus?.state === 'denied' ? locationDenied() : 'Choisis « Autoriser » et garde la position exacte si elle est proposée.',
      notifications: window.Notification?.permission === 'denied' ? 'Autorise les notifications dans les réglages du site, puis reviens ici.' : 'Touche « Autoriser » dans la fenêtre qui s’ouvre.',
      compass: 'Touche « Autoriser » pour donner accès aux mouvements et à l’orientation.',
      shortcut: shortcutText(),
    }[key]
    const tint = done ? steps.ready[1] : steps[key][1]
    const trail = el('div', 'trail', ...pages.map((item, i) => el('i', item === key ? 'here' : i < index ? 'past' : '')))
    const back = index > 0 && key !== 'ready' && backButton(() => {
      if (asking) return
      app.haptic()
      welcome(pages[index - 1], granted(pages[index - 1]))
    })
    const words = welcomeWords(key, returning && !done, hint, settings().autoStart)
    if (key === 'ready' && app.paused) {
      words.querySelector('p').textContent = 'Touche « Reprendre » pour continuer ton trajet. Garde Zenith à l’écran et le téléphone déverrouillé.'
    }
    if ((key === 'location' || key === 'ready') && !app.paused) {
      const auto = toggle('autoStart', 'auto', '32d74b', 'Démarrage automatique', settings().autoStart
        ? autoNotice : 'Zenith démarre seulement quand tu touches « Démarrer ».')
      if (auto) {
        auto.classList.add('glass', 'auto-choice')
        auto.onclick = () => {
          if (asking) return
          change('autoStart', !settings().autoStart)
          welcome(key, done, message)
          root.querySelector('.auto-choice').focus({ preventScroll: true })
        }
        words.append(auto)
      }
    }
    const body = el('div', 'welcome-body' + (done ? ' confirmed' : ''), scene(key, done), words)
    body.style.setProperty('--step', tint)
    const primary = button('proceed' + (key === 'ready' ? ' pulse' : ''), request,
      key === 'ready' ? "C'est parti" : done ? 'Suivant' : key === 'shortcut' && installPrompt ? 'Installer' :
        message ? 'Réessayer' : 'Continuer')
    const quiet = key === 'shortcut' && !done && installPrompt && button('later', () => {
      if (asking) return
      shortcutPassed = true
      app.haptic()
      next()
    }, 'Plus tard')
    const view = el('div', 'welcome',
      el('div', 'welcome-top', back, trail),
      el('div', 'welcome-middle', body),
      el('div', 'welcome-actions', primary, quiet))
    const old = root.querySelector('.welcome-body:not([inert])')
    const scroll = old?.scrollTop
    const wordScroll = old?.querySelector('.words').scrollTop
    if (previous && previous !== key && old) {
      const direction = index > pages.indexOf(previous) ? 1 : -1
      body.before(old)
      inactive(old)
      const anim = { duration: reduced.matches ? 150 : 420, easing: 'cubic-bezier(.2,.8,.25,1)' }
      const out = { opacity: 0, transform: `translateX(${reduced.matches ? 0 : direction * 100}%)` }
      old.animate([{}, { ...out, transform: `translateX(${reduced.matches ? 0 : -direction * 100}%)` }], anim)
        .onfinish = () => old.remove()
      body.animate([out, {}], anim)
    }
    root.style.setProperty('--step', tint)
    root.replaceChildren(view)
    if (previous === key && old) {
      body.scrollTop = scroll
      words.scrollTop = wordScroll
    }
    root.classList.add('welcoming')
    app.authorized()
    if (key === 'location') {
      let tick = 0
      const update = () => {
        if (!body.isConnected || document.hidden) return
        const t = reduced.matches || !app.fluid.idleMoves ? .3 : (tick++ % 70) / 70
        const k = Math.min(1, Math.max(0, (t - .25) / .3))
        const speed = 86 - Math.floor(6 * k * k * (3 - 2 * k))
        const value = body.querySelector('.speed b')
        value.textContent = speed
        value.style.color = speed > 80 ? '#ff453a' : 'var(--ink)'
        const distance = Math.max(0, 400 - Math.floor(t * 10) * 50)
        body.querySelector('.approach span').textContent = distance ? `Radar · ${distance} m` : 'Radar'
      }
      update()
      if (!reduced.matches && app.fluid.idleMoves) sceneTimer = setInterval(update, 100)
    }
  }

  function measure() {
    if (!visible || !main || !main.isConnected || app.paused) return
    // Measure the safe area, not the previous orientation's width-limited content.
    const pad = getComputedStyle(main)
    const sizes = app.layout(main.clientWidth - parseFloat(pad.paddingLeft) - parseFloat(pad.paddingRight),
      main.clientHeight - parseFloat(pad.paddingTop) - parseFloat(pad.paddingBottom))
    for (const key of ['logo', 'title', 'column', 'margin', 'bar']) {
      main.style.setProperty('--home-' + key, sizes[key] + 'px')
    }
    main.classList.toggle('across', sizes.column > 0)
    main.classList.toggle('low', !!sizes.low)
  }
  new ResizeObserver(measure).observe(root)

  function updateCount() {
    const line = main.querySelector('.radars')
    const { count: total, generatedMs } = app.status
    if (!total) {
      cancelAnimationFrame(counterFrame)
      count = lastCount = 0
      line.textContent = app.status.error && !app.status.loading ? 'Radars indisponibles' : 'Radars et limitations chargés au démarrage'
      return
    }
    const age = generatedMs && Date.now() - generatedMs
    const date = generatedMs ? freshness(generatedMs) : ''
    if (line.childElementCount && total === lastCount && date === lastDate) {
      if (line.firstElementChild?.matches('i')) line.firstElementChild.className = age < 86400000 ? 'fresh' : 'old'
      return
    }
    lastDate = date
    const label = el('span', '')
    line.replaceChildren()
    if (generatedMs) line.append(el('i', age < 86400000 ? 'fresh' : 'old'))
    line.append(label, ' radars' + (date ? ' · à jour ' + date : ''))
    label.textContent = numbers.format(count)
    if (total === lastCount && count === total) return
    cancelAnimationFrame(counterFrame)
    lastCount = total
    const from = count
    const start = performance.now()
    const frame = now => {
      if (!visible || !line.isConnected) return
      const t = reduced.matches || !app.fluid.idleMoves || stack ? 1 : Math.max(0, Math.min(1, (now - start) / 1400))
      count = Math.round(from + (total - from) * t * t * (3 - 2 * t))
      label.textContent = numbers.format(count)
      if (t < 1) counterFrame = requestAnimationFrame(frame)
    }
    counterFrame = requestAnimationFrame(frame)
  }

  function dismissTrip() {
    clearTimeout(tripTimer)
    summary = null
    const card = main?.querySelector('.trip')
    if (!card) return
    inactive(card)
    card.animate([{}, { opacity: 0, transform: reduced.matches ? 'none' : 'scale(.96)' }],
      { duration: 150, fill: 'forwards' })
    card.animate([{}, { marginBottom: -card.offsetHeight + 'px' }],
      { duration: reduced.matches ? 150 : 420, easing: 'cubic-bezier(.2,.8,.25,1)' }).onfinish = () => {
      card.remove()
      scheduleWindow()
    }
  }

  function start(demo, practice) {
    if (missing()) return check()
    if (practice) app.haptic()
    app.start({ demo, practice })
  }

  function homeLogo() {
    const arc = button('home-logo', event => {
      if (event.detail === 0) start(true, false)
    }, drawing(logo))
    arc.setAttribute('aria-label', 'Trajet de démo')
    arc.title = 'Appui long pour un trajet de démo'
    arc.oncontextmenu = event => event.preventDefault()
    let hold
    const cancel = () => clearTimeout(hold)
    arc.onpointerdown = event => {
      cancel()
      if (!event.isPrimary || event.button) return
      const { clientX, clientY } = event
      arc.setPointerCapture(event.pointerId)
      arc.onpointermove = move => {
        if (Math.hypot(move.clientX - clientX, move.clientY - clientY) > 10) cancel()
      }
      hold = setTimeout(() => {
        if (visible && !stack && !dialog && arc.isConnected && !document.hidden) start(true, false)
      }, 500)
    }
    arc.onpointerup = arc.onpointercancel = arc.onlostpointercapture = cancel
    return el('div', 'logo-place', arc)
  }

  function enter() {
    clearInterval(sceneTimer)
    clearTimeout(slideTimer)
    clearTimeout(tripTimer)
    const welcome = root.querySelector('.welcome')
    page = null
    pages = ['ready']
    root.classList.remove('welcoming')
    root.classList.toggle('resuming', !!app.paused)
    if (app.paused) {
      main = el('div', 'paused', button('resume glass', () => missing() ? check() : app.resume(), 'Reprendre'),
        button('discard', () => {
          app.haptic()
          openWindow('Terminer le trajet ?', 'Tu ne pourras plus reprendre cette conduite.', 'Terminer', () => app.discard(), 'Annuler')
        }, 'Terminer le trajet'))
    } else {
      const gear = button('glass gear', () => openPage('menu'), icon('gear'))
      gear.setAttribute('aria-label', 'Réglages')
      const bar = el('div', 'start-bar glass', button('start pulse', () => start(false, false), el('span', '', 'Démarrer')), gear)
      const words = el('div', 'home-words', el('h1', '', 'Zenith'), el('div', 'radars'))
      const trip = summary && button('trip glass', () => {
        app.haptic()
        dismissTrip()
      }, el('small', '', 'Trajet terminé'), el('strong', '', summary.headline), summary.details && el('span', '', summary.details))
      main = el('div', 'home-face', el('div', 'home-room',
        el('div', 'home-content', el('div', 'banners'), homeLogo(), words, el('p', 'auto-notice', autoNotice), trip), bar,
        el('div', 'credits', '© OpenStreetMap · OpenMapTiles · OpenFreeMap')))
      const arriving = !reduced.matches && !!document.querySelector('#drive.returning')
      main.classList.toggle('arriving', arriving)
      if (trip) tripTimer = setTimeout(dismissTrip, 9000 + (arriving ? app.timing.home : 0))
    }
    root.replaceChildren(main)
    if (welcome) {
      inactive(welcome)
      root.prepend(welcome)
      welcome.animate([{ opacity: 1 }, { opacity: 0 }], 150).onfinish = () => welcome.remove()
      main.animate([{ opacity: 0 }, { opacity: 1 }], 240)
    }
    measure()
    refresh()
    app.authorized()
  }

  function closeWindow() {
    if (!dialog) return
    const old = dialog
    dialog = null
    old.close()
    old.remove()
    app.authorized()
    scheduleWindow()
  }

  function openWindow(title, text, label, action, cancel, defer) {
    if (dialog || !visible) return
    main?.querySelector('.spotify-invite')?.remove()
    const body = el('div', 'window-body', text)
    const accept = button('proceed', () => {
      closeWindow()
      action()
    }, label)
    dialog = el('dialog', 'home-window glass', el('h2', '', title), body, accept)
    dialog.setAttribute('aria-label', title)
    dialog.oncancel = event => {
      event.preventDefault()
      if (defer && !cancel) return
      defer?.()
      closeWindow()
    }
    if (cancel) dialog.append(button('later', () => {
      app.haptic()
      defer?.()
      closeWindow()
    }, cancel))
    root.append(dialog)
    dialog.showModal()
    app.authorized()
  }

  function showNotes() {
    if (app.status.version) preference('version', app.status.version)
    openWindow('Nouveautés', app.status.notes || 'Aucune nouveauté à afficher pour cette version.', 'Super', () => app.haptic())
  }

  async function changeSpotify() {
    if (changingSpotify) return
    changingSpotify = true
    const spotify = app.spotify
    app.sound(spotify.connected ? 'off' : 'on')
    try {
      if (spotify.connected) await spotify.disconnect()
      else await spotify.connect()
    } catch {
      app.toast('Impossible de joindre Spotify. Réessaie dans un instant.')
    } finally {
      changingSpotify = false
      refresh()
    }
  }

  // Like SpotifyInvite on iPhone, the card leaves the driving controls available.
  function offerSpotify() {
    const spotify = app.spotify
    if (!spotify.ready || !spotify.available || spotify.connected || spotifyDeclined ||
        main.querySelector('.spotify-invite')) return
    const decline = button('glass', () => {
      spotifyDeclined = true
      preference('spotify_declined', '1')
      app.sound('off')
      inactive(card)
      card.animate([{}, { opacity: 0, transform: reduced.matches ? 'none' : 'translateY(28px)' }],
        { duration: reduced.matches ? 0 : 240, fill: 'forwards' }).onfinish = () => card.remove()
    }, 'Pas de Spotify')
    const card = el('section', 'spotify-invite glass',
      el('h2', '', icon('music'), 'Ta musique sur l’écran de conduite'),
      el('p', '', 'Connecte Spotify une fois pour retrouver le titre, la pochette, le Canvas et les commandes pendant la conduite.'),
      el('div', '', decline, button('glass connect', changeSpotify, 'Se connecter')))
    main.append(card)
  }

  function notesPending() {
    const previous = preference('version')
    const { version, notes } = app.status
    return previous && version && previous !== String(version) && notes
  }

  function idle() {
    return visible && main && !dialog && !stack && !summary && !document.hidden && !app.paused && !changingSpotify
  }

  function scheduleWindow() {
    if (windowTimer || !idle() || app.updateAtHome()) return
    // Reserve room on first paint so Start never jumps under the driver's finger.
    if (!notesPending() && !app.status.update?.due) return offerSpotify()
    windowTimer = setTimeout(() => {
      windowTimer = null
      if (!idle() || app.updateAtHome()) return
      const { update } = app.status
      if (notesPending()) showNotes()
      else if (update?.due) {
        openWindow(update.title, update.message || 'Une nouvelle version de Zenith est disponible.',
          'Mettre à jour', () => app.update(), update.later, app.deferUpdate)
      } else offerSpotify()
    }, 900)
  }

  // Grouped rows, shared by the phone stack and the two-column tablet layout.
  const titles = {
    menu: 'Réglages', appearance: 'Apparence', sound: 'Son et voix', announced: 'Ce qui est annoncé',
    limits: 'Limites de vitesse', screen: 'Écran', music: 'Musique', car: 'En voiture',
    application: 'Application', practice: 'Entraînement au permis', report: 'Relevé de fluidité', output: 'Sortie du son',
    fluidity: 'Fluidité', help: 'Aide et autorisations', data: 'Données',
  }
  const parents = { practice: 'application', report: 'application', fluidity: 'screen', output: 'sound', help: 'application', data: 'application' }
  const appearance = { auto: 'Automatique', light: 'Clair', dark: 'Sombre' }

  function group(title, rows, footer) {
    return el('section', 'section', title && el('h3', '', title),
      el('div', 'group glass', ...rows), footer && el('p', '', footer))
  }

  function row(name, color, title, detail, action, ...end) {
    const content = [name && tile(name, color),
      el('span', 'copy', el('span', '', title), detail && el('small', '', detail)), ...end]
    return action ? button('row', action, ...content) : el('div', 'row', ...content)
  }

  function menu(id, name, color, value) {
    const node = row(name, color, titles[id], null, () => openPage(id),
      value && el('span', 'value', value), icon('back'))
    node.classList.add('menu-row')
    node.dataset.destination = id
    return node
  }

  function pill(name, color, title, text, label, action) {
    return row(name, color, title, text, action, el('span', 'pill', label))
  }

  function change(key, value) {
    app.save(key, value)
    if (key === 'buzzStrength') app.buzz(1)
    else app.sound(typeof value === 'boolean' ? value ? 'on' : 'off' : 'tap')
    refresh()
  }

  function toggle(key, name, color, title, detail) {
    if (settings()[key] === undefined) return null
    const node = row(name, color, title, detail, () => change(key, !settings()[key]), el('span', 'switch'))
    node.dataset.setting = key
    node.setAttribute('role', 'switch')
    node.setAttribute('aria-checked', settings()[key])
    return node
  }

  function choice(key, value, title, detail, name, color) {
    const picked = settings()[key] === value
    const node = row(name, color, title, detail, () => change(key, value), picked && icon('check'))
    node.setAttribute('aria-pressed', picked)
    node.dataset.choice = value
    return node
  }

  function volume() {
    const range = el('input', '')
    range.type = 'range'
    range.min = 0
    range.max = 100
    range.value = Math.round(settings().volume * 100)
    range.setAttribute('aria-label', 'Volume des alertes')
    const output = el('output', '', range.value + ' %')
    range.oninput = () => {
      output.textContent = range.value + ' %'
      app.save('volume', Number(range.value) / 100)
    }
    range.onchange = () => app.haptic()
    return el('div', 'row volume', tile('volume', 'ff9f0a'),
      el('label', 'copy', 'Volume des alertes', range), output)
  }

  const radarText = () => {
    const { count, generatedMs } = app.status
    if (!count) return 'Radars chargés au démarrage'
    const date = generatedMs && new Date(generatedMs).toLocaleDateString('fr-FR', { day: 'numeric', month: 'long' })
    return numbers.format(count) + ' radars' + (date ? ` · base du ${date}, ${clock.format(generatedMs)}` : '')
  }

  function menuGroups() {
    const s = settings()
    const { version, update } = app.status
    const release = update ? 'Mise à jour' : registration?.active && update === false ? 'À jour' : ''
    const told = [s.speeding, s.brake, s.dangerBeeps, s.passResult, s.zones, s.hazards, s.possibleRadars, s.patrols, s.sayGps].filter(Boolean).length
    return [
      !wide.matches && el('div', 'status glass', drawing(logo),
        el('span', 'copy', el('strong', '', 'Zenith'), el('small', '', radarText())),
        release && el('span', update ? 'value' : 'value current', release)),
      group(null, [
        menu('appearance', 'appearance', '636366', appearance[s.appearance]),
        menu('sound', 'voice', '5e5ce6', s.voice ? 'Voix' : 'Bips seuls'),
        menu('announced', 'bell', 'ff3b30', told === 9 ? 'Tout' : 'Radars + ' + told),
        menu('limits', 'gauge', 'ff9f0a', s.probationary && 'Jeune permis'),
      ]),
      group(null, [
        menu('screen', 'screen', '0a84ff'),
        menu('music', 'music', 'ff2d55', app.spotify.connected ? 'Spotify' : app.spotify.available && 'À autoriser'),
        menu('car', 'car', '34c759', s.autoStart ? 'Automatique' : 'À la main'),
      ]),
      group(null, [menu('application', 'update', '8e8e93', release || version)]),
      el('p', 'sources', `Zenith ${version || ''}
Cartes © OpenFreeMap © OpenMapTiles © OpenStreetMap
Radars et voitures radar · data.gouv.fr (Licence Ouverte), OpenStreetMap (ODbL), Lufop, Bruxelles Mobilité (CC0)
Routes · SNCF Réseau (ODbL), ministère de l’Intérieur, DSR (Licence ouverte 2.0)
Radars de Catalogne · Generalitat de Catalunya. Departament d’Interior i Seguretat Pública. Servei Català de Trànsit
Un appui long sur le logo de l’accueil lance un trajet de démo.`),
    ]
  }

  function contents(id) {
    const s = settings()
    const { weather, count, loading, error: dataError, version, update, report } = app.status
    const spotify = app.spotify
    const fluid = app.fluid
    switch (id) {
      case 'menu': return menuGroups()
      case 'appearance': return [
        group(null, [
          choice('appearance', 'auto', appearance.auto, 'Le thème change avec la lumière du jour.', 'appearance', '636366'),
          choice('appearance', 'light', appearance.light, 'Fond clair, carte claire, de jour comme de nuit', 'sun', 'ff9f0a'),
          choice('appearance', 'dark', appearance.dark, 'Fond noir, carte sombre, de jour comme de nuit', 'moon', '5e5ce6'),
        ], 'En mode automatique, Zenith suit le soleil pendant la conduite. Sans position récente, le thème clair va de 8 h à 18 h en hiver et de 7 h à 21 h en été. Le décollage et l’île d’alerte restent sombres.'),
      ]
      case 'sound': return [
        group('Voix', [
          toggle('voice', 'voice', '5e5ce6', 'Annonces vocales', 'La voix accompagne les bips. Même sans la voix, l’écran explique les alertes.'),
          s.voice && pill('sound', '5e5ce6', 'La voix de Zenith', 'Hugo te prévient à chaque radar', 'Écouter', () => app.testVoice()),
        ]),
        group('Volume', [
          volume(),
          (spotify.available || spotify.connected) && toggle('pauseMusic', 'pause', 'ff375f', 'Musique en pause pendant les alertes', 'Elle reprend toute seule. Désactivé, elle baisse seulement.'),
          toggle('lowerMusic', 'music', 'ff2d55', 'Baisser la musique à l’approche', 'Aux péages et aux passages à niveau, le volume baisse puis revient tout seul. ' +
            'Sur le Web, cela fonctionne avec Spotify sur une enceinte ou un autoradio compatible.'),
          app.output && menu('output', 'volume', '0a84ff', app.output.label || 'Automatique'),
        ], 'Le son est plus discret en ville et plus fort quand tu roules vite. ' + (app.output
          ? 'Le volume du téléphone se règle sur ton appareil.'
          : 'La sortie du son et le volume du téléphone se règlent directement sur ton appareil.')),
        group('Boutons', [toggle('uiSounds', 'sound', 'af52de', 'Sons des boutons', 'Un son très léger quand tu changes quelque chose')]),
      ]
      case 'output': return [
        group(null, [
          pill('volume', '0a84ff', app.output.label || 'Automatique', app.output.label
            ? 'Pour suivre à nouveau la sortie du téléphone, touche « Automatique ».'
            : 'Les alertes suivent la sortie du téléphone. Tu peux choisir un autre haut-parleur.',
            app.output.label ? 'Automatique' : 'Choisir', async () => {
              app.haptic()
              try { await app.output.choose(); refresh() }
              catch (error) {
                if (error.name !== 'AbortError') app.toast('Le navigateur n’a pas pu changer la sortie du son.')
              }
            }),
        ], 'Le choix du haut-parleur reste actif tant que cette page est ouverte.'),
      ]
      case 'announced': return [
        group('Ta vitesse', [
          toggle('speeding', 'gauge', 'ff453a', 'Excès de vitesse', '« Limite 80 » quand tu roules trop vite'),
          toggle('brake', 'bell', 'ff3b30', 'Alerte « Ralentis »', 'Si ta vitesse atteint le seuil d’alerte près d’un radar, Zenith peut dire « Ralentis ». Couper ce signal et sa voix ne change ni les bips ni l’annonce du radar.'),
          toggle('dangerBeeps', 'sound', 'ff375f', 'Bips de danger', 'De plus en plus rapides si tu arrives trop vite sur un radar'),
          toggle('passResult', 'check', '30d158', 'Résultat au passage', 'Deux notes quand tu passes le radar, « Flash probable » si tu étais trop vite et ta moyenne en fin de tronçon'),
        ], s.earlySpeeding ? 'Zenith te prévient dès 3 km/h au-dessus de la limite.' :
          'Le seuil d’alerte tient compte d’une marge estimée. Il est de 56 km/h pour 50, de 96 pour 90 et de 138 pour 130.'),
        group('Sur la route', [
          toggle('hazards', 'warning', 'ffd60a', 'Dangers de la route', 'Passages à niveau, virages dangereux, sorties d’école'),
          toggle('zones', 'trip', 'ff9f0a', 'Itinéraires de contrôle', 'Routes où un radar est déplacé d’une cabine à l’autre'),
          toggle('possibleRadars', 'camera', 'ff9f0a', 'Radars autonomes possibles', 'Endroits où l’on en pose parfois. Si tu désactives cette option, ils quittent aussi la carte.'),
          toggle('patrols', 'car', '64d2ff', 'Voitures radar', 'Routes où elles passent souvent à cette heure-ci'),
        ], 'Les radars sont toujours annoncés. Zenith connaît les routes et les heures où les voitures radar ont roulé le plus souvent (mesures de l’État), pas l’endroit où elles sont aujourd’hui.'),
        group('Signal', [toggle('sayGps', 'auto', '8e8e93', 'GPS perdu', 'Prévenu quand plus aucune alerte n’est possible')]),
      ]
      case 'limits': return [
        group(null, [
          toggle('probationary', 'learner', '30b0c7', 'Jeune permis', 'Tes limites passent à 110 sur autoroute, 100 sur voie rapide, 80 sur route.'),
          toggle('autoRain', 'rain', '0a84ff', 'Pluie automatique', 'S’il pleut, les limites baissent toutes seules (110 · 100 · 80)'),
          toggle('earlySpeeding', 'bell', 'ff9f0a', 'Prévenir dès 3 km/h au-dessus', 'Pour une limite de 50 km/h, l’alerte commence dès 53 km/h.'),
        ], 'Pour la pluie, Zenith demande la météo pendant le trajet en n’envoyant qu’une position approximative, à 10 km près.'),
      ]
      case 'screen': return [
        group(null, [
          toggle('weatherFx', 'rain', '5ac8fa', 'Météo à l’écran', s.weatherFx
            ? (weather || 'Pas encore de relevé') + (!fluid.movingWeather ? '. La météo reste immobile pour que Zenith reste fluide. Pour l’animer, change le niveau de fluidité.' : '')
            : 'Pluie, neige ou brouillard sur la carte, selon le temps qu’il fait'),
          toggle('restScreen', 'moon', '5e5ce6', 'Écran au repos', 'Sur batterie, la carte s’assombrit quand aucun radar n’est proche, et se rallume avant une alerte'),
          toggle('flight', 'globe', '5856d6', 'Animations de départ et d’arrivée',
            reduced.matches ? 'Les animations sont réduites dans les réglages de ton appareil.'
              : level() !== 'full' ? 'Retirées pour que Zenith reste fluide. Choisis « Complète » dans Fluidité pour les retrouver.'
              : s.flight ? 'Le saut dans les étoiles au départ, le retour vers l’accueil à l’arrêt' : 'La carte s’ouvre dès que le GPS te trouve'),
        ]),
        group(null, [menu('fluidity', 'gauge', '30b0c7', fluid.label)], fluid.summary),
      ]
      case 'fluidity': return [
        group(null, fluid.choices.map(({key, label, detail}) => choice('fluidity', key, label, detail)), fluid.footer),
      ]
      case 'music': return [
        group('Tes lecteurs', [
          spotify.available || spotify.connected
            ? pill('music', '1db954', 'Compte Spotify', spotify.connected ? 'Connecté' : 'Pour voir et piloter ta musique Spotify en conduite',
              spotify.connected ? 'Déconnecter' : 'Connecter', changeSpotify)
            : row('music', '1db954', 'Compte Spotify', 'Identifiant Spotify absent de cette version'),
        ], 'Le navigateur ne peut pas lire les autres applis de musique. Spotify réserve les commandes à Premium.'),
        (spotify.available || spotify.connected) && (s.canvasFirst != null || s.spotifyCanvas != null) && group('Pendant la conduite', [
          toggle('canvasFirst', 'music', 'ff2d55', 'Musique en avant', s.canvasFirst
            ? 'La musique garde le plus de place, la carte reste en haut' : 'La carte prend l’écran dès que tu roules'),
          toggle('spotifyCanvas', 'canvas', 'bf5af2', 'Canvas', !fluid.movingVideo ? 'Une image fixe remplace la vidéo pour que Zenith reste fluide. Pour retrouver la vidéo, change le niveau de fluidité.'
            : 'La petite vidéo en boucle des titres, derrière la carte'),
        ], 'Dès qu’un radar, un tronçon ou un danger arrive, la carte reprend tout l’écran, puis la musique revient. Un Canvas pèse environ 3 Mo. Les titres qui n’en ont pas montrent leur pochette.'),
      ]
      case 'car': return [
        group(null, [
          s.autoStart == null
            ? row('car', '34c759', 'Démarrage à la main', 'Le navigateur ne peut pas ouvrir Zenith tout seul quand tu montes en voiture. Touche « Démarrer » avant de partir.')
            : toggle('autoStart', 'auto', '32d74b', 'Démarrage automatique', s.autoStart
              ? 'Zenith utilise la position tant que l’accueil est visible et démarre dès que tu roules.'
              : 'Zenith démarre seulement quand tu touches « Démarrer ».'),
          toggle('autoStop', 'park', '8e8e93', 'Arrêt automatique', 'Une fois garé 10 min, ou si tu repars à pied'),
        ], (s.autoStart ? 'Si Zenith a démarré seul, touche « Arrêter » pour le couper jusqu’à la fin du trajet. ' : '') +
          'Garde Zenith à l’écran pendant le trajet pour rester prévenu.'),
      ]
      case 'application': return [
        group('Mises à jour', [
          pill('update', '8e8e93', 'Zenith ' + (version || ''), update ? 'Une nouvelle version est prête à installer.' : 'Vérifie si une nouvelle version est disponible.',
            update ? 'Installer' : 'Rechercher', () => { app.haptic(); app.update() }),
          button('row action', () => { app.haptic(); showNotes() }, 'Voir les nouveautés'),
        ]),
        group(null, [menu('data', 'globe', '0a84ff', count ? numbers.format(count) + ' radars' : null), menu('help', 'check', '30d158')]),
        group('Aider à corriger', [
          app.hasTrip && pill('trip', '8e8e93', 'Dernier trajet', 'Si une alerte a manqué ou était fausse', 'Partager', () => { app.haptic(); app.shareTrip() }),
          menu('report', 'gauge', '30b0c7'),
        ], 'Le trajet et le relevé restent sur ton téléphone tant que tu ne les envoies pas.'),
        group(null, [menu('practice', 'learner', '30b0c7')], 'Pour les leçons, la carte seule et aucun son. Sur un téléphone compatible, une vibration te prévient avant chaque carrefour.'),
      ]
      case 'data': return [
        group('Radars et limitations', [
          loading ? row('camera', 'ff9f0a', radarText(), 'Chargement en cours…')
            : pill('camera', 'ff9f0a', radarText(), dataError || 'La date correspond à la création de la base.', 'Actualiser', () => {
              app.haptic()
              app.refreshData()
            }),
          row('rain', '5ac8fa', 'Météo', weather || 'Aucun relevé pour le moment'),
        ]),
        group('Vie privée', [
          row('trip', '8e8e93', 'Tes trajets', 'Ils restent sur cet appareil. Le partage du dernier trajet se fait depuis Application.'),
          row('globe', '0a84ff', 'Carte, routes et météo', 'La carte et les routes demandent la zone autour de toi. La météo utilise une position arrondie à 10 km près.'),
          row('navigate', '34c759', 'Icônes de Waze et Maps', 'Zenith demande les icônes à l’App Store avec les numéros publics des deux applications, sans ta position.'),
        ], 'Si tu effaces les données de ce site dans le navigateur, tes réglages et tes trajets seront aussi effacés.'),
      ]
      case 'help': return [
        group('Autorisations', [
          row('navigate', '0a84ff', 'Ta position', hasLocation() ? 'Autorisée' : 'À autoriser'),
          asksOrientation && row('auto', '30b0c7', 'La boussole', oriented ? 'Autorisée' : 'À autoriser'),
          row('bell', 'ff453a', 'Notifications', canNotify() ? (granted('notifications') ? 'Autorisées' : 'À autoriser')
            : ios && !installed() ? 'Ouvre Zenith depuis l’écran d’accueil pour les demander.' : 'Indisponibles dans ce navigateur.'),
        ], 'Tu peux changer les autorisations dans les réglages du site. Zenith les redemandera si elles manquent.'),
        !installed() && group('Raccourci', [
          installPrompt ? pill('share', '5e5ce6', 'Écran d’accueil', shortcutText(), 'Installer', async () => {
            app.haptic()
            try { await install() } catch { app.toast(shortcutText()) }
            refresh()
          }) : row('share', '5e5ce6', 'Écran d’accueil', shortcutText()),
        ]),
        group('En route', [
          row('screen', '0a84ff', 'Garde Zenith à l’écran', 'Si tu verrouilles le téléphone ou passes à une autre appli, le navigateur peut suspendre le GPS, le son et les alertes.'),
          app.canPip && row('screen', '5e5ce6', 'Petite fenêtre', 'Touche le bouton de la petite fenêtre en conduite. Si le navigateur masque Zenith, rouvre-le pour retrouver le GPS.'),
          row('sound', 'af52de', 'Tu n’entends rien ?', 'Vérifie le volume multimédia du téléphone et la sortie Bluetooth. Dans « Son et voix », active les annonces vocales puis touche « Écouter » pour essayer.'),
          row('trip', '8e8e93', 'Trajet de démo', 'Garde le doigt sur le logo de l’accueil pour essayer les alertes à la maison.'),
        ]),
      ]
      case 'report': return [
        group(null, reportRows(report), 'Ce relevé ne part que si tu le partages.'),
        report && group(null, [button('row action', () => shareReport(report), 'Partager le relevé')]),
      ]
      case 'practice': return practice()
    }
  }

  function reportRows(report) {
    // FluidReport.text starts with the title and device, followed by "title : value" lines.
    const lines = report?.split('\n').slice(2)
    if (!lines?.length) return [el('div', 'row report', report || 'Aucun relevé pour le moment.')]
    return lines.map(line => {
      const split = line.indexOf(' : ')
      return split < 0 ? el('div', 'row report', line) : row(null, null, line.slice(0, split), line.slice(split + 3))
    })
  }

  async function shareReport(text) {
    app.haptic()
    try {
      if (navigator.share) await navigator.share({ title: titles.report, text })
      else {
        const link = el('a', '')
        link.download = 'zenith-fluidite.txt'
        link.href = URL.createObjectURL(new Blob([text], { type: 'text/plain;charset=utf-8' }))
        link.click()
        setTimeout(() => URL.revokeObjectURL(link.href), 10000)
      }
    } catch (reason) {
      if (reason.name !== 'AbortError') app.toast('Le partage du relevé a échoué.')
    }
  }

  function practice() {
    const vibration = typeof navigator.vibrate === 'function'
    return [
      group(null, [
        row('learner', '30b0c7', titles.practice, vibration
          ? 'La carte seule, aucun son. Le téléphone vibre doucement quelques secondes avant chaque carrefour, stop, feu, rond-point, priorité à droite, danger ou radar.'
          : 'Ce navigateur ne permet pas de faire vibrer le téléphone. Seule la carte dira ce qui arrive.'),
        button('row action', () => start(false, true), 'Commencer l’entraînement'),
        button('row action', () => start(true, true), 'Essayer sur un trajet simulé'),
      ], 'Fait pour les leçons et la conduite accompagnée. Zenith ne dit jamais qui a la priorité. Il prévient seulement de ce qui arrive, à toi de regarder. Les limites d’un élève conducteur s’appliquent (110 sur autoroute, 100 sur voie rapide, 80 sur route). Le trajet simulé rejoue la démo en moins de quatre minutes.'),
      vibration && group('Force des vibrations', [
        choice('buzzStrength', 0, 'Légère', 'À peine sentie, presque sans bruit'),
        choice('buzzStrength', 1, 'Moyenne', 'Bien sentie dans une poche de pantalon'),
        choice('buzzStrength', 2, 'Forte', 'Pour une poche épaisse ou un manteau, un peu audible'),
      ], 'Touche une force pour la sentir, puis essaie chaque vibration. Le navigateur ajuste leur durée.'),
      vibration && group('Essayer les vibrations', [
        pill('vibrate', '0a84ff', 'Une vibration', 'Un carrefour, un stop, un feu, un rond-point, un danger ou un radar arrive.', 'Essayer', () => app.buzz(1)),
        pill('vibrate', 'ff9f0a', 'Deux vibrations', 'Une priorité à droite arrive.', 'Essayer', () => app.buzz(2)),
        pill('vibrate', 'ff453a', 'Trois vibrations', 'Tu roules trop vite, dès 3 km/h au-dessus de la limite.', 'Essayer', () => app.buzz(3)),
      ]),
      group('Son du téléphone', [
        row('volume', 'ff9f0a', 'Musique et vidéos', 'Zenith reste silencieux. Coupe la musique et les vidéos toi-même avant de partir.'),
        row('bell', '8e8e93', 'Appels et notifications', 'Le navigateur ne peut pas les couper. Active « Ne pas déranger » sur le téléphone.'),
      ], 'Garde Zenith au premier plan et l’écran allumé pendant l’entraînement.'),
    ]
  }

  function panel(id, back) {
    const title = el('h2', '', titles[id])
    const list = el('div', 'page-scroll')
    const view = el('div', 'panel', el('div', 'page-title', back && backButton(() => closePage(id === 'menu')), title), list)
    view.dataset.page = id
    list.onscroll = () => {
      view.classList.toggle('scrolled', list.scrollTop > 0)
      if (!wide.matches) title.style.fontSize = Math.max(19, (innerHeight < 560 ? 28 : 34) - list.scrollTop * .35) + 'px'
    }
    renderPanel(view)
    return view
  }

  function renderPanel(view) {
    const id = view.dataset.page
    const list = view.querySelector('.page-scroll')
    if (list.querySelector('input:active') || gesture?.started) return
    const items = el('div', 'items', ...contents(id))
    if (wide.matches && id === 'menu') {
      const current = parents[stack.id] || stack.id
      items.querySelector(`[data-destination="${current}"]`)?.setAttribute('aria-current', 'page')
    }
    // Keep the actual controls under the finger so their switches can slide.
    for (const replacement of items.querySelectorAll('[data-setting]')) {
      const current = list.querySelector(`[data-setting="${replacement.dataset.setting}"]`)
      if (!current) continue
      current.setAttribute('aria-checked', replacement.getAttribute('aria-checked'))
      const detail = replacement.querySelector('small')?.textContent
      if (detail && current.querySelector('small')?.textContent !== detail) {
        current.querySelector('.copy').replaceWith(replacement.querySelector('.copy').cloneNode(true))
      }
    }
    if (list.firstChild?.isEqualNode(items)) return
    const focused = [...list.querySelectorAll('button,input')].indexOf(document.activeElement)
    list.replaceChildren(items)
    if (focused >= 0) list.querySelectorAll('button,input')[focused]?.focus({ preventScroll: true })
  }

  // Keep the previous screen intact under the slide, including its scroll position.
  function layer(id) {
    if (!wide.matches) return panel(id, true)
    return el('div', 'columns', panel('menu', true), panel(id, !!parents[id]))
  }

  function move(top, below, fraction, dragging = false) {
    top.classList.toggle('dragging', dragging)
    below.classList.toggle('dragging', dragging)
    const fade = reduced.matches && !gesture?.started
    top.style.transform = fade ? 'none' : `translateX(${fraction * 100}%)`
    top.style.opacity = fade ? 1 - fraction : 1
    below.style.transform = fade ? 'none' : `translateX(${(fraction - 1) * 33}%)`
    below.style.opacity = .65 + fraction * .35
  }

  function finishMove(top, below, leaving) {
    clearTimeout(top.slide)
    move(top, below, leaving ? 1 : 0)
    top.slide = setTimeout(() => {
      if (leaving) top.remove()
      if (!leaving && below.inert) below.classList.add('covered')
      if (!top.inert) top.classList.remove('moving')
      if (!below.inert) below.classList.remove('moving')
    }, reduced.matches ? 150 : 420)
  }

  // Keep a single browser Back entry while Settings is open. It works at every
  // depth, even after rotation has changed the number of visible panels.
  let historyEntry = false
  function enterHistory() {
    if (historyEntry) return
    try {
      history.pushState({ ...history.state, zenithSettings: true }, '')
      historyEntry = true
    } catch {
      // Embedded browsers may forbid history changes. The arrow and swipe still work.
    }
  }
  function leaveHistory() {
    if (!historyEntry) return
    historyEntry = false
    if (history.state?.zenithSettings) history.back()
  }
  window.addEventListener('popstate', () => {
    if (!historyEntry || !visible || !stack) return
    historyEntry = false
    if (dialog) closeWindow()
    else closePage()
    if (stack) enterHistory()
  })

  function openPage(id) {
    if (!main || dialog) return
    app.haptic()
    enterHistory()
    if (wide.matches) {
      if (id === 'menu') id = 'appearance'
      if (stack) {
        const right = stack.view.lastChild
        stack.id = id
        const view = panel(id, !!parents[id])
        inactive(right)
        right.classList.add('outgoing')
        right.after(view)
        right.animate([{ opacity: 1 }, { opacity: 0 }], 150).onfinish = () => right.remove()
        renderPanel(stack.view.firstChild)
        view.animate([{ opacity: 0, transform: reduced.matches ? 'none' : 'scale(.985)' }, {}], 240)
        return
      }
    }
    const below = stack?.view || main
    stack = { id, parent: stack }
    if (!stack.parent) {
      root.classList.add('settings-open')
      main.querySelector('.spotify-invite')?.remove()
      app.authorized()
    }
    const view = stack.view = layer(id)
    root.append(view)
    inactive(below)
    view.classList.add('moving')
    below.classList.add('moving')
    move(view, below, 1, true)
    view.getBoundingClientRect()
    finishMove(view, below, false)
  }

  function closePage(exitSettings = false) {
    if (!stack || dialog) return
    if (wide.matches && !exitSettings && parents[stack.id]) return openPage(parents[stack.id])
    app.haptic()
    const { view, parent } = stack
    const below = parent?.view || main
    inactive(view)
    inactive(below, false)
    below.classList.remove('covered')
    below.classList.add('moving')
    view.classList.add('moving')
    stack = parent
    if (!stack) {
      leaveHistory()
      root.classList.remove('settings-open')
      app.authorized()
    }
    refresh()
    finishMove(view, below, true)
  }

  wide.addEventListener('change', () => {
    if (!visible || !stack) return
    gesture = null
    main.classList.remove('dragging')
    const id = stack.id === 'menu' && wide.matches ? 'appearance' : stack.id
    const scroll = new Map(Array.from(root.querySelectorAll('.panel:not(.outgoing)'), view =>
      [view.dataset.page, view.querySelector('.page-scroll').scrollTop]))
    for (const layer of root.querySelectorAll(':scope > .panel, :scope > .columns')) layer.remove()
    stack = null
    const ids = wide.matches ? [id] : [...new Set(['menu', parents[id], id].filter(Boolean))]
    for (const key of ids) {
      const below = stack?.view || main
      below.classList.add('covered')
      inactive(below)
      stack = { id: key, parent: stack }
      const view = stack.view = layer(key)
      root.append(view)
      move(view, below, 0)
    }
    for (const view of root.querySelectorAll('.panel')) {
      view.querySelector('.page-scroll').scrollTop = scroll.get(view.dataset.page) || 0
    }
  })

  let gesture, suppressUntil = 0
  root.addEventListener('pointerdown', event => {
    if (!event.isPrimary || event.button) return
    suppressUntil = 0
    if (!stack || dialog || event.target.closest('input')) return
    gesture = { x: event.clientX, y: event.clientY, id: event.pointerId, active: stack }
  })
  root.addEventListener('pointermove', event => {
    if (!gesture || gesture.id !== event.pointerId || gesture.active !== stack) return
    const dx = event.clientX - gesture.x
    const dy = event.clientY - gesture.y
    if (!gesture.moved) {
      if (Math.hypot(dx, dy) < 10) return
      gesture.moved = true
      if (dx <= Math.abs(dy) * 1.2) return
      gesture.started = true
      clearTimeout(stack.view.slide)
      root.setPointerCapture(event.pointerId)
      gesture.below = stack.parent?.view || main
      gesture.below.classList.remove('covered')
      gesture.below.classList.add('moving')
      stack.view.classList.add('moving')
    }
    if (!gesture.started) return
    gesture.progress = Math.max(0, Math.min(1, dx / root.clientWidth))
    move(stack.view, gesture.below, gesture.progress, true)
  })
  function endGesture(event) {
    if (!gesture || gesture.id !== event.pointerId) return
    const { active, below, progress, started, moved } = gesture
    gesture = null
    if (moved) suppressUntil = performance.now() + 100
    if (!started || active !== stack) return
    if (event.type === 'pointerup' && progress > .32) closePage(true)
    else finishMove(active.view, below, false)
  }
  root.addEventListener('pointerup', endGesture)
  root.addEventListener('pointercancel', endGesture)
  root.addEventListener('lostpointercapture', event => {
    // Touch starts with implicit capture on a row. Its transfer to the page is not a cancellation.
    if (event.target === root) endGesture(event)
  })
  root.addEventListener('click', event => {
    if (event.detail && performance.now() < suppressUntil) {
      event.preventDefault()
      event.stopImmediatePropagation()
    }
  }, true)
  window.addEventListener('keydown', event => {
    if (!visible || dialog || event.key !== 'Escape') return
    if (stack) closePage()
    else if (page) root.querySelector('.back')?.click()
  })

  function refresh() {
    if (!visible) return
    root.classList.toggle('still', !app.fluid.idleMoves)
    if (!main || app.paused) return
    main.querySelector('.auto-notice').hidden = !settings().autoStart
    if (stack) {
      if (wide.matches) stack.view.querySelectorAll('.panel:not(.outgoing)').forEach(renderPanel)
      else renderPanel(stack.view)
      return
    }
    updateCount()
    const banners = main.querySelector('.banners')
    if (banners) {
      const next = el('div', 'banners')
      if (app.status.update && idle() && !app.updateAtHome()) next.append(button('glass', () => { app.haptic(); app.update() }, 'Mise à jour · toucher pour installer'))
      if (app.status.crash) {
        const share = button('', () => { app.haptic(); app.shareCrash() },
          'Zenith s’est fermé la dernière fois · toucher pour partager le rapport')
        const dismiss = button('dismiss', () => { app.haptic(); app.dismissCrash() }, '×')
        dismiss.setAttribute('aria-label', 'Masquer le rapport de plantage')
        next.append(el('div', 'crash glass', share, dismiss))
      }
      if (!app.status.count && app.status.error && !app.status.loading) {
        next.append(button('glass', () => { app.haptic(); app.refreshData() }, 'Radars indisponibles · réessayer'))
      }
      if (!banners.isEqualNode(next)) banners.replaceWith(next)
    }
    scheduleWindow()
  }

  function show(trip) {
    leaveHistory()
    clearTimeout(hideTimer)
    clearTimeout(tripTimer)
    clearTimeout(windowTimer)
    clearInterval(sceneTimer)
    clearTimeout(slideTimer)
    windowTimer = slideTimer = null
    const id = ++revision
    root.hidden = false
    root.inert = false
    root.classList.remove('settings-open', 'resuming')
    visible = true
    asking = false
    count = lastCount = 0
    page = pages = stack = dialog = main = null
    summary = trip
    if (app.status.version && !preference('version')) preference('version', app.status.version)
    if (!root.querySelector('#splash')) root.replaceChildren()
    root.classList.toggle('still', !app.fluid.idleMoves)
    return inspected.then(() => {
      if (!visible || id !== revision) return
      pages = Object.keys(steps).filter(key => {
        if (key === 'hello') return !returning
        if (key === 'location') return !hasLocation()
        if (key === 'notifications') return canNotify() && !granted(key)
        if (key === 'compass') return asksOrientation && !oriented
        if (key === 'shortcut') return !returning && !installed()
        return true
      })
      const needed = missing()
      if (!returning) welcome('hello')
      else if (needed) welcome(needed)
      else enter()
    })
  }

  function permissionLost() {
    located = false
    retryLocation = geoStatus?.state === 'granted'
    if (!visible) return
    if (pages && !pages.includes('location')) pages.unshift('location')
    if (pages) welcome('location', false, locationDenied())
  }

  function hide() {
    leaveHistory()
    visible = false
    ++revision
    root.inert = true
    gesture = null
    cancelAnimationFrame(counterFrame)
    clearTimeout(tripTimer)
    clearTimeout(windowTimer)
    clearTimeout(slideTimer)
    clearInterval(sceneTimer)
    const duration = reduced.matches ? 150 : 240
    const view = stack?.view || main
    const flying = settings().flight && level() === 'full' && !stack && !reduced.matches && !app.paused
    if (flying) {
      for (const part of main.querySelectorAll('.logo-place, .home-words')) {
        part.animate([{}, { opacity: 0, scale: 2.4 }], { duration, fill: 'forwards' })
      }
      main.querySelector('.start-bar').animate([{}, { translate: '0 100%' }], { duration, fill: 'forwards' })
    }
    view?.animate([{}, { opacity: 0, transform: reduced.matches || flying ? 'none' : 'scale(.96)' }],
      { duration, fill: 'forwards' })
    hideTimer = setTimeout(() => {
      root.hidden = true
      root.replaceChildren()
    }, duration)
  }

  document.addEventListener('visibilitychange', () => {
    if (!document.hidden) {
      check()
      refresh()
    }
  })
  reduced.addEventListener('change', refresh)
  window.addEventListener('focus', check)
  window.addEventListener('pageshow', check)
  window.addEventListener('appinstalled', check)
  window.addEventListener('beforeinstallprompt', () => {
    if (page === 'shortcut' && !asking) welcome('shortcut')
    else refresh()
  })

  return {
    show, refresh, permissionLost, hide,
    get canRefresh() { return idle() && !missing() },
    get active() {
      return visible && !!main && !app.paused && !stack && !dialog && !document.hidden && !missing()
    },
  }
}
