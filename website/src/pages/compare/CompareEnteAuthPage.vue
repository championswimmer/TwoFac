<script setup lang="ts">
import { RouterLink } from 'vue-router'
import { useSEO } from '../../composables/useSEO'
import ComparePageLayout from '../../components/ComparePageLayout.vue'
import type { GlanceStat, WhyChooseCard, FAQEntry, FeatureRow } from '../../components/ComparePageLayout.vue'

useSEO({
  title: 'TwoFac vs Ente Auth: Best Open Source 2FA Alternative (2026)',
  description: 'In-depth comparison of TwoFac and Ente Auth. Both are open source with E2E encryption, but TwoFac adds a CLI tool, browser extensions, Wear OS, and watchOS — built natively with Kotlin Multiplatform.',
  canonicalPath: '/compare/ente-auth',
})

const heroDescription = `TwoFac and Ente Auth are both privacy-first, open-source authenticators with end-to-end encrypted sync.
The key difference: TwoFac goes further with a CLI tool for developers, browser extensions for autofill, wearable
apps for Wear OS and Apple Watch, and native Kotlin Multiplatform performance — all completely free.`

const glanceStats: [GlanceStat, GlanceStat, GlanceStat] = [
  { value: 'CLI', label: 'Terminal-based 2FA codes', note: 'Ente Auth has no CLI tool' },
  { value: 'Native', label: 'Kotlin Multiplatform', note: 'Ente Auth uses Flutter' },
  { value: '⌚', label: 'Wear OS + watchOS', note: 'Ente Auth has no wearable apps' },
]

const features: FeatureRow[] = [
  { name: 'Open Source', twofac: '✓', competitor: '✓' },
  { name: 'Android App', twofac: '✓', competitor: '✓' },
  { name: 'iOS App', twofac: '✓', competitor: '✓' },
  { name: 'Desktop App (macOS/Windows/Linux)', twofac: '✓', competitor: '✓' },
  { name: 'CLI Tool', twofac: '✓', competitor: '✗' },
  { name: 'Web App', twofac: '✓', competitor: '✓' },
  { name: 'Browser Extension', twofac: '✓', competitor: '✗' },
  { name: 'Wear OS', twofac: '✓', competitor: '✗' },
  { name: 'watchOS', twofac: '✓', competitor: '✗' },
  { name: 'TOTP Support', twofac: '✓', competitor: '✓' },
  { name: 'HOTP Support', twofac: '✓', competitor: '✓' },
  { name: 'E2E Encrypted Sync', twofac: '✓', competitor: '✓' },
  { name: 'Encrypted Backups', twofac: '✓', competitor: '✓' },
  { name: 'Biometric Lock', twofac: '✓', competitor: '✗' },
  { name: 'No Account Required', twofac: '✓', competitor: '✓ (local) / ✗ (sync)' },
  { name: 'Kotlin Multiplatform (Native)', twofac: '✓', competitor: '✗ (Flutter)' },
  { name: 'Completely Free', twofac: '✓', competitor: '✓ (5 GB free tier)' },
]

const whyChooseCards: WhyChooseCard[] = [
  { icon: 'fa-solid fa-terminal', title: 'CLI for Developers', text: 'Generate 2FA codes from your terminal with auto-refresh, account management, and scriptable output. Ente Auth offers no interactive CLI.' },
  { icon: 'fa-solid fa-puzzle-piece', title: 'Browser Extension', text: "Autofill 2FA codes directly in your browser login forms. No app-switching, no manual code entry. Ente Auth doesn't have a browser extension." },
  { icon: 'fa-solid fa-clock', title: 'Wearable Apps', text: 'View 2FA codes on your Wear OS or Apple Watch. Quick glance at your wrist beats reaching for your phone every time. Ente Auth has no wearable support.' },
  { icon: 'fa-solid fa-wrench', title: 'True Native Performance', text: 'Kotlin Multiplatform compiles to native code with platform-native UI frameworks — no Flutter rendering layer. Faster startup, better animations, and genuine platform behavior.' },
  { icon: 'fa-solid fa-fingerprint', title: 'Biometric Lock', text: 'Protect your 2FA codes with fingerprint or face recognition. Ente Auth lacks biometric lock, leaving codes accessible to anyone with device access.' },
  { icon: 'fa-solid fa-gift', title: 'No Account Required', text: 'Use every TwoFac feature without creating any account. Ente Auth requires an Ente account for cloud sync and backup.' },
]

const faqs: FAQEntry[] = [
  { question: "Both have E2E encryption — what's different about TwoFac?", answer: 'The encryption models are similar — both use zero-knowledge E2E encryption for synced data. The differences are in the surrounding features: TwoFac adds a CLI, browser extensions, wearable apps, biometric lock, and native performance via Kotlin Multiplatform. Ente Auth is more limited in tooling around the core authenticator.' },
  { question: 'Is Ente Auth really built with Flutter?', answer: 'Yes. Ente Auth is built with Flutter, which uses its own rendering engine rather than native platform UI widgets. TwoFac uses Kotlin Multiplatform with Compose Multiplatform, which compiles to native code and uses platform-native UI frameworks for a more authentic feel on each platform.' },
  { question: 'Does Ente Auth have biometric lock?', answer: 'As of 2025, Ente Auth has been noted for lacking biometric lock options. This means anyone with access to your unlocked phone can open Ente Auth and view all your codes. TwoFac supports fingerprint and face recognition to protect app access.' },
  { question: 'Can I use Ente Auth without an account?', answer: 'You can use Ente Auth locally without an account, but cloud sync and backup require a free Ente account (5 GB forever-free plan, used once per year). TwoFac doesn\'t require any account for local use or encrypted backups.' },
  { question: 'Which app is better for developers?', answer: 'TwoFac. Its CLI tool generates codes interactively in the terminal with auto-refresh, and the browser extension autofills codes in login forms. These two features alone save significant time in a developer\'s daily workflow. Ente Auth has a CLI for data export but not for interactive code generation.' },
]
</script>

<template>
  <ComparePageLayout
    competitor-name="Ente Auth"
    canonical-path="/compare/ente-auth"
    :hero-description="heroDescription"
    :glance-stats="glanceStats"
    comparison-subtitle="Both apps share a strong foundation — here's where they diverge."
    :features="features"
    :why-choose-cards="whyChooseCards"
    :faqs="faqs"
    cta-heading="Try TwoFac — The Complete 2FA Experience"
    cta-body="If you love Ente Auth's privacy-first approach but want CLI access, browser autofill, wearable apps, and native performance, TwoFac is the next step. Available on 11+ platforms, completely free."
    guide-link="/migrate/ente-auth/"
    guide-link-text="Migration Guide →"
  >
    <template #intro>
      <section class="bg-secondary-50 dark:bg-secondary-900 py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">What Is Ente Auth?</h2>
          <div class="space-y-4">
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              Ente Auth is a free, open-source 2FA authenticator from Ente, the company known for its encrypted photo storage service.
              Built with Flutter, it's available on Android, iOS, macOS, Windows, Linux, and the web. It's widely recommended in
              privacy-focused communities for its end-to-end encrypted cloud backup and zero-knowledge architecture.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              Ente Auth supports TOTP and HOTP, offers cross-device sync encrypted with your master key, and can be used without an
              account for local-only storage. Cloud backup requires a free Ente account (5 GB forever-free plan). It also features
              tap-to-copy, next code preview, pinning, tagging, and search.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              Ente Auth is an excellent authenticator that shares many strengths with TwoFac. Where TwoFac differentiates itself is in
              the periphery: CLI access for developers, browser extensions for seamless autofill, wearable apps for convenience, and
              native performance through Kotlin Multiplatform instead of Flutter.
            </p>
          </div>
        </div>
      </section>
    </template>

    <template #details>
      <section class="bg-secondary-50 dark:bg-secondary-900 py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">Architecture: Kotlin Multiplatform vs Flutter</h2>
          <div class="space-y-4">
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              Ente Auth is built with Flutter, which uses its own rendering engine (Skia/Impeller) rather than native platform UI widgets.
              The app looks identical on every platform but doesn't always <em>feel</em> native — scrolling physics, text selection, and
              accessibility can diverge from platform conventions.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              TwoFac is built with <strong class="text-secondary-900 dark:text-white">Kotlin Multiplatform</strong>, which compiles shared
              business logic to truly native code on each platform. The UI layer uses each platform's native framework — Jetpack Compose on
              Android, SwiftUI on iOS, and Compose Multiplatform on desktop. The result is an app that feels genuinely native on every
              platform while sharing a single codebase for core logic.
            </p>
          </div>
        </div>
      </section>

      <section class="py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">Security and Encryption: Strong on Both Sides</h2>
          <div class="space-y-4">
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              Both TwoFac and Ente Auth are open source, both offer end-to-end encryption, and both generate codes locally without
              network requests. Both apps use zero-knowledge architecture — even the server operator cannot read your secrets.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              Where TwoFac adds security value is with <strong class="text-secondary-900 dark:text-white">biometric locking</strong>
              (fingerprint and face recognition). Ente Auth has been noted for lacking biometric lock, which means anyone with access to
              your unlocked phone can open the app and view your codes.
            </p>
          </div>
        </div>
      </section>

      <section class="bg-secondary-50 dark:bg-secondary-900 py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">Developer and Power User Features</h2>
          <div class="space-y-4">
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              <strong class="text-secondary-900 dark:text-white">TwoFac's CLI tool</strong> generates 2FA codes directly in your terminal
              with auto-refresh, account management, and scriptable output — perfect for SSH workflows and CI/CD pipelines. Ente Auth
              has a CLI for exporting data but not for generating codes interactively.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              <strong class="text-secondary-900 dark:text-white">TwoFac's browser extension</strong> autofills 2FA codes directly in login
              forms in Chrome and Firefox. No app-switching, no manual copy-paste. Ente Auth offers no browser extension.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              <strong class="text-secondary-900 dark:text-white">Wearable apps</strong> for both Wear OS and Apple Watch round out
              TwoFac's advantage — view codes on your wrist without reaching for your phone. Ente Auth has no wearable support.
            </p>
          </div>
        </div>
      </section>

      <section class="py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">Compare Ente Auth Against More Alternatives</h2>
          <div class="grid gap-4 sm:grid-cols-2">
            <RouterLink
              to="/compare/ente-auth-vs-2fas-vs-twofac/"
              class="rounded-xl border border-secondary-200 dark:border-secondary-700 p-5 hover:border-primary-300 dark:hover:border-primary-700 transition-colors"
            >
              <span class="font-semibold text-secondary-900 dark:text-white">Ente Auth vs 2FAS vs TwoFac</span>
              <span class="mt-2 block text-sm text-secondary-600 dark:text-secondary-400">Compare Ente Auth with 2FAS and TwoFac across mobile, desktop, browser, CLI, and wearable support.</span>
            </RouterLink>
            <RouterLink
              to="/compare/ente-auth-vs-proton-authenticator-vs-twofac/"
              class="rounded-xl border border-secondary-200 dark:border-secondary-700 p-5 hover:border-primary-300 dark:hover:border-primary-700 transition-colors"
            >
              <span class="font-semibold text-secondary-900 dark:text-white">Ente Auth vs Proton Authenticator vs TwoFac</span>
              <span class="mt-2 block text-sm text-secondary-600 dark:text-secondary-400">See how privacy-focused Ente and Proton compare with TwoFac's wider workflow coverage.</span>
            </RouterLink>
          </div>
        </div>
      </section>
    </template>
  </ComparePageLayout>
</template>
