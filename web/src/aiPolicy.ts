/**
 * What to do after a failed Gemini request, so the free quota isn't wasted. Same rules as the Android AiPolicy.kt.
 * Busy/overloaded answers are rejected before any work is done (free), so they are retried; a connection that
 * dropped after the file was sent may already have been charged, so it is not.
 */
export type FailKind = 'BUSY' | 'QUOTA' | 'QUOTA_DAY' | 'NETWORK' | 'OTHER'
export type Step = { kind: 'retry'; delayMs: number } | { kind: 'backup' } | { kind: 'fail'; reason: FailKind | 'DROPPED' }

export const BACKUP_MODEL = 'gemini-flash-lite-latest'
export const FAST_FAIL_MS = 3000

/**
 * [attempt]: how many attempts already failed on the current model (1 after the first failure).
 * [onBackup]: the current model is the backup model (or the user's own model is the backup model).
 */
export function nextStep(kind: FailKind, attempt: number, onBackup: boolean, elapsedMs: number, online: boolean, retryDelayMs?: number): Step {
  switch (kind) {
    case 'BUSY':
      if (attempt === 1) return { kind: 'retry', delayMs: 5000 }
      if (attempt === 2) return { kind: 'retry', delayMs: 15000 }
      return onBackup ? { kind: 'fail', reason: 'BUSY' } : { kind: 'backup' }
    case 'QUOTA':
      if (attempt <= 2) return { kind: 'retry', delayMs: Math.min(60_000, Math.max(1000, retryDelayMs ?? 20_000)) }
      return onBackup ? { kind: 'fail', reason: 'QUOTA' } : { kind: 'backup' }
    case 'QUOTA_DAY':
      return onBackup ? { kind: 'fail', reason: 'QUOTA_DAY' } : { kind: 'backup' }
    case 'NETWORK':
      if (!online) return { kind: 'fail', reason: 'NETWORK' }
      // Failed at once: the request never reached Google, so one more try is free.
      if (elapsedMs < FAST_FAIL_MS && attempt === 1) return { kind: 'retry', delayMs: 3000 }
      return { kind: 'fail', reason: 'DROPPED' }
    default:
      return { kind: 'fail', reason: 'OTHER' }
  }
}

/** Classifies an HTTP error answer from the Gemini API. */
export function classify(status: number, body: string): { kind: 'BUSY' | 'QUOTA' | 'QUOTA_DAY' | 'BAD_KEY' | 'TOO_LARGE' | 'NOT_FOUND' | 'OTHER'; retryDelayMs?: number } {
  const delay = body.match(/"retryDelay"\s*:\s*"(\d+(?:\.\d+)?)s"/)
  const retryDelayMs = delay ? Math.round(parseFloat(delay[1]) * 1000) : undefined
  if (status === 429) return { kind: /PerDay/i.test(body) ? 'QUOTA_DAY' : 'QUOTA', retryDelayMs }
  if ([500, 502, 503, 504].includes(status) || /overloaded|"UNAVAILABLE"/i.test(body)) return { kind: 'BUSY' }
  if (status === 401 || status === 403 || (status === 400 && /API.?key/i.test(body))) return { kind: 'BAD_KEY' }
  if (status === 413) return { kind: 'TOO_LARGE' }
  if (status === 404) return { kind: 'NOT_FOUND' }
  return { kind: 'OTHER' }
}

// ---------- Result cache: the same file is never paid for twice ----------

// Bump whenever the extraction prompt or ParsedPayslip/ImportResult shape changes, so old answers aren't reused.
export const CACHE_VERSION = 'v3'
const CACHE_MAX = 40

export async function cacheKey(bytes: Uint8Array): Promise<string> {
  const h = new Uint8Array(await crypto.subtle.digest('SHA-256', bytes as BufferSource))
  return Array.from(h, (b) => b.toString(16).padStart(2, '0')).join('') + '|' + CACHE_VERSION
}

export interface CacheEntry<T> { key: string; at: number; value: T }

/** Adds/refreshes an entry, keeping the newest [max]. Pure, so it's testable. */
export function cachePut<T>(list: CacheEntry<T>[], key: string, value: T, now: number, max = CACHE_MAX): CacheEntry<T>[] {
  return [{ key, at: now, value }, ...list.filter((e) => e.key !== key)].sort((a, b) => b.at - a.at).slice(0, max)
}
