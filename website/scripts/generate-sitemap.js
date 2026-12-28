import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { getSitemapEntries } from './route-manifest.js'

const __filename = fileURLToPath(import.meta.url)
const __dirname = path.dirname(__filename)
const websiteDir = path.resolve(__dirname, '..')
const distDir = path.join(websiteDir, 'dist')

function xmlEscape(str) {
  return str
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&apos;')
}

function optionalTag(name, value) {
  return value ? `    <${name}>${xmlEscape(value)}</${name}>` : undefined
}

function urlEntry(entry) {
  return [
    '  <url>',
    `    <loc>${xmlEscape(entry.url)}</loc>`,
    optionalTag('lastmod', entry.lastmod),
    optionalTag('changefreq', entry.changefreq),
    optionalTag('priority', entry.priority),
    '  </url>',
  ].filter(Boolean).join('\n')
}

const entries = getSitemapEntries().map(urlEntry)

const sitemap = [
  '<?xml version="1.0" encoding="UTF-8"?>',
  '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">',
  ...entries,
  '</urlset>',
].join('\n')

fs.mkdirSync(distDir, { recursive: true })
fs.writeFileSync(path.join(distDir, 'sitemap.xml'), sitemap, 'utf-8')
console.log(`Generated sitemap.xml with ${entries.length} URL(s)`)
