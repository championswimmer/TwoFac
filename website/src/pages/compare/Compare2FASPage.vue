<script setup lang="ts">
import { RouterLink } from 'vue-router'
import { useSEO } from '../../composables/useSEO'
import ComparePageLayout from '../../components/ComparePageLayout.vue'
import type { GlanceStat, WhyChooseCard, FAQEntry, FeatureRow } from '../../components/ComparePageLayout.vue'

useSEO({
  title: 'TwoFac vs 2FAS: Best Open Source 2FA Alternative (2026)',
  description: 'In-depth comparison of TwoFac and 2FAS authenticator apps. Both are open source, but TwoFac adds native desktop apps, CLI tools, Wear OS, watchOS, and a web PWA that 2FAS lacks.',
  canonicalPath: '/compare/2fas',
})

const heroDescription = `TwoFac and 2FAS are both free, open-source authenticator apps with strong privacy credentials. The key difference?
TwoFac goes beyond mobile with native desktop apps for macOS, Windows, and Linux, a powerful CLI tool, a web PWA,
and Wear OS companion support — while 2FAS remains mobile-first with no standalone desktop application.`

const glanceStats: [GlanceStat, GlanceStat, GlanceStat] = [
  { value: '11+', label: 'Platforms TwoFac supports', note: 'vs mobile + browser for 2FAS' },
  { value: '$0', label: 'TwoFac — all features free', note: '2FAS charges $9.99/yr for Pass' },
  { value: 'Native', label: 'Kotlin Multiplatform', note: 'True native code on every platform' },
]

const features: FeatureRow[] = [
  { name: 'Open Source', twofac: '✓', competitor: '✓' },
  { name: 'Android App', twofac: '✓', competitor: '✓' },
  { name: 'iOS App', twofac: '✓', competitor: '✓' },
  { name: 'Desktop App (macOS/Windows/Linux)', twofac: '✓', competitor: '✗' },
  { name: 'CLI Tool', twofac: '✓', competitor: '✗' },
  { name: 'Web App (PWA)', twofac: '✓', competitor: '✗' },
  { name: 'Browser Extension', twofac: '✓', competitor: '✓' },
  { name: 'Wear OS', twofac: '✓', competitor: '✗' },
  { name: 'watchOS', twofac: '✓', competitor: '✓ (Apple Watch)' },
  { name: 'TOTP Support', twofac: '✓', competitor: '✓' },
  { name: 'HOTP Support', twofac: '✓', competitor: '✓' },
  { name: 'Encrypted Backups', twofac: '✓', competitor: '✓' },
  { name: 'Biometric Lock', twofac: '✓', competitor: '✓' },
  { name: 'Cross-Platform Sync', twofac: '✓', competitor: 'Ecosystem-locked' },
  { name: 'No Account Required', twofac: '✓', competitor: '✓' },
  { name: 'Kotlin Multiplatform (Native)', twofac: '✓', competitor: '✗' },
  { name: 'Completely Free', twofac: '✓', competitor: 'Free core / $9.99/yr Pass' },
]

const whyChooseCards: WhyChooseCard[] = [
  { icon: 'fa-solid fa-desktop', title: 'Native Desktop Apps', text: 'Standalone desktop apps for macOS, Windows, and Linux that work independently — no phone-to-browser bridge required. 2FAS has no standalone desktop app.' },
  { icon: 'fa-solid fa-terminal', title: 'Powerful CLI Tool', text: 'Generate 2FA codes from your terminal — perfect for developers and system administrators. Scriptable, pipeable, and SSH-friendly. 2FAS offers nothing comparable.' },
  { icon: 'fa-solid fa-clock', title: 'Wear OS + watchOS', text: 'Both apps support Apple Watch, but only TwoFac adds Wear OS support. View codes on your Android smartwatch without reaching for your phone.' },
  { icon: 'fa-solid fa-globe', title: 'Web PWA', text: "Access your codes from any browser without installing an extension. TwoFac's progressive web app works on any device. 2FAS has no standalone web app." },
  { icon: 'fa-solid fa-gift', title: '100% Free, No Tiers', text: 'Unlike 2FAS Pass ($9.99/yr), every TwoFac feature is free — unlimited extensions, full sync, all platforms included.' },
  { icon: 'fa-solid fa-arrows-rotate', title: 'True Cross-Platform Sync', text: 'TwoFac syncs end-to-end encrypted across Android, iOS, desktop, web, and wearables. 2FAS locks you to Google Drive (Android) or iCloud (iOS) on the free tier.' },
]

const faqs: FAQEntry[] = [
  { question: 'Can I import my 2FAS accounts into TwoFac?', answer: 'Yes. TwoFac supports importing from 2FAS via file import, making it easy to switch without losing any of your existing accounts.' },
  { question: 'Does 2FAS have a desktop app?', answer: 'No. 2FAS relies on its browser extension paired with the mobile app for computer-based workflows. There is no standalone desktop application. TwoFac offers native desktop apps for macOS, Windows, and Linux.' },
  { question: 'What does 2FAS Pass unlock?', answer: '2FAS Pass ($9.99/year) unlocks unlimited browser extension connections, cross-platform cloud sync between Android and iOS, and autofill capabilities. On the free tier, you\'re limited to a single extension connection and ecosystem-specific backups (Google Drive or iCloud). All of these features are free in TwoFac.' },
  { question: 'Both apps are open source — what makes TwoFac different?', answer: 'Both apps share the open-source ethos and strong privacy foundations. TwoFac differentiates on platform breadth (11+ platforms vs mobile + browser extension), native architecture (Kotlin Multiplatform vs React Native), cross-platform sync without ecosystem lock-in, and complete feature parity at no cost.' },
  { question: 'Which app is better for developers?', answer: 'TwoFac, hands down. The CLI tool lets you generate 2FA codes directly in the terminal, integrate with scripts, and use in SSH/CI workflows. Combined with the desktop app and browser extension, TwoFac fits naturally into a developer\'s workflow. 2FAS doesn\'t offer any CLI or desktop tools.' },
]
</script>

<template>
  <ComparePageLayout
    competitor-name="2FAS"
    canonical-path="/compare/2fas"
    :hero-description="heroDescription"
    :glance-stats="glanceStats"
    comparison-subtitle="Both apps are open source, but they differ significantly in platform coverage and feature depth."
    :features="features"
    :why-choose-cards="whyChooseCards"
    :faqs="faqs"
    cta-heading="Ready to Go Beyond Mobile?"
    cta-body="If you love 2FAS's open-source ethos but need desktop, CLI, and wearable support, TwoFac is the natural upgrade. Import your 2FAS accounts and get started in minutes."
    guide-link="/migrate/2fas/"
    guide-link-text="Migration Guide →"
  >
    <template #intro>
      <section class="bg-secondary-50 dark:bg-secondary-900 py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">What Is 2FAS?</h2>
          <div class="space-y-4">
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              2FAS (Two Factor Authentication Service) is a free, open-source authenticator app known for its clean interface and
              privacy-first philosophy. Available on Android and iOS with a browser extension for one-tap code autofill, 2FAS has
              earned a loyal following. It supports TOTP, HOTP, and Steam Guard tokens, and offers biometric app locking and
              encrypted backups via Google Drive or iCloud.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              With over 5 million downloads on Google Play, 2FAS is a solid mobile-first authenticator. However, its ecosystem
              limitations become evident for users who work across multiple device types. There is no standalone desktop application —
              2FAS relies entirely on its browser extension paired with the mobile app for computer-based workflows. The free tier
              limits you to a single browser extension connection, with the $9.99/year 2FAS Pass upgrade required for unlimited
              extensions, sync, and autofill.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              Cross-platform sync is locked to your mobile ecosystem: Android users sync via Google Drive, iOS users via iCloud.
              There is no universal cross-platform sync between Android and iOS without the paid tier.
            </p>
          </div>
        </div>
      </section>
    </template>

    <template #details>
      <section class="bg-secondary-50 dark:bg-secondary-900 py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">Platform Availability: Mobile-First vs Truly Cross-Platform</h2>
          <div class="space-y-4">
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              2FAS takes a mobile-first approach: the core experience lives on your phone, and the browser extension serves as a bridge
              to get codes on your computer. This works for basic use cases, but it means you always need your phone nearby. If your
              phone is charging in another room, you're locked out.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              TwoFac takes a different philosophy — <strong class="text-secondary-900 dark:text-white">every platform is a first-class citizen</strong>.
              Native desktop apps for macOS, Windows, and Linux run independently with their own local storage and sync. The CLI tool
              generates codes from any terminal. The PWA works in any modern browser. And companion apps for Wear OS and Apple Watch
              let you view codes on your wrist.
            </p>
          </div>
        </div>
      </section>

      <section class="py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">Security and Privacy: Two Open-Source Champions</h2>
          <div class="space-y-4">
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              Both TwoFac and 2FAS take security seriously. Both are fully open source, both offer biometric app locking, and both
              generate codes locally without server interaction. Neither app collects personal data or requires an account.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              Where they diverge is in backup encryption and sync strategy. 2FAS encrypts backups and stores them on Google Drive (Android)
              or iCloud (iOS) — tying your backup security to your Google or Apple account. TwoFac uses end-to-end encryption for sync and
              backup with keys derived from your passphrase that never leave your devices.
            </p>
          </div>
        </div>
      </section>

      <section class="bg-secondary-50 dark:bg-secondary-900 py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">Pricing: Free Core vs Completely Free</h2>
          <div class="space-y-4">
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              2FAS's core authenticator app is free with unlimited token storage. However, the free tier limits you to a single browser
              extension connection. The 2FAS Pass upgrade ($9.99/year) unlocks cross-platform sync, unlimited browser extensions, and
              autofill capabilities.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              TwoFac provides end-to-end encrypted sync across all devices regardless of platform — Android, iOS, desktop, web, and
              wearables all stay in sync automatically. There is no premium tier. Every sync and backup feature is free on day one.
            </p>
          </div>
        </div>
      </section>

      <section class="py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">Compare 2FAS Against More Alternatives</h2>
          <div class="grid gap-4 sm:grid-cols-2">
            <RouterLink
              to="/compare/ente-auth-vs-2fas-vs-twofac/"
              class="rounded-xl border border-secondary-200 dark:border-secondary-700 p-5 hover:border-primary-300 dark:hover:border-primary-700 transition-colors"
            >
              <span class="font-semibold text-secondary-900 dark:text-white">Ente Auth vs 2FAS vs TwoFac</span>
              <span class="mt-2 block text-sm text-secondary-600 dark:text-secondary-400">See how 2FAS compares with Ente Auth and TwoFac across sync, desktop, browser, and wearable workflows.</span>
            </RouterLink>
            <RouterLink
              to="/compare/2fas-vs-proton-authenticator-vs-twofac/"
              class="rounded-xl border border-secondary-200 dark:border-secondary-700 p-5 hover:border-primary-300 dark:hover:border-primary-700 transition-colors"
            >
              <span class="font-semibold text-secondary-900 dark:text-white">2FAS vs Proton Authenticator vs TwoFac</span>
              <span class="mt-2 block text-sm text-secondary-600 dark:text-secondary-400">Compare mobile-first 2FAS against Proton's privacy app and TwoFac's wider platform coverage.</span>
            </RouterLink>
          </div>
        </div>
      </section>
    </template>
  </ComparePageLayout>
</template>
