import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import { readFileSync, writeFileSync, readdirSync } from 'node:fs'
import { createHash } from 'node:crypto'
import { execFileSync } from 'node:child_process'
import pkg from './package.json' with { type: 'json' }

// A source archive or a checkout with edits can still run locally. Neither is a release build.
function revision() {
  // A direct Vite build can reuse a stale ignored Kotlin module. Only the complete build
  // command regenerates the policy and type-checks the app before a release is stamped.
  if (process.env.npm_lifecycle_event !== 'build') return 'local'
  const git = (...args: string[]) =>
    execFileSync('git', args, { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }).trim()
  try {
    const sha = git('rev-parse', 'HEAD')
    return git('status', '--porcelain', '--untracked-files=normal') ? 'local' : sha
  } catch {
    return 'local'
  }
}

const build = `ChiliFin-build-${pkg.version}-${revision()}`

export default defineConfig({
  define: {
    __CHILIFIN_BUILD__: JSON.stringify(build),
  },
  server: { fs: { allow: ['.', '../i18n'] } },
  plugins: [
    react(),
    {
      name: 'offline-shell',
      apply: 'build',
      writeBundle() {
        // tools/release.py reads the build from the script that index.html loads. Lazy routes
        // such as Settings are separate chunks, so main.tsx itself must reference the build.
        const html = readFileSync('dist/index.html', 'utf8')
        const entries = [...html.matchAll(/<script\b[^>]*\bsrc="\/(assets\/[\w-]+\.js)"/g)]
        if (entries.length !== 1 || !readFileSync('dist/' + entries[0][1], 'utf8').includes(build))
          throw new Error(`The entry script does not contain ${build}`)
        const paths = [
          'index.html',
          'icon.svg',
          'manifest.webmanifest',
          ...readdirSync('dist/assets').map((file) => 'assets/' + file),
        ]
        const template = readFileSync('worker.js', 'utf8')
        const hash = createHash('sha256').update(template)
        paths.forEach((file) => hash.update(readFileSync('dist/' + file)))
        writeFileSync(
          'dist/sw.js',
          template
            .replace('BUILD_ID', hash.digest('hex'))
            .replace('/*ASSETS*/', JSON.stringify(paths.map((p) => '/' + p))),
        )
      },
    },
  ],
  preview: {
    headers: { 'X-Frame-Options': 'DENY', 'X-Content-Type-Options': 'nosniff', 'Cache-Control': 'no-cache' },
  },
})
