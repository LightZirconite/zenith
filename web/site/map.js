// Port of SimpleMap, MapMarks and DriveMap. Geometry is prepared in WebMap by the driving worker.
const blue = '#0A84FF', orange = '#FF9F0A'
const light = () => document.documentElement.dataset.theme === 'light'
const radians = Math.PI / 180
const clamp = (x, low, high) => Math.min(high, Math.max(low, x))
const lookMs = 5000, returnMs = 900

function path(pieces) {
  if (!pieces?.length) return null
  const p = new Path2D()
  for (let i = 0; i < pieces.length; i += 4) {
    if (!i || pieces[i] !== pieces[i - 2] || pieces[i + 1] !== pieces[i - 1]) p.moveTo(pieces[i], pieces[i + 1])
    p.lineTo(pieces[i + 2], pieces[i + 3])
  }
  return p
}

function roads(ctx, frame) {
  const {range, local} = frame
  const width = frame.width * (1 + 2 * local.margin), height = frame.height * (1 + 2 * local.margin)
  ctx.translate(-frame.width * local.margin, -frame.height * local.margin)
  const day = light(), bg = day ? '#F2F2F7' : '#000000'
  const unit = Math.min(frame.width / 100, frame.height / 100, 4.2) * clamp(Math.sqrt(400 / range), .6, 1.15)
  function stroke(p, color, size, alpha = 1) {
    if (!p) return
    ctx.strokeStyle = color
    ctx.globalAlpha = alpha
    ctx.lineWidth = size
    ctx.stroke(p)
    ctx.globalAlpha = 1
  }
  function melt(end, start) {
    if (!(start > 0)) return
    const shade = ctx.createLinearGradient(0, end, 0, start)
    shade.addColorStop(0, bg)
    shade.addColorStop(1, bg + '00')
    ctx.fillStyle = shade
    ctx.fillRect(0, 0, width, start)
  }
  ctx.fillStyle = bg
  ctx.fillRect(0, 0, width, height)
  ctx.lineJoin = ctx.lineCap = 'round'
  stroke(path(local.minor), day ? '#D7D7DE' : '#24242A', .8 * unit)
  melt(local.minorEnd, local.minorStart)
  const major = path(local.major), motorway = path(local.motorway)
  if (day) {
    stroke(major, '#CDCDD5', 2.1 * unit)
    stroke(motorway, '#C2C2CC', 2.7 * unit)
  }
  stroke(major, day ? '#fff' : '#34343C', 1.3 * unit)
  stroke(motorway, day ? '#fff' : '#45454F', 1.9 * unit)
  melt(local.majorEnd, local.majorStart)

  stroke(path(local.patrols), orange, 7, .38)
  ctx.setLineDash([8, 6])
  stroke(path(local.controls), orange, 4, .55)
  ctx.setLineDash([])
  const ahead = path(local.ahead)
  stroke(ahead, blue, 18, .09)
  stroke(ahead, blue, 11, .1)
  stroke(ahead, blue, 5, .85)
}

function disc(ctx, x, y, radius, color) {
  ctx.fillStyle = color
  ctx.beginPath()
  ctx.arc(x, y, radius, 0, Math.PI * 2)
  ctx.fill()
}

function pinImage({active, limit, color}, ratio) {
  const canvas = document.createElement('canvas')
  const k = ratio * (active ? 1.3 : 1)
  canvas.width = Math.ceil(34 * k)
  canvas.height = Math.ceil(46 * k)
  const ctx = canvas.getContext('2d')
  ctx.scale(k, k)
  ctx.shadowColor = '#0004'
  ctx.shadowOffsetY = k
  ctx.shadowBlur = 2 * k
  ctx.fillStyle = color
  ctx.fill(new Path2D('M11.54 25.1 L17 44 L22.46 25.1 Z'))
  ctx.shadowColor = '#0006'
  ctx.shadowBlur = 3 * k
  disc(ctx, 17, 16, 13, color)
  ctx.shadowColor = 'transparent'
  disc(ctx, 17, 16, 9.88, 'white')
  if (limit != null) {
    ctx.fillStyle = '#000'
    ctx.font = 'bold ' + (limit >= 100 ? 10.14 : 12.35) + 'px system-ui, sans-serif'
    ctx.textAlign = 'center'
    const {actualBoundingBoxAscent: top, actualBoundingBoxDescent: bottom} = ctx.measureText(limit)
    ctx.fillText(limit, 17, 16 + (Number.isFinite(top) ? (top - bottom) / 2 : 4), 19)
  } else {
    ctx.fillStyle = color
    ctx.fill(new Path2D('M12 12 H22 Q23.5 12 23.5 13.5 V19 Q23.5 20.5 22 20.5 H12 Q10.5 20.5 10.5 19 V13.5 Q10.5 12 12 12 Z'))
    ctx.fillRect(14.66, 10.28, 4.68, 2.08)
    disc(ctx, 17, 16.26, 2.47, 'white')
  }
  return canvas
}

// A single, upright pin per radar. Only the halo and the car lie flat on the ground.
const arrow = new Path2D('M0 -15.2 L12.8 14.4 L0 7.2 L-12.8 14.4 Z')
function marks(ctx, frame, ratio, pins, compass, map, view) {
  function locate(p, x, y) {
    return map ? map.project([p.lon, p.lat]) : {x:x * view.zoom + view.x, y:y * view.zoom + view.y}
  }
  const squash = map ? Math.cos(map.getPitch() * radians) : frame.squash
  function glow(x, y, radius, color, alpha) {
    ctx.save()
    ctx.translate(x, y)
    ctx.scale(1, squash)
    const halo = ctx.createRadialGradient(0, 0, 0, 0, 0, radius)
    halo.addColorStop(0, color + alpha)
    halo.addColorStop(1, color + '00')
    disc(ctx, 0, 0, radius, halo)
    ctx.restore()
  }
  for (const pin of frame.pins) {
    if (!map && pin.x == null) continue
    const {x, y} = locate(pin, pin.x, pin.y)
    if (x < -45 || x > frame.width + 45 || y < 0 || y > frame.height + 60) continue
    const key = pin.color + '/' + pin.limit + '/' + pin.active
    if (!pins.has(key)) pins.set(key, pinImage(pin, ratio))
    const image = pins.get(key)
    const w = image.width / ratio, h = image.height / ratio
    glow(x, y, 14, pin.color, '80')
    ctx.drawImage(image, x - w / 2, y - h, w, h)
  }
  const {x, y} = locate(frame, frame.width * frame.x, frame.height * frame.y)
  if (compass?.opacity > 0 && frame.dot) {
    ctx.save()
    ctx.translate(x, y)
    ctx.scale(1, squash)
    ctx.rotate((compass.degrees - (map ? map.getBearing() : frame.bearing)) * radians)
    ctx.globalAlpha = compass.opacity * frame.dot
    const beam = ctx.createRadialGradient(0, 0, 0, 0, 0, 60)
    beam.addColorStop(0, blue + '99')
    beam.addColorStop(.45, blue + '55')
    beam.addColorStop(1, blue + '00')
    ctx.fillStyle = beam
    ctx.beginPath()
    ctx.moveTo(0, 0)
    ctx.arc(0, 0, 60, -120 * radians, -60 * radians)
    ctx.fill()
    ctx.restore()
  }
  glow(x, y, 22, blue, '66')
  ctx.save()
  ctx.translate(x, y)
  ctx.scale(1, squash)
  if (map) ctx.rotate((frame.bearing - map.getBearing()) * radians)
  if (frame.dot > 0) {
    ctx.globalAlpha = frame.dot
    ctx.shadowColor = '#0008'
    ctx.shadowBlur = 3.12 * ratio
    disc(ctx, 0, 0, 9.36, 'white')
    ctx.shadowBlur = 0
    disc(ctx, 0, 0, 7.02, blue)
  }
  if (frame.arrow > 0) {
    ctx.globalAlpha = frame.arrow
    ctx.shadowColor = blue + 'AA'
    ctx.shadowBlur = 3.2 * ratio
    ctx.fillStyle = blue
    ctx.fill(arrow)
    ctx.shadowBlur = 0
    ctx.strokeStyle = 'white'
    ctx.lineJoin = 'round'
    ctx.lineWidth = 2.8
    ctx.stroke(arrow)
  }
  ctx.restore()
}

// On the local map explore the sketch already in memory. Keep every edge inside its bounds.
function localGestures(canvas, redraw, recenter) {
  const fingers = new Map()
  const view = {x:0, y:0, zoom:1}
  let start, moved, timer, animation
  const away = () => view.zoom !== 1 || view.x !== 0 || view.y !== 0
  function focus() {
    const [a, b = a] = fingers.values()
    return {x:(a.x + b.x) / 2, y:(a.y + b.y) / 2, span:Math.hypot(a.x - b.x, a.y - b.y)}
  }
  function stop() {
    clearTimeout(timer)
    cancelAnimationFrame(animation)
  }
  function reset() {
    stop()
    fingers.clear()
    Object.assign(view, {x:0, y:0, zoom:1})
  }
  function back() {
    if (fingers.size) return
    const {x, y, zoom} = view
    const at = performance.now()
    function step(now) {
      const t = clamp((now - at) / returnMs, 0, 1)
      const k = 1 - t * t * (3 - 2 * t)
      view.x = x * k
      view.y = y * k
      view.zoom = 1 + (zoom - 1) * k
      redraw()
      if (t < 1) animation = requestAnimationFrame(step)
    }
    animation = requestAnimationFrame(step)
  }
  function move(a, b, scale) {
    stop()
    const margin = view.margin
    if (!margin) return
    const next = clamp(view.zoom * scale, 1 / (1 + 2 * margin), 4)
    function axis(from, to, previous, size) {
      return clamp(to - (from - previous) * next / view.zoom,
        size * (1 - (1 + margin) * next), size * margin * next)
    }
    view.x = axis(a.x, b.x, view.x, canvas.clientWidth)
    view.y = axis(a.y, b.y, view.y, canvas.clientHeight)
    view.zoom = next
    redraw()
  }
  function point(e) {
    const box = canvas.parentElement.getBoundingClientRect()
    return {x:e.clientX - box.left, y:e.clientY - box.top}
  }
  canvas.addEventListener('pointerdown', e => {
    if (e.button !== 0 || fingers.size >= 2) return
    stop()
    canvas.setPointerCapture(e.pointerId)
    fingers.set(e.pointerId, point(e))
    start = focus()
    moved = fingers.size > 1
  })
  canvas.addEventListener('pointermove', e => {
    if (!fingers.has(e.pointerId)) return
    fingers.set(e.pointerId, point(e))
    const end = focus()
    if (!moved && Math.hypot(end.x - start.x, end.y - start.y) < 5) return
    moved = true
    move(start, end, start.span ? end.span / start.span : 1)
    start = end
  })
  function end(e) {
    if (!fingers.delete(e.pointerId)) return
    if (fingers.size) start = focus()
    else if (away()) {
      if (!moved && e.type === 'pointerup') { back(); recenter() }
      else timer = setTimeout(back, lookMs)
    }
  }
  canvas.addEventListener('pointerup', end)
  canvas.addEventListener('lostpointercapture', end)
  canvas.addEventListener('wheel', e => {
    if (fingers.size) return
    e.preventDefault()
    const p = point(e)
    move(p, p, Math.exp(-e.deltaY * .002))
    timer = setTimeout(back, lookMs)
  }, {passive:false})
  return {busy:() => fingers.size || away(), view, reset}
}

const nightColors = {
  background:'#000000', water:'#0B1220', building:'#0E0E11', highway_minor:'#24242A',
  highway_major_casing:'#1A1A1F', highway_major_inner:'#34343C', highway_major_subtle:'#34343C',
  highway_motorway_casing:'#1E1E24', highway_motorway_inner:'#45454F', highway_motorway_subtle:'#45454F'
}
const dayColors = {
  background:'#F2F2F7', park:'#E3EDE0', water:'#BCD3EA', landuse_residential:'#ECECF0', building:'#E2E2E8',
  highway_minor:'#D7D7DE', highway_major_casing:'#CDCDD5', highway_major_inner:'#FFFFFF',
  highway_major_subtle:'#DADAE0', highway_motorway_casing:'#C2C2CC', highway_motorway_inner:'#FFFFFF',
  highway_motorway_subtle:'#D2D2DA'
}

function lines(data) {
  return data.length ? {type:'MultiLineString', coordinates:data} : {type:'FeatureCollection', features:[]}
}

// Add the local lines above the base style. No itinerary or location goes into a style URL.
function restyle(style, full, traces) {
  const colors = light() ? dayColors : nightColors
  style.layers = style.layers.filter(layer =>
    !/^(boundary|place_country|place_state|label_country|label_state)/.test(layer.id) &&
    (full || !layer.id.startsWith('building')))
  for (const layer of style.layers) {
    if (Object.hasOwn(colors, layer.id)) {
      layer.paint = {...layer.paint, [layer.type + '-color']:colors[layer.id]}
    }
  }
  for (const name in traces) style.sources['zenith-' + name] = {type:'geojson', data:lines(traces[name])}
  function line(name, source, color, width, opacity, extra) {
    style.layers.push({
      id:'zenith-' + name, source:'zenith-' + source, type:'line',
      layout:{'line-join':'round', 'line-cap':name === 'controls' ? 'butt' : 'round'},
      paint:{'line-color':color, 'line-width':width, 'line-opacity':opacity, ...extra}
    })
  }
  line('patrols', 'patrols', orange, 7, .38)
  line('controls', 'controls', orange, 4, .55, {'line-dasharray':[2, 1.5]})
  line('glow', 'ahead', blue, 16, .16, {'line-blur':8})
  line('ahead', 'ahead', blue, 5, .85)
  return style
}

export function createMap(container, app) {
  function layer(tag, parent, styles) {
    const node = document.createElement(tag)
    Object.assign(node.style, {position:'absolute', inset:'0', width:'100%', height:'100%', ...styles})
    parent.append(node)
    return node
  }
  const root = layer('div', container, {overflow:'hidden', isolation:'isolate'})
  const base = layer('div', root)
  const local = layer('canvas', root, {touchAction:'none', transition:'opacity 240ms'})
  const overlay = layer('canvas', root, {pointerEvents:'none'})
  const ink = overlay.getContext('2d'), paper = local.getContext('2d')
  const traces = {ahead:[], controls:[], patrols:[]}
  const pins = new Map()
  const full = app.level === 'full' && !app.simpleMap
  let ratio, width, height, frame, lastLocal, map, roadLayers, ready = false, showing = false
  let destroyed = false, loading = false, retry, idle, free = false, returning = false
  let checked = 0, missingSince, checkTimer, lost = false
  let compass, listening = false, beamTimer
  function feedback() {
    app.haptic()
    if (!frame?.practice) app.sound('recenter')
  }
  const gestures = localGestures(local, paintLocal, feedback)
  const style = () => 'https://tiles.openfreemap.org/styles/' + (light() ? 'positron' : 'dark')
  function paintLocal() {
    if (!lastLocal || !width || !height) return
    paper.setTransform(local.width / lastLocal.width, 0, 0, local.height / lastLocal.height, 0, 0)
    const view = gestures.view
    view.margin = lastLocal.local.margin
    paper.save()
    paper.translate(view.x, view.y)
    paper.scale(view.zoom, view.zoom)
    roads(paper, lastLocal)
    paper.restore()
    if (!showing) paintMarks()
  }
  // The compass stays responsive without tracing all the streets again on every turn.
  function paintMarks() {
    const source = showing ? frame : lastLocal
    if (!source || !width || !height) return
    const w = showing ? width : source.width, h = showing ? height : source.height
    ink.setTransform(overlay.width / w, 0, 0, overlay.height / h, 0, 0)
    ink.clearRect(0, 0, w, h)
    marks(ink, source, ratio, pins, compass, showing ? map : null, gestures.view)
  }
  // An ordinary relative orientation says nothing about north. Without absolute readings keep the dot alone.
  function orientation(e) {
    const angle = screen.orientation?.angle ?? window.orientation ?? 0
    const now = performance.now()
    if (Number.isFinite(e.webkitCompassHeading) && e.webkitCompassAccuracy >= 0) {
      compass.heading(e.webkitCompassHeading + angle, now)
    } else if (e.absolute && [e.alpha, e.beta, e.gamma].every(Number.isFinite)) {
      compass.absolute(e.alpha, e.beta, e.gamma, angle, now)
    } else return
    if (!beamTimer) turnBeam()
  }
  function turnBeam() {
    const {opacity, degrees} = compass
    compass.step(performance.now())
    if (opacity !== compass.opacity || degrees !== compass.degrees) paintMarks()
    beamTimer = compass.opacity > 0 ? setTimeout(turnBeam, 50) : null
  }
  async function sensor() {
    const wanted = !!frame?.compass && !document.hidden && !destroyed && !!window.DeviceOrientationEvent
    if (wanted === listening) return
    listening = wanted
    const event = 'ondeviceorientationabsolute' in window ? 'deviceorientationabsolute' : 'deviceorientation'
    if (wanted) {
      const {WebCompass} = await import('./core.mjs')
      if (!listening) return
      compass = new WebCompass()
      window.addEventListener(event, orientation)
    } else {
      window.removeEventListener(event, orientation)
      clearTimeout(beamTimer)
      beamTimer = compass = null
    }
  }
  function switchTo(value) {
    if (value === showing || destroyed || (value && gestures.busy())) return
    showing = value
    if (value) paintMarks()
    else {
      clearTimeout(idle)
      free = returning = false
      paintLocal()
    }
    local.style.opacity = value ? '0' : '1'
    local.style.pointerEvents = value ? 'none' : ''
    app.mapMode?.(value)
  }
  function camera() {
    const {lon, lat, zoom, pitch, bearing, x, at} = frame
    return {
      center:[lon, lat], zoom, pitch, bearing,
      padding:{
        left:Math.max(0, 2 * x - 1) * width, right:Math.max(0, 1 - 2 * x) * width,
        top:Math.max(0, 2 * at - 1) * height, bottom:Math.max(0, 1 - 2 * at) * height,
      }
    }
  }
  function follow() {
    if (map && frame && !free && !returning && !lost && width && height) map.jumpTo(camera())
  }
  function home() {
    clearTimeout(idle)
    if (!map || !free) return
    free = false
    returning = true
    map.easeTo({...camera(), duration:returnMs})
  }
  function resize() {
    if (destroyed) return
    const scale = Math.min(window.devicePixelRatio || 1, full ? Infinity : 2)
    if (scale === ratio && width === root.clientWidth && height === root.clientHeight) return
    if (scale !== ratio) {
      pins.clear()
      map?.setPixelRatio(scale)
    }
    ratio = scale
    width = root.clientWidth
    height = root.clientHeight
    for (const canvas of [local, overlay]) {
      canvas.width = Math.round(width * ratio)
      canvas.height = Math.round(height * ratio)
    }
    gestures.reset()
    paintLocal()
    map?.resize()
    follow()
  }

  // Check real road strokes around the car. A loaded style or a tile of place names is not enough.
  function checkRoads() {
    if (!ready || !map || lost || free || returning || !width || !height || !navigator.onLine) return
    const now = performance.now()
    clearTimeout(checkTimer)
    // The last tile can arrive while stopped. Always inspect the final frame after throttling.
    if (now - checked < 500 || gestures.busy()) {
      checkTimer = setTimeout(checkRoads, gestures.busy() ? 500 : 500 - (now - checked))
      return
    }
    checked = now
    const x = width * frame.x, y = height * frame.at
    const box = [[x - 90, y - 90], [x + 90, y + 90]]
    if (roadLayers.length && map.queryRenderedFeatures(box, {layers:roadLayers}).length) {
      missingSince = null
      clearTimeout(retry)
      retry = null
      switchTo(true)
    } else {
      missingSince ??= now
      if (now - missingSince >= 8000) {
        switchTo(false)
        retry ??= setTimeout(loadStyle, 30000)
      } else checkTimer = setTimeout(checkRoads, 8000 - (now - missingSince))
    }
  }
  function loadStyle() {
    if (!map || lost || destroyed || !navigator.onLine) return
    switchTo(false)
    // With a transform, MapLibre waits for any previous style. Drop a failed request before retrying.
    if (!ready) map.setStyle(null)
    ready = false
    missingSince = null
    clearTimeout(retry)
    map.setStyle(style(), {
      diff:false, transformStyle:(_, next) => restyle(next, full, traces)
    })
    // A drive can start in a garage and regain connectivity without an 'online' event.
    retry = setTimeout(loadStyle, 30000)
  }
  function offline() {
    if (!navigator.onLine) switchTo(false)
  }
  function online() {
    if (map) loadStyle()
    else start()
  }
  function updateLine(name) {
    const source = map.getSource('zenith-' + name)
    if (source) source.setData(lines(traces[name])).catch(() => {
      if (!destroyed && ready) switchTo(false)
    })
  }
  async function start() {
    if (destroyed || loading || map || !frame || app.simpleMap || !navigator.onLine) return
    loading = true
    try {
      // The three modules, CSS and licence come from the verified local build, never a CDN.
      const lib = await import('./maplibre/maplibre-gl.mjs')
      if (destroyed) return
      lib.setWorkerUrl(new URL('./maplibre/maplibre-gl-worker.mjs', import.meta.url).href)
      const css = document.createElement('link')
      css.rel = 'stylesheet'
      css.href = new URL('./maplibre/maplibre-gl.css', import.meta.url).href
      root.append(css)
      map = new lib.Map({
        container:base, ...camera(), pixelRatio:ratio, trackResize:false, attributionControl:false,
        dragRotate:false, touchPitch:false, pitchWithRotate:false, keyboard:false, boxZoom:false,
        locale:{'Map.Title':'Carte de conduite'}
      })
      map.touchZoomRotate.disableRotation()
      map.on('movestart', event => {
        if (!event.originalEvent) return
        clearTimeout(idle)
        free = true
        returning = false
      })
      map.on('moveend', () => {
        if (free) {
          clearTimeout(idle)
          idle = setTimeout(home, lookMs)
        } else if (returning) {
          returning = false
          follow()
        }
      })
      map.on('click', () => { if (free) { home(); feedback() } })
      map.on('webglcontextlost', () => {
        if (!destroyed && !lost) app.mapFailure()
        lost = true
        ready = false
        switchTo(false)
      })
      map.on('webglcontextrestored', () => { lost = false; follow() })
      map.on('style.load', () => {
        clearTimeout(retry)
        retry = null
        ready = true
        roadLayers = map.getStyle().layers.filter(layer =>
          layer.type === 'line' && layer['source-layer'] === 'transportation').map(layer => layer.id)
        for (const name in traces) updateLine(name)
        checked = -Infinity
        follow()
      })
      map.on('render', () => {
        if (showing && !lost) paintMarks()
        checkRoads()
      })
      map.on('error', () => {
        if (!ready) switchTo(false)
      })
      loadStyle()
    } catch (error) {
      // No WebGL, or no local distribution: keep using Zenith's roads for this drive.
      console.warn('Carte locale de Zenith', error.name)
      if (!destroyed) app.mapFailure()
      map?.remove()
      map = null
    }
  }
  function draw(next) {
    if (destroyed || !next) return
    const previous = frame
    frame = next
    if (previous?.compass !== next.compass) sensor()
    if (next.local) lastLocal = next
    if (!width || !height) resize()
    if (!showing) paintLocal()
    for (const name in traces) {
      if (next[name]) {
        traces[name] = next[name]
        if (ready) updateLine(name)
      }
    }
    follow()
    if (!map) start()
  }
  const theme = new MutationObserver(() => { paintLocal(); loadStyle() })
  theme.observe(document.documentElement, {attributes:true, attributeFilter:['data-theme']})
  window.addEventListener('offline', offline)
  window.addEventListener('online', online)
  document.addEventListener('visibilitychange', sensor)
  const observer = new ResizeObserver(resize)
  observer.observe(root)
  resize()
  function destroy() {
    if (destroyed) return
    destroyed = true
    clearTimeout(idle)
    clearTimeout(retry)
    clearTimeout(checkTimer)
    theme.disconnect()
    observer.disconnect()
    gestures.reset()
    document.removeEventListener('visibilitychange', sensor)
    sensor()
    window.removeEventListener('online', online)
    window.removeEventListener('offline', offline)
    if (showing) app.mapMode?.(false)
    map?.remove()
    map = null
    root.remove()
  }
  return {draw, destroy, resize}
}
