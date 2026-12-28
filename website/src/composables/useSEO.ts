import { useHead } from '@unhead/vue'
import { toValue, type MaybeRefOrGetter } from 'vue'

export const SITE_URL = 'https://twofac.app'
export const DEFAULT_SOCIAL_IMAGE = `${SITE_URL}/twofac-social-card.png`

const DEFAULT_SOCIAL_IMAGE_ALT =
  'TwoFac — secure, open-source two-factor authentication across platforms'
const JSON_LD_SCRIPT_KEY = 'twofac-structured-data'

type SEOValue<T> = MaybeRefOrGetter<T>
export type JsonLd = Record<string, unknown>

export interface BreadcrumbItem {
  name: string
  path: string
}

export function absoluteUrl(value: string): string {
  return new URL(value, `${SITE_URL}/`).toString()
}

export function normalizeCanonicalUrl(value: string): string {
  const url = new URL(value, `${SITE_URL}/`)

  url.search = ''
  url.hash = ''
  url.pathname = url.pathname.replace(/\/+/g, '/').replace(/\/+$/, '') || '/'
  if (url.pathname !== '/') {
    url.pathname += '/'
  }

  return url.toString()
}

export function createBreadcrumbList(items: readonly BreadcrumbItem[]): JsonLd {
  return {
    '@type': 'BreadcrumbList',
    itemListElement: items.map((item, index) => ({
      '@type': 'ListItem',
      position: index + 1,
      name: item.name,
      item: normalizeCanonicalUrl(item.path),
    })),
  }
}

function imageTypeFromUrl(url: string): string | undefined {
  const extension = new URL(url).pathname.split('.').pop()?.toLowerCase()

  switch (extension) {
    case 'avif':
      return 'image/avif'
    case 'gif':
      return 'image/gif'
    case 'jpeg':
    case 'jpg':
      return 'image/jpeg'
    case 'png':
      return 'image/png'
    case 'webp':
      return 'image/webp'
    default:
      return undefined
  }
}

function prepareJsonLd(value: JsonLd | JsonLd[]): JsonLd {
  if (!Array.isArray(value)) {
    return {
      '@context': 'https://schema.org',
      ...value,
    }
  }

  return {
    '@context': 'https://schema.org',
    '@graph': value.map(({ '@context': _context, ...entry }) => entry),
  }
}

export function useSEO(options: {
  title: SEOValue<string>
  description: SEOValue<string>
  ogImage?: SEOValue<string | undefined>
  ogImageAlt?: SEOValue<string | undefined>
  ogImageWidth?: SEOValue<number | undefined>
  ogImageHeight?: SEOValue<number | undefined>
  ogImageType?: SEOValue<string | undefined>
  canonicalPath?: SEOValue<string | undefined>
  noindex?: SEOValue<boolean | undefined>
  ogType?: SEOValue<string | undefined>
  publishedTime?: SEOValue<string | undefined>
  modifiedTime?: SEOValue<string | undefined>
  author?: SEOValue<string | undefined>
  articleModifiedTime?: SEOValue<string | undefined>
  articleAuthor?: SEOValue<string | undefined>
  jsonLd?: SEOValue<JsonLd | JsonLd[] | undefined>
  structuredData?: SEOValue<JsonLd | JsonLd[] | undefined>
}) {
  useHead(() => {
    const title = toValue(options.title)
    const description = toValue(options.description)
    const configuredImage = toValue(options.ogImage)?.trim()
    const canonicalPath = toValue(options.canonicalPath)?.trim()
    const noindex = toValue(options.noindex) ?? false
    const ogType = toValue(options.ogType) ?? 'website'
    const publishedTime = toValue(options.publishedTime)
    const modifiedTime =
      toValue(options.modifiedTime) ?? toValue(options.articleModifiedTime)
    const author = toValue(options.author) ?? toValue(options.articleAuthor)
    const jsonLd = toValue(options.jsonLd) ?? toValue(options.structuredData)

    const image = configuredImage || DEFAULT_SOCIAL_IMAGE
    const resolvedImage = absoluteUrl(image)
    const isDefaultImage = resolvedImage === DEFAULT_SOCIAL_IMAGE
    const imageAlt =
      toValue(options.ogImageAlt)?.trim() ||
      (isDefaultImage ? DEFAULT_SOCIAL_IMAGE_ALT : `${title} cover image`)
    const imageWidth =
      toValue(options.ogImageWidth) ?? (isDefaultImage ? 1200 : undefined)
    const imageHeight =
      toValue(options.ogImageHeight) ?? (isDefaultImage ? 630 : undefined)
    const imageType =
      toValue(options.ogImageType)?.trim() || imageTypeFromUrl(resolvedImage)
    const canonicalUrl =
      noindex || !canonicalPath ? undefined : normalizeCanonicalUrl(canonicalPath)
    const fullTitle = `${title} | TwoFac`

    const serializedJsonLd = jsonLd
      ? JSON.stringify(prepareJsonLd(jsonLd)).replaceAll('<', '\\u003c')
      : undefined

    return {
      title: fullTitle,
      meta: [
        { name: 'description', content: description },
        { name: 'robots', content: noindex ? 'noindex, nofollow' : 'index, follow' },
        { property: 'og:site_name', content: 'TwoFac' },
        { property: 'og:locale', content: 'en_US' },
        { property: 'og:title', content: fullTitle },
        { property: 'og:description', content: description },
        { property: 'og:image', content: resolvedImage },
        ...(imageWidth
          ? [{ property: 'og:image:width', content: String(imageWidth) }]
          : []),
        ...(imageHeight
          ? [{ property: 'og:image:height', content: String(imageHeight) }]
          : []),
        ...(imageType ? [{ property: 'og:image:type', content: imageType }] : []),
        { property: 'og:image:alt', content: imageAlt },
        { property: 'og:type', content: ogType },
        ...(canonicalUrl ? [{ property: 'og:url', content: canonicalUrl }] : []),
        ...(publishedTime
          ? [{ property: 'article:published_time', content: publishedTime }]
          : []),
        ...(modifiedTime
          ? [{ property: 'article:modified_time', content: modifiedTime }]
          : []),
        ...(author ? [{ property: 'article:author', content: author }] : []),
        { name: 'twitter:card', content: 'summary_large_image' },
        { name: 'twitter:title', content: fullTitle },
        { name: 'twitter:description', content: description },
        { name: 'twitter:image', content: resolvedImage },
        { name: 'twitter:image:alt', content: imageAlt },
      ],
      link: canonicalUrl ? [{ rel: 'canonical', href: canonicalUrl }] : [],
      script: serializedJsonLd
        ? [
            {
              key: JSON_LD_SCRIPT_KEY,
              type: 'application/ld+json',
              innerHTML: serializedJsonLd,
            },
          ]
        : [],
    }
  })
}
