// Home and SpaceBackdrop use the same drifting field. Its static light is painted by CSS.
export function createSky(canvas) {
    const ctx = canvas.getContext('2d')
    const home = document.querySelector('#home')
    const wide = matchMedia('(min-width: 840px)')
    const still = matchMedia('(prefers-reduced-motion: reduce)')
    const ios = /iPad|iPhone|iPod/.test(navigator.userAgent) ||
        (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)
    document.documentElement.classList.toggle('ios', ios)
    const nightInk = ['#ff6b5e', '#9cc8ff', '#fff']
    const dayInk = ios ? ['#d9a3ae', '#8fa9d6', '#9aa3b5'] : ['#d9786e', '#6e8fc8', '#7c8494']
    let raf, last, visible, fluid, width, height, day, backdrop, moving
    let time = 0

    // Same sequence and projection as FlightStars in Warp.swift, including its initial sky.
    let seed = 7n
    function unit() {
        seed = BigInt.asUintN(64, seed + 0x9e3779b97f4a7c15n)
        let z = BigInt.asUintN(64, (seed ^ (seed >> 30n)) * 0xbf58476d1ce4e5b9n)
        z = BigInt.asUintN(64, (z ^ (z >> 27n)) * 0x94d049bb133111ebn)
        return Number((z ^ (z >> 31n)) >> 11n) / 9007199254740992
    }
    function star(depth) {
        const angle = unit() * 2 * Math.PI
        const radius = .05 + Math.sqrt(unit()) * 2.2
        const shade = Math.floor(unit() * 24)
        return { x: Math.cos(angle) * radius, y: Math.sin(angle) * radius, depth,
            ink: shade === 0 ? 0 : shade <= 4 ? 1 : 2, phase: unit() * 6.28 }
    }
    const stars = Array.from({length: 380}, () => star(.05 + unit() * 1.15))
    function paint(now) {
        if (moving) raf = requestAnimationFrame(paint)
        if (last && now - last < (fluid.level === 'full' ? 16 : 32)) return
        const dt = last ? Math.min((now - last) / 1000, .05) : 0
        last = now
        time += dt
        ctx.clearRect(0, 0, width, height)
        const scale = Math.min(width, height) * .42
        const count = (backdrop ? 260 : 380) * (fluid.level === 'full' ? 1 : .5)
        const fade = (day ? .45 : 1) * (backdrop ? .7 : 1)
        const ink = day ? dayInk : nightInk
        for (let i = 0; i < count; i++) {
            let item = stars[i]
            item.depth -= dt * (backdrop ? .025 : .035 * .35 + .02)
            if (item.depth <= .03) item = stars[i] = star(1.2)
            const x = width / 2 + item.x / item.depth * scale
            const y = height * .42 + item.y / item.depth * scale
            if (x < -3 || x > width + 3 || y < -3 || y > height + 3) continue
            const near = 1 - item.depth / 1.2
            const shine = .65 + .35 * Math.sin(time * 2.2 + item.phase)
            const alpha = Math.min(1, (.15 + near * near * 1.1) * shine * fade)
            // FlightStars groups the iPhone's dots into 16 brightness levels.
            ctx.globalAlpha = ios ? Math.round(alpha * 16) / 16 : alpha
            ctx.fillStyle = ink[item.ink]
            ctx.beginPath()
            ctx.arc(x, y, (ios ? .45 : .7) + near * 1.3, 0, Math.PI * 2)
            ctx.fill()
        }
        ctx.globalAlpha = 1
    }
    function refresh() {
        cancelAnimationFrame(raf)
        if (!visible || document.hidden || home.classList.contains('resuming')) return
        const settings = home.classList.contains('settings-open')
        backdrop = settings || home.classList.contains('welcoming')
        canvas.classList.toggle('backdrop', backdrop)
        moving = !still.matches && fluid.idleMoves && !(backdrop && fluid.level !== 'full') && !(settings && wide.matches)
        const ratio = Math.min(2, devicePixelRatio)
        width = innerWidth
        height = innerHeight
        if (canvas.width !== Math.round(width * ratio) || canvas.height !== Math.round(height * ratio)) {
            canvas.width = Math.round(width * ratio)
            canvas.height = Math.round(height * ratio)
            ctx.setTransform(ratio, 0, 0, ratio, 0, 0)
        }
        day = document.documentElement.dataset.theme === 'light'
        last = 0
        paint(performance.now())
    }
    new MutationObserver(refresh).observe(home, { attributes: true, attributeFilter: ['class'] })
    still.addEventListener('change', refresh)
    window.addEventListener('resize', refresh)
    document.addEventListener('visibilitychange', refresh)
    return (show, quality) => { visible = show; fluid = quality; refresh() }
}
