import { render } from 'preact'
import './styles.css'
import { App } from './app'
import { isEmbedded } from './platform'

render(<App />, document.getElementById('app')!)

// Offline support. Service workers are unavailable in sandboxed previews; that's fine.
if ('serviceWorker' in navigator && !isEmbedded() && import.meta.env.PROD) {
  addEventListener('load', () => { navigator.serviceWorker.register('./sw.js').catch(() => { /* ignore */ }) })
}

// Ask the browser to keep the app's data even when the phone is low on space (no prompt; ignored where unsupported).
if (!isEmbedded()) navigator.storage?.persist?.().catch(() => { /* ignore */ })
