/** Where are we running? */
export const isStandalone = () =>
  (typeof matchMedia !== 'undefined' && matchMedia('(display-mode: standalone)').matches) || (navigator as any).standalone === true

/** Inside a sandboxed frame (e.g. the Claude preview): network, downloads and install are unavailable. */
export const isEmbedded = () => { try { return window.self !== window.top } catch { return true } }

export const isIOS = () => /iPad|iPhone|iPod/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)

/** Share a file (iOS share sheet → Save to Files / WhatsApp…), else download it. Returns false if neither worked. */
export async function shareOrDownload(name: string, mime: string, text: string): Promise<boolean> {
  const file = new File([text], name, { type: mime })
  try {
    if ((navigator as any).canShare?.({ files: [file] })) { await navigator.share({ files: [file] } as any); return true }
  } catch (e) { if ((e as Error).name === 'AbortError') return true }
  try {
    const url = URL.createObjectURL(file)
    const a = document.createElement('a')
    a.href = url; a.download = name; document.body.appendChild(a); a.click(); a.remove()
    setTimeout(() => URL.revokeObjectURL(url), 10_000)
    return true
  } catch { return false }
}

/** App icon badge with the number of unpaid dues (iOS 16.4+ home-screen apps, with notification permission). */
export function setBadge(n: number) {
  try { const nv = navigator as any; if (n > 0) nv.setAppBadge?.(n); else nv.clearAppBadge?.() } catch { /* */ }
}
