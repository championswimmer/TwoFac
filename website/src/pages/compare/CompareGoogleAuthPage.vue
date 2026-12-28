<script setup lang="ts">
import { useSEO } from '../../composables/useSEO'
import ComparePageLayout from '../../components/ComparePageLayout.vue'
import type { GlanceStat, WhyChooseCard, FAQEntry, FeatureRow } from '../../components/ComparePageLayout.vue'

useSEO({
  title: 'TwoFac vs Google Authenticator: Best Open Source 2FA Alternative (2026)',
  description: 'Detailed comparison of TwoFac and Google Authenticator. Discover why TwoFac is the open-source, cross-platform 2FA alternative with E2E encrypted sync, desktop apps, CLI tools, browser extensions, and wearable support.',
  canonicalPath: '/compare/google-authenticator',
})

const heroDescription = `Google Authenticator is the world's most widely used two-factor authentication app, but it remains closed-source,
limited to mobile phones, and lacks end-to-end encryption for cloud sync. TwoFac is the open-source 2FA alternative
that works on 11+ platforms — including desktop, CLI, browser extensions, and smartwatches — with full end-to-end
encrypted backups and sync.`

const glanceStats: [GlanceStat, GlanceStat, GlanceStat] = [
  { value: '11+', label: 'Platforms TwoFac supports', note: 'vs 2 for Google Authenticator' },
  { value: '100%', label: 'Open Source', note: 'Google Authenticator is proprietary' },
  { value: 'E2E', label: 'Encrypted Sync', note: "Google's cloud sync lacks E2E encryption" },
]

const features: FeatureRow[] = [
  { name: 'Open Source', twofac: '✓', competitor: '✗' },
  { name: 'Android App', twofac: '✓', competitor: '✓' },
  { name: 'iOS App', twofac: '✓', competitor: '✓' },
  { name: 'Desktop App (macOS/Windows/Linux)', twofac: '✓', competitor: '✗' },
  { name: 'CLI Tool', twofac: '✓', competitor: '✗' },
  { name: 'Web App (PWA)', twofac: '✓', competitor: '✗' },
  { name: 'Browser Extension', twofac: '✓', competitor: '✗' },
  { name: 'Wear OS', twofac: '✓', competitor: '✗' },
  { name: 'watchOS', twofac: '✓', competitor: '✗' },
  { name: 'TOTP Support', twofac: '✓', competitor: '✓' },
  { name: 'HOTP Support', twofac: '✓', competitor: '✓' },
  { name: 'E2E Encrypted Sync', twofac: '✓', competitor: '✗' },
  { name: 'Encrypted Backups', twofac: '✓', competitor: '✗' },
  { name: 'Biometric Lock', twofac: '✓', competitor: '✗' },
  { name: 'Import/Export', twofac: '✓ (full)', competitor: 'Limited' },
  { name: 'No Account Required', twofac: '✓', competitor: '✗ (Google account for sync)' },
  { name: 'Offline Mode', twofac: '✓', competitor: '✓' },
  { name: 'Kotlin Multiplatform (Native)', twofac: '✓', competitor: '✗' },
]

const whyChooseCards: WhyChooseCard[] = [
  { icon: 'fa-solid fa-lock-open', title: 'Fully Open Source', text: "Every line of TwoFac's code is publicly auditable on GitHub. Google Authenticator went proprietary in 2021 — you can't verify what it does with your secrets." },
  { icon: 'fa-solid fa-globe', title: '11+ Platforms', text: 'Android, iOS, macOS, Windows, Linux, Web, CLI, browser extension, Wear OS, and watchOS. Google Authenticator only supports Android and iOS.' },
  { icon: 'fa-solid fa-shield-halved', title: 'E2E Encrypted Sync', text: "Your 2FA secrets are encrypted on your device before syncing. Google Authenticator's cloud sync does not use end-to-end encryption — Google holds the decryption keys." },
  { icon: 'fa-solid fa-terminal', title: 'Developer-Friendly CLI', text: 'Generate 2FA codes from your terminal. Integrate with scripts, SSH workflows, and CI/CD pipelines. Perfect for developers and sysadmins.' },
  { icon: 'fa-solid fa-clock', title: 'Wearable Support', text: "View 2FA codes on your Wear OS or Apple Watch without reaching for your phone. Google Authenticator doesn't offer any smartwatch companion." },
  { icon: 'fa-solid fa-box-open', title: 'Easy Migration', text: 'Import your existing Google Authenticator accounts via QR scan or file import. The switch takes minutes and requires no reconfiguration of your online services.' },
]

const faqs: FAQEntry[] = [
  { question: 'Is TwoFac compatible with services that recommend Google Authenticator?', answer: 'Yes. TwoFac supports the same TOTP and HOTP standards (RFC 6238 and RFC 4226) used by Google Authenticator. Any service that works with Google Authenticator — including GitHub, AWS, Dropbox, Gmail, and thousands of others — works with TwoFac.' },
  { question: 'Can I import my Google Authenticator accounts into TwoFac?', answer: "Yes. You can export your accounts from Google Authenticator by generating a QR code transfer, then scan that QR code in TwoFac. Alternatively, you can use TwoFac's file import feature. The process takes just a few minutes." },
  { question: "Is Google Authenticator's cloud sync safe?", answer: "Google Authenticator's cloud sync encrypts data in transit and at rest using Google's infrastructure, but it does not use end-to-end encryption. This means Google holds the keys to decrypt your 2FA secrets. TwoFac uses true end-to-end encryption where only you hold the decryption keys." },
  { question: 'Does TwoFac work offline?', answer: 'Yes. Like Google Authenticator, TwoFac generates all codes locally on your device using time-based algorithms. No internet connection is needed to generate or view your 2FA codes. Sync only requires connectivity when you want to transfer codes between devices.' },
  { question: 'Is Google Authenticator still open source?', answer: 'No. Google archived the open-source Android repository in April 2021 at version 2.21. The current app is proprietary freeware. TwoFac, by contrast, is fully open source under the MIT License, with all code publicly available on GitHub.' },
]
</script>

<template>
  <ComparePageLayout
    competitor-name="Google Authenticator"
    canonical-path="/compare/google-authenticator"
    :hero-description="heroDescription"
    :glance-stats="glanceStats"
    comparison-subtitle="A detailed breakdown of every feature that matters for your 2FA workflow."
    :features="features"
    :why-choose-cards="whyChooseCards"
    :faqs="faqs"
    cta-heading="Ready to Upgrade from Google Authenticator?"
    cta-body="Open source, cross-platform, and end-to-end encrypted. TwoFac is everything Google Authenticator should have been. Switch in minutes — your 2FA accounts come with you."
    guide-link="/migrate/google-authenticator/"
    guide-link-text="Migration Guide →"
  >
    <template #intro>
      <section class="bg-secondary-50 dark:bg-secondary-900 py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">What Is Google Authenticator?</h2>
          <div class="prose prose-secondary dark:prose-invert max-w-none">
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              Google Authenticator is a free mobile application developed by Google that generates time-based one-time passwords (TOTP)
              and HMAC-based one-time passwords (HOTP) for two-factor authentication. Originally launched in 2010, it quickly became
              the de facto standard for 2FA thanks to its simplicity and Google's brand recognition.
            </p>
            <p class="mt-4 text-secondary-600 dark:text-secondary-400 leading-relaxed">
              The app is available on Android and iOS devices. In 2023, Google added cloud sync functionality that allows users to back up
              their 2FA secrets to their Google account. However, this sync feature drew criticism from security researchers because it
              does not use end-to-end encryption — meaning Google could theoretically access your 2FA secrets. The open-source Android
              codebase was archived in 2021 at version 2.21, and all subsequent updates have been proprietary.
            </p>
            <p class="mt-4 text-secondary-600 dark:text-secondary-400 leading-relaxed">
              While Google Authenticator remains a solid choice for basic mobile 2FA, its limitations become apparent for users who need
              desktop access, developer-friendly tools, or privacy-first encryption. That's where TwoFac steps in.
            </p>
          </div>
        </div>
      </section>
    </template>

    <template #details>
      <section class="py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">Platform Availability: Mobile-Only vs Everywhere</h2>
          <div class="space-y-4">
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              One of the biggest limitations of Google Authenticator is that it only runs on Android and iOS. There is no official desktop
              application, no web interface, no command-line tool, and no browser extension. If you're working at your computer and need a
              2FA code, you must pick up your phone every single time.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              TwoFac takes a fundamentally different approach. Built with Kotlin Multiplatform, TwoFac delivers <strong class="text-secondary-900 dark:text-white">true native applications</strong>
              on every platform: Android, iOS, macOS, Windows, Linux, a progressive web app (PWA), a dedicated CLI tool, a browser extension
              for Chrome and Firefox, and companion apps for Wear OS and Apple Watch. That's 11+ platforms from a single shared codebase,
              each compiled to native code for optimal performance.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              For developers and system administrators, TwoFac's CLI app is a game-changer. Generate 2FA codes directly in your terminal,
              pipe them into scripts, or integrate them into SSH workflows — all without leaving the command line. Google Authenticator
              offers nothing comparable.
            </p>
          </div>
        </div>
      </section>

      <section class="bg-secondary-50 dark:bg-secondary-900 py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">Security and Privacy Compared</h2>
          <div class="space-y-4">
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              Both TwoFac and Google Authenticator generate TOTP and HOTP codes offline using the standard OATH algorithms (RFC 6238 and RFC 4226).
              The core code-generation mechanism is equally secure in both apps. The differences lie in how each app handles your secrets
              beyond code generation.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              <strong class="text-secondary-900 dark:text-white">Google Authenticator's cloud sync is not end-to-end encrypted.</strong>
              When you enable Google account sync, your 2FA secrets are transmitted to Google's servers in a form Google can decrypt.
              TwoFac uses end-to-end encryption for all synced data — your secrets are encrypted on your device before they ever leave it.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              Additionally, TwoFac is <strong class="text-secondary-900 dark:text-white">fully open source</strong> — anyone can audit the
              code to verify that secrets are handled securely. Google Authenticator's codebase has been proprietary since 2021.
            </p>
          </div>
        </div>
      </section>

      <section class="py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">Backup, Sync, and Migration</h2>
          <div class="space-y-4">
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              For years, Google Authenticator had no backup functionality at all — losing your phone meant losing all your 2FA secrets.
              The 2023 cloud sync update improved this, but without end-to-end encryption and no file-based export option.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              TwoFac provides comprehensive backup and sync options. Encrypted backups can be created and restored at any time.
              Cross-device sync is end-to-end encrypted and works across all platforms — your codes stay in sync between your phone,
              desktop, and watch automatically. No Google account or any third-party account is required.
            </p>
          </div>
        </div>
      </section>
    </template>
  </ComparePageLayout>
</template>
