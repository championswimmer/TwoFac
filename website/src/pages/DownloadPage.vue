<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import MainLayout from '../layouts/MainLayout.vue'
import {
  createBreadcrumbList,
  DEFAULT_SOCIAL_IMAGE,
  SITE_URL,
  useSEO,
} from '../composables/useSEO'
import storeLinks from '../data/store-links.json'

const description =
  'Download TwoFac for Android, iOS, macOS, Windows, Linux, Web, CLI, and wearables. Free, open-source two-factor authentication for every platform.'

useSEO({
  title: 'Download',
  description,
  canonicalPath: '/download',
  jsonLd: [
    {
      '@type': 'SoftwareApplication',
      '@id': `${SITE_URL}/#software`,
      name: 'TwoFac',
      description,
      url: `${SITE_URL}/download/`,
      image: DEFAULT_SOCIAL_IMAGE,
      applicationCategory: 'SecurityApplication',
      applicationSubCategory: 'Authenticator',
      operatingSystem:
        'Android, iOS, macOS, Windows, Linux, Web, Wear OS, watchOS, Chrome, Firefox',
      isAccessibleForFree: true,
      codeRepository: 'https://github.com/championswimmer/TwoFac',
      downloadUrl: `${SITE_URL}/download/`,
      license: 'https://opensource.org/license/mit',
      offers: {
        '@type': 'Offer',
        price: '0',
        priceCurrency: 'USD',
      },
      publisher: { '@id': `${SITE_URL}/#organization` },
    },
    createBreadcrumbList([
      { name: 'Home', path: '/' },
      { name: 'Download', path: '/download' },
    ]),
  ],
})

interface ReleaseAsset {
  baseName: string
  extension: string
}

interface ResolvedRelease {
  tag: string
  version: string
  assetUrls: Record<string, string>
}

interface DownloadCard {
  icon: string
  name: string
  description: string
  link?: string
  linkText: string
  external?: boolean
  releaseAsset?: ReleaseAsset
}

const cliInstallCommand = 'curl -fsSL https://twofac.app/install.sh | bash -s --'
const releasesUrl = 'https://github.com/championswimmer/TwoFac/releases'
const latestReleaseApiUrl =
  'https://api.github.com/repos/championswimmer/TwoFac/releases/latest'
const latestRelease = ref<ResolvedRelease | null>(null)
const releaseState = ref<'loading' | 'ready' | 'error'>('loading')

async function resolveLatestRelease() {
  try {
    const response = await fetch(latestReleaseApiUrl, {
      headers: { Accept: 'application/vnd.github+json' },
    })
    if (!response.ok) {
      throw new Error(`GitHub Releases request failed with ${response.status}`)
    }

    const data = (await response.json()) as { tag_name?: unknown; assets?: unknown }
    const tag = typeof data.tag_name === 'string' ? data.tag_name.trim() : ''
    const version = tag.startsWith('v') ? tag.slice(1) : tag
    if (!tag || !version) {
      throw new Error('GitHub Releases response did not include a tag')
    }

    const assetUrls: Record<string, string> = {}
    if (Array.isArray(data.assets)) {
      for (const asset of data.assets) {
        if (!asset || typeof asset !== 'object') {
          continue
        }
        const candidate = asset as { name?: unknown; browser_download_url?: unknown }
        if (
          typeof candidate.name === 'string' &&
          typeof candidate.browser_download_url === 'string'
        ) {
          assetUrls[candidate.name] = candidate.browser_download_url
        }
      }
    }

    latestRelease.value = { tag, version, assetUrls }
    releaseState.value = 'ready'
  } catch {
    releaseState.value = 'error'
  }
}

function releaseAssetUrl(asset: ReleaseAsset, release: ResolvedRelease) {
  const versionedName = `${asset.baseName}-${release.version}.${asset.extension}`
  const legacyName = `${asset.baseName}.${asset.extension}`
  return release.assetUrls[versionedName] ?? release.assetUrls[legacyName]
}

function resolveDownloadCard(card: DownloadCard): DownloadCard {
  if (!card.releaseAsset) {
    return card
  }

  if (releaseState.value === 'loading') {
    return { ...card, link: undefined, linkText: 'Loading latest release…' }
  }

  if (releaseState.value === 'error' || !latestRelease.value) {
    return { ...card, link: releasesUrl, linkText: 'View releases' }
  }

  const assetUrl = releaseAssetUrl(card.releaseAsset, latestRelease.value)
  return assetUrl
    ? { ...card, link: assetUrl }
    : { ...card, link: releasesUrl, linkText: 'View releases' }
}

const downloadCategories: { title: string; icon: string; cards: DownloadCard[] }[] = [
  {
    title: 'Mobile',
    icon: 'fa-solid fa-mobile-screen-button',
    cards: [
      {
        icon: 'fa-brands fa-android',
        name: 'Android',
        description: 'Full-featured 2FA app with biometric lock and Wear OS companion.',
        link: storeLinks.android_play_store ?? '#',
        linkText: 'Google Play',
        external: true,
      },
      {
        icon: 'fa-brands fa-apple',
        name: 'iOS',
        description: 'Native iOS app with Face ID / Touch ID and watchOS companion.',
        link: storeLinks.ios_app_store ?? '#',
        linkText: 'App Store',
        external: true,
      },
    ],
  },
  {
    title: 'Desktop',
    icon: 'fa-solid fa-desktop',
    cards: [
      {
        icon: 'fa-brands fa-apple',
        name: 'macOS',
        description: 'Native desktop GUI for Apple Silicon, packaged as a DMG.',
        linkText: 'Download DMG',
        external: true,
        releaseAsset: {
          baseName: 'twofac-macos-gui-arm64',
          extension: 'dmg',
        },
      },
      {
        icon: 'fa-brands fa-windows',
        name: 'Windows',
        description: 'Windows x64 desktop GUI installer packaged as an MSI.',
        linkText: 'Download MSI',
        external: true,
        releaseAsset: {
          baseName: 'twofac-windows-gui-x64',
          extension: 'msi',
        },
      },
      {
        icon: 'fa-brands fa-linux',
        name: 'Linux',
        description: 'Linux x64 desktop GUI package for Debian-based distributions.',
        linkText: 'Download DEB',
        external: true,
        releaseAsset: {
          baseName: 'twofac-linux-gui-x64',
          extension: 'deb',
        },
      },
    ],
  },
  {
    title: 'Web',
    icon: 'fa-solid fa-globe',
    cards: [
      {
        icon: 'fa-solid fa-globe',
        name: 'PWA',
        description: 'Install TwoFac as a Progressive Web App in any modern browser.',
        link: 'https://web.twofac.app',
        linkText: 'Open Web App',
        external: true,
      },
      {
        icon: 'fa-brands fa-chrome',
        name: 'Chrome Extension',
        description: 'Access your 2FA codes directly from the Chrome toolbar.',
        link: storeLinks.chrome_web_store ?? '#',
        linkText: 'Chrome Web Store',
        external: true,
      },
      {
        icon: 'fa-brands fa-firefox-browser',
        name: 'Firefox Extension',
        description: 'Access your 2FA codes directly from the Firefox toolbar.',
        link: storeLinks.firefox_addons ?? '#',
        linkText: 'Firefox Add-ons',
        external: true,
      },
    ],
  },
  {
    title: 'CLI',
    icon: 'fa-solid fa-terminal',
    cards: [
      {
        icon: 'fa-brands fa-apple',
        name: 'macOS CLI (arm64)',
        description: 'Native CLI binary for Apple Silicon Macs.',
        linkText: 'Download arm64',
        external: true,
        releaseAsset: {
          baseName: 'twofac-macos-cli-arm64',
          extension: 'tar.gz',
        },
      },
      {
        icon: 'fa-brands fa-windows',
        name: 'Windows CLI',
        description: 'Native CLI binary for Windows x64.',
        linkText: 'Download x64',
        external: true,
        releaseAsset: {
          baseName: 'twofac-windows-cli-x64',
          extension: 'exe',
        },
      },
      {
        icon: 'fa-brands fa-linux',
        name: 'Linux CLI',
        description: 'Native CLI binary for Linux x64.',
        linkText: 'Download x64',
        external: true,
        releaseAsset: {
          baseName: 'twofac-linux-cli-x64',
          extension: 'tar.gz',
        },
      },
    ],
  },
  {
    title: 'Wearables',
    icon: 'fa-solid fa-clock',
    cards: [
      {
        icon: 'fa-solid fa-clock',
        name: 'Wear OS',
        description: 'Bundled with the Android app. Syncs codes automatically.',
        link: '#',
        linkText: 'Included with Android',
      },
      {
        icon: 'fa-solid fa-clock',
        name: 'watchOS',
        description: 'Bundled with the iOS app. Syncs codes automatically.',
        link: '#',
        linkText: 'Included with iOS',
      },
    ],
  },
]

const categories = computed(() =>
  downloadCategories.map((category) => ({
    ...category,
    cards: category.cards.map(resolveDownloadCard),
  })),
)

onMounted(() => {
  void resolveLatestRelease()
})
</script>

<template>
  <MainLayout>
    <!-- Header -->
    <section class="border-b border-secondary-200 bg-secondary-100 py-8 sm:py-10 dark:border-secondary-800 dark:bg-secondary-900">
      <div class="mx-auto max-w-7xl px-4 text-center sm:px-6 lg:px-8">
        <h1 class="text-3xl font-bold tracking-tight text-secondary-900 dark:text-secondary-50 sm:text-4xl">
          Download TwoFac
        </h1>
        <p class="mx-auto mt-2 max-w-2xl text-lg text-secondary-700 dark:text-secondary-300">
          Free, open-source 2FA for every platform. Pick yours and get started in seconds.
        </p>
        <p
          v-if="releaseState === 'error'"
          role="status"
          class="mx-auto mt-3 max-w-2xl text-sm text-secondary-600 dark:text-secondary-400"
        >
          Direct download links are temporarily unavailable. Use the release page buttons
          below to find the latest files.
        </p>
      </div>
    </section>

    <div class="mx-auto max-w-7xl px-4 py-6 sm:px-6 sm:py-8 lg:px-8">
      <div class="space-y-6">
        <section v-for="category in categories" :key="category.title">
          <h2
            class="text-xl font-bold tracking-tight text-secondary-900 dark:text-white"
          >
            <i :class="category.icon" class="mr-2" aria-hidden="true" />{{ category.title }}
          </h2>

          <div class="mt-2 grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3">
            <div
              v-for="card in category.cards"
              :key="card.name"
              class="flex flex-col rounded-xl border border-secondary-200 bg-secondary-50 p-4 transition-colors hover:bg-secondary-100 dark:border-secondary-700 dark:bg-secondary-900 dark:hover:bg-secondary-800"
            >
              <div class="flex items-center gap-3">
                <div class="text-3xl text-primary-600 dark:text-primary-400"><i :class="card.icon" aria-hidden="true" /></div>
                <h3 class="text-lg font-semibold text-secondary-900 dark:text-white">
                  {{ card.name }}
                </h3>
              </div>
              <p class="mt-1 flex-1 text-sm text-secondary-600 dark:text-secondary-400">
                {{ card.description }}
              </p>
              <a
                :href="card.link"
                :target="card.link && card.external ? '_blank' : undefined"
                :rel="card.link && card.external ? 'noopener noreferrer' : undefined"
                class="mt-3 inline-flex items-center justify-center rounded-lg bg-primary-600 px-4 py-1.5 text-sm font-semibold text-white transition-colors hover:bg-primary-700"
                :class="{ 'pointer-events-none opacity-60': !card.link || card.link === '#' }"
                :aria-disabled="!card.link || card.link === '#' ? 'true' : undefined"
                :tabindex="!card.link || card.link === '#' ? -1 : undefined"
              >
                {{ card.linkText }}
              </a>
            </div>
          </div>
        </section>
      </div>

      <!-- CLI installer -->
      <section
        class="mt-6 rounded-2xl border border-primary-200 bg-primary-50 p-4 shadow-sm dark:border-primary-900 dark:bg-primary-950/40"
      >
        <div class="flex flex-col gap-2 lg:flex-row lg:items-center lg:justify-between">
          <div class="max-w-3xl">
            <h2 class="text-xl font-bold tracking-tight text-secondary-900 dark:text-white">
              <span class="text-sm font-semibold uppercase tracking-wide text-primary-700 dark:text-primary-300">CLI installer</span>
              · Install the TwoFac CLI in one command
            </h2>
            <p class="mt-1 text-sm text-secondary-700 dark:text-secondary-300">
              For macOS (Apple Silicon) and Linux x86_64, use the hosted installer to
              fetch the latest CLI release automatically.
            </p>
          </div>
          <a
            href="https://github.com/championswimmer/TwoFac/releases"
            target="_blank"
            rel="noopener noreferrer"
            class="inline-flex items-center justify-center rounded-lg border border-primary-300 px-4 py-1.5 text-sm font-semibold text-primary-700 transition-colors hover:bg-primary-100 dark:border-primary-700 dark:text-primary-300 dark:hover:bg-primary-900/60"
          >
            Manual downloads
          </a>
        </div>

        <div class="mt-3 rounded-xl bg-secondary-950 px-4 py-2.5 text-sm text-secondary-50">
          <code class="block overflow-x-auto font-mono">{{ cliInstallCommand }}</code>
        </div>

        <p class="mt-2 text-sm text-secondary-600 dark:text-secondary-400">
          Windows CLI binaries are still available from GitHub Releases as direct `.exe`
          downloads.
        </p>
      </section>

      <!-- GitHub Releases Note -->
      <div
        class="mt-6 rounded-xl border border-secondary-200 dark:border-secondary-700 bg-secondary-50 dark:bg-secondary-900 p-4 text-center"
      >
        <p class="text-secondary-700 dark:text-secondary-300">
          All desktop and CLI binaries are available on
          <a
            href="https://github.com/championswimmer/TwoFac/releases"
            target="_blank"
            rel="noopener noreferrer"
            class="font-semibold text-primary-600 dark:text-primary-400 hover:underline"
          >
            GitHub Releases
          </a>.
        </p>
      </div>
    </div>
  </MainLayout>
</template>
