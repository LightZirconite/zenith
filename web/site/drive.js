// The map belongs to the map renderer. Everything around it can move without
// detaching its canvas, losing its camera or interrupting a two-finger gesture.
const paths = {
  play: 'M6 4Q6 1 9 3L21 10Q24 12 21 14L9 21Q6 23 6 20Z',
  pause: 'M5 3h5v18H5zM14 3h5v18h-5z',
  next: 'M0 0L18.72 12 0 24ZM19.2 0H24V24H19.2Z',
  previous: 'M24 0L5.28 12 24 24ZM0 0H4.8V24H0Z',
  like: 'M12 21C9 18 2 14 2 8a5.5 5.5 0 0 1 10-3 5.5 5.5 0 0 1 10 3c0 6-7 10-10 13Z',
  music: 'M9 5L21 2v14a4 3.2 0 1 1-2-2.8V7L11 9v9a4 3.2 0 1 1-2-2.8Z',
  arrow: 'M2 12L22 2 13 22 11 14Z',
  pip: 'M3 4H21V20H3ZM11 12h8v6h-8Z',
  bell: 'M10 3a2 2 0 0 1 4 0 7 7 0 0 1 5 7v4l2 4H3l2-4v-4a7 7 0 0 1 5-7ZM9 20h6a3 3 0 0 1-6 0',
  mute: 'M2 2l20 20M6 6Q5 7 5 10v4l-2 4h15M10 3Q19 2 19 10v3M10 21h4',
  camera: 'M2 7h4l2-3h8l2 3h4v13H2ZM16 13a4 4 0 1 0-8 0 4 4 0 1 0 8 0Z',
  section: 'M3 4h18v16h-3V8H6v12H3ZM10 10h4v4h-4ZM10 16h4v4h-4Z',
  warning: 'M12 3L22 20H2ZM12 9v4M12 16v.2',
  check: 'M4 13l5 5L20 6',
  drop: 'M12 2Q5 11 5 15a7 7 0 1 0 14 0Q19 11 12 2',
  flake: 'M12 2v20M3 7l18 10M3 17L21 7',
  road: 'M7 3L3 21M17 3l4 18M12 4v4m0 7v4',
}
const icon = name => `<svg aria-hidden="true" viewBox="0 0 24 24" class="d-icon d-${name}"
  ${['like','pip','mute','warning','check','flake','road'].includes(name)
    ? 'fill="none" stroke="currentColor" stroke-width="2.3" stroke-linecap="round" stroke-linejoin="round"'
    : 'fill="currentColor" fill-rule="evenodd"'}><path d="${paths[name]}"/></svg>`
const button = (action, label, content, style = '') =>
  `<button type="button" class="${style}" data-action="${action}" aria-label="${label}">${content}</button>`
export const sign = `<span class="d-limit" hidden><b></b><i>${icon('drop')}${icon('flake')}</i></span>`
const battery = '<span class="d-battery" hidden><span></span><i></i></span>'
const stop = button('stop', 'Arrêter', 'Arrêter', 'd-stop')
const suspend = button('suspend', 'Suspendre', 'Suspendre', 'd-suspend glass')
const nav = name => `<a href="${name === 'Waze' ? 'https://waze.com/ul' : 'https://www.google.com/maps/'}"
  target="_blank" rel="noopener noreferrer" class="d-nav d-${name}" aria-label="${name}"><span>${icon('arrow')}</span>${name}</a>`
// As on iPhone, the artwork belongs to the navigation apps. Resolve only the
// two public store IDs, never a location. Keep the labels and dock tiles on failure.
async function navigationIcons(root) {
  const cache = await window.caches?.open('zenith-nav-v1').catch(()=>null)
  async function load(name,id) {
    const url = 'https://itunes.apple.com/lookup?id='+id+'&country=fr'
    const cached = await cache?.match(url).catch(()=>null)
    const show = async blob => {
      const picture = new Image()
      picture.alt = ''
      picture.src = URL.createObjectURL(blob)
      try {
        await picture.decode()
        const tiles = [...root.querySelectorAll('.d-'+name+' span')]
        const copies = tiles.map(()=>picture.cloneNode())
        await Promise.all(copies.map(img=>img.decode()))
        tiles.forEach((tile,index) => {
          tile.replaceChildren(copies[index])
          tile.classList.add('loaded')
        })
      } finally { URL.revokeObjectURL(picture.src) }
    }
    if (cached) {
      try {
        await show(await cached.blob())
        if (Date.now()-Number(cached.headers.get('x-downloaded')) < 30*86400000) return
      } catch { await cache.delete(url) }
    }
    if (!navigator.onLine) return
    const get = address => fetch(address,{credentials:'omit',referrerPolicy:'no-referrer',signal:AbortSignal.timeout(15000)})
    const lookup = await get(url)
    if (!lookup.ok) return
    const item = (await lookup.json()).results?.[0]
    const picture = new URL(item?.artworkUrl512 || item?.artworkUrl100)
    if (picture.protocol !== 'https:' || !picture.hostname.endsWith('.mzstatic.com')) return
    const response = await get(picture)
    if (!response.ok || Number(response.headers.get('content-length')) > 2097152) return
    const blob = await response.blob()
    if (blob.size > 2097152 || !/^image\/(jpeg|png|webp)$/.test(blob.type)) return
    await show(blob)
    await cache?.put(url,new Response(blob,{headers:{'x-downloaded':Date.now()}}))
  }
  await Promise.allSettled([load('Waze','323229106'),load('Maps','585027354')])
}
const player = `<div class="d-player">
  <div class="d-song">
    ${button('open', 'Ouvrir le lecteur', '<b></b><span></span>', 'd-title')}
    ${button('like', 'Ajouter aux favoris', icon('like'), 'd-heart')}
  </div>
  <div class="d-progress"><i></i></div>
  <div class="d-controls">
    ${button('previous', 'Précédent', icon('previous'))}
    ${button('toggle', 'Lecture', icon('play') + icon('pause'), 'd-playback')}
    ${button('next', 'Suivant', icon('next'))}
  </div>
</div>`
const face = `<section class="d-gauge">
  <span class="d-street"></span>
  <svg aria-hidden="true" viewBox="0 0 260 260" stroke-linecap="round" stroke-width="6" fill="none">
    <path d="M50.804 209.196a112 112 0 1 1 158.392 0" stroke="var(--ink)" stroke-opacity=".1"/>
    <path d="M50.804 209.196a112 112 0 1 1 158.392 0" class="d-fill" pathLength="1" stroke-dasharray="1" stroke-dashoffset="1"/>
    <path d="M231 130h22" class="d-tick" stroke-width="3"/>
  </svg>
  <div class="d-reading"><b>--</b>km/h</div>${sign}
  <span class="d-ahead"></span>
</section>`
const island = `<div class="d-island-room">
  <div class="d-island" role="status">
    <div class="d-alert">
      <div class="d-row"><i></i><b></b><strong><small></small><span></span><small></small></strong>
        ${button('undo', 'Annuler', 'Annuler')}</div>
      <div class="d-body"><div><strong></strong><small> km/h</small><span></span></div>
        <div class="d-approach d-bar"><i></i></div>${sign}</div>
      <div class="d-bar"><i></i></div>
    </div>
    <div class="d-idle" aria-hidden="true"><b></b><small>km/h</small><i>${icon('camera')}</i><span></span>${sign}</div>
  </div>
  ${button('ignore', 'Ignorer', icon('mute') + 'Ignorer', 'd-ignore')}
</div>`
const screen = `
  <div class="d-scene">
    <div class="d-panel">
      <div class="d-backdrop" aria-hidden="true"><img alt=""><video muted loop playsinline disablepictureinpicture></video></div>
      <div class="d-map-frame">
        <div class="d-map"></div>
        <canvas class="d-weather" aria-hidden="true"></canvas>
      </div>
      <div class="d-veil"></div><div class="d-glow"></div>
      <div class="d-corner d-aside"><time></time>${battery}<div class="d-chips"></div></div>
      <div class="d-column">
        <div class="d-room">${face}</div>
        <div class="d-strip d-aside glass">
          <span class="d-swipe"></span>${player}
          ${button('open', 'Ouvrir l’appli de musique', `<i>${icon('music')}</i><span>Lance ta musique<small>Spotify · touche pour ouvrir</small></span>`, 'd-prompt')}
        </div>
        <div class="d-bottom d-aside">
          ${button('pip', 'Petite fenêtre', icon('pip'), 'd-pip glass')}
          <div class="d-actions glass">${nav('Waze')}${stop}${nav('Maps')}</div>
          ${button('suspend', 'Suspendre', icon('pause'), 'd-suspend glass')}
        </div>
      </div>
      <div class="d-page">
        ${button('back', 'Carte', '‹ Carte', 'd-back glass')}
        <div class="d-capsule glass"><b></b> km/h ${sign}</div>${player}
      </div>
      ${island}
    </div>
    <div class="d-wave"></div>
    <div class="d-dock d-aside">
      <div class="d-scroll"><time></time>${battery}
        <div class="d-shortcuts">${nav('Waze')}${nav('Maps')}</div>
        ${button('page', 'Musique', `<span><img alt="">${icon('music')}</span><small>Musique</small>`, 'd-tile')}
        ${button('next', 'Titre suivant', icon('next'), 'd-next-tile glass')}
        ${button('pip', 'Petite fenêtre', icon('pip'), 'd-pip glass')}
      </div>
      ${suspend}${button('stop','Arrêter','Arrêter','d-stop glass')}
    </div>
    <div class="d-practice">
      <div class="d-chips"></div>
      <div class="d-legend">Une vibration : un carrefour, un stop, un feu, un rond-point, un danger ou un radar.<br>Deux : une priorité à droite. Trois : trop vite.</div>
      ${button('stop', "Arrêter l'entraînement", "Arrêter l'entraînement", 'glass')}
    </div>
  </div>
  <div class="d-flight">
    <canvas aria-hidden="true"></canvas>
    <div class="d-caption"><strong role="status"></strong><div><i></i><i></i><i></i><i></i></div><span></span></div>
    ${button('stop', 'Arrêter', 'Arrêter', 'd-stop glass')}
  </div>`

const clamp = (n, min = 0, max = 1) => Math.min(max, Math.max(min, n))
const mix = (a, b, t) => a + (b - a) * t
const reduced = matchMedia('(prefers-reduced-motion: reduce)')
const across = matchMedia('(orientation: landscape)')
function write(element, value) {
  const text = String(value ?? '')
  if (element.textContent !== text) element.textContent = text
}
function property(element, name, value) {
  if (element.style.getPropertyValue(name) !== String(value)) element.style.setProperty(name, value)
}
function move(el, frames, duration, easing = 'ease-out') {
  if (!reduced.matches) el.animate(frames, { duration, easing })
}
export function showLimit(el, limit, guessed, rain, snow) {
  const appearing = el.hidden
  el.hidden = !limit
  if (!limit) return
  el.classList.toggle('guessed', !!guessed)
  el.classList.toggle('triple', limit >= 100)
  el.classList.toggle('snow', !!snow)
  const badge = el.querySelector('i')
  if (badge.hidden && rain) move(badge, [{opacity:0,scale:.4}, {opacity:1,scale:1}], 240)
  badge.hidden = !rain
  const digits = el.querySelector('b')
  if (appearing || digits.textContent !== String(limit)) {
    write(digits, limit)
    move(el, [{scale: 1.15}, {scale: 1}], 380, 'cubic-bezier(.15,1.7,.35,1)')
    if (!reduced.matches) {
      el.animate([{scale:1,opacity:.6,borderWidth:'3px'}, {scale:1.7,opacity:0,borderWidth:'.5px'}],
        {duration:900, easing:'cubic-bezier(0,0,.2,1)', pseudoElement:'::after'})
    }
  }
}

function updateChips(holder, rows) {
  const children = [...holder.children]
  rows.forEach(([label, color, count = 1, big = false], i) => {
    const chip = children[i] ?? holder.appendChild(document.createElement('div'))
    const key = [color, count, big, label.startsWith('Zone radar')].join('/')
    if (chip.dataset.key !== key) {
      chip.dataset.key = key
      chip.className = 'glass d-chip' + (big ? ' d-cue' : '') + (count ? '' : ' d-note')
      chip.style.setProperty('--dot', color)
      chip.innerHTML = (label.startsWith('Zone radar') ? icon('road') : '<i></i>'.repeat(count)) + '<span></span>'
      move(chip, [{opacity:0, scale:.92}, {opacity:1, scale:1}], 240)
    }
    write(chip.lastElementChild, label)
  })
  for (const old of children.slice(rows.length)) old.remove()
}

function updateIsland(panel, state) {
  const data = state.island ?? {}
  const mode = data.state || 'NONE'
  const box = panel.querySelector('.d-island-room')
  const alert = box.querySelector('.d-alert')
  const row = alert.querySelector('.d-row')
  const body = alert.querySelector('.d-body')
  const changed = box.dataset.mode !== mode
  const slow = mode === 'SLOW_DOWN'
  const section = mode === 'SECTION'
  const idle = mode === 'NONE'
  panel.classList.toggle('alert-up', !idle)
  panel.classList.toggle('danger', slow)
  box.dataset.mode = mode
  box.classList.toggle('warn', !!data.warn)
  property(box,'--radar',data.color || state.upcomingColor || 'var(--accent)')
  box.classList.toggle('long-note', (data.title?.length || 0) > 26)
  box.querySelector('.d-ignore').hidden = !data.id || !(slow || mode === 'APPROACH')
  if (idle) {
    const rest = box.querySelector('.d-idle')
    property(rest, '--idle-speed', !state.speedColor || state.speedColor === 'var(--ink)' ? 'white' : state.speedColor)
    write(rest.querySelector('b'), state.lost ? '--' : state.speed ?? '--')
    write(rest.querySelector('span'), state.upcoming)
    rest.querySelector('i').hidden = !state.upcoming
    showLimit(rest.querySelector('.d-limit'), !state.upcoming && state.limit, state.guessed)
    return
  }
  if (changed) {
    const glyphs = { SECTION:'section', HAZARD:'warning', IGNORED:'mute', NOTE:'bell', PASSED:'check' }
    row.querySelector('i').innerHTML = icon(glyphs[mode] || 'camera')
    if (!reduced.matches) {
      alert.animate([{opacity:0, scale:.92}, {opacity:1, scale:1}], {delay:80,duration:240,fill:'backwards'})
      if (panel.closest('[data-level="full"]')) {
        alert.animate([{filter:'blur(6px)'},{filter:'blur(0px)'}],{delay:80,duration:160})
      }
    }
  }
  write(row.querySelector('b'), data.title)
  const distance = row.querySelector('strong')
  const parts = /^(encore )?(.+) (km|m)$/.exec(data.distance || '')
  write(distance.firstElementChild,parts?.[1])
  write(distance.querySelector('span'),parts?.[2] ?? data.distance)
  write(distance.lastElementChild,parts ? ' '+parts[3] : '')
  distance.hidden = !data.distance
  write(body.querySelector('strong'), slow ? 'Ralentis' : section ? data.average : '')
  write(body.querySelector('span'), data.detail)
  property(alert, '--progress', clamp(data.progress || 0))
  showLimit(body.querySelector('.d-limit'), data.limit)
}

// Swiping a music card also moves the buttons under the finger. Capture only
// after crossing the touch slop, then suppress the synthetic click on release.
function mediaGestures(strip, app, music, dispatch) {
  let drag, blocked = false, changedAt = -Infinity, suppressUntil = -Infinity
  const hint = strip.querySelector('.d-swipe')
  function settle() {
    drag = null
    strip.classList.remove('dragging')
    property(strip, '--drag', '0px')
    property(strip, '--content-alpha', 1)
    hint.style.opacity = 0
  }
  strip.addEventListener('pointerdown', e => {
    if (!e.isPrimary || e.button !== 0) return
    blocked = false
    const m = music()
    drag = { id:e.pointerId, x:e.clientX, y:e.clientY, drift:0, armed:false,
      track:m?.id ?? m?.title, enabled:!!m && m.canControl !== false }
  })
  strip.addEventListener('pointermove', e => {
    if (drag?.id !== e.pointerId) return
    const dx = e.clientX - drag.x
    drag.drift += Math.abs(e.clientY - drag.y)
    drag.y = e.clientY
    if (!blocked && Math.max(Math.abs(dx), drag.drift) < 8) return
    if (!blocked) strip.setPointerCapture(e.pointerId)
    blocked = true
    if (!drag.enabled) return
    strip.classList.add('dragging')
    const reveal = Math.abs(dx) / 120
    property(strip, '--drag', dx * .6 + 'px')
    property(strip, '--content-alpha', Math.max(.4, 1 - reveal * .4))
    write(hint, dx < 0 ? 'Suivant ›' : '‹ Précédent')
    hint.style.textAlign = dx < 0 ? 'right' : 'left'
    hint.style.opacity = reveal >= 1 ? .95 : reveal * .5
    if (!drag.armed && reveal >= 1) app.haptic()
    drag.armed = reveal >= 1
  })
  strip.addEventListener('pointerup', e => {
    if (drag?.id !== e.pointerId) return
    const dx = e.clientX - drag.x
    const now = performance.now()
    if (blocked) suppressUntil = now + 350
    drag.drift += Math.abs(e.clientY - drag.y)
    const m = music()
    if (drag.armed && Math.abs(dx) >= 120 && drag.drift < Math.abs(dx) / 2 &&
        now - changedAt >= 1000 && m && m.canControl !== false && (m.id ?? m.title) === drag.track) {
      dispatch(dx < 0 ? 'next' : 'previous', true)
      changedAt = now
    }
    settle()
  })
  strip.addEventListener('pointercancel', settle)
  strip.addEventListener('click', e => {
    if ((blocked || performance.now() < suppressUntil) && e.detail) {
      e.stopPropagation()
      e.preventDefault()
    }
  }, true)
  return settle
}

// Stops from DriveScreen and MediaBar, expressed in the layer's own coordinates.
const mapStops = [
  [[0,1],[35,1],[45,.85],[57.5,.55],[70,.3],[80,.15],[92.5,.05],[100,0]],
  [[0,1],[15,1],[25,.6],[33,.35],[42,.18],[52,.08],[65,.02],[100,0]],
]
const wideStops = [
  [[0,1],[52,1],[70,.55],[86,.18],[100,0]],
  [[0,1],[32,1],[52,.45],[72,.12],[100,0]],
]
const backdropStops = [
  [[0,0],[20,0],[30,.5],[42,1],[100,1]],
  [[0,0],[5,0],[18,.5],[33,1],[100,1]],
]
const wideBackdrop = [
  [[0,0],[13,.45],[31,.82],[45,1],[100,1]],
  [[0,0],[7,0],[22.7,.55],[38,.88],[60,1]],
]
function mask(element, stops, t, whole) {
  const values = stops[0].map(([p, a], i) => {
    const [q, b] = stops[1][i]
    return `rgba(0,0,0,${mix(mix(a, b, t), 1, whole).toFixed(3)}) ${mix(p,q,t).toFixed(2)}%`
  })
  const image = `linear-gradient(to ${across.matches ? 'right' : 'bottom'},${values.join(',')})`
  element.style.maskImage = image
  element.style.webkitMaskImage = image
}
function backdropFor(root) {
  const layer = root.querySelector('.d-backdrop')
  const map = root.querySelector('.d-map-frame')
  const cover = layer.querySelector('img')
  const tile = root.querySelector('.d-tile img')
  const video = layer.querySelector('video')
  let current = null, previous, frame, lastTime, playing = false
  let focus = 0, page = 0, mixIn = 0
  video.muted = true
  video.addEventListener('loadeddata', () => layer.classList.add('video-ready'))
  video.addEventListener('error', () => layer.classList.remove('video-ready'))
  for (const img of [tile, cover]) {
    img.onerror = () => { img.hidden = true }
    img.onload = () => { img.hidden = false }
  }
  function playback() {
    const run = !!current?.active && !document.hidden
    if (run === playing) return
    playing = run
    if (run) video.play().catch(() => {
      // Autoplay may be unavailable. Keep the cover until playback succeeds.
      if (video.paused) layer.classList.remove('video-ready')
    })
    else video.pause()
  }
  video.addEventListener('playing', () => layer.classList.add('video-ready'))
  document.addEventListener('visibilitychange', playback)
  function draw(now) {
    frame = null
    if (!current) return
    const dt = clamp((now - lastTime) || 16, 1, 80)
    lastTime = now
    const toward = (from, to, ms) => reduced.matches || Math.abs(from - to) < .002 ? to : mix(from, to, 1 - Math.exp(-dt / ms))
    const { target, full, show, alert } = current
    focus = toward(focus, target, alert ? 60 : 160)
    page = toward(page, full, 70)
    mixIn = toward(mixIn, show, 140)
    const land = across.matches
    if (mixIn === 0) {
      map.style.maskImage = ''
      map.style.webkitMaskImage = ''
    } else {
      mask(map, land ? wideStops : mapStops, focus, 1 - mixIn)
      mask(layer, land ? wideBackdrop : backdropStops, focus, page)
    }
    layer.style.width = land ? mix(62 + focus * 23, 100, page) + '%' : '100%'
    layer.style.opacity = mixIn
    cover.style.opacity = (alert ? .3 : .62) + .3 * focus
    property(layer, '--veil-top', (12 - 8 * focus) + '%')
    property(layer, '--veil-mid', (24 - 12 * focus) + '%')
    property(layer, '--veil-bottom', (58 - 8 * focus) + '%')
    if (focus !== target || page !== full || mixIn !== show) frame = requestAnimationFrame(draw)
  }
  function update(music, settings, movingVideo, alert, focus, full) {
    const art = music?.cover || ''
    const movie = !movingVideo || settings.spotifyCanvas === false || reduced.matches
      ? '' : music?.canvas || ''
    const show = Number(!!(art || movie))
    const target = show && !alert ? clamp(focus || 0) : 0
    const active = !!movie && music.playing
    if (current?.art !== art) {
      for (const el of [cover,tile]) {
        el.hidden = !art
        if (art) el.src = art
        else el.removeAttribute('src')
      }
    }
    if (current?.movie !== movie) {
      playing = false
      layer.classList.remove('video-ready')
      if (movie) video.src = movie
      else if (video.hasAttribute('src')) {
        video.pause()
        video.removeAttribute('src')
        video.load()
      }
    }
    current = { target, full:Number(full), show, alert, art, movie, active }
    playback()
    const signature = [target,full,show,alert,across.matches].join('/')
    if (previous !== signature) {
      previous = signature
      map.classList.toggle('over-music', !!show)
      if (!frame) frame = requestAnimationFrame(draw)
    }
  }
  function clear() {
    update(null, {}, false, false, 0, false)
    cancelAnimationFrame(frame)
    frame = current = previous = null
    page = focus = mixIn = 0
    map.style.maskImage = map.style.webkitMaskImage = ''
    layer.style.opacity = 0
  }
  return {update, clear, pause() { if (current) current.active = false; playback() }}
}

function fitCanvas(canvas, maxScale = 2) {
  const w = canvas.clientWidth, h = canvas.clientHeight
  const d = Math.min(maxScale, canvas.ownerDocument.defaultView.devicePixelRatio || 1)
  if (canvas.width !== Math.round(w*d) || canvas.height !== Math.round(h*d)) {
    canvas.width = Math.round(w*d)
    canvas.height = Math.round(h*d)
  }
  const ctx = canvas.getContext('2d')
  ctx.setTransform(d,0,0,d,0,0)
  return {ctx,w,h}
}
const tau = Math.PI * 2
function dot(ctx,x,y,r,color) {
  ctx.fillStyle = color
  ctx.beginPath()
  ctx.arc(x,y,r,0,tau)
  ctx.fill()
}
function glow(ctx,x,y,r,color) {
  const shade = ctx.createRadialGradient(x,y,0,x,y,r)
  shade.addColorStop(0,color)
  shade.addColorStop(1,'transparent')
  dot(ctx,x,y,r,shade)
}
function line(ctx,x,y,x2,y2,width,color) {
  ctx.strokeStyle = color
  ctx.lineWidth = width
  ctx.beginPath()
  ctx.moveTo(x,y)
  ctx.lineTo(x2,y2)
  ctx.stroke()
}
function seed(i, channel) {
  let n = Math.imul(i,374761393) + Math.imul(channel,668265263)
  n = Math.imul(n ^ (n >>> 13),1274126177)
  return ((n ^ (n >>> 16)) & 0xffffff) / 16777216
}
function drops(ctx,w,h,time,k,share,unit,still) {
  for (let i=0; i<(40 + 90*k)*share; i++) {
    const x = seed(i,24)*w, y = seed(i,25)*h, r = (.8 + seed(i,23)*1.6)*unit
    ctx.globalAlpha = k * (.6 + .4 * Math.sin(time + i))
    dot(ctx,x,y,r,'#dce8ff33')
    dot(ctx,x-r*.35,y-r*.35,r*.35,'#ffffffaa')
  }
  for (let i=0; i<Math.max(6,(16 + 44*k)*share); i++) {
    const cycle = time / (2.4 + seed(i,11)*3.8) + seed(i,12)
    const age = still ? .4 : cycle % 1
    const j = i*7919 + Math.floor(cycle)
    const r = (3 + 8*seed(j,13)*seed(j,14))*unit
    const x = seed(j,15)*w, y0 = seed(j,16)*h
    const slid = !still && r>5*unit && seed(j,17)<.6 ? Math.max(0,age-.2)**2 * 180*unit : 0
    const y = y0 + slid
    ctx.globalAlpha = k * Math.min(1,age*10,(1-age)/.28)
    for (let b=y0; b<y-r; b+=r*1.6) dot(ctx,x,b,r*.21,'#dce8ff55')
    ctx.save()
    ctx.translate(x,y)
    ctx.scale(1,slid ? 1.18 : .92)
    const lens = ctx.createRadialGradient(0,r*.35,0,0,r*.35,r*1.05)
    lens.addColorStop(0,'#ebf3ff44')
    lens.addColorStop(.7,'#a0b4d214')
    lens.addColorStop(1,'#00000048')
    dot(ctx,0,0,r,lens)
    ctx.strokeStyle = '#0000004d'
    ctx.lineWidth = .65
    ctx.stroke()
    ctx.strokeStyle = '#ffffff66'
    ctx.lineWidth = r*.2
    ctx.beginPath()
    ctx.arc(0,0,r*.72,.35,2.79)
    ctx.stroke()
    dot(ctx,-r*.38,-r*.42,r*.17,'#fffffff0')
    dot(ctx,r*.3,r*.38,r*.07,'#ffffff80')
    ctx.restore()
  }
}

export function weatherFor(canvas, signal) {
  const doc = canvas.ownerDocument
  const win = doc.defaultView
  let frame, last, key, look, size, nextFlash, flash = -Infinity, time = 0, fall = 0
  const resize = new win.ResizeObserver(() => { size = null; schedule() })
  resize.observe(canvas)
  function schedule() {
    if (look && !frame && !doc.hidden && !signal?.aborted) frame = win.requestAnimationFrame(draw)
  }
  doc.addEventListener('visibilitychange', schedule, {signal})
  signal?.addEventListener('abort', () => {
    resize.disconnect()
    win.cancelAnimationFrame(frame)
    look = null
  }, {once:true})
  function draw(now) {
    frame = null
    if (!look || doc.hidden) return
    const {kind, k, fast, still, level, alert} = look
    if (!still) schedule()
    if (!still && now-last < (level === 'full' ? 16 : 32)) return
    const dt = Math.min(.08,(now-last)/1000 || 0)
    last = now
    time += dt
    fall += dt * (1 + fast * (kind === 'SNOW' ? 2.8 : .8))
    size ??= fitCanvas(canvas, level === 'full' ? 2 : 1)
    const {ctx,w,h} = size
    if (!w || !h) return
    ctx.clearRect(0,0,w,h)
    ctx.save()
    const unit = Math.min(w,h)/400, share = (still ? .23 : level === 'light' ? .5 : 1) * (doc === document ? 1 : .35)
    const t = still ? 20 : time
    const yTime = still ? 20 : fall
    ctx.lineCap = 'round'
    if (still) {
      ctx.fillStyle = 'rgba(177,201,235,' + .1*k + ')'
      ctx.fillRect(0,0,w,h)
    }
    if (kind === 'FOG') {
      for (let i=0; i<3; i++) {
        ctx.save()
        ctx.translate(w*(.5+.35*Math.sin(t*.05*(1+i)+i*2.1)), h*(.32+.2*i))
        ctx.scale(w*(.9+.2*i),h*.16)
        ctx.globalAlpha = (.12+.08*i)*k*k
        glow(ctx,0,0,1,'white')
        ctx.restore()
      }
    } else if (kind === 'SNOW') {
      for (let i=0; i<Math.max(20,170*k*share); i++) {
        const d = seed(i,1)
        const y = ((seed(i,2)+yTime*(.06+.1*d))%1)*(h+40)-20
        const x = ((seed(i,3)*w+yTime*.04*w*d+Math.sin(t*.7+i)*20*unit)%(w+40))-20
        const r = (1+3.2*d*d)*unit
        ctx.globalAlpha = (.35+.55*d)*k
        if (d>.9) glow(ctx,x,y,(9+10*seed(i,9))*unit,'#ffffff55')
        else if (d>.7) {
          glow(ctx,x,y,r*2.4,'#ffffff66')
          for (let a=0; a<3; a++) {
            const angle = t*(.4+seed(i,6))+a*Math.PI/3
            const dx = Math.cos(angle)*r*1.5, dy = Math.sin(angle)*r*1.5
            line(ctx,x-dx,y-dy,x+dx,y+dy,r*.28,'white')
          }
        } else dot(ctx,x,y,r,'white')
      }
    } else {
      const storm = kind === 'STORM'
      for (let i=0; !still && i<(storm ? 220 : 170)*k*share; i++) {
        const d = seed(i,1), length = (10+44*d*d)*unit
        const lean = .1+.4*fast + (seed(i,8)-.5)*.06
        const y = ((seed(i,2)+yTime*(1.2+1.4*d)*(storm?1.2:1))%1)*(h+length)-length
        const x = seed(i,3)*(w+h*lean)-y*lean
        ctx.globalAlpha = (.1+.42*d)*k
        line(ctx,x,y,x-lean*length,y+length,(.5+1.5*d)*unit,'#d7e6ff')
      }
      drops(ctx,w,h,t,k,share,unit,still)
      if (storm && !alert && !still) {
        if (now >= nextFlash) {
          flash = now
          nextFlash = now + 7000 + Math.random()*11000
        }
        const s = (now-flash)/1000
        if (s < .9) {
          ctx.globalAlpha = .16*k*(Math.exp(-s*9)+.6*Math.exp(-(((s-.18)*22)**2)))
          glow(ctx,w*.4,0,h,'white')
        }
      }
    }
    ctx.restore()
  }
  return (weather, fluid, speed, focus, alert) => {
    const kind = weather?.kind
    const level = fluid?.level
    const still = !fluid?.movingWeather || reduced.matches
    const strength = focus && (fluid?.movingVideo ? weather?.withMusic : weather?.withStill)
    const k = Math.sqrt(clamp(strength || weather?.intensity || 0))
    if (!k || !kind || kind === 'CLEAR') {
      canvas.hidden = true
      win.cancelAnimationFrame(frame)
      look = frame = key = last = null
      return
    }
    canvas.hidden = false
    if (kind !== look?.kind) nextFlash = performance.now() + 2000 + Math.random()*5000
    if (level !== look?.level) size = null
    look = {kind,k,level,still,fast:clamp((speed || 0)/130),alert}
    const next = [kind,k,still].join('/')
    if (!still || key !== next) schedule()
    key = next
  }
}

// Same 2.5° land mask as Globe.kt, six points per character.
const land = "AAAAAAAAAAAAAAAAAGAAAAAAAAAAAAABgAAAAAAAAAAAAAA4AAAAAAAAAAAAAAAwAAAAAAAAAAgAAAABgAAAAAAAAAAEAAAAAOAAAAAAAAAAQGAAAAAHwAAAAAAAAAAAIAAAAAPwAAAAAAAAABwAAAAAAA/AAAB4AAAAOPwAAAAAAA/gAAA+AAAAD/+AAAAAAAD/AAAB8AAAAH/+AAAAAAAB/gAAA/AAAAB//gAAAAAAAH/AAAD+MAAAD//AAAAAAAAH/wAAD/GAAAA//gAAAAAAAB/+AAA/8YAAAA/8AAAAAAAAH/8AAA/+wAAAA/YAAAAAAAAP/+AAA/+IAAAAHIAAAAAAAAH//gAAH/gAAAAARAAAAAAAAA//+AAA/+AAAABoNAAAAAAAAH//8AAD/4AAABgA9QAAAAAAAP//wAAH/wAAAGKHwAAAAAAAAf/8AAAf/wAAAZ0YAAAAAAAAAf/gAAA//wAABz5AAAAAAAAAAf+AAAB//4AADjgAAAAAAAAAA/wAAPv//wAICBAAAAAAAAAAP+AAA////gBgKBgAAAAAAAABHIAAP///2AMBYcAAAAAAAAB4AAAD///+AHA+CAAAAAAAAHgBAAB///3gHB+EAAAAAAAAdgQAAD///fwfH0AAAAAAAADmIAAAf///+H9+AAAAAAAAHwAAAAP//3+P//0AAAAAAAfggAAA////P///gAAAAAAH8IAAAH///f///wAAAAAAH/wAAAP+7////+AAAAAAH/+AAAD8A////8cAAAAAf/8AAALwf////kgAAAAf/+AAAcC////+RAAAAB//wAAHi+////4AAAAD//wAAHfH////kAAAB//+AAH/v////AAAAf/+QAH/////+AAAD//8AB//////AAAH/3wAV/////iAIP/nAATf///4QDH/HAAO////CB//iEAd////8P/8mAP//////+bgP///+f9I4Hn//4BmeAB/4ATHgE8AC/wAYA"
function globePoints() {
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/'
  let bit = 0
  const points = []
  for (let row=0; row<54; row++) {
    const lat = (-56.25+row*2.5)*tau/360
    const n = Math.floor(144*Math.cos(lat))
    for (let i=0; i<n; i++, bit++) {
      if (!(alphabet.indexOf(land[Math.floor(bit/6)]) & (32 >> (bit%6)))) continue
      const lon = ((i+.5)/n-.5)*tau
      points.push([Math.cos(lat)*Math.sin(lon), Math.sin(lat), Math.cos(lat)*Math.cos(lon)])
    }
  }
  return points
}
function earth(ctx, points, x, y, r, spin, tilt) {
  glow(ctx,x,y,r*1.65,'#4da8ffcc')
  const ocean = ctx.createRadialGradient(x-.43*r,y-.43*r,0,x,y,r)
  ocean.addColorStop(0,'#1c5da8')
  ocean.addColorStop(.58,'#0b2b55')
  ocean.addColorStop(1,'#020814')
  dot(ctx,x,y,r,ocean)
  const c = Math.cos(spin), s = Math.sin(spin), u = Math.cos(tilt), v = Math.sin(tilt)
  const d = Math.max(.6,r*.014)
  for (let i=0; i<points.length; i++) {
    const [a,b,f] = points[i]
    const z = f*c-a*s
    const depth = z*u + b*v
    if (depth <= 0) continue
    const dx = a*c + f*s, dy = b*u-z*v
    const brightness = -.55*dx+.55*dy+.63*depth
    const color = brightness > .55 ? '#f2f8fff8' : brightness > .05 ? '#d2eaff9e' : i%5 ? '#d2eaff38' : '#ffb35cd9'
    dot(ctx,x+dx*r,y-dy*r,d,color)
  }
}
function satellites(ctx,t,x,y,r,count,alpha) {
  ctx.save()
  ctx.globalAlpha = alpha
  for (let i=0; i<9; i++) {
    const orbit = i%3, angle = i*2.4+t*[.55,.4,.3][orbit], node = [-.35,.3,.12][orbit]
    const radius = r*[1.42,1.7,1.98][orbit]
    const sx = Math.cos(angle)*radius, sy = Math.sin(angle)*radius*[.3,.5,.2][orbit]
    if (Math.sin(angle)<0 && Math.hypot(sx,sy)<r) continue
    const dx = x+sx*Math.cos(node)-sy*Math.sin(node)
    const dy = y+sx*Math.sin(node)+sy*Math.cos(node)
    if (i<count) {
      ctx.strokeStyle = '#5aa2ffd0'
      ctx.lineWidth = 1.1
      ctx.beginPath()
      ctx.moveTo(dx,dy)
      ctx.quadraticCurveTo((dx+x)/2,(dy+y)/2-r*.3,x,y)
      ctx.stroke()
      glow(ctx,dx,dy,14,'#3d8bff')
    }
    ctx.save()
    ctx.translate(dx,dy)
    ctx.rotate(node+.3*Math.sin(angle))
    const scale = clamp(r/100,.48,1.2)
    ctx.scale(scale,scale)
    line(ctx,-13,0,13,0,2,'#9cc2f0')
    for (const edge of [-14,5]) {
      ctx.fillStyle = '#1b4e8f'
      ctx.fillRect(edge,-3,9,6)
      ctx.strokeStyle = '#9cc2f0'
      ctx.lineWidth = .75
      ctx.strokeRect(edge,-3,9,6)
    }
    ctx.fillStyle = '#e6f0ff'
    ctx.fillRect(-3.5,-5,7,10)
    ctx.restore()
  }
  if (count) {
    glow(ctx,x,y,r*.2,'#4da8ff')
    dot(ctx,x,y,2.4,'white')
  }
  ctx.restore()
}

function flightFor(root,app) {
  const timing = app.timing
  const canvas = root.querySelector('.d-flight canvas')
  const caption = root.querySelector('.d-caption')
  const lamps = caption.querySelectorAll('i')
  let frame, points, active = false, landed = false
  function cancel() {
    cancelAnimationFrame(frame)
    if (active && (!landed || root.classList.contains('returning'))) app.warp('cancel')
    active = landed = false
    root.classList.remove('flying','diving','landing','returning')
  }
  function start(readState, demo, returning, done) {
    cancelAnimationFrame(frame)
    active = true
    points ??= globePoints()
    // AudioContext starts ahead of the speaker. Use the first audible frame for both timelines.
    const begin = app.warp(returning ? 'home' : 'engage') ?? performance.now()
    property(root,'--flight-lag',Math.max(0,begin-performance.now())+'ms')
    const className = returning ? 'returning' : 'flying'
    root.classList.add(className)
    let last = begin, locked, found, ready, speed = 0, spin = -1.74, tilt = .35, label = ''
    let angular = .32, tilting = 0, heard = 0
    function step(now) {
      const ms = now - begin
      if (returning && ms >= timing.home) {
        root.classList.remove(className)
        active = landed = false
        done()
        return
      }
      frame = requestAnimationFrame(step)
      if (now-last < 16) return
      const dt = Math.min(.05,(now-last)/1000)
      last = now
      const s = readState()
      if (s.hasFix) found ??= now
      else if (!locked) found = ready = undefined
      if (s.hasFix && (s.speed != null || now-found >= 15000 || demo)) ready ??= now
      const waiting = ready != null && !demo && !s.roadsReady && now-ready<20000
      if (!returning && !demo && !locked && s.fixLevel > heard) {
        heard = s.fixLevel
        app.warp(heard)
      }
      if (!returning && !locked && ready != null && !waiting && ms>=2000) {
        locked = app.warp('lock') ?? now
      }
      const elapsed = locked ? Math.max(0,now-locked) : 0
      const dive = clamp((elapsed-timing.hold)/timing.dive)
      if (!returning && elapsed >= timing.hold) root.classList.add('diving')
      if (!returning && elapsed >= timing.impact && !landed) {
        landed = true
        root.classList.add('landing')
        done()
      }
      if (!returning && (elapsed >= timing.impact+500 || app.level !== 'full' || reduced.matches)) {
        cancelAnimationFrame(frame)
        if (!landed) { app.warp('cancel'); done(); active = false }
        landed = true
        root.classList.remove(className,'diving','landing')
        return
      }
      const count = locked ? 4 : demo ? Math.min(4,Math.floor(ms/650)) : heard
      const missing = !demo && ready == null && (s.lost || ms>60000 && !s.hasFix)
      if (!returning) {
        const status = waiting ? 'Chargement des routes…' : missing ? (s.outage || 'GPS introuvable')
          : count>=4 ? 'Position verrouillée' : count ? (demo ? 'Triangulation' : 'Précision GPS') + ' · ' + count + ' sur 4' : 'Contact des satellites…'
        if (status !== label) {
          label = status
          write(caption.querySelector('strong'), status)
          write(caption.querySelector('span'), demo ? 'Trajet simulé · démo' : missing ? "Pas d'alerte tant que la position manque" : '')
          move(caption.querySelector('strong'), [{translate:'0 60%',opacity:0},{translate:'0 0',opacity:1}],240)
          caption.classList.toggle('locked', !waiting && count>=4)
        }
        lamps.forEach((lamp,i) => lamp.classList.toggle('lit', i<count))
      }
      const {ctx,w,h} = fitCanvas(canvas)
      if (!w || !h) return
      const t = ms/1000, x = w/2, y = h*.42, unit = Math.min(w,h)
      const home = clamp(ms/timing.recede), rush = clamp(dive/timing.landing)
      ctx.clearRect(0,0,w,h)
      ctx.save()
      const power = returning ? (1-home)**2 : Math.min(t/5,1) + count*.16 + rush*5
      speed += dt * (.06+power*.33)*(returning ? -1 : 1)
      ctx.globalAlpha = returning ? 1-clamp(ms/timing.home) : clamp(ms/1200)
      for (let i=0; i<310; i++) {
        const angle = seed(i,3)*tau, z = (seed(i,8)+speed+2)%1
        const reach = unit*.16 + Math.hypot(w,h)*z**3
        const end = reach*(1+.02+.18*power)
        const dx = Math.cos(angle), dy = Math.sin(angle)
        line(ctx,x+reach*dx,y+reach*dy,x+end*dx,y+end*dy,.4+z*2,i%3 ? '#d2eaffaa' : '#6daeff88')
      }
      const lon = -(s.lon ?? 2.5)*tau/360, lat = (s.lat ?? 46.5)*tau/360
      if (returning) {
        spin = lon+t*.32
        tilt = lat
      } else {
        const strength = locked ? 10 : 3
        const delta = Math.atan2(Math.sin(lon-spin),Math.cos(lon-spin))
        angular += (found ? strength*strength*delta-2*strength*angular : 2*(.32-angular))*dt
        tilting += (strength*strength*(lat-tilt)-2*strength*tilting)*dt
        spin += angular*dt
        tilt += tilting*dt
      }
      const radius = unit*.15*(returning ? .05+3.1*(1-home)**3 : 1+Math.pow(rush,5)*Math.hypot(w,h)/unit*4)
      const cx = x+(returning ? w*.29*home : 0), cy = y-(returning ? h*.27*home**2 : 0)
      ctx.globalAlpha = returning ? 1-clamp((ms-650)/550) : clamp(ms/600)*(1-clamp((dive-timing.landing)/(1-timing.landing)))
      earth(ctx,points,cx,cy,radius,spin,tilt)
      if (!returning && dive<.2) satellites(ctx,t,x,y,radius,count,ctx.globalAlpha*(1-dive*5))
      if (locked && elapsed < 400) {
        ctx.strokeStyle = '#8bcaff'
        ctx.beginPath()
        ctx.arc(x,y,radius*elapsed/350,0,tau)
        ctx.stroke()
      }
      if (locked) {
        ctx.globalAlpha = Math.exp(-(((dive-timing.landing)/.09)**2))
        ctx.fillStyle = '#e3f2ff'
        ctx.fillRect(0,0,w,h)
      }
      ctx.restore()
    }
    frame = requestAnimationFrame(step)
  }
  return {
    cancel, start,
    home(readState, done) {
      if (!active || !landed || reduced.matches || app.level !== 'full') return false
      root.classList.remove('flying','landing','diving')
      start(readState, false, true, done)
      return true
    },
  }
}

export function createDrive(root, app) {
  root.hidden = true
  root.innerHTML = screen
  const get = selector => root.querySelector(selector)
  const map = get('.d-map')
  const weather = weatherFor(get('.d-weather'))
  const backdrop = backdropFor(root)
  const flight = flightFor(root,app)
  const clock = new Intl.DateTimeFormat('fr-FR',{hour:'2-digit',minute:'2-digit'})
  const speedLabel = get('.d-reading b')
  const gauge = get('.d-gauge')
  const panel = get('.d-panel')
  const strip = get('.d-strip')
  const scene = get('.d-scene')
  const actions = get('.d-actions')
  const beam = get('.d-wave')
  let running = false, demo, practice, live, page, settled, suspended, state = {}
  let closeTimer, settleTimer, rollFrame, target, shown, lastClock, lastPosition, positionTime
  let lastPass, track, progressTimer, wasPlaying
  const settleSwipe = mediaGestures(strip, app, () => state.music, musicAction)
  function musicAction(action, swipe = false) {
    const m = state.music
    if (action !== 'open' && (!m || (action === 'like' ? m.liked == null : m.canControl === false))) return
    if (action === 'toggle') action = m.playing ? 'pause' : 'play'
    const result = app.music(action)
    if (result === false || action === 'open' || swipe) app.haptic()
    else app.sound(action === 'like' ? (m.liked ? 'unlike' : 'like') : ['pause','play'].includes(action) ? action : 'tap')
  }
  let pressedRadar, icons
  root.addEventListener('pointerdown', event => {
    if (!running) return
    pressedRadar = event.target.closest('.d-ignore') ? state.island?.id : null
    root.classList.remove('resting')
    app.touch()
  }, {capture:true, passive:true})
  root.addEventListener('click', event => {
    if (!running) return
    const action = event.target.closest('[data-action]')?.dataset.action
    if (!action) {
      if (event.target.closest('.d-nav')) app.haptic()
      else if (strip.contains(event.target)) musicAction('open')
      return
    }
    switch (action) {
      case 'stop':
        if (practice) app.haptic()
        app.stop()
        break
      case 'suspend':
        suspended = true
        app.haptic()
        app.pause()
        break
      case 'ignore':
        if (state.island?.id && (!event.detail || pressedRadar === state.island.id)) {
          app.ignore(state.island.id)
          app.sound('tap')
        }
        break
      case 'undo':
        if (state.island?.state === 'IGNORED') { app.undo(); app.sound('tap') }
        break
      case 'pip':
        if (!practice && app.canPip) { app.pip(); app.haptic() }
        break
      case 'page':
      case 'back':
        if (!state.music) return musicAction('open')
        if (state.scene === 'ALERT') {
          navigator.vibrate?.([18,60,18])
          return
        }
        app.haptic()
        page = action === 'page' && !page
        render(state)
        break
      default: musicAction(action)
    }
  })
  function renderSpeed(s) {
    const speed = s.lost ? null : s.speed
    property(root,'--speed',s.speedColor || 'var(--ink)')
    const fill = get('.d-fill')
    fill.style.strokeDashoffset = 1 - (speed == null ? 0 : clamp(s.fill || 0))
    fill.style.opacity = speed == null || !(s.fill > .002) ? 0 : 1
    const tick = get('.d-tick')
    tick.style.transform = 'rotate(' + (135+270*clamp(s.tick || 0)) + 'deg)'
    tick.style.opacity = s.tick == null ? 0 : 1
    tick.style.stroke = s.limit && speed>s.limit ? 'var(--ink)' : '#ff453a'
    write(get('.d-street'),s.roadName)
    write(get('.d-ahead'),s.limitAhead)
    write(get('.d-capsule > b'),speed ?? '--')
    for (const el of root.querySelectorAll('.d-gauge .d-limit,.d-capsule .d-limit')) {
      showLimit(el,s.limit,s.guessed,s.rainLowered,s.snow)
    }
    gauge.classList.toggle('searching', speed == null)
    if (target === speed) return
    target = speed
    cancelAnimationFrame(rollFrame)
    if (speed == null || reduced.matches || !live) {
      shown = speed
      write(speedLabel,speed ?? '--')
      return
    }
    const start = performance.now(), from = shown || 0
    function roll(now) {
      const t = clamp((now-start)/250)
      shown = mix(from,speed,1-(1-t)**3)
      write(speedLabel,Math.round(shown))
      if (t<1) rollFrame = requestAnimationFrame(roll)
    }
    rollFrame = requestAnimationFrame(roll)
  }
  function status(s) {
    const now = Date.now()
    const minute = Math.floor(now/60000)
    if (minute !== lastClock) {
      lastClock = minute
      for (const el of root.querySelectorAll('time')) write(el,clock.format(now))
    }
    for (const b of root.querySelectorAll('.d-battery')) {
      b.hidden = !s.battery
      if (!s.battery) continue
      const {level,charging} = s.battery
      write(b.firstElementChild,Math.round(level)+' %')
      property(b,'--power',clamp(level/100))
      property(b,'--charge',charging ? '#30d158' : level<=20 ? '#ff453a' : 'var(--ink)')
    }
    const chips = s.chips?.slice() ?? [demo ? 'Démo · trajet simulé' : 'Recherche du GPS…']
    if (!demo && s.hasFix && s.roadsReady === false && !chips.some(c => c.includes('routes'))) chips.push(s.roadError || 'Chargement des routes…')
    if (s.notice) chips.push(s.notice)
    updateChips(get('.d-corner .d-chips'), chips.map(label => [label,
      label.startsWith('Démo') ? '#0a84ff' : label.startsWith('Chargement') ? '#8e8e93' :
      label.startsWith('GPS ±') ? '#30d158' : '#ff9f0a']))
  }
  function renderPractice(s) {
    const chips = [[demo ? 'Entraînement au permis · trajet simulé' : 'Entraînement au permis · Zenith en silence','#30b0c7']]
    if (!demo && s.outage) chips.push([s.outage,'#ff9f0a'])
    if (!demo && s.roadsReady === false) chips.push([s.roadError || 'Chargement des routes…','#8e8e93'])
    if (s.notice) chips.push([s.notice,'',0])
    if (s.practiceCue && s.practicePulses) {
      const pulses = s.practicePulses
      chips.push([s.practiceCue,['','#0a84ff','#ff9f0a','#ff6961'][pulses],pulses,true])
    }
    if (s.noJunctions) chips.push(["Les carrefours de cette zone ne sont pas encore dans les données de Zenith : pour l'instant, seuls les dangers, les radars et la vitesse font vibrer.",'',0])
    if (!navigator.vibrate) chips.push(["Ce navigateur ne permet pas de vibrer. Les indications restent visibles à l’écran.",'',0])
    if (!demo) chips.push(["Le navigateur ne peut pas couper le son du téléphone. Active le mode silencieux et « Ne pas déranger ».",'',0])
    updateChips(get('.d-practice .d-chips'),chips)
  }
  function progress() {
    const m = state.music
    if (!m?.durationMs || m.positionMs == null) return
    const elapsed = m.playing ? performance.now()-positionTime : 0
    property(root,'--played',clamp((lastPosition + elapsed)/m.durationMs))
  }
  function followProgress() {
    const visible = across.matches ? page : strip.dataset.form !== 'MINI'
    const m = state.music
    if (running && live && !document.hidden && visible && m?.playing && m.durationMs > 0 && m.positionMs != null) {
      progressTimer ??= setInterval(progress,250)
    } else {
      clearInterval(progressTimer)
      progressTimer = null
    }
  }
  document.addEventListener('visibilitychange',followProgress)
  function renderPlayer(m,form) {
    const active = m?.canControl !== false
    const playing = !!m?.playing
    const liked = !!m?.liked
    const next = m ? form : form === 'BIG' ? 'PROMPT' : 'COMPACT'
    if (strip.dataset.form !== next) {
      strip.dataset.form = next
      move(strip.querySelector(m ? '.d-player' : '.d-prompt'), [{opacity:0},{opacity:1}],240)
    }
    root.classList.toggle('no-player',!m && !app.spotify?.connected)
    root.classList.toggle('has-music',!!m)
    root.classList.toggle('playing',playing)
    get('.d-tile').setAttribute('aria-label',m ? 'Musique : '+m.title : 'Ouvrir l’appli de musique')
    followProgress()
    if (!m) {
      track = positionTime = undefined
      return
    }
    const sameTrack = track === (m.id ?? m.title)
    track = m.id ?? m.title
    for (const btn of root.querySelectorAll('[data-action="previous"],[data-action="next"],[data-action="toggle"]')) {
      btn.disabled = !active
    }
    for (const heart of root.querySelectorAll('.d-heart')) {
      heart.hidden = m.liked == null
      heart.setAttribute('aria-label', liked ? 'Retirer des titres likés' : 'Ajouter aux titres likés')
      if (sameTrack && heart.classList.contains('liked') !== liked) {
        move(heart.querySelector('svg'),[{scale:liked ? 1.35 : .75},{scale:1}],380,'cubic-bezier(.15,1.7,.35,1)')
      }
      heart.classList.toggle('liked',liked)
      heart.setAttribute('aria-pressed',String(liked))
    }
    for (const btn of root.querySelectorAll('.d-playback')) btn.setAttribute('aria-label',playing ? 'Pause' : 'Lecture')
    for (const el of root.querySelectorAll('.d-title')) {
      const mini = form === 'MINI' && strip.contains(el)
      write(el.firstElementChild,mini && m.artist ? m.title + ' · ' + m.artist : m.title)
      write(el.lastElementChild,m.artist)
    }
    if (!sameTrack || lastPosition !== m.positionMs || playing !== wasPlaying || positionTime == null) {
      lastPosition = m.positionMs
      wasPlaying = playing
      positionTime = performance.now()
    }
    progress()
    root.classList.toggle('duration',m.durationMs>0 && m.positionMs != null)
  }
  function render(s) {
    if (!running) return
    state = s
    if (practice) return renderPractice(s)
    const land = across.matches, alert = s.scene === 'ALERT'
    const layout = s.layout || {}, level = app.level || 'full'
    const music = s.music
    if (!land || !music || alert) page = false
    const ring = land ? (layout.ringAcross || 140) : (layout.ring || 164)*clamp(innerWidth/390,.85,1.35)
    property(root,'--diameter',ring+'px')
    property(root,'--inset',(layout.dashboardInset ?? 72)+'px')
    property(root,'--ring-room',(layout.roomAcross || .56)*100+'%')
    property(root,'--map-room',(layout.mapRoomAcross || innerWidth*.4)+'px')
    property(root,'--tile',(layout.dockTile || 44)+'px')
    property(root,'--suspend',(layout.suspendWidth || 56)+'px')
    property(root,'--shortcut',(layout.shortcutWidth || 92)+'px')
    actions.classList.toggle('icons',layout.shortcutWidth < 92)
    root.dataset.level = level
    root.classList.toggle('compact',layout.fullActions === false)
    root.classList.toggle('alerting',alert)
    root.classList.toggle('night',!!s.night)
    root.classList.toggle('resting',!!s.rest && !page && !alert && !(music?.canvas && music.playing && app.fluid.movingVideo))
    root.classList.toggle('on-page',page)
    actions.querySelectorAll('a').forEach(el => { el.inert = layout.fullActions === false })
    get('.d-shortcuts').inert = layout.fullActions === false
    get('.d-tile').setAttribute('aria-expanded',String(page))
    get('.d-page').inert = !page
    for (const el of root.querySelectorAll('button.d-pip')) el.hidden = !app.canPip
    status(s)
    updateIsland(panel,s)
    // A note or a second camera can own the island when passing the first one.
    if (s.passedAt != null && s.passedAt !== lastPass) {
      lastPass = s.passedAt
      beam.style.color = s.passedFlash ? '#ff3b30' : '#30d158'
      move(beam, [{transform:'translateY(-95%)',opacity:1}, {opacity:.75,offset:.5},
        {transform:'translateY(223%)',opacity:0}],1200,'cubic-bezier(0,0,.2,1)')
    }
    renderSpeed(s)
    renderPlayer(music,layout.player || 'SLIM')
    const focus = app.fluid.movingVideo ? s.musicFocus : s.stillFocus
    if (settled) backdrop.update(music,app.settings,app.fluid.movingVideo,alert,focus,page)
    const showWeather = live && !page && app.settings.weatherFx !== false
    weather(showWeather ? s.weather : null,app.fluid,s.speed,music ? focus || 0 : 0,alert)
  }
  function camera() {
    const top = parseFloat(getComputedStyle(panel).paddingTop)
    // Safari can lay out the page below the status bar (zero inset) or behind it.
    root.classList.toggle('system-bar',top>0 || /iPhone|iPad|iPod/.test(navigator.userAgent) ||
      (navigator.platform==='MacIntel' && navigator.maxTouchPoints>1))
    root.classList.toggle('camera',!across.matches && innerWidth<640 && top>=54)
  }
  function show(options = {}) {
    clearTimeout(closeTimer)
    clearTimeout(settleTimer)
    flight.cancel()
    root.classList.remove('leaving','on-page','resting','compact','alerting','has-music','night')
    root.classList.toggle('practice',!!options.practice)
    root.hidden = false
    root.inert = false
    camera()
    demo = !!options.demo
    practice = !!options.practice
    running = true
    suspended = settled = page = false
    state = {}
    lastPass = lastPosition = positionTime = track = target = shown = undefined
    beam.getAnimations().forEach(animation => animation.cancel())
    write(speedLabel,'--')
    backdrop.clear()
    get('.d-scroll').scrollTop = 0
    live = practice || !app.settings.flight || app.level !== 'full' || reduced.matches
    scene.inert = !live
    render(state)
    if (live) move(scene,[{opacity:0,scale:.92},{opacity:1,scale:1}],240)
    else flight.start(() => state,demo,false,() => {
      live = true
      scene.inert = false
      render(state)
    })
    settleTimer = setTimeout(() => {
      settled = true
      if (!practice && window.isSecureContext) icons ??= navigationIcons(root)
      render(state)
    },600)
  }
  function hide() {
    if (!running) return
    running = false
    followProgress()
    root.inert = true
    clearTimeout(settleTimer)
    cancelAnimationFrame(rollFrame)
    weather(null)
    backdrop.pause()
    settleSwipe()
    function finish() {
      root.hidden = true
      backdrop.clear()
      state = {}
    }
    if (!suspended && flight.home(() => state,finish)) return
    flight.cancel()
    root.classList.add('leaving')
    closeTimer = setTimeout(finish,150)
  }
  window.addEventListener('resize',() => { if (running) { camera(); render(state) } })
  return {show,render,hide,map}
}
