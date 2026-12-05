import { render } from 'preact'
import './styles.css'
import { App } from './app'
import { isEmbedded } from './platform'

render(<App />, document.getElementById('app')!)

// Offline support. Service workers are unavailable in sandboxed previews; that's fine.
if ('serviceWorker' in navigator && !isEmbedded() && import.meta.env.PROD) {
  addEventListener('load', () => { navigator.serviceWorker.register('./sw.js').catch(() => { /* ignore */ }) })
}
