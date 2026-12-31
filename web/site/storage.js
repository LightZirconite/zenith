import {gpx} from './core.mjs'

const prefix = 'zenith.'
export function read(name,fallback) {
    try { return JSON.parse(localStorage.getItem(prefix+name)) ?? fallback }
    catch { return fallback }
}
export function write(name,value) {
    try {
        if (value == null) localStorage.removeItem(prefix+name)
        else localStorage.setItem(prefix+name,JSON.stringify(value))
        return true
    } catch { return false }
}

// Append in small batches, one record per batch. Only a deliberate share assembles a file.
const tags = gpx()
let opening
function store(mode) {
    opening ??= new Promise((resolve,reject) => {
        const request = indexedDB.open('zenith-trips',1)
        request.onupgradeneeded = () => request.result.createObjectStore('points',{autoIncrement:true}).createIndex('trip','name')
        request.onerror = () => reject(request.error)
        request.onsuccess = () => resolve(request.result)
    })
    return opening.then(db => db.transaction('points',mode).objectStore('points'))
}

export function record(name,resume,report) {
    let chunks = [], first = true
    async function flush() {
        if (!chunks.length) return
        const batch = chunks
        chunks = []
        const previous = read('trips',[])
        const names = [name,...previous.filter(n => n !== name)]
        try {
            const db = await store('readwrite')
            db.add({name,points:batch.join('')})
            for (const old of names.slice(10)) {
                const cursor = db.index('trip').openCursor(old)
                cursor.onsuccess = () => {
                    const row = cursor.result
                    if (row) { row.delete(); row.continue() }
                }
            }
            db.transaction.oncomplete = () => write('trips',names.slice(0,10))
            db.transaction.onabort = () => report('Le trajet n’a pas pu être enregistré.')
        } catch { report('L’enregistrement local est indisponible.') }
    }
    const timer = setInterval(flush,30000)
    return {
        point(text) {
            if (first && resume) chunks.push(tags.segment)
            first = false
            chunks.push(text)
        },
        flush,
        interrupt() { flush(); resume = true; first = true },
        close() { clearInterval(timer); flush() },
    }
}

export async function shareTrip() {
    const name = read('trips',[])[0]
    if (!name) throw new Error('Trajet absent')
    const db = await store('readonly')
    const rows = await new Promise((resolve,reject) => {
        const query = db.index('trip').getAll(name)
        query.onsuccess = () => resolve(query.result)
        query.onerror = () => reject(query.error)
    })
    if (!rows.length) throw new Error('Trajet absent')
    const file = new File([tags.header,...rows.map(row=>row.points),tags.footer],name+'.gpx',{type:'application/gpx+xml'})
    return shareFile(file)
}
export async function shareFile(file) {
    if (navigator.canShare?.({files:[file]})) return navigator.share({files:[file]})
    const link = document.createElement('a')
    link.href = URL.createObjectURL(file)
    link.download = file.name
    link.click()
    setTimeout(() => URL.revokeObjectURL(link.href),30000)
}
