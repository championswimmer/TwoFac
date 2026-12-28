<script setup lang="ts">
import { RouterLink } from 'vue-router'
import MainLayout from '../../layouts/MainLayout.vue'
import { useSEO } from '../../composables/useSEO'

useSEO({
  title: 'Compare TwoFac with Other 2FA Apps',
  description:
    'Compare TwoFac with Google Authenticator, Microsoft Authenticator, 2FAS, Ente Auth, Aegis, Bitwarden, and Proton Authenticator using detailed feature-by-feature guides.',
  canonicalPath: '/compare/',
})

const comparisons = [
  {
    name: 'Google Authenticator',
    to: '/compare/google-authenticator/',
    description: 'Compare open-source flexibility, encrypted sync, platform coverage, and everyday 2FA workflows.',
  },
  {
    name: 'Microsoft Authenticator',
    to: '/compare/microsoft-authenticator/',
    description: 'See how TwoFac differs in privacy, desktop support, Linux access, CLI tools, and account independence.',
  },
  {
    name: '2FAS',
    to: '/compare/2fas/',
    description: 'Review two open-source authenticators across devices, wearables, browsers, backups, and power-user features.',
  },
  {
    name: 'Ente Auth',
    to: '/compare/ente-auth/',
    description: 'Compare two privacy-focused, encrypted apps and their support for wearables, web, CLI, and browser extensions.',
  },
  {
    name: 'Aegis Authenticator',
    to: '/compare/aegis-authenticator/',
    description: 'Explore the tradeoffs between Aegis on Android and TwoFac across mobile, desktop, web, and wearables.',
  },
  {
    name: 'Bitwarden Authenticator',
    to: '/compare/bitwarden/',
    description: 'Compare a focused 2FA app with Bitwarden Authenticator across security, independence, and platform reach.',
  },
  {
    name: 'Proton Authenticator',
    to: '/compare/proton-authenticator/',
    description: 'Compare encrypted, open-source authentication across web, desktop, CLI, browser, and wearable access.',
  },
]

const threeWayComparisons = [
  {
    name: 'Ente Auth vs 2FAS vs TwoFac',
    to: '/compare/ente-auth-vs-2fas-vs-twofac/',
    description: 'Compare three leading cross-platform, privacy-oriented authenticator options side by side.',
  },
  {
    name: 'Ente Auth vs Proton Authenticator vs TwoFac',
    to: '/compare/ente-auth-vs-proton-authenticator-vs-twofac/',
    description: 'Evaluate encrypted sync, open-source credentials, and platform coverage across all three apps.',
  },
  {
    name: '2FAS vs Proton Authenticator vs TwoFac',
    to: '/compare/2fas-vs-proton-authenticator-vs-twofac/',
    description: 'See how 2FAS, Proton Authenticator, and TwoFac differ for security-conscious 2FA workflows.',
  },
]
</script>

<template>
  <MainLayout>
    <section class="border-b border-secondary-200 bg-secondary-100 py-16 sm:py-24 dark:border-secondary-800 dark:bg-secondary-900">
      <div class="mx-auto max-w-5xl px-4 text-center sm:px-6 lg:px-8">
        <p class="text-sm font-semibold uppercase tracking-widest text-primary-600 dark:text-primary-400">
          Authenticator comparisons
        </p>
        <h1 class="mt-3 text-4xl font-bold tracking-tight text-secondary-900 dark:text-white sm:text-5xl">
          Compare TwoFac with your current 2FA app
        </h1>
        <p class="mx-auto mt-5 max-w-3xl text-lg text-secondary-700 dark:text-secondary-300">
          Review security, privacy, migration, pricing, and platform support before choosing the right
          authenticator for every device you use.
        </p>
      </div>
    </section>

    <section class="py-16 sm:py-20">
      <div class="mx-auto max-w-6xl px-4 sm:px-6 lg:px-8">
        <div class="mb-10">
          <h2 class="text-3xl font-bold text-secondary-900 dark:text-white">Head-to-head comparisons</h2>
          <p class="mt-3 text-secondary-600 dark:text-secondary-400">
            Detailed TwoFac alternatives and competitor comparisons.
          </p>
        </div>
        <div class="grid gap-5 sm:grid-cols-2 lg:grid-cols-3">
          <RouterLink
            v-for="comparison in comparisons"
            :key="comparison.to"
            :to="comparison.to"
            class="group rounded-xl border border-secondary-200 bg-white p-6 shadow-sm transition hover:-translate-y-0.5 hover:border-primary-300 hover:shadow-md dark:border-secondary-700 dark:bg-secondary-900 dark:hover:border-primary-700"
          >
            <h3 class="text-lg font-semibold text-secondary-900 group-hover:text-primary-600 dark:text-white dark:group-hover:text-primary-400">
              TwoFac vs {{ comparison.name }}
            </h3>
            <p class="mt-3 text-sm leading-relaxed text-secondary-600 dark:text-secondary-400">
              {{ comparison.description }}
            </p>
            <span class="mt-5 inline-flex items-center text-sm font-medium text-primary-600 dark:text-primary-400">
              Read comparison
              <i class="fa-solid fa-arrow-right-long ml-2" aria-hidden="true" />
            </span>
          </RouterLink>
        </div>
      </div>
    </section>

    <section class="border-y border-secondary-200 bg-secondary-50 py-16 sm:py-20 dark:border-secondary-800 dark:bg-secondary-900">
      <div class="mx-auto max-w-6xl px-4 sm:px-6 lg:px-8">
        <div class="mb-10">
          <h2 class="text-3xl font-bold text-secondary-900 dark:text-white">Three-way comparisons</h2>
          <p class="mt-3 text-secondary-600 dark:text-secondary-400">
            Compare the strongest privacy-focused authenticator combinations in one table.
          </p>
        </div>
        <div class="grid gap-5 lg:grid-cols-3">
          <RouterLink
            v-for="comparison in threeWayComparisons"
            :key="comparison.to"
            :to="comparison.to"
            class="group rounded-xl border border-secondary-200 bg-white p-6 shadow-sm transition hover:border-primary-300 hover:shadow-md dark:border-secondary-700 dark:bg-secondary-800 dark:hover:border-primary-700"
          >
            <h3 class="text-lg font-semibold text-secondary-900 group-hover:text-primary-600 dark:text-white dark:group-hover:text-primary-400">
              {{ comparison.name }}
            </h3>
            <p class="mt-3 text-sm leading-relaxed text-secondary-600 dark:text-secondary-400">
              {{ comparison.description }}
            </p>
            <span class="mt-5 inline-flex items-center text-sm font-medium text-primary-600 dark:text-primary-400">
              Compare all three
              <i class="fa-solid fa-arrow-right-long ml-2" aria-hidden="true" />
            </span>
          </RouterLink>
        </div>
      </div>
    </section>

    <section class="py-16 sm:py-20">
      <div class="mx-auto max-w-3xl px-4 text-center sm:px-6 lg:px-8">
        <h2 class="text-3xl font-bold text-secondary-900 dark:text-white">Already picked your alternative?</h2>
        <p class="mt-4 text-lg text-secondary-600 dark:text-secondary-400">
          Follow a step-by-step transfer guide or download TwoFac to get started.
        </p>
        <div class="mt-8 flex flex-col justify-center gap-4 sm:flex-row">
          <RouterLink
            to="/migrate/"
            class="rounded-lg bg-primary-600 px-6 py-3 font-semibold text-white transition hover:bg-primary-700"
          >
            Browse migration guides
          </RouterLink>
          <RouterLink
            to="/download/"
            class="rounded-lg border border-secondary-300 px-6 py-3 font-semibold text-secondary-800 transition hover:bg-secondary-100 dark:border-secondary-600 dark:text-secondary-100 dark:hover:bg-secondary-800"
          >
            Download TwoFac
          </RouterLink>
        </div>
      </div>
    </section>
  </MainLayout>
</template>
