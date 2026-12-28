<script setup lang="ts">
import MainLayout from '../layouts/MainLayout.vue'
import FAQItem from '../components/FAQItem.vue'
import { createBreadcrumbList, useSEO } from '../composables/useSEO'

const faqs = [
  {
    question: 'What is TwoFac?',
    answer:
      'TwoFac is an open-source, cross-platform two-factor authentication (2FA) app. It generates time-based one-time passwords (TOTP) to add an extra layer of security to your online accounts. TwoFac is built with Kotlin Multiplatform and runs natively on Android, iOS, macOS, Windows, Linux, Web, CLI, and wearables.',
  },
  {
    question: 'Is TwoFac free?',
    answer:
      'Yes, TwoFac is completely free and open source under the MIT license. There are no premium tiers, no ads, and no tracking. You can use it on as many devices as you like at no cost.',
  },
  {
    question: 'What platforms does TwoFac support?',
    answer:
      'TwoFac runs on Android, iOS, macOS, Windows, Linux, Web (PWA), CLI, Wear OS, watchOS, and as browser extensions for Chrome and Firefox.',
  },
  {
    question: 'What happens if I lose my phone?',
    answer:
      'If you\'ve set up encrypted backups, you can restore all your accounts on a new device in seconds. We strongly recommend enabling backups as soon as you start using TwoFac. Your backup is encrypted with a passkey, so only you can decrypt it.',
  },
  {
    question: 'Can I import from other authenticator apps?',
    answer:
      'Yes! TwoFac supports importing from Authy (JSON), 2FAS (JSON), and Ente Auth (plaintext otpauth:// URIs). Google Authenticator accounts can be imported via QR code export.',
  },
  {
    question: 'Is the sync end-to-end encrypted?',
    answer:
      'Your 2FA secrets are encrypted with a passkey before being stored or transmitted. This means nobody — not even the server — can read your secrets. Only devices that have your passkey can decrypt and display your codes.',
  },
  {
    question: 'How do I migrate from Google Authenticator?',
    answer:
      'Google Authenticator can export accounts via QR codes. In TwoFac, use the import feature to scan these QR codes and all your accounts will be transferred automatically. Check our blog for a detailed step-by-step guide.',
  },
  {
    question: 'Does TwoFac work offline?',
    answer:
      'Yes, all 2FA code generation happens entirely offline on your device. TOTP codes are computed locally using the shared secret and the current time — no internet connection is needed to generate or view your codes.',
  },
  {
    question: 'Is TwoFac audited?',
    answer:
      'TwoFac is fully open source, so anyone can audit the code. We welcome security researchers to review our codebase on GitHub and report any issues through responsible disclosure. Community audits are one of the key benefits of open-source security software.',
  },
  {
    question: 'How do I contribute?',
    answer:
      'TwoFac is on GitHub! You can contribute code, report bugs, suggest features, or help with documentation. Check out the repository\'s CONTRIBUTING guide to get started. All contributions are welcome, from typo fixes to new platform support.',
  },
]

const description =
  'Frequently asked questions about TwoFac — the free, open-source, cross-platform two-factor authentication app. Learn about features, security, migration, and more.'

useSEO({
  title: 'FAQ',
  description,
  canonicalPath: '/faq',
  jsonLd: [
    {
      '@type': 'FAQPage',
      name: 'TwoFac frequently asked questions',
      mainEntity: faqs.map((faq) => ({
        '@type': 'Question',
        name: faq.question,
        acceptedAnswer: {
          '@type': 'Answer',
          text: faq.answer,
        },
      })),
    },
    createBreadcrumbList([
      { name: 'Home', path: '/' },
      { name: 'FAQ', path: '/faq' },
    ]),
  ],
})
</script>

<template>
  <MainLayout>
    <!-- Header -->
    <section class="border-b border-secondary-200 bg-secondary-100 py-16 sm:py-24 dark:border-secondary-800 dark:bg-secondary-900">
      <div class="mx-auto max-w-7xl px-4 text-center sm:px-6 lg:px-8">
        <h1 class="text-4xl font-bold tracking-tight text-secondary-900 dark:text-secondary-50 sm:text-5xl">
          Frequently Asked Questions
        </h1>
        <p class="mx-auto mt-4 max-w-2xl text-lg text-secondary-700 dark:text-secondary-300">
          Everything you need to know about TwoFac. Can't find an answer?
          <a
            href="https://github.com/championswimmer/TwoFac/discussions"
            target="_blank"
            rel="noopener noreferrer"
            class="underline hover:text-primary-700 dark:hover:text-primary-400"
          >Ask on GitHub Discussions</a>.
        </p>
      </div>
    </section>

    <div class="mx-auto max-w-3xl px-4 py-16 sm:px-6 sm:py-24 lg:px-8">
      <div class="divide-y divide-secondary-200 dark:divide-secondary-700">
        <FAQItem
          v-for="(faq, index) in faqs"
          :key="index"
          :question="faq.question"
          :answer="faq.answer"
        />
      </div>
    </div>
  </MainLayout>
</template>
