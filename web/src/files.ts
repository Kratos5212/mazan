/**
 * Original payslip files, kept on the device (IndexedDB) so a payslip can be scanned again later without asking
 * the user for the file. Nothing leaves the phone.
 */
const DB = 'mazan-files'
const STORE = 'files'

/** [slip] = which payslip it belongs to, checked on read (ids can be reused after restoring a backup). */
export interface StoredFile { name: string; type: string; blob: Blob; slip?: string }

type SlipRef = { id: number; jobId: number; year: number; month: number }
const tag = (p: SlipRef) => `${p.jobId}|${p.year}|${p.month}`

function open(): Promise<IDBDatabase> {
  return new Promise((res, rej) => {
    if (typeof indexedDB === 'undefined') { rej(new Error('no indexedDB')); return }
    const r = indexedDB.open(DB, 1)
    r.onupgradeneeded = () => { if (!r.result.objectStoreNames.contains(STORE)) r.result.createObjectStore(STORE) }
    r.onsuccess = () => res(r.result)
    r.onerror = () => rej(r.error)
  })
}

async function tx<T>(mode: IDBTransactionMode, fn: (s: IDBObjectStore) => IDBRequest<T>): Promise<T> {
  const db = await open()
  try {
    return await new Promise<T>((res, rej) => {
      const t = db.transaction(STORE, mode)
      const r = fn(t.objectStore(STORE))
      t.oncomplete = () => res(r.result)
      t.onerror = () => rej(t.error)
      t.onabort = () => rej(t.error)
    })
  } finally { db.close() }
}

export const payslipFileKey = (id: number) => 'payslip-' + id

export async function putPayslipFile(p: SlipRef, file: File): Promise<void> {
  const id = p.id
  try {
    // Store the bytes (not the File handle): iOS can lose access to a picked file later.
    const blob = new Blob([await file.arrayBuffer()], { type: file.type })
    await tx('readwrite', (s) => s.put({ name: file.name, type: file.type, blob, slip: tag(p) } satisfies StoredFile, payslipFileKey(id)))
  } catch { /* storage full / private mode: rescanning will ask for the file */ }
}

export async function getPayslipFile(p: SlipRef): Promise<File | null> {
  try {
    const v = (await tx('readonly', (s) => s.get(payslipFileKey(p.id)))) as StoredFile | undefined
    return v && v.slip === tag(p) ? new File([v.blob], v.name, { type: v.type }) : null
  } catch { return null }
}

export async function deletePayslipFile(id: number): Promise<void> {
  try { await tx('readwrite', (s) => s.delete(payslipFileKey(id))) } catch { /* nothing stored */ }
}
