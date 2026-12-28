import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import {
  getBlogRouteEntries,
  getPrerenderRoutePaths,
  getSitemapEntries,
  INDEXABLE_STATIC_ROUTES,
  NON_INDEXABLE_STATIC_ROUTES,
  SITE_URL,
} from './route-manifest.js'

const __filename = fileURLToPath(import.meta.url)
const __dirname = path.dirname(__filename)
const websiteDir = path.resolve(__dirname, '..')
const distDir = path.join(websiteDir, 'dist')
const blogsFile = path.join(websiteDir, 'src', 'data', 'blogs.json')

function fail(message) {
  throw new Error(message)
}

function routeToHtmlPath(routePath) {
  if (routePath === '/') {
    return path.join(distDir, 'index.html')
  }

  return path.join(distDir, routePath.replace(/^\//, '').replace(/\/$/, ''), 'index.html')
}

function assertCanonicalRoutePath(routePath, context) {
  if (routePath === '/') {
    return
  }

  if (!routePath.startsWith('/') || !routePath.endsWith('/')) {
    fail(`${context} route must be an absolute trailing-slash path: ${routePath}`)
  }
}

function readFile(filePath) {
  if (!fs.existsSync(filePath)) {
    fail(`Expected file to exist: ${filePath}`)
  }

  return fs.readFileSync(filePath, 'utf-8')
}

function assertIncludes(haystack, needle, context) {
  if (!haystack.includes(needle)) {
    fail(`Expected ${context} to include: ${needle}`)
  }
}

function assertExactItems(actual, expected, context) {
  const actualSorted = [...actual].sort()
  const expectedSorted = [...expected].sort()

  if (JSON.stringify(actualSorted) !== JSON.stringify(expectedSorted)) {
    fail(
      `${context} drifted.\n` +
      `Expected: ${expectedSorted.join(', ')}\n` +
      `Actual: ${actualSorted.join(', ')}`,
    )
  }
}

function attributeValue(tag, name) {
  const match = tag.match(new RegExp(`\\b${name}=(["'])(.*?)\\1`, 'i'))
  return match?.[2]
}

function canonicalLinks(html) {
  return [...(html.matchAll(/<link\b[^>]*>/gi) ?? [])]
    .map((match) => match[0])
    .filter((tag) => attributeValue(tag, 'rel')?.toLowerCase().split(/\s+/).includes('canonical'))
}

function robotsMeta(html) {
  return [...(html.matchAll(/<meta\b[^>]*>/gi) ?? [])]
    .map((match) => match[0])
    .filter((tag) => attributeValue(tag, 'name')?.toLowerCase() === 'robots')
}

function openGraphUrlMeta(html) {
  return [...(html.matchAll(/<meta\b[^>]*>/gi) ?? [])]
    .map((match) => match[0])
    .filter((tag) => attributeValue(tag, 'property')?.toLowerCase() === 'og:url')
}

function structuredDataEntries(html, context) {
  const matches = [...html.matchAll(
    /<script\b(?=[^>]*\btype=(["'])application\/ld\+json\1)[^>]*>([\s\S]*?)<\/script>/gi,
  )]
  const entries = matches.flatMap((match) => {
    try {
      const value = JSON.parse(match[2])
      return Array.isArray(value) ? value : [value]
    }
    catch (error) {
      fail(`Invalid JSON-LD in ${context}: ${error.message}`)
    }
  })
  const serialized = entries.map((entry) => JSON.stringify(entry))
  if (new Set(serialized).size !== serialized.length) {
    fail(`Duplicate JSON-LD data in ${context}`)
  }

  const ids = flattenStructuredData(entries)
    .map((entry) => entry['@id'])
    .filter(Boolean)
  if (new Set(ids).size !== ids.length) {
    fail(`Duplicate JSON-LD @id in ${context}`)
  }

  return entries
}

function flattenStructuredData(value) {
  if (Array.isArray(value)) {
    return value.flatMap(flattenStructuredData)
  }
  if (!value || typeof value !== 'object') {
    return []
  }
  if (Array.isArray(value['@graph'])) {
    return flattenStructuredData(value['@graph'])
  }
  return [value]
}

function metaTags(html, property) {
  return [...html.matchAll(/<meta\b[^>]*>/gi)]
    .map((match) => match[0])
    .filter((tag) => attributeValue(tag, 'property')?.toLowerCase() === property)
}

function namedMetaTags(html, name) {
  return [...html.matchAll(/<meta\b[^>]*>/gi)]
    .map((match) => match[0])
    .filter((tag) => attributeValue(tag, 'name')?.toLowerCase() === name)
}

function escapeRegExp(value) {
  return value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
}

function readImageMetadata(filePath) {
  const buffer = fs.readFileSync(filePath)

  if (
    buffer.length >= 24 &&
    buffer.subarray(0, 8).equals(Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]))
  ) {
    return {
      width: buffer.readUInt32BE(16),
      height: buffer.readUInt32BE(20),
      type: 'image/png',
    }
  }

  if (buffer.length >= 10 && buffer[0] === 0xff && buffer[1] === 0xd8) {
    let offset = 2
    const frameMarkers = new Set([
      0xc0, 0xc1, 0xc2, 0xc3, 0xc5, 0xc6, 0xc7, 0xc9, 0xca, 0xcb, 0xcd, 0xce, 0xcf,
    ])

    while (offset + 4 < buffer.length) {
      if (buffer[offset] !== 0xff) {
        offset++
        continue
      }
      const marker = buffer[offset + 1]
      const length = buffer.readUInt16BE(offset + 2)
      if (frameMarkers.has(marker) && length >= 7) {
        return {
          width: buffer.readUInt16BE(offset + 7),
          height: buffer.readUInt16BE(offset + 5),
          type: 'image/jpeg',
        }
      }
      if (marker === 0xda || marker === 0xd9 || length < 2) {
        break
      }
      offset += 2 + length
    }
  }

  if (
    buffer.length >= 30 &&
    buffer.toString('ascii', 0, 4) === 'RIFF' &&
    buffer.toString('ascii', 8, 12) === 'WEBP'
  ) {
    const format = buffer.toString('ascii', 12, 16)
    if (format === 'VP8X') {
      return {
        width: 1 + buffer.readUIntLE(24, 3),
        height: 1 + buffer.readUIntLE(27, 3),
        type: 'image/webp',
      }
    }
    if (format === 'VP8 ' && buffer.subarray(23, 26).equals(Buffer.from([0x9d, 0x01, 0x2a]))) {
      return {
        width: buffer.readUInt16LE(26) & 0x3fff,
        height: buffer.readUInt16LE(28) & 0x3fff,
        type: 'image/webp',
      }
    }
    if (format === 'VP8L' && buffer[20] === 0x2f) {
      const bits = buffer.readUInt32LE(21)
      return {
        width: (bits & 0x3fff) + 1,
        height: ((bits >>> 14) & 0x3fff) + 1,
        type: 'image/webp',
      }
    }
  }

  return undefined
}

function validateMetadataConsistency(html, context) {
  const entries = structuredDataEntries(html, context)
  const imageTags = metaTags(html, 'og:image')
  if (imageTags.length !== 1) {
    fail(`Expected exactly one og:image for ${context}, found ${imageTags.length}`)
  }
  const imageUrl = attributeValue(imageTags[0], 'content')

  for (const entry of flattenStructuredData(entries)) {
    if (typeof entry.image === 'string' && entry.image !== imageUrl) {
      fail(`Structured image for ${context} is ${entry.image}, expected ${imageUrl}`)
    }
  }

  const widthTags = metaTags(html, 'og:image:width')
  const heightTags = metaTags(html, 'og:image:height')
  const typeTags = metaTags(html, 'og:image:type')
  if (widthTags.length > 1 || heightTags.length > 1 || typeTags.length > 1) {
    fail(`Duplicate OG image metadata in ${context}`)
  }
  if (widthTags.length !== heightTags.length) {
    fail(`Incomplete OG image dimensions in ${context}`)
  }

  if (widthTags.length === 1 && imageUrl?.startsWith(`${SITE_URL}/`)) {
    const imagePath = path.join(distDir, new URL(imageUrl).pathname.replace(/^\//, ''))
    const metadata = fs.existsSync(imagePath) ? readImageMetadata(imagePath) : undefined
    if (!metadata) {
      fail(`Cannot read local OG image metadata for ${imageUrl}`)
    }

    if (
      Number(attributeValue(widthTags[0], 'content')) !== metadata.width ||
      Number(attributeValue(heightTags[0], 'content')) !== metadata.height
    ) {
      fail(`OG image dimensions in ${context} do not match ${imageUrl}`)
    }
    if (
      typeTags.length === 1 &&
      attributeValue(typeTags[0], 'content') !== metadata.type
    ) {
      fail(`OG image type in ${context} does not match ${imageUrl}`)
    }
  }
}

function structuredUrl(value) {
  if (typeof value === 'string') {
    return value
  }

  if (value && typeof value === 'object' && !Array.isArray(value)) {
    return value.url ?? value['@id']
  }

  return undefined
}

function walkFiles(directory) {
  return fs.readdirSync(directory, { withFileTypes: true }).flatMap((entry) => {
    const entryPath = path.join(directory, entry.name)
    return entry.isDirectory() ? walkFiles(entryPath) : [entryPath]
  })
}

function xmlUnescape(value) {
  return value
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&apos;/g, "'")
    .replace(/&amp;/g, '&')
}

function parseSitemap(xml) {
  const entries = [...xml.matchAll(/<url>([\s\S]*?)<\/url>/g)].map((match) => {
    const block = match[1]
    const values = {}

    for (const name of ['loc', 'lastmod', 'changefreq', 'priority']) {
      const matches = [...block.matchAll(new RegExp(`<${name}>([\\s\\S]*?)</${name}>`, 'g'))]
      if (matches.length > 1) {
        fail(`Sitemap entry has duplicate <${name}> tags`)
      }
      if (matches.length === 1) {
        values[name] = xmlUnescape(matches[0][1])
      }
    }

    if (!values.loc) {
      fail('Sitemap entry is missing <loc>')
    }

    return values
  })

  const urlCount = (xml.match(/<url>/g) ?? []).length
  if (entries.length !== urlCount) {
    fail(`Parsed ${entries.length} sitemap URL blocks from ${urlCount} tags`)
  }

  return entries
}

function parseRouterPaths() {
  const source = readFile(path.join(websiteDir, 'src', 'router', 'routes.ts'))
  return [...source.matchAll(/\bpath:\s*(['"])(.*?)\1/g)].map((match) => match[2])
}

function withoutTrailingSlash(routePath) {
  return routePath === '/' ? routePath : routePath.replace(/\/$/, '')
}

function canonicalUrlByPath() {
  const canonicalByPath = new Map()

  for (const route of [
    ...INDEXABLE_STATIC_ROUTES,
    ...NON_INDEXABLE_STATIC_ROUTES,
    ...getBlogRouteEntries(),
  ]) {
    const canonicalUrl = `${SITE_URL}${route.path}`
    canonicalByPath.set(route.path, canonicalUrl)
    canonicalByPath.set(withoutTrailingSlash(route.path), canonicalUrl)
  }

  return canonicalByPath
}

function validateRouteManifest() {
  const allRoutes = [
    ...INDEXABLE_STATIC_ROUTES,
    ...NON_INDEXABLE_STATIC_ROUTES,
    ...getBlogRouteEntries(),
  ]
  const routePaths = allRoutes.map((route) => route.path)

  for (const route of allRoutes) {
    assertCanonicalRoutePath(route.path, 'Manifest')
  }

  if (new Set(routePaths).size !== routePaths.length) {
    fail('Route manifest contains duplicate canonical paths')
  }
}

function validateRouterDrift() {
  const routerPaths = parseRouterPaths()
  const concreteManifestPaths = [
    ...INDEXABLE_STATIC_ROUTES,
    ...NON_INDEXABLE_STATIC_ROUTES,
  ].map((route) => withoutTrailingSlash(route.path))
  const concreteRouterPaths = routerPaths.filter((routePath) => !routePath.includes(':'))
  const dynamicRouterPaths = routerPaths.filter((routePath) => routePath.includes(':'))

  assertExactItems(concreteRouterPaths, concreteManifestPaths, 'Router and route manifest concrete routes')

  if (!dynamicRouterPaths.includes('/blog/:slug')) {
    fail('Router is missing the /blog/:slug route required by generated blog entries')
  }

  assertExactItems(
    dynamicRouterPaths,
    ['/blog/:slug', '/:pathMatch(.*)*'],
    'Router dynamic routes',
  )
}

function validateExpectedHtmlFiles() {
  const prerenderPaths = getPrerenderRoutePaths()
  const expectedHtmlFiles = prerenderPaths.map(routeToHtmlPath)
  const fallback404File = path.join(distDir, '404.html')
  expectedHtmlFiles.push(fallback404File)

  const actualHtmlFiles = walkFiles(distDir).filter((filePath) => filePath.endsWith('.html'))
  assertExactItems(actualHtmlFiles, expectedHtmlFiles, 'Expected dist HTML files')

  for (const filePath of expectedHtmlFiles) {
    readFile(filePath)
  }
}

function validateIndexableHtml(sitemapEntries, entriesByUrl) {
  const indexableRoutes = [...INDEXABLE_STATIC_ROUTES, ...getBlogRouteEntries()]
  const canonicalBySlashlessPath = canonicalUrlByPath()

  for (const route of indexableRoutes) {
    const html = readFile(routeToHtmlPath(route.path))
    const links = canonicalLinks(html)
    const expectedUrl = `${SITE_URL}${route.path}`

    if (links.length !== 1) {
      fail(`Expected exactly one canonical link for ${route.path}, found ${links.length}`)
    }

    const canonicalUrl = attributeValue(links[0], 'href')
    if (canonicalUrl !== expectedUrl) {
      fail(`Canonical for ${route.path} is ${canonicalUrl}, expected ${expectedUrl}`)
    }

    const sitemapEntry = entriesByUrl.get(expectedUrl)
    if (!sitemapEntry) {
      fail(`Canonical ${expectedUrl} is missing from sitemap`)
    }
    if (canonicalUrl !== sitemapEntry.loc) {
      fail(`Canonical ${canonicalUrl} does not match sitemap URL ${sitemapEntry.loc}`)
    }

    const ogUrls = openGraphUrlMeta(html)
    if (ogUrls.length !== 1) {
      fail(`Expected exactly one og:url for ${route.path}, found ${ogUrls.length}`)
    }

    const ogUrl = attributeValue(ogUrls[0], 'content')
    if (ogUrl !== canonicalUrl) {
      fail(`og:url for ${route.path} is ${ogUrl}, expected ${canonicalUrl}`)
    }

    for (const entry of structuredDataEntries(html, route.path)) {
      validateStructuredDataUrlPolicy(
        entry,
        canonicalUrl,
        canonicalBySlashlessPath,
        route.path,
        true,
      )
    }
    validateMetadataConsistency(html, route.path)

    validateInternalHrefPolicy(html, canonicalBySlashlessPath, route.path)

    const manifestEntry = sitemapEntries.find((entry) => entry.url === expectedUrl)
    if (!manifestEntry) {
      fail(`Indexable route ${route.path} is missing from sitemap entries`)
    }
  }
}

function validateStructuredDataUrlPolicy(
  entry,
  canonicalUrl,
  canonicalByPath,
  context,
  isRoot = false,
) {
  if (!entry || typeof entry !== 'object') {
    return
  }

  if (
    isRoot &&
    entry['@type'] === 'BreadcrumbList' &&
    Array.isArray(entry.itemListElement)
  ) {
    const lastItem = entry.itemListElement.at(-1)
    if (lastItem && typeof lastItem === 'object' && 'item' in lastItem) {
      const lastItemUrl = structuredUrl(lastItem.item)
      if (lastItemUrl !== canonicalUrl) {
        fail(`Final breadcrumb URL for ${context} is ${lastItemUrl}, expected ${canonicalUrl}`)
      }
    }
  }

  if (isRoot) {
    for (const key of ['url', 'mainEntityOfPage']) {
      if (key in entry) {
        const pageUrl = structuredUrl(entry[key])
        if (pageUrl !== canonicalUrl) {
          fail(`Structured data ${key} for ${context} is ${pageUrl}, expected ${canonicalUrl}`)
        }
      }
    }
  }

  for (const [key, value] of Object.entries(entry)) {
    if (['url', 'mainEntityOfPage', 'item'].includes(key)) {
      const urlValue = structuredUrl(value)
      if (urlValue?.startsWith(SITE_URL)) {
        const parsedUrl = new URL(urlValue)
        const expectedUrl = canonicalByPath.get(parsedUrl.pathname)
        if (!expectedUrl) {
          fail(`Structured data ${key} in ${context} resolves to unknown route ${urlValue}`)
        }
        if (expectedUrl !== urlValue) {
          fail(`Structured data ${key} in ${context} uses non-canonical URL ${urlValue}`)
        }
      }
    }

    if (value && typeof value === 'object') {
      const values = Array.isArray(value) ? value : [value]
      for (const child of values) {
        validateStructuredDataUrlPolicy(child, canonicalUrl, canonicalByPath, context)
      }
    }
  }
}

function validateInternalHrefPolicy(html, canonicalByPath, context) {
  for (const match of html.matchAll(/\bhref=(["'])(.*?)\1/gi)) {
    const href = match[2]
    let url
    try {
      url = new URL(href, SITE_URL)
    }
    catch {
      fail(`Invalid href in ${context}: ${href}`)
    }

    if (url.origin !== SITE_URL) {
      continue
    }

    const canonicalUrl = canonicalByPath.get(url.pathname)
    if (canonicalUrl && url.pathname !== new URL(canonicalUrl).pathname) {
      fail(`Internal href in ${context} uses non-canonical target ${href}`)
    }
  }
}

function validateNoindexPages() {
  const canonicalBySlashlessPath = canonicalUrlByPath()

  for (const route of NON_INDEXABLE_STATIC_ROUTES) {
    const htmlFiles = [routeToHtmlPath(route.path)]

    if (withoutTrailingSlash(route.path) === '/404') {
      htmlFiles.push(path.join(distDir, '404.html'))
    }

    for (const htmlFile of htmlFiles) {
      const html = readFile(htmlFile)
      const meta = robotsMeta(html)
      if (meta.length !== 1) {
        fail(`Expected exactly one robots meta tag in ${htmlFile}, found ${meta.length}`)
      }

      const robots = attributeValue(meta[0], 'content')?.toLowerCase().split(/\s*,\s*/)
      if (!robots?.includes('noindex') || !robots.includes('nofollow')) {
        fail(`Expected ${htmlFile} to be noindex, nofollow`)
      }
      if (canonicalLinks(html).length !== 0 || openGraphUrlMeta(html).length !== 0) {
        fail(`Noindex page ${htmlFile} must not include canonical or og:url metadata`)
      }

      validateMetadataConsistency(html, htmlFile)
      validateInternalHrefPolicy(html, canonicalBySlashlessPath, htmlFile)
    }
  }
}

function validateSitemap(sitemapEntries) {
  const sitemapXml = readFile(path.join(distDir, 'sitemap.xml'))
  const parsedEntries = parseSitemap(sitemapXml)
  const parsedByUrl = new Map(parsedEntries.map((entry) => [entry.loc, entry]))

  if (parsedByUrl.size !== parsedEntries.length) {
    fail('Sitemap contains duplicate URL entries')
  }

  assertExactItems(
    parsedEntries.map((entry) => entry.loc),
    sitemapEntries.map((entry) => entry.url),
    'Sitemap URLs',
  )

  for (const entry of sitemapEntries) {
    const parsed = parsedByUrl.get(entry.url)
    if (!parsed) {
      continue
    }

    for (const name of ['lastmod', 'changefreq', 'priority']) {
      if (parsed[name] !== entry[name]) {
        fail(
          `Sitemap ${name} for ${entry.url} is ${JSON.stringify(parsed[name])}, ` +
          `expected ${JSON.stringify(entry[name])}`,
        )
      }
    }
  }

  for (const entry of parsedEntries) {
    const url = new URL(entry.loc)
    if (url.origin !== SITE_URL) {
      fail(`Sitemap URL is not absolute on the canonical origin: ${entry.loc}`)
    }
    if (url.pathname === '/404' || url.pathname === '/404/' || url.pathname === '/404.html') {
      fail(`Sitemap must not include a 404 or 404 redirect variant: ${entry.loc}`)
    }
    if (url.pathname !== '/' && !url.pathname.endsWith('/')) {
      fail(`Sitemap contains a non-canonical redirect variant: ${entry.loc}`)
    }
  }

  return parsedByUrl
}

function validateRepresentativeContent() {
  const homepageHtml = readFile(routeToHtmlPath('/'))
  const compareHtml = readFile(routeToHtmlPath('/compare/google-authenticator/'))
  const blogIndexHtml = readFile(routeToHtmlPath('/blog/'))
  const blogDetailRoute = getBlogRouteEntries()[0]

  assertIncludes(homepageHtml, 'Why TwoFac?', 'homepage HTML')
  assertIncludes(homepageHtml, '<title>Open Source Cross-Platform 2FA | TwoFac</title>', 'homepage head')
  assertIncludes(homepageHtml, 'name="description"', 'homepage head')
  assertIncludes(compareHtml, '<title>TwoFac vs Google Authenticator: Best Open Source 2FA Alternative (2026) | TwoFac</title>', 'compare page head')
  assertIncludes(compareHtml, 'TwoFac vs Google Authenticator at a Glance', 'compare page HTML')
  assertIncludes(blogIndexHtml, '>Blog</h1>', 'blog index HTML')

  if (blogDetailRoute) {
    const blogDetailHtml = readFile(routeToHtmlPath(blogDetailRoute.path))
    assertIncludes(blogDetailHtml, 'property="og:type" content="article"', 'blog detail head')
    assertIncludes(blogDetailHtml, 'article:published_time', 'blog detail head')
    assertIncludes(blogDetailHtml, '<article', 'blog detail HTML')
  }

  const generatedBlogs = JSON.parse(readFile(blogsFile))
  for (const blog of generatedBlogs) {
    const html = readFile(routeToHtmlPath(`/blog/${blog.slug}/`))
    const articleAuthorTags = metaTags(html, 'article:author')
    const ogImageAltTags = metaTags(html, 'og:image:alt')
    const twitterImageAltTags = namedMetaTags(html, 'twitter:image:alt')
    const article = flattenStructuredData(
      structuredDataEntries(html, `/blog/${blog.slug}/`),
    ).find((entry) => entry['@type'] === 'BlogPosting')

    if (!blog.author || !blog.authorUrl) {
      fail(`Blog ${blog.slug} is missing explicit author metadata`)
    }
    const authorMeta = articleAuthorTags.length === 1
      ? attributeValue(articleAuthorTags[0], 'content')
      : undefined
    if (
      authorMeta !== blog.authorUrl ||
      article?.author?.name !== blog.author ||
      article?.author?.url !== blog.authorUrl
    ) {
      fail(`Explicit author metadata for blog ${blog.slug} is inconsistent`)
    }

    const visibleAuthorPattern = new RegExp(
      `<a\\b(?=[^>]*\\bhref="${escapeRegExp(blog.authorUrl)}")` +
      `(?=[^>]*\\brel="author")[^>]*>\\s*${escapeRegExp(blog.author)}\\s*</a>`,
    )
    if (!visibleAuthorPattern.test(html) || !html.includes('class="blog-author"')) {
      fail(`Blog ${blog.slug} is missing its visible author byline`)
    }

    if (
      !blog.coverAlt ||
      ogImageAltTags.length !== 1 ||
      attributeValue(ogImageAltTags[0], 'content') !== blog.coverAlt ||
      twitterImageAltTags.length !== 1 ||
      attributeValue(twitterImageAltTags[0], 'content') !== blog.coverAlt
    ) {
      fail(`Social image alt text for blog ${blog.slug} does not match coverAlt`)
    }
  }
}

validateRouteManifest()
validateRouterDrift()
validateExpectedHtmlFiles()

const sitemapEntries = getSitemapEntries()
const entriesByUrl = validateSitemap(sitemapEntries)
validateIndexableHtml(sitemapEntries, entriesByUrl)
validateNoindexPages()
validateRepresentativeContent()

console.log(
  `Validated ${getPrerenderRoutePaths().length} prerendered route(s), ` +
  `${sitemapEntries.length} sitemap URL(s), canonicals, and 404 indexing policy`,
)
