import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { getPrerenderRoutePaths, SITE_URL } from './route-manifest.js'

const __filename = fileURLToPath(import.meta.url)
const __dirname = path.dirname(__filename)
const websiteDir = path.resolve(__dirname, '..')
const distDir = path.join(websiteDir, 'dist')
const generated404File = path.join(distDir, '404', 'index.html')
const output404File = path.join(distDir, '404.html')

function routeToHtmlPath(routePath) {
  if (routePath === '/') {
    return path.join(distDir, 'index.html')
  }

  return path.join(distDir, routePath.replace(/^\//, '').replace(/\/$/, ''), 'index.html')
}

function setCanonical(routePath) {
  const htmlPath = routeToHtmlPath(routePath)
  const html = fs.readFileSync(htmlPath, 'utf-8')
  const canonicalTags = html.match(/<link\b[^>]*\brel=(["'])canonical\1[^>]*>/gi) ?? []

  if (canonicalTags.length !== 1) {
    throw new Error(`Expected exactly one canonical link in ${htmlPath}, found ${canonicalTags.length}`)
  }

  const canonicalUrl = `${SITE_URL}${routePath}`
  const updatedHtml = html.replace(
    canonicalTags[0],
    canonicalTags[0].replace(/\bhref=(["'])[^"']*\1/i, `href="${canonicalUrl}"`),
  )

  fs.writeFileSync(htmlPath, updatedHtml, 'utf-8')
}

for (const routePath of getPrerenderRoutePaths()) {
  setCanonical(routePath)
}

if (!fs.existsSync(generated404File)) {
  throw new Error(`Could not find the prerendered 404 page at ${generated404File}`)
}

fs.copyFileSync(generated404File, output404File)
console.log(`Normalized canonical URLs and created ${output404File}`)
