<script setup lang="ts">
import { useSEO } from '../../composables/useSEO'
import ComparePageLayout from '../../components/ComparePageLayout.vue'
import type { GlanceStat, WhyChooseCard, FAQEntry, FeatureRow } from '../../components/ComparePageLayout.vue'

useSEO({
  title: 'TwoFac vs Microsoft Authenticator: Best Open Source 2FA Alternative (2026)',
  description: 'Detailed comparison of TwoFac and Microsoft Authenticator. TwoFac is the open-source, privacy-focused, lightweight 2FA alternative with desktop, Linux, CLI, and wearable support — no Microsoft account required.',
  canonicalPath: '/compare/microsoft-authenticator',
})

const heroDescription = `Microsoft Authenticator is deeply integrated into the Microsoft enterprise ecosystem, but it's closed-source,
collects telemetry, only runs on mobile phones, and requires a Microsoft account for most features. TwoFac is the
open-source, privacy-first alternative that works on 11+ platforms — including Linux, desktop, CLI, and smartwatches
— with no vendor lock-in and no tracking.`

const glanceStats: [GlanceStat, GlanceStat, GlanceStat] = [
  { value: '11+', label: 'Platforms TwoFac supports', note: 'Microsoft Authenticator: mobile only' },
  { value: 'Zero', label: 'Telemetry & data collection', note: 'Microsoft collects usage telemetry' },
  { value: '100%', label: 'Open Source', note: 'Microsoft Authenticator is proprietary' },
]

const features: FeatureRow[] = [
  { name: 'Open Source', twofac: '✓', competitor: '✗' },
  { name: 'Android App', twofac: '✓', competitor: '✓' },
  { name: 'iOS App', twofac: '✓', competitor: '✓' },
  { name: 'Desktop App (macOS/Windows/Linux)', twofac: '✓', competitor: '✗' },
  { name: 'CLI Tool', twofac: '✓', competitor: '✗' },
  { name: 'Web App (PWA)', twofac: '✓', competitor: '✗' },
  { name: 'Browser Extension', twofac: '✓', competitor: '✗' },
  { name: 'Linux Support', twofac: '✓', competitor: '✗' },
  { name: 'Wear OS', twofac: '✓', competitor: '✗' },
  { name: 'watchOS', twofac: '✓', competitor: '✗' },
  { name: 'TOTP Support', twofac: '✓', competitor: '✓' },
  { name: 'HOTP Support', twofac: '✓', competitor: '✗' },
  { name: 'Push Notification MFA', twofac: '✗', competitor: '✓ (Microsoft only)' },
  { name: 'Passwordless Sign-In', twofac: '✗', competitor: '✓ (Microsoft only)' },
  { name: 'E2E Encrypted Sync', twofac: '✓', competitor: '✗' },
  { name: 'Privacy Focused', twofac: '✓ (no telemetry)', competitor: '✗ (telemetry)' },
  { name: 'Biometric Lock', twofac: '✓', competitor: '✓' },
  { name: 'Lightweight', twofac: '✓', competitor: '✗' },
  { name: 'No Account Required', twofac: '✓', competitor: '✗ (Microsoft account)' },
  { name: 'Vendor Independent', twofac: '✓', competitor: '✗ (Microsoft ecosystem)' },
]

const whyChooseCards: WhyChooseCard[] = [
  { icon: 'fa-solid fa-shield-halved', title: 'Privacy First', text: 'Zero telemetry, zero tracking. TwoFac is open source and collects no data. Microsoft Authenticator collects telemetry as part of the Microsoft ecosystem.' },
  { icon: 'fa-brands fa-linux', title: 'Linux, Desktop & CLI', text: 'Native apps for macOS, Windows, and Linux plus a CLI tool. Microsoft Authenticator is mobile-only with no desktop or terminal support.' },
  { icon: 'fa-solid fa-lock-open', title: 'Open Source', text: "Every line of code is on GitHub, auditable by anyone. Microsoft Authenticator is proprietary — you can't verify what it does with your data." },
  { icon: 'fa-solid fa-feather', title: 'Lightweight & Focused', text: 'Purpose-built for 2FA only. No password manager, no payment cards, no bloat. Fast, clean, and focused on doing one thing exceptionally well.' },
  { icon: 'fa-solid fa-link-slash', title: 'No Vendor Lock-In', text: 'No Microsoft account required. No ecosystem dependency. Export your data anytime in standard formats. TwoFac works with any service that supports TOTP.' },
  { icon: 'fa-solid fa-clock', title: 'Wearable Support', text: "View 2FA codes on your Wear OS or Apple Watch. Microsoft Authenticator offers no wearable app — you always need your phone." },
]

const faqs: FAQEntry[] = [
  { question: 'Can TwoFac replace Microsoft Authenticator for my Microsoft account?', answer: "TwoFac handles standard TOTP-based two-factor authentication for Microsoft accounts and thousands of other services. However, it cannot replace Microsoft Authenticator's push notification MFA or passwordless sign-in features, which are tied to Microsoft's proprietary infrastructure. For standard TOTP 2FA, TwoFac works perfectly." },
  { question: 'Does Microsoft Authenticator collect my data?', answer: "Microsoft Authenticator collects telemetry data as part of the broader Microsoft ecosystem. While Microsoft uses this data to improve the product, it means your app usage patterns and device information are transmitted to Microsoft's servers. TwoFac collects zero telemetry and zero tracking data." },
  { question: "Is Microsoft Authenticator's cloud backup secure?", answer: "Microsoft Authenticator's cloud backup encrypts data in transit and at rest, but Microsoft holds the decryption keys — it is not end-to-end encrypted. TwoFac uses true end-to-end encryption where only you hold the decryption keys." },
  { question: 'Is TwoFac suitable for enterprise use?', answer: "TwoFac excels for standard TOTP-based authentication used by thousands of enterprise services (AWS, GitHub, Cloudflare, etc.). It does not support Microsoft-specific features like Entra ID push MFA or Conditional Access policies. Many enterprise users keep Microsoft Authenticator for Microsoft SSO and use TwoFac for all other TOTP accounts." },
  { question: 'Can I use TwoFac on Linux?', answer: 'Yes. TwoFac has a native Linux desktop application and a CLI tool that works on any Linux distribution. Microsoft Authenticator has no Linux support at all. For Linux users managing 2FA, TwoFac is the clear choice.' },
]
</script>

<template>
  <ComparePageLayout
    competitor-name="Microsoft Authenticator"
    canonical-path="/compare/microsoft-authenticator"
    :hero-description="heroDescription"
    :glance-stats="glanceStats"
    comparison-subtitle="Microsoft Authenticator excels in enterprise Microsoft integration. TwoFac excels everywhere else."
    :features="features"
    :why-choose-cards="whyChooseCards"
    :faqs="faqs"
    cta-heading="Take Back Control of Your 2FA"
    cta-body="Open source, no telemetry, no vendor lock-in, and available on every platform — including the desktop and Linux that Microsoft forgot. Switch to TwoFac and experience 2FA done right."
    guide-link="/migrate/microsoft-authenticator/"
    guide-link-text="Migration Guide →"
  >
    <template #intro>
      <section class="bg-secondary-50 dark:bg-secondary-900 py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">What Is Microsoft Authenticator?</h2>
          <div class="space-y-4">
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              Microsoft Authenticator is a free mobile app for iOS and Android providing multi-factor authentication, passwordless
              sign-in, and passkey support — primarily designed for the Microsoft enterprise ecosystem (Entra ID, formerly Azure AD).
              Beyond Microsoft-specific features, it also generates standard TOTP codes for third-party services like GitHub and AWS.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              The app offers push notification-based MFA for Microsoft accounts and enterprise features including Conditional Access
              policies, number matching, and admin-managed registration campaigns. However, it's mobile-only, collects telemetry, lacks
              end-to-end encryption for backups, and is deeply tied to the Microsoft ecosystem requiring a Microsoft account for most
              advanced features.
            </p>
          </div>
        </div>
      </section>
    </template>

    <template #details>
      <section class="bg-secondary-50 dark:bg-secondary-900 py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">Platform Availability: Mobile-Only vs Universal</h2>
          <div class="space-y-4">
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              Microsoft Authenticator is strictly a mobile app — Android and iOS only. No desktop application, no web interface,
              no CLI tool, no browser extension, and no smartwatch companion. For Linux users, the situation is even worse —
              there's no Microsoft-supported path at all.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              TwoFac runs natively on <strong class="text-secondary-900 dark:text-white">11+ platforms</strong>: Android, iOS, macOS,
              Windows, Linux, web (PWA), CLI, browser extensions, Wear OS, and Apple Watch. Whether you're on a Linux workstation, a
              Windows laptop, a Mac, or SSH'd into a remote server, your 2FA codes are always accessible — no phone required.
            </p>
          </div>
        </div>
      </section>

      <section class="py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">Privacy and Telemetry: A Fundamental Difference</h2>
          <div class="space-y-4">
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              Microsoft Authenticator collects telemetry data as part of the broader Microsoft ecosystem — your app usage patterns,
              device information, and interaction data are transmitted to Microsoft's servers.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              TwoFac takes the opposite approach: <strong class="text-secondary-900 dark:text-white">zero telemetry, zero tracking, zero
              data collection</strong>. No analytics SDKs, no usage reports, no device fingerprinting. Combined with TwoFac's open-source
              codebase, you can verify these claims yourself — something impossible with Microsoft's proprietary app.
            </p>
          </div>
        </div>
      </section>

      <section class="bg-secondary-50 dark:bg-secondary-900 py-12 sm:py-16">
        <div class="max-w-4xl mx-auto px-4 sm:px-6 lg:px-8">
          <h2 class="text-2xl font-bold text-secondary-900 dark:text-white mb-4">Enterprise Integration vs Independence</h2>
          <div class="space-y-4">
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              Microsoft Authenticator's biggest strength is its deep integration with Microsoft Entra ID (Azure AD). Push notification
              MFA, Conditional Access policies, and passwordless sign-in are compelling features for organizations running Microsoft 365.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              However, for standard TOTP-based services — GitHub, AWS, Cloudflare, Slack, Discord, and thousands of others —
              Microsoft Authenticator offers no advantage over TwoFac. And TwoFac offers a dramatically better experience with
              desktop apps, CLI tools, browser autofill, cross-platform sync, and no telemetry.
            </p>
            <p class="text-secondary-600 dark:text-secondary-400 leading-relaxed">
              <strong class="text-secondary-900 dark:text-white">You don't have to choose one.</strong> Many users keep Microsoft
              Authenticator for their work Microsoft push MFA while using TwoFac for all standard TOTP accounts.
            </p>
          </div>
        </div>
      </section>
    </template>
  </ComparePageLayout>
</template>
