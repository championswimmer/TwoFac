import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import {
  getBlogRouteEntries,
  INDEXABLE_STATIC_ROUTES,
  NON_INDEXABLE_STATIC_ROUTES,
  SITE_URL,
} from './route-manifest.js'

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

const canonicalPaths = new Map(
  [
    ...INDEXABLE_STATIC_ROUTES,
    ...NON_INDEXABLE_STATIC_ROUTES,
    ...getBlogRouteEntries(),
  ].map(({ path: routePath }) => [
    routePath === '/' ? routePath : routePath.replace(/\/$/, ''),
    routePath,
  ]),
)

function normalizeInternalHref(html) {
  return html.replace(
    /\bhref=(["'])(.*?)\1/gi,
    (attribute, quote, href) => {
      let url
      try {
        url = new URL(href, SITE_URL)
      }
      catch {
        return attribute
      }

      if (url.origin !== SITE_URL) {
        return attribute
      }

      const canonicalPath = canonicalPaths.get(url.pathname)
      if (!canonicalPath || canonicalPath === url.pathname) {
        return attribute
      }

      return `href=${quote}${canonicalPath}${url.search}${url.hash}${quote}`
    },
  )
}

function setUrl(value, canonicalUrl) {
  if (typeof value === 'string') {
    return canonicalUrl
  }

  if (value && typeof value === 'object' && !Array.isArray(value)) {
    return {
      ...value,
      ...('@id' in value ? { '@id': canonicalUrl } : {}),
      ...('url' in value ? { url: canonicalUrl } : {}),
    }
  }

  return canonicalUrl
}

function normalizeStructuredData(html, canonicalUrl) {
  return html.replace(
    /(<script\b(?=[^>]*\btype=(["'])application\/ld\+json\2)[^>]*>)([\s\S]*?)(<\/script>)/gi,
    (script, openTag, _quote, json, closeTag) => {
      let data
      try {
        data = JSON.parse(json)
      }
      catch {
        throw new Error(`Invalid JSON-LD in ${canonicalUrl}`)
      }

      const entries = Array.isArray(data) ? data : [data]
      for (const entry of entries) {
        if (!entry || typeof entry !== 'object') {
          continue
        }

        if (entry['@type'] === 'BreadcrumbList' && Array.isArray(entry.itemListElement)) {
          const lastItem = entry.itemListElement.at(-1)
          if (lastItem && typeof lastItem === 'object' && 'item' in lastItem) {
            lastItem.item = setUrl(lastItem.item, canonicalUrl)
          }
        }

        for (const key of ['url', 'mainEntityOfPage']) {
          if (key in entry) {
            entry[key] = setUrl(entry[key], canonicalUrl)
          }
        }
      }

      return `${openTag}${JSON.stringify(data)}${closeTag}`
    },
  )
}

function setCanonical(routePath) {
  const htmlPath = routeToHtmlPath(routePath)
  let html = fs.readFileSync(htmlPath, 'utf-8')
  const canonicalTags = html.match(/<link\b[^>]*\brel=(["'])canonical\1[^>]*>/gi) ?? []

  if (canonicalTags.length !== 1) {
    throw new Error(`Expected exactly one canonical link in ${htmlPath}, found ${canonicalTags.length}`)
  }

  const canonicalUrl = `${SITE_URL}${routePath}`
  html = html.replace(
    canonicalTags[0],
    canonicalTags[0].replace(/\bhref=(["'])[^"']*\1/i, `href="${canonicalUrl}"`),
  )
  html = normalizeInternalHref(html)
  html = normalizeStructuredData(html, canonicalUrl)

  fs.writeFileSync(htmlPath, html, 'utf-8')
}

for (const routePath of [
  ...INDEXABLE_STATIC_ROUTES.map(({ path }) => path),
  ...getBlogRouteEntries().map(({ path }) => path),
]) {
  setCanonical(routePath)
}

const generated404Html = fs.readFileSync(generated404File, 'utf-8')
fs.writeFileSync(
  generated404File,
  normalizeInternalHref(generated404Html),
  'utf-8',
)

if (!fs.existsSync(generated404File)) {
  throw new Error(`Could not find the prerendered 404 page at ${generated404File}`)
}

fs.copyFileSync(generated404File, output404File)
console.log(`Normalized canonical URLs and created ${output404File}`)
