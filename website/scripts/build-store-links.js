/**
 * build-store-links.js
 *
 * Converts the canonical repo-root store-links.yml into
 * src/data/store-links.json (gitignored) for the website to import.
 */
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { parse } from 'yaml'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const src = path.resolve(__dirname, '..', '..', 'store-links.yml')
const dest = path.resolve(__dirname, '..', 'src', 'data', 'store-links.json')

const links = parse(fs.readFileSync(src, 'utf8')) ?? {}
for (const [key, value] of Object.entries(links)) {
  if (value !== null && !/^https:\/\//.test(String(value))) {
    throw new Error(`store-links.yml: "${key}" must be null or an https:// URL`)
  }
}
fs.mkdirSync(path.dirname(dest), { recursive: true })
fs.writeFileSync(dest, JSON.stringify(links, null, 2) + '\n')
console.log(`build-store-links: wrote ${Object.keys(links).length} link(s) to src/data/store-links.json`)
