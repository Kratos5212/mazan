import { defineConfig, type Plugin } from 'vite'
import preact from '@preact/preset-vite'
import { readFileSync, writeFileSync, readdirSync, statSync } from 'node:fs'
import { join } from 'node:path'

const version = JSON.parse(readFileSync('package.json', 'utf8')).version

/** Writes dist/sw.js with the list of built files, so the app works offline. */
function serviceWorker(): Plugin {
  return {
    name: 'mazan-sw',
    apply: 'build',
    closeBundle() {
      const out = 'dist'
      const files: string[] = []
      const walk = (dir: string) => {
        for (const f of readdirSync(dir)) {
          const p = join(dir, f)
          if (statSync(p).isDirectory()) walk(p)
          else if (!f.endsWith('.map') && f !== 'sw.js') files.push('./' + p.slice(out.length + 1).replace(/\\/g, '/'))
        }
      }
      walk(out)
      const tpl = readFileSync('sw.template.js', 'utf8')
      writeFileSync(join(out, 'sw.js'), tpl.replace('__VERSION__', `${version}-${Date.now()}`).replace('__FILES__', JSON.stringify(files)))
    },
  }
}

export default defineConfig({
  base: './',
  plugins: [preact(), serviceWorker()],
  define: { __APP_VERSION__: JSON.stringify(version) },
  build: { target: 'es2020', assetsInlineLimit: 0, chunkSizeWarningLimit: 900 },
})
