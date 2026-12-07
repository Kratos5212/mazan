import { beforeEach, describe, expect, it } from 'vitest'
import { BACKUP_MODEL, cachePut, classify, nextStep } from '../src/aiPolicy'
import { AiError, analyzeEach, type ImportResult } from '../src/ai'

describe('retry policy', () => {
  it('busy: 5 s, 15 s, then the backup model, then give up', () => {
    expect(nextStep('BUSY', 1, false, 800, true)).toEqual({ kind: 'retry', delayMs: 5000 })
    expect(nextStep('BUSY', 2, false, 800, true)).toEqual({ kind: 'retry', delayMs: 15000 })
    expect(nextStep('BUSY', 3, false, 800, true)).toEqual({ kind: 'backup' })
    expect(nextStep('BUSY', 3, true, 800, true)).toEqual({ kind: 'fail', reason: 'BUSY' })
  })
  it('per-minute limit waits as Google says, then backup', () => {
    expect(nextStep('QUOTA', 1, false, 500, true, 33_000)).toEqual({ kind: 'retry', delayMs: 33_000 })
    expect(nextStep('QUOTA', 2, false, 500, true)).toEqual({ kind: 'retry', delayMs: 20_000 })
    expect(nextStep('QUOTA', 3, false, 500, true)).toEqual({ kind: 'backup' })
  })
  it('daily limit: straight to backup, then stop', () => {
    expect(nextStep('QUOTA_DAY', 1, false, 500, true)).toEqual({ kind: 'backup' })
    expect(nextStep('QUOTA_DAY', 1, true, 500, true)).toEqual({ kind: 'fail', reason: 'QUOTA_DAY' })
  })
  it('network: one free retry only when it failed at once', () => {
    expect(nextStep('NETWORK', 1, false, 400, true)).toEqual({ kind: 'retry', delayMs: 3000 })
    expect(nextStep('NETWORK', 2, false, 400, true)).toEqual({ kind: 'fail', reason: 'DROPPED' })
    expect(nextStep('NETWORK', 1, false, 25_000, true)).toEqual({ kind: 'fail', reason: 'DROPPED' })
    expect(nextStep('NETWORK', 1, false, 400, false)).toEqual({ kind: 'fail', reason: 'NETWORK' })
  })
})

describe('classify', () => {
  it('reads Gemini error bodies', () => {
    expect(classify(503, '{"error":{"code":503,"message":"The model is overloaded. Please try again later.","status":"UNAVAILABLE"}}').kind).toBe('BUSY')
    const day = classify(429, '{"error":{"details":[{"@type":"type.googleapis.com/google.rpc.QuotaFailure","violations":[{"quotaId":"GenerateRequestsPerDayPerProjectPerModel-FreeTier"}]},{"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"33s"}]}}')
    expect(day).toEqual({ kind: 'QUOTA_DAY', retryDelayMs: 33_000 })
    expect(classify(429, '{"error":{"details":[{"retryDelay":"7.5s"}]}}')).toEqual({ kind: 'QUOTA', retryDelayMs: 7500 })
    expect(classify(400, 'API key not valid').kind).toBe('BAD_KEY')
    expect(classify(404, '').kind).toBe('NOT_FOUND')
  })
})

describe('cache', () => {
  it('keeps the newest 3', () => {
    let l = cachePut([], 'a', 1, 1, 3)
    l = cachePut(l, 'b', 2, 2, 3); l = cachePut(l, 'c', 3, 3, 3); l = cachePut(l, 'a', 4, 4, 3); l = cachePut(l, 'd', 5, 5, 3)
    expect(l.map((e) => e.key)).toEqual(['d', 'a', 'c'])
    expect(l[1].value).toBe(4)
  })
})

describe('runner', () => {
  const store = new Map<string, string>()
  beforeEach(() => {
    store.clear()
    ;(globalThis as any).localStorage = { getItem: (k: string) => store.get(k) ?? null, setItem: (k: string, v: string) => store.set(k, v), removeItem: (k: string) => store.delete(k) }
  })
  const res = (summary: string): ImportResult => ({ documentType: 'payslip', summary, payslips: [], shifts: [], payments: [] })
  const file = (s: string) => new File([s], s + '.png', { type: 'image/png' })
  const deps = (waits: number[], online = true) => ({ wait: async (ms: number) => { waits.push(ms) }, online: () => online, wasHidden: () => false, now: () => 0 })

  it('busy twice, then works; a second run of the same file costs nothing', async () => {
    const calls: string[] = []
    const waits: number[] = []
    let n = 0
    const job = async (f: File) => ({ bytes: new Uint8Array(await f.arrayBuffer()), request: async (m: string) => { calls.push(m); if (n++ < 2) throw new AiError('BUSY', 'overloaded', 503); return res('ok') } })
    const a = await analyzeEach('k', 'gemini-flash-latest', [file('x')], { personName: '', jobNames: [] }, () => {}, deps(waits), job)
    expect(a[0].result?.summary).toBe('ok'); expect(waits).toEqual([5000, 15000]); expect(calls.length).toBe(3)
    const b = await analyzeEach('k', 'gemini-flash-latest', [file('x')], { personName: '', jobNames: [] }, () => {}, deps(waits), job)
    expect(calls.length).toBe(3)
    expect(b[0].result?.summary).toContain('ok')
  })
  it('daily limit moves this and later files to the backup model', async () => {
    const calls: string[] = []
    const job = async (f: File) => ({ bytes: new Uint8Array(await f.arrayBuffer()), request: async (m: string) => { calls.push(m); if (m !== BACKUP_MODEL) throw new AiError('QUOTA_DAY', 'per day', 429); return res('lite') } })
    const out = await analyzeEach('k', 'gemini-flash-latest', [file('a'), file('b')], { personName: '', jobNames: [] }, () => {}, deps([]), job)
    expect(calls).toEqual(['gemini-flash-latest', BACKUP_MODEL, BACKUP_MODEL])
    expect(out.every((o) => o.result)).toBe(true)
  })
  it('offline: nothing is sent', async () => {
    let sent = 0
    const job = async (f: File) => ({ bytes: new Uint8Array(await f.arrayBuffer()), request: async () => { sent++; return res('x') } })
    const out = await analyzeEach('k', 'm', [file('z')], { personName: '', jobNames: [] }, () => {}, deps([], false), job)
    expect(sent).toBe(0); expect((out[0].error as AiError).kind).toBe('NETWORK')
  })
  it('a dropped connection is not retried', async () => {
    let sent = 0
    const job = async (f: File) => ({ bytes: new Uint8Array(await f.arrayBuffer()), request: async () => { sent++; throw new AiError('NETWORK', 'Load failed') } })
    const d = { ...deps([]), now: (() => { let t = 0; return () => (t += 20_000) })() }
    const out = await analyzeEach('k', 'm', [file('q')], { personName: '', jobNames: [] }, () => {}, d, job)
    expect(sent).toBe(1); expect((out[0].error as AiError).kind).toBe('DROPPED')
  })
})
