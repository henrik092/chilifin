import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import { readFileSync, writeFileSync, readdirSync } from 'node:fs'
import { createHash } from 'node:crypto'

export default defineConfig({
  plugins: [
    react(),
    {
      name: 'offline-shell',
      apply: 'build',
      writeBundle() {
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
