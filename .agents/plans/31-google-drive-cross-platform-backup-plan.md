---
name: Google Drive Cross-Platform Backup Plan
status: Draft
---

> **Legend**
> - 🤖 **AGENT** — code/repository work or a non-interactive command the agent can run
> - ☁️ **AGENT + GCLOUD** — Google Cloud project work available to the authenticated CLI
> - 🧑 **HUMAN** — browser-only Google configuration, an interactive consent/sign-in step, a credential decision, or physical/interactive device testing

# Google Drive Cross-Platform Backup Plan

## Goal

Enable Google Drive as a unified backup/restore mechanism that works across **Android, iOS, Desktop (JVM), Web PWA, and CLI** — so a backup created on one platform can be restored on any other.

Watch OS is explicitly out of scope: it recovers via companion phone sync, not backup.

---

## Verified Google Cloud access

The authenticated `gcloud` session has the following access to project
`twofac-490000` (`1015542852833`):

- ☁️ The active principal has project `roles/owner`.
- ☁️ The agent can inspect and change IAM, enable/disable project services, and
  invoke supported Google APIs without asking a person.
- ☁️ `drive.googleapis.com` and `serviceusage.googleapis.com` are enabled.
- 🧑 Standard OAuth 2.0 client IDs, OAuth consent-screen settings, test users,
  and branding/verification are managed in the Google Cloud/Google Auth
  Platform browser console. The installed `gcloud` IAM OAuth client commands
  are a separate API and do not enumerate or manage these TwoFac client IDs.
- 🧑 Project credentials are gitignored and are not present in a clean
  clove/CI checkout. A person must provide the approved credential files, or
  the build must consume injected public client metadata and secrets supplied
  by the release environment.

A cloud-console task is therefore not automatically a human task: service and
IAM operations can be performed by the agent. OAuth client administration,
consent-screen policy, and interactive Google sign-in still need a human.

| Work | Owner | Why |
|------|-------|-----|
| Project identity, IAM, and service enablement | ☁️ AGENT + GCLOUD | The authenticated principal is a project owner |
| Standard OAuth clients, origins, redirects, consent screen, and test users | 🧑 HUMAN | Browser-only Google Auth Platform configuration |
| Gitignored credential-file provisioning | 🧑 HUMAN | Standard client downloads are not available through this `gcloud` CLI and secret files must not be committed |
| Source, build config, Xcode project entries, transports, and protocol mocks | 🤖 AGENT | Checked-in implementation work |
| Google sign-in/consent and physical or interactive device smoke tests | 🧑 HUMAN | Requires a person's Google approval and, where relevant, a real device |

---

## Current State

### What's implemented

| Platform | Transport ID(s) registered | Google Drive? |
|----------|---------------------------|---------------|
| Android  | `local`, `gdrive-appdata` | ✅ Fully implemented |
| iOS      | `local`, `icloud`         | ❌ No, uses iCloud only |
| Desktop  | `local`                   | ❌ No transport; local credential file is expected but gitignored |
| Web/Wasm | `local`                   | ❌ No |
| CLI      | `local`                   | ❌ No |

### Credential files per platform

| Platform | File | OAuth client_id |
|----------|------|-----------------|
| Android | `androidApp/src/main/assets/google-cloud-credentials.json` | `1015542852833-8l3u5il0o35qhb5noc3281uppqjpq00l` |
| Desktop | `composeApp/src/desktopMain/google-cloud-credentials.json` | `1015542852833-jglc153im0j68gptkdlai0dkf1ri458q` |
| iOS     | `iosApp/google-cloud-credentials.plist`                    | `1015542852833-fdda6v6e4v5mmif8s7npk9p66413c58r` |
| Web/Wasm | `composeApp/src/webMain/resources/google-cloud-credentials.json` | `1015542852833-860bnc30lappoict61lbtv3m9p17glrt` |
| CLI     | `cliApp/src/commonMain/resources/google-cloud-credentials.json` | `1015542852833-v2l5pbv85aus436ccv73q27ploaqo78c` |

The client IDs above all use the `twofac-490000` project number. The files
themselves are not present in a clean checkout, so this table is not proof that
the release environment has them.

---

## ✅ Good News: appDataFolder is scoped per GCP Project

Initial research suggested that Google Drive's `appDataFolder` might be isolated per OAuth Client ID, which would have forced us to use a single shared Client ID across all platforms.

However, deep research into the Google Drive API documentation confirms that **the `appDataFolder` is shared across all OAuth clients as long as they belong to the same Google Cloud Project ID.**

**Consequence**: We **can and must** use separate OAuth client IDs for iOS, Android, Desktop, and Web (as required by Google's OAuth policies for native apps/origins), while still being able to seamlessly read and write to the exact same `appDataFolder` for a given user.

### Action items for credentials

1. ☁️ **AGENT + GCLOUD**: Verify project identity, IAM, enabled APIs, and any
   project-level restrictions. The current checks pass: the principal is a
   project owner and the Drive API is enabled.
2. 🧑 **HUMAN — Google Auth Platform**: Verify the Android, iOS, Desktop, Web,
   and CLI client records, including package/bundle identifiers, origins, and
   redirect URIs. Standard client records cannot be managed through the
   installed `gcloud` commands.
3. 🧑 **HUMAN — credentials**: Download/provide credential files needed for a
   local build. Never commit them. Prefer build-time injection of public
   client metadata where a platform permits it.
4. 🤖 **AGENT**: Re-run non-interactive protocol probes after client
   configuration changes.
5. 🤖 **AGENT**: Document client configuration and the cross-platform sharing
   invariant without committing secret values.

---

## Platform-by-platform implementation plan

### Android — Already implemented ✅

- `GoogleDriveAppDataBackupTransport` in `composeApp/src/androidMain/` is production-ready.
- Uses `https://www.googleapis.com/auth/drive.appdata` scope via Google Identity `AuthorizationClient`.
- Auth is GMS-backed (activity-based OAuth consent).

**Action needed:** Revalidate the Android OAuth client and consent
configuration before release. No transport-code work is planned.

### iOS — Needs new Google Drive transport

Currently iOS only has `ICloudBackupTransport`. The plan expects a gitignored
Google credential file at `iosApp/google-cloud-credentials.plist`, but that
file is not present in a clean checkout and no Drive transport is implemented.

**Required work:**

1. 🤖 **AGENT**: Implement `GoogleDriveAppDataBackupTransport` in `composeApp/src/iosMain/` using Ktor with Darwin HTTP engine and an injected `tokenProvider` (same pattern as the shared `GoogleDriveRestClient` refactor).

2. 🤖 **AGENT**: Add an `expect/actual` `GoogleDriveAuthProvider` interface — `iosMain` actual wraps `ASWebAuthenticationSession`-based OAuth flow to acquire access tokens and passes them to the Kotlin layer.

3. 🤖 **AGENT — Xcode project file**: Add the selected OAuth dependency and the
   `REVERSED_CLIENT_ID` URL scheme to the checked-in Xcode project/`Info.plist`.
   This is repository configuration, not a Google Cloud operation.

4. 🧑 **HUMAN — credentials**: Provide and approve the iOS credential file
   (or an injected public client ID and reversed client ID) after confirming
   the corresponding Google Auth Platform client.

5. 🤖 **AGENT**: Register `GOOGLE_DRIVE_APPDATA` transport in
   `composeApp/src/iosMain/kotlin/tech/arnav/twofac/di/IosModules.kt`.

6. 🤖 **AGENT**: Run automated OAuth/Drive integration tests with mocks.
7. 🧑 **HUMAN**: Complete the real Google consent and iOS device smoke test.

### Desktop (JVM) — Needs credentials and implementation

The plan references `google-cloud-credentials.json`, but the gitignored file is
absent from a clean checkout. `desktopBackupModule` only registers `local`.

**Required work:**

1. 🤖 **AGENT**: Implement `GoogleDriveAppDataBackupTransport` in `composeApp/src/desktopMain/` using the shared `GoogleDriveRestClient` with Ktor/OkHttp engine.

2. 🤖 **AGENT**: Implement the "installed app" loopback redirect OAuth flow in `desktopMain`:
   - Spin up a temporary `HttpServer` on an ephemeral localhost port to capture the authorization code.
   - Open the authorization URL in the system browser via `Desktop.getDesktop().browse(uri)`.
   - Exchange the auth code for access + refresh tokens.
   - Refresh tokens automatically before expiry.

3. 🤖 **AGENT**: Persist the refresh token via `MacOSKeychainBackend` on macOS. For Linux/Windows, store in the platform credential store (this may require a stub `UnsupportedDesktopSecureUnlockBackend` path for platforms without a keyring implementation yet).

4. 🤖 **AGENT**: Make the Desktop build read client metadata from an injected
   local/CI resource and fail with an actionable error when it is absent.

5. 🧑 **HUMAN — credentials**: Supply the gitignored Desktop OAuth credential
   file to local/release environments; the agent cannot download a standard
   OAuth client file with the current `gcloud` command set.

6. 🤖 **AGENT**: Register `GOOGLE_DRIVE_APPDATA` in `desktopBackupModule` in `DesktopModules.kt`.

7. 🤖 **AGENT**: Run automated protocol tests with mock OAuth and Drive endpoints.

8. 🧑 **HUMAN**: Complete the real Google consent prompt and smoke-test on
   macOS, Linux, and Windows.

> **Note on `client_secret`**: If the Desktop installed-app credential file
> contains a `client_secret`, RFC 6749 §2.1 still classifies a native app as a
> public client, so the secret is not confidential. Do not commit it or rely on
> it as an access control.

### Web/Wasm PWA — Needs new transport + web OAuth client

No Google Drive transport is implemented for the web target, and the
gitignored web credential file is absent from a clean checkout.

**Required work:**

1. 🧑 **HUMAN — Google Auth Platform**: Verify the Web OAuth client, its
   authorized JavaScript origins, and the consent configuration. Supply the
   public web client ID through build-time configuration.

2. 🤖 **AGENT**: Read the web `client_id` from an injected build-time value
   rather than requiring a gitignored credential file in the checkout.

3. 🤖 **AGENT**: Implement a `google-auth.mts` TypeScript bridge that loads the Google Identity Services (GIS) library and exposes `requestDriveToken(): Promise<string>` via a `@JsModule` interop — same pattern as `backup.mts`, `crypto.mts`, etc.

4. 🤖 **AGENT**: Implement `GoogleDriveAppDataBackupTransport` in `composeApp/src/wasmJsMain/` using the shared `GoogleDriveRestClient` with the Ktor JS HTTP engine, fed by the GIS token provider.

5. 🤖 **AGENT**: Keep GIS access tokens in memory only. Do not assume GIS
   provides a refresh token; re-request authorization when the access token is
   absent or expired.

6. 🤖 **AGENT**: Verify/update the PWA's Content Security Policy to allow `connect-src https://accounts.google.com https://www.googleapis.com`.

7. 🤖 **AGENT**: Register `GOOGLE_DRIVE_APPDATA` in the wasmJs DI module init.

8. 🤖 **AGENT**: Run browser automation up to the Google-controlled consent
   boundary and test Drive behavior with a fake token/provider.
9. 🧑 **HUMAN**: Complete the real OAuth consent prompt and Drive round trip in
   a browser.

### CLI — Needs an installed-app OAuth flow

The CLI is a native binary (Kotlin/Native, no GMS). It can use a browser and
loopback redirect on desktop systems, with a manual code-paste fallback.

**Required work:**

1. 🧑 **HUMAN — Google Auth Platform**: Verify the CLI client type and the
   redirect/device configuration. The referenced client exists, but the agent
   cannot change a standard Google Auth Platform client from `gcloud`.

2. 🤖 **AGENT**: Test the selected grant without completing user consent.
   Current probe result: requesting a device code with the
   `drive.appdata` scope returns HTTP 400 `invalid_scope`; requesting `openid`
   succeeds. Do **not** implement the CLI around an unverified assumption that
   this client can acquire the Drive scope through the device grant.

3. 🤖 **AGENT — recommended fallback**: Implement the installed-app
   authorization-code flow with PKCE and a loopback redirect in
   `cliApp/src/commonMain/`:
   - Open the authorization URL in the system browser where one is available.
   - Capture the authorization response on an ephemeral localhost listener.
   - Exchange the code for access + refresh tokens.
   - Support a paste-the-redirect/manual mode for environments without a
     browser.

4. 🧑 **HUMAN — only if device flow remains a requirement**: Reconfigure/create
   a TV and Limited Input client in Google Auth Platform and confirm that
   Google permits `drive.appdata` for that client. Then provide the replacement
   public client ID. If Google rejects the scope, keep the loopback/PKCE
   fallback.

5. 🤖 **AGENT — after a grant is available**: Implement polling only if the
   device grant passes the same `drive.appdata` probe:
   - POST to `https://oauth2.googleapis.com/device/code` → receive `device_code` + `user_code` + `verification_url`.
   - Print to terminal: `Open https://google.com/device and enter code XXXX-XXXX`
   - Poll `https://oauth2.googleapis.com/token` until the user approves or timeout.
   - Exchange for access + refresh tokens.

6. 🤖 **AGENT**: Implement `GoogleDriveAppDataBackupTransport` in `cliApp/src/commonMain/` using the shared `GoogleDriveRestClient` with Ktor native HTTP engine.

7. 🤖 **AGENT**: Store the refresh token in the OS keyring:
   - macOS: `security add-generic-password` / Keychain API (via platform call already used in `MacOSKeychainBackend`).
   - Linux: `libsecret` / `secret-tool` (new platform call needed).
   - Windows: Windows Credential Manager (new platform call needed).

8. 🤖 **AGENT**: Add Drive subcommands to `BackupCommand.kt`:
   - `twofac backup export --provider=gdrive`
   - `twofac backup import --provider=gdrive`
   - `twofac backup list --provider=gdrive`
   - `twofac backup auth gdrive` (explicit login/token setup command)

9. 🤖 **AGENT**: Automate token exchange, polling/timeout, cancellation, and
   Drive HTTP behavior with mocks.
10. 🧑 **HUMAN**: Complete the real Google sign-in and end-to-end cross-platform
    restore test.

---

## Shared Transport Core — Refactoring opportunity

The existing Android `GoogleDriveAppDataBackupTransport` contains Drive REST logic (list, upload, download, delete) that is pure HTTP and could be extracted into a `commonMain` or shared non-platform-specific location.

**Recommended refactor** (do before implementing per-platform transports):

1. 🤖 **AGENT**: Extract a `GoogleDriveRestClient` into `composeApp/src/commonMain/` that accepts:
   - An injected `HttpClient` (Ktor; engine provided per platform)
   - An injected `tokenProvider: suspend () -> String`

2. 🤖 **AGENT**: Refactor Android's `GoogleDriveAppDataBackupTransport` to delegate to `GoogleDriveRestClient`.

3. 🤖 **AGENT**: All other platform transports (iOS, Desktop, CLI, Wasm) become thin wrappers: provide platform engine + platform OAuth token acquisition → `GoogleDriveRestClient` does the rest.

---

## Backup file naming — Cross-platform compatibility check

Current backup file names: `twofac-backup-{epochSeconds}-{suffix}.json`

- Android: sets `name = descriptor.id` on upload; filters by `BACKUP_FILE_PREFIX = "twofac-backup-"` on list.
- iOS (iCloud): uses `fileName` directly as backup ID.
- CLI: filters by `twofac-backup-` prefix and `.json` suffix.

The naming is already consistent. Since all platforms share the same `appDataFolder` (under the same GCP Project), they will all see and correctly parse each other's backup files. No format change needed.

---

## Token persistence per platform

| Platform | Where to store refresh token |
|----------|------------------------------|
| Android  | GMS manages token lifecycle automatically (no action needed) |
| iOS      | iOS Keychain via `KeychainHelper` (already used for session passkey) |
| Desktop macOS | `MacOSKeychainBackend` (already implemented) |
| Desktop Linux/Windows | Platform credential store (needs implementation in `DesktopSecureUnlockBackend`) |
| Web/Wasm | No refresh token persisted; GIS access token remains in memory |
| CLI      | OS keyring via platform-specific native call |

---

## Prerequisites and pre-emption checklist

Before implementing any new Google Drive transports, the following must be resolved:

### Must-do before any cross-platform Drive work

- ☁️ **AGENT + GCLOUD**: `twofac-490000` is accessible with project-owner
  permissions and `drive.googleapis.com` is enabled.
- 🧑 **HUMAN — Google Auth Platform**: Verify all standard OAuth client records,
  redirect URIs/origins, consent configuration, and the CLI grant choice.
- 🧑 **HUMAN — credentials**: Provide gitignored credentials or approve public
  client-ID injection for each build environment.
- 🤖 **AGENT**: Extract shared `GoogleDriveRestClient` into `composeApp/src/commonMain/` (do this first, before any per-platform work).
- 🤖 **AGENT**: Use loopback/PKCE for CLI unless the human-provided device
  client passes the `drive.appdata` probe.

### Must-do per platform (in recommended order)

| Order | Platform | Owner |
|-------|----------|-------|
| 1 | Shared `GoogleDriveRestClient` refactor | 🤖 AGENT |
| 2 | iOS: transport + `ASWebAuthenticationSession` OAuth | 🤖 AGENT code/config + 🧑 HUMAN client/consent/device test |
| 3 | Desktop: transport + loopback OAuth | 🤖 AGENT |
| 4 | CLI: transport + loopback/PKCE auth | 🤖 AGENT + 🧑 HUMAN client/consent test |
| 5 | Web/Wasm: transport + GIS JS bridge | 🤖 AGENT + 🧑 HUMAN client/origin/consent test |

### Nice-to-have (hardening)

- 🤖 **AGENT**: Add integration test that verifies two platform configurations with different client IDs (but same project) can both list each other's backup files.
- 🤖 **AGENT**: Ensure `BackupProviderCapabilityRules` in sharedLib correctly marks `gdrive-appdata` as available on each platform when registered.
- 🤖 **AGENT**: Document the credential file locations and the "cross-platform appDataFolder sharing" invariant in `AGENTS.md`.
- 🤖 **AGENT**: Verify/update CSP headers for Web/Wasm build to allow `accounts.google.com` and `googleapis.com`.
- 🤖 **AGENT**: Handle Drive quota errors (429) and partial failures gracefully in all transport implementations.
- 🧑 **HUMAN**: Complete real-account consent and cross-platform smoke testing:
  create a backup on Android and restore it on Desktop and vice versa.

---

## Relationship to existing plan 13

This plan narrows down and expands Phase 3 of `13-backup-transports-rollout-plan.md`:

- Phase 3, item 20 ("Build a shared Drive transport core") → addressed by the shared `GoogleDriveRestClient` refactor above.
- Phase 3, item 23 ("Roll out by platform") → each platform is broken out in detail here.
- The initial concern about `appDataFolder`-per-client-ID isolation has been resolved via research, confirming that clients within the same GCP project share the `appDataFolder`. We can proceed safely.
