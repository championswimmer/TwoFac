<script setup lang="ts">
import { RouterLink } from 'vue-router'
import MainLayout from '../../layouts/MainLayout.vue'
import { useSEO } from '../../composables/useSEO'

useSEO({
  title: 'Move Your 2FA Accounts to TwoFac',
  description:
    'Find step-by-step guides to migrate your authenticator accounts from Google Authenticator, Microsoft Authenticator, 2FAS, Ente Auth, Aegis, Authy, Bitwarden, or Proton to TwoFac.',
  canonicalPath: '/migrate/',
})

const migrationGuides = [
  {
    name: 'Google Authenticator',
    to: '/migrate/google-authenticator/',
    method: 'QR export',
    description: 'Transfer accounts in batches with Google Authenticator’s built-in transfer QR code.',
  },
  {
    name: 'Microsoft Authenticator',
    to: '/migrate/microsoft-authenticator/',
    method: 'Manual transfer',
    description: 'Move each account safely when an authenticator export is not available.',
  },
  {
    name: '2FAS',
    to: '/migrate/2fas/',
    method: 'File import',
    description: 'Export a 2FAS backup file and import its 2FA accounts directly into TwoFac.',
  },
  {
    name: 'Ente Auth',
    to: '/migrate/ente-auth/',
    method: 'Plain-text export',
    description: 'Move standard otpauth URIs from an Ente Auth export into TwoFac.',
  },
  {
    name: 'Aegis Authenticator',
    to: '/migrate/aegis-authenticator/',
    method: 'URI list',
    description: 'Create an Aegis plain-text URI list and import every supported account.',
  },
  {
    name: 'Authy',
    to: '/migrate/authy/',
    method: 'Manual transfer',
    description: 'Transfer Authy accounts service by service when a native export is unavailable.',
  },
  {
    name: 'Bitwarden',
    to: '/migrate/bitwarden/',
    method: 'JSON export',
    description: 'Move TOTP entries from Bitwarden Authenticator or Bitwarden Password Manager.',
  },
  {
    name: 'Proton Authenticator',
    to: '/migrate/proton-authenticator/',
    method: 'JSON export',
    description: 'Import Proton Authenticator or Proton Pass data from an unencrypted JSON export.',
  },
]
</script>

<template>
  <MainLayout>
    <section class="border-b border-secondary-200 bg-secondary-100 py-16 sm:py-24 dark:border-secondary-800 dark:bg-secondary-900">
      <div class="mx-auto max-w-5xl px-4 text-center sm:px-6 lg:px-8">
        <p class="text-sm font-semibold uppercase tracking-widest text-primary-600 dark:text-primary-400">
          Authenticator migration guides
        </p>
        <h1 class="mt-3 text-4xl font-bold tracking-tight text-secondary-900 dark:text-white sm:text-5xl">
          Bring your existing 2FA accounts to TwoFac
        </h1>
        <p class="mx-auto mt-5 max-w-3xl text-lg text-secondary-700 dark:text-secondary-300">
          Choose your current authenticator for safe, step-by-step instructions. Keep backup codes
          available and verify every account before removing the old app.
        </p>
      </div>
    </section>

    <section class="py-16 sm:py-20">
      <div class="mx-auto max-w-6xl px-4 sm:px-6 lg:px-8">
        <div class="mb-10">
          <h2 class="text-3xl font-bold text-secondary-900 dark:text-white">Choose where you are migrating from</h2>
          <p class="mt-3 text-secondary-600 dark:text-secondary-400">
            Use the export method supported by your current app, then import into TwoFac.
          </p>
        </div>
        <div class="grid gap-5 sm:grid-cols-2 lg:grid-cols-3">
          <RouterLink
            v-for="guide in migrationGuides"
            :key="guide.to"
            :to="guide.to"
            class="group rounded-xl border border-secondary-200 bg-white p-6 shadow-sm transition hover:-translate-y-0.5 hover:border-primary-300 hover:shadow-md dark:border-secondary-700 dark:bg-secondary-900 dark:hover:border-primary-700"
          >
            <span class="inline-flex rounded-full bg-primary-50 px-3 py-1 text-xs font-semibold text-primary-700 dark:bg-primary-900/30 dark:text-primary-300">
              {{ guide.method }}
            </span>
            <h3 class="mt-4 text-lg font-semibold text-secondary-900 group-hover:text-primary-600 dark:text-white dark:group-hover:text-primary-400">
              Migrate from {{ guide.name }}
            </h3>
            <p class="mt-3 text-sm leading-relaxed text-secondary-600 dark:text-secondary-400">
              {{ guide.description }}
            </p>
            <span class="mt-5 inline-flex items-center text-sm font-medium text-primary-600 dark:text-primary-400">
              View migration guide
              <i class="fa-solid fa-arrow-right-long ml-2" aria-hidden="true" />
            </span>
          </RouterLink>
        </div>
      </div>
    </section>

    <section class="border-y border-secondary-200 bg-secondary-50 py-16 sm:py-20 dark:border-secondary-800 dark:bg-secondary-900">
      <div class="mx-auto max-w-4xl px-4 text-center sm:px-6 lg:px-8">
        <h2 class="text-3xl font-bold text-secondary-900 dark:text-white">Before you start</h2>
        <p class="mt-4 text-lg text-secondary-600 dark:text-secondary-400">
          Install TwoFac on your target device, protect exported files, and do not delete the old
          authenticator until new codes have been tested successfully.
        </p>
        <div class="mt-8 flex flex-col justify-center gap-4 sm:flex-row">
          <RouterLink
            to="/download/"
            class="rounded-lg bg-primary-600 px-6 py-3 font-semibold text-white transition hover:bg-primary-700"
          >
            Download TwoFac
          </RouterLink>
          <RouterLink
            to="/getting-started/"
            class="rounded-lg border border-secondary-300 px-6 py-3 font-semibold text-secondary-800 transition hover:bg-secondary-100 dark:border-secondary-600 dark:text-secondary-100 dark:hover:bg-secondary-800"
          >
            Read the setup guide
          </RouterLink>
        </div>
      </div>
    </section>
  </MainLayout>
</template>
