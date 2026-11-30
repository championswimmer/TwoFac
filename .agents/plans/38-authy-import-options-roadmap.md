---
name: Authy Import Options Roadmap
status: Planned
progress:
  - "[ ] Validate scope, terminology, ownership, and release/legal gates"
  - "[ ] Establish safe import UX and format-detection contracts"
  - "[ ] Implement cross-platform encrypted Authy payload decryption"
  - "[ ] Deliver previewable file/paste import in CLI and GUI"
  - "[ ] Add official re-enrollment and assisted iOS migration guidance"
  - "[ ] Add GDPR/requested-data CSV decryption support"
  - "[ ] Evaluate a non-shipping live Authy-client prototype"
  - "[ ] Run platform, security, privacy, and usability acceptance tests"
  - "[ ] Publish limitations, cleanup instructions, and maintenance policy"
---

# Authy Import Options Roadmap

## Goal

Give users several honest ways to migrate **standard TOTP accounts** from Authy into TwoFac without implying that an unsupported client protocol is reliable. The first product deliverables should be offline, local-only import of encrypted or already-decrypted data plus a first-class official re-enrollment path. Traffic-capture assistance, requested-data decryption, and any live Authy-client experiment are separate, gated options.

This is an implementation-options roadmap, not approval to call Authy's private device protocol. Research and implementation must be re-evaluated before each release because Authy has no documented consumer export API and has previously broken third-party device clients.

## Executive recommendation

1. **Ship first:** an `AuthyImportService` in `sharedLib` that detects, previews, decrypts, and converts local encrypted payloads and common paste/file exports. Keep all parsing/decryption local and only commit to the TwoFac vault after preview and explicit confirmation.
2. **Ship with it:** an official re-enrollment workflow in both Compose and CLI, with service-by-service completion and an explicit warning to retain Authy until every migrated code is verified.
3. **Document, then optionally assist:** iOS capture workflows can be linked as expert-assisted/manual migration. Do not embed a general-purpose TLS interception proxy, collect traffic, or install a trusted CA from the main application.
4. **Treat GDPR/requested-data import as a later adapter:** useful and low-network-risk, but supplied files are inconsistent and need schema review rather than assumptions embedded in the crypto layer.
5. **Do not ship live device registration initially.** A development-only spike may determine whether an account can safely register as a device, but it must remain opt-in, non-releaseable, and disabled until legal/ToS, attestation, account-lockout, maintenance, and support gates pass.
6. **Explicitly out of scope:** rooted-Android extraction automation, Android rooting guidance, certificate-pinning bypass, forging attestation, replaying another user's tokens, and migration of Authy proprietary 7-digit/server-backed apps.

The minimum recommended release is milestones M0-M4. M5 (GDPR) is recommended if fixtures and user demand justify it. M6 (live client) is research-only and may end in a documented “do not build” decision. M7 is release acceptance.

---

## Research conclusions and evidence

### What is actually available

| Finding | Planning consequence | Evidence |
|---|---|---|
| Twilio announced Authy Desktop EOL for March 19, 2024, and installed desktop devices subsequently lost service access in 2024. Authy has no supported consumer export feature; old desktop/client workarounds are not a supported base. | Do not rely on an installed desktop app, an old desktop extension, or the old client path. | [Twilio Authy Desktop EOL](https://help.twilio.com/articles/22771146070299-User-guide-End-of-Life-EOL-for-Twilio-Authy-Desktop-app) |
| `alexzorin/authy` archived after requests began returning `Attestation token is missing`, `error_code: 60000`; its README warns that the project is no longer functional and that unofficial use can suspend an account. | A copied `api_key`/headers/signature is insufficient. The old registration code is reference evidence, not a reusable current client. | [archived README](https://github.com/alexzorin/authy#readme), [issue #33](https://github.com/alexzorin/authy/issues/33) |
| The public Twilio Authy Application API is a server API for businesses protected by `X-Authy-API-Key`; it is closed to new Authy API customers and directed toward Verify. It does not export a consumer Authy account's authenticator vault. | Never ask an end user to obtain or enter a Twilio application API key as though it unlocks their Authy app data. | [Twilio Authy API](https://www.twilio.com/docs/authy/api) |
| Community consumer-device clients historically use an embedded consumer `api_key`, device registration, device seed, generated 7/10-second device OTPs, and now attestation-related material. That protocol is private and distinct from the public application API. | Separate `application API key`, `consumer client key`, `device seed/ID`, `attestation token`, and Authy backup password in the model and UI. None is interchangeable. | [`alexzorin/authy/authy.go`](https://github.com/alexzorin/authy/blob/master/authy.go), [`objects.go`](https://github.com/alexzorin/authy/blob/master/objects.go) |
| Current active repositories prove only capture/decryption techniques or individual direct-mode experiments, not a stable supported `client_secret` compatibility fix. One example attempts to mimic an observed mobile fingerprint while accepting an externally supplied attestation token and using an opaque random registration value; another avoids that path and captures an existing mobile session. | A copied consumer key, observed fingerprint, random registration value, or captured token is not a durable compatibility fix and does not compensate for server-side attestation. Require repeatable testing on owned accounts and a full device-cleanup review before considering release. | [`pauliusdotpro/authy-extractor`](https://github.com/pauliusdotpro/authy-extractor), [`client.ts`](https://github.com/pauliusdotpro/authy-extractor/blob/main/src/client.ts); [`authexodus`](https://github.com/jeffcaldwellca/authexodus) |
| Active iOS traffic-capture approaches intercept the user's own Authy backup download, then decrypt it locally. They use a temporary trusted CA/proxy and require certificate/proxy cleanup. | A companion/manual workflow is viable but has high UX, network, and trust burden. Bind it to a trusted local network, explicit consent, narrow capture to `api.authy.com`, and cleanup verification. | [`BrenoFariasdaSilva/Authy-iOS-MiTM`](https://github.com/BrenoFariasdaSilva/Authy-iOS-MiTM), [`epaul6/Export-Authy-Tokens`](https://github.com/epaul6/Export-Authy-Tokens), [`FranckRnt/AuthEx`](https://github.com/FranckRnt/AuthEx), [`authexodus`](https://github.com/jeffcaldwellca/authexodus) |
| Old Aegis support shows direct local extraction from a rooted Android install at `shared_prefs/com.authy.storage.tokens.authenticator.xml`. This is a rooted-device importer, not normal Android access. | Keep rooted-Android local extraction as an explicitly unimplemented research path. Do not request root, access another app's sandbox, or promise this in app UI. A user who separately obtains an export can still import a resulting supported payload. | [Aegis PR #107](https://github.com/beemdevelopment/Aegis/pull/107), [`AuthyImporter.java`](https://github.com/beemdevelopment/Aegis/blob/6abcfcea75a734299e8436768b58e72b46e6f464/app/src/main/java/com/beemdevelopment/aegis/importers/AuthyImporter.java) |
| Community decrypters consistently map `encrypted_seed` through Base64, derive 32 bytes with PBKDF2-HMAC-SHA1 using `salt` and `key_derivation_iterations`, decrypt with AES-256-CBC plus `unique_iv`, and validate PKCS#7 padding. Older implementations use a zero IV when that field is absent, but absence must be classified from verified fixtures rather than treated as a universal modern rule. | Implement this as a dedicated Authy compatibility primitive, not by changing TwoFac's vault crypto. Padding is only a corruption/wrong-password signal, not authentication. | [`FranckRnt/AuthEx/decrypt.py`](https://github.com/FranckRnt/AuthEx/blob/main/decrypt.py), [`Breno.../decrypt.py`](https://github.com/BrenoFariasdaSilva/Authy-iOS-MiTM/blob/main/decrypt.py), [`alexzorin/authy/crypto.go`](https://github.com/alexzorin/authy/blob/master/crypto.go) |
| Standard Authy “tokens” can be ordinary TOTP; Authy “apps” are device-specific proprietary records and cannot be represented by a portable `otpauth://` URI safely. | Preview and skip unsupported apps with a non-destructive explanation; classify from account type/provenance, not only digits or period, and never reinterpret a proprietary app as ordinary TOTP. | [alexzorin README: Apps vs Tokens](https://github.com/alexzorin/authy#my-twitch-or-other-site-token-is-different-to-the-one-i-see-in-the-authy-app), [Token2 migration limitations](https://github.com/token2/authy-migration#readme) |
| Requested-data/GDPR tooling exists, but exports and column names vary. GDPR Article 20 concerns structured, commonly used, machine-readable data where its conditions apply; it is not a guarantee that a controller will provide a specific undocumented schema. | Offer an adapter only after a requested export has been identity-verified, schema-inspected, and legal copy reviewed. Do not imply that every user has a legal entitlement in every jurisdiction. | [`serbbil/Authy-GDPR-Export-Decryption`](https://github.com/serbbil/Authy-GDPR-Export-Decryption), [GDPR Article 20](https://eur-lex.europa.eu/eli/reg/2016/679/art_20/oj/eng) |

### Current repository evidence

- `sharedLib/src/commonMain/kotlin/tech/arnav/twofac/lib/importer/adapters/AuthyImportAdapter.kt` already parses an **already-decrypted JSON array** with `{secret,digits,name,issuer,type,period,algorithm}` and silently skips invalid records. It is not an Authy client and it does not parse encrypted `authenticator_tokens`.
- `sharedLib/src/commonMain/kotlin/tech/arnav/twofac/lib/importer/ImportAdapter.kt` accepts only `String + optional password` and returns a list of URIs or one failure. It cannot express preview warnings, skipped Authy apps, wrong password versus malformed data, duplicate handling, or per-item failure without a richer contract.
- `sharedLib/src/commonMain/kotlin/tech/arnav/twofac/lib/TwoFacLib.kt` exposes `importAccounts(adapter, fileContent, password)`, but its implementation calls `addAccount` one at a time and collapses partial failure to a generic failure. `addAccounts` is already a better bulk primitive.
- `sharedLib/src/commonMain/kotlin/tech/arnav/twofac/lib/crypto/DefaultCryptoTools.kt` uses TwoFac-vault-specific **PBKDF2-HMAC-SHA256, 200 iterations, 256 bits, and AES-GCM**. Authy compatibility needs separate PBKDF2-SHA1/AES-CBC parameters; changing `CryptoTools` or vault constants would break existing data and would be a serious design error.
- `sharedLib` targets JVM, Native, and WasmJs (`sharedLib/build.gradle.kts` and `sharedLib/AGENTS.md`), so decryption must be validated on JDK/OpenSSL/WebCrypto providers, not merely JVM.
- `composeApp/src/commonMain/.../screens/AddAccountScreen.kt` supports a URI, camera QR, clipboard QR, and Google migration batches; it has no general file/paste import wizard. `AccountsViewModel.kt` supports URI and bulk URI submission but no adapter preview/password state.
- The existing Compose local backup picker/transport (`composeApp/src/commonMain/.../backup/LocalBackupPicker.kt`, platform actuals, and `SettingsViewModel.kt`) demonstrates cross-platform file selection on Android, iOS, Desktop, and Wasm. It is currently backup-specific and should either be generalized or wrapped by a separate import picker contract.
- `cliApp/.../commands/AddCommand.kt` accepts only one `otpauth://` argument; `TuiApp.kt`/`AddAccountScreen.kt` accept only a single typed URI. `backup import` is for TwoFac's own backup payload and must not be overloaded into third-party Authy import.
- HTTP is currently Ktor Android-only for `composeApp`: `composeApp/build.gradle.kts` adds `ktor-client-core` and `ktor-client-android` only under `androidMain`; no CLI HTTP dependency exists. Any live client is therefore a platform-boundary feature, not a small extension of `AuthyImportAdapter`.

---

## Option matrix

| Option | CLI | Compose GUI | Platforms | Safety/maintenance | Recommendation |
|---|---|---|---|---|---|
| **A. Official re-enrollment checklist** | `accounts migrate authy` prints/updates a service checklist; user pastes/scans each new `otpauth://`. | Guided Add Account source card with per-service states and explicit “do not delete Authy yet.” | All | No private protocol; highest reliability. | **Ship. Default path.** |
| **B. Import existing decrypted JSON / URI lines** | `accounts import --source authy ...`; stdin, file, `--dry-run`, preview. | Source picker/file chooser/paste field; preview rows, duplicates, warnings, confirm. | All, using file picker or text input. | Local-only; current adapter foundation. | **Ship in first technical slice.** |
| **C. Decrypt Authy-encrypted JSON locally** | `accounts import-authy --file ... --password-prompt`; never log secret. A future machine path must use an explicitly selected FD/TTY separate from export stdin. | Choose captured/GDPR-derived file, password sheet, progress/cancel, preview only after decryption. | All if crypto provider supports required primitives. | Local, but raw exports are highly sensitive and AES-CBC is unauthenticated. | **Primary implementation.** |
| **D. Paste/capture common export formats** | Accept stdin, JSON wrapper/list, `decrypted_seed`, `decrypted_authenticator_tokens`, line-separated URIs, later 2FAS/Bitwarden CSV adapters. | Paste box and file picker; auto-detect and explain source/risks. | All. | Format ecosystem drift; keep adapters narrow and versioned. | **Ship incrementally.** |
| **E. Requested-data/GDPR CSV adapter** | `--format authy-requested-data`, optional `--iterations`, schema map/override if necessary. | “I received a data export” flow; inspect headers and prompt only for missing KDF parameters. | JVM/Native/Wasm, CSV parser in common code. | Jurisdiction/legal language and inconsistent exports; no network contact. | **Recommended later milestone.** |
| **F. iOS capture/manual companion workflow** | CLI can import the resulting encrypted JSON but does not run the proxy by default. | On iOS/other devices show handoff instructions and import resulting payload; Desktop may later launch a separate signed companion. | Capturing commonly needs iOS + desktop; importing works all. | Certificate trust, Wi-Fi interception, secrets-in-memory, cleanup and pinning risk. | **Documentation first; companion is a product decision, not baseline.** |
| **G. Rooted Android local extraction** | Could import an extracted XML/JSON; no root automation. | Aegis-style direct app-database reader would require root and violates normal isolation expectations. | Android only. | Device compromise, platform drift, lock-out/legal risk. | **Explicitly out of product scope.** |
| **H. Live Authy device registration/fetch** | Opt-in experimental command only on a research branch: register, approve on existing mobile device, fetch encrypted records, verify, deregister. | No production screen until client reliability and supportability are proven; eventual state machine mirrors CLI. | Needs distinct HTTP engines on JVM, Native, Apple, Android, Wasm; CORS likely blocks browser flow. | Private protocol, attestation/integrity, account suspension/lockout, copied mobile identity, maintenance. | **Non-shipping spike only. Reassess/likely reject.** |

---

## Security and threat model

### Assets

- Authy backup password.
- Encrypted Authy token response and associated metadata.
- Decrypted TOTP seeds, `otpauth://` URIs, issuer/account labels.
- TwoFac vault passkey and vault ciphertext.
- If live mode exists: country code/phone number, device ID/seed, attestation token, generated device OTPs, API key/client metadata, and registration state.
- iOS capture credentials: temporary CA private key/certificate and local proxy configuration.

### Adversaries and failure modes

1. **Local malware/other local users:** can steal plaintext exports, clipboard contents, shell history, screenshots, or crash dumps.
2. **Network observer or malicious LAN host:** can interfere with untrusted capture/proxy flows, or steal a trusted CA if generated/stored insecurely.
3. **Supply chain/community tool:** a malicious importer, proxy, extension, or binary can exfiltrate seeds.
4. **Authy protocol or service change:** attestation changes, TLS pinning, field additions, request throttling, or account/device behavior can silently break a tool.
5. **User error:** selecting the wrong password, deleting Authy too early, importing an Authy app secret as generic TOTP, failing to remove a proxy/certificate, or leaving plaintext output files.
6. **Cryptographic ambiguity:** Authy CBC payloads have no authenticated encryption; valid PKCS#7 padding may occur by chance and damaged/corrupted data can occasionally resemble Base32/hex.
7. **Abuse:** a live protocol implementation could be adapted for phone-number discovery, forced registrations, token replay, or collection of someone else's data.

### Mandatory controls

- Import operates only on the user's explicitly selected local data or stdin. No upload, analytics, remote conversion, or automatic telemetry.
- Keep backup password, decrypted seeds, and device credentials in memory; never persist to logs, exception messages, shell history, crash reports, navigation state, or `rememberSaveable`.
- Do not pass Authy backup passwords on command lines. CLI uses hidden prompt or a one-shot pipe/FD; environment variables and shell arguments are documented as unsafe and supported only by explicit decision.
- For GUI, use password input `PasswordVisualTransformation` and clear buffers/state after success, cancel, backgrounding where appropriate, and process exit.
- Bound input size, token count, KDF iteration count, JSON nesting, CSV row/column sizes, and decryption concurrency to prevent memory/CPU denial of service.
- CBC decryption may report “wrong password or incompatible/corrupt payload” only. Validate padding, expected seed encodings, digits, and metadata; do not claim cryptographic authenticity.
- Preview decrypted data without placing full secrets in public DTOs or app state. Mask secrets and only reveal one at a time from a short-lived private session behind an explicit action. Import immediately re-encrypts each accepted URI into the TwoFac vault.
- Reuse `TwoFacLib.addAccounts` after full validation, and never partially write an unvalidated batch. Surface partial storage failures with stable indices for safe retry.
- Make duplicate detection non-destructive: define the identity comparison, unlock the vault before claiming a row is duplicate, show “already present” only in a post-unlock preview, allow skip by default, and never overwrite without explicit intent. Map `addAccounts` submitted-list indices back to source candidate IDs.
- A live client must never fabricate/forge attestation, copy another user's credentials, bypass device integrity, suppress certificate pinning, or use a phone number without the user's interactive approval. Prototype code should use only synthetic fixtures in CI.
- Capture/proxy workflow must generate an in-memory, short-lived CA key, narrow captured hostnames where possible, never relay captured bodies to third parties, and force a cleanup checklist: disable proxy, revoke/remove trust/certificate profile, delete exports, clear app/browser caches.

### Privacy statement proposed for product copy

> TwoFac decrypts Authy data locally on this device. Your Authy backup password and 2FA secrets are not sent to TwoFac or Twilio by this import flow. Plaintext exports remain sensitive until deleted. Authy has no supported consumer export API; unsupported live-client or proxy workflows may stop working and may create a new Authy device.

---

## Proposed shared contracts and data flow

### Domain models

Add a package under `sharedLib/src/commonMain/kotlin/tech/arnav/twofac/lib/importer/authy/`:

```kotlin
sealed interface AuthyImportSource {
    data class Paste(val content: String) : AuthyImportSource
    data class Bytes(val content: ByteArray, val fileName: String?) : AuthyImportSource
}

enum class AuthyFormat {
    PLAIN_JSON_ARRAY,
    AUTHENTICATOR_TOKENS_JSON,
    DECRYPTED_TOKENS_JSON,
    OTPAUTH_LINES,
    GDPR_REQUESTED_CSV,
    UNKNOWN,
}

enum class AuthyDisposition {
    IMPORTABLE,
    DUPLICATE,
    UNSUPPORTED_AUTHY_APP,
    INVALID,
}

data class AuthyImportCandidate(
    val index: Int,
    val issuer: String?,
    val accountName: String,
    val digits: Int?,
    val periodSeconds: Int?,
    val disposition: AuthyDisposition,
    val warningCode: AuthyWarningCode?,
    val maskedSecret: String?,
)

data class AuthyImportPreview(
    val format: AuthyFormat,
    val sourceCount: Int,
    val candidates: List<AuthyImportCandidate>,
    val warnings: List<AuthyImportWarning>,
)
```

Preview/UI DTOs must never contain full URIs or plaintext seeds, including in generated `toString()` output. The candidate `index` is an opaque handle; a short-lived session keeps the sensitive mapping privately and maps commit results back to source indices:

```kotlin
interface AuthyImportSession {
    val preview: AuthyImportPreview
    suspend fun commit(selectedIndices: Set<Int>): BulkImportResult
    fun close()
}
```

`AuthyImportService` responsibilities:

1. Detect format safely and strictly enough to prevent treating arbitrary JSON as an Authy export.
2. Parse/decrypt into normalized candidates without mutating storage.
3. Validate ordinary TOTP parameters.
4. Classify proprietary apps and invalid records.
5. Produce a masked preview and optional warnings.
6. Commit only selected, validated URIs through a bulk import operation.
7. Zero or overwrite sensitive buffers where the platform makes that meaningful; always scope lifetime to the operation.

### Existing API compatibility

- Keep `AuthyImportAdapter` as the source-compatible adapter for plaintext arrays; delegate it to the new normalized parser.
- Publish a deliberately small public preview/session contract for `composeApp` and `cliApp` because `internal` declarations in `sharedLib` cannot cross module boundaries. Keep parser, crypto, raw seed/URI storage, and implementation classes internal; update ABI dumps for intentional public additions.
- Extend or supplement `ImportResult`; do not overload its existing `Success(otpAuthUris)` shape with warnings. A `RichImportAdapter`/`ImportPreviewAdapter` can preserve other adapters and public ABI.
- Add `TwoFacLib.previewImport(...)` / `TwoFacLib.commitImport(...)` only if preview state can be passed without storing plaintext in long-lived app state. Alternative: keep orchestration in an `AuthyImportService` constructed with `TwoFacLib`.

### Encrypted payload parser

Support at least the following fields:

```json
{
  "authenticator_tokens": [
    {
      "account_type": "...",
      "name": "...",
      "original_name": "...",
      "issuer": "...",
      "digits": 6,
      "encrypted_seed": "<base64>",
      "salt": "<UTF-8 string>",
      "unique_iv": "<32 hex chars or absent>",
      "key_derivation_iterations": 100000
    }
  ],
  "apps": []
}
```

Rules:

- `unique_iv` absent/null/empty may mean 16 zero bytes only for verified legacy payload classes. Unknown formats without an explicit IV policy are rejected.
- `key_derivation_iterations` is required for captured API JSON; a proposed separate GDPR CSV adapter may require the user to confirm 100000 only when that is the documented source schema. Do not silently use an undocumented default for unknown JSON.
- Require a 16-byte IV and ciphertext with positive whole-block length.
- PBKDF2-HMAC-SHA1 derives 32 bytes.
- AES-256-CBC decrypts; validate PKCS#7 strictly.
- Normalize decrypted bytes:
  - reject empty/invalid UTF-8 if the payload is expected to be textual;
  - accept base32 seed text or hex-encoded seed by the fixture rules;
  - strip only documented padding/NUL/whitespace behavior, never arbitrary non-secret text;
  - re-encode raw/hex seeds to Base32 and explicitly validate Base32/hex, algorithm, digits, positive period, and HOTP-specific constraints before constructing an `OtpAuthURI`. `OtpAuthURI.Builder` assigns fields; it is not sufficient validation.
- Mark `account_type`/`apps` evidence of proprietary Authy-backed accounts as unsupported. Never use a proprietary/device-backed app secret as ordinary TOTP based only on displayed digits or period.

### Live client boundary (research only)

If M6 proceeds, define a narrow common protocol dependency without importing a concrete HTTP engine:

```kotlin
interface AuthyHttpTransport {
    suspend fun request(request: AuthyHttpRequest): AuthyHttpResponse
}

interface AuthyLiveClient {
    suspend fun startRegistration(request: AuthyRegistrationRequest): AuthyRegistrationState
    suspend fun pollRegistration(state: AuthyRegistrationState): AuthyRegistrationState
    suspend fun completeRegistration(...): AuthyDeviceCredential
    suspend fun fetchEncryptedBackup(credential: AuthyDeviceCredential): AuthyEncryptedPayload
    suspend fun deregisterDevice(credential: AuthyDeviceCredential)
}
```

Concrete `AuthyHttpTransport` actuals belong in each consuming platform:

- Compose Android: Ktor Android or platform HTTP.
- Compose Desktop/JVM: add a JVM engine, with TLS verification unchanged.
- Compose iOS: a Darwin engine or `URLSession` bridge.
- CLI Native: native Ktor/CURL/WinHTTP engine selected per `linuxX64`/`macosArm64`/`mingwX64`.
- Wasm/browser: likely impossible for private cross-origin/device registration and must remain **unsupported** unless an official CORS-capable flow exists.

This boundary lets tests drive the protocol with `FakeAuthyHttpTransport`. It must not put attestation-token acquisition, CA interception, certificate pin bypass, or mobile fingerprinting in `sharedLib`.

### Distinguish credential names in all code/help

| Term | Meaning | User input? |
|---|---|---|
| Twilio Authy Application API key | Server-side key from an Authy API/Twilio application for business verification (`X-Authy-API-Key`). | No; never requested by the consumer import flow. |
| Consumer client key/API key | Value embedded in a mobile/consumer client and used with the private consumer protocol. It is not an official export credential. | No normal UI; research-only and never advertised as a password. |
| Attestation token | Integrity/app token required by current private consumer requests, as indicated by error 60000. May be short-lived/tied to a client/device. | Never generated/forged or purchased; a future prototype may accept only a user-provided short-lived value after legal approval, but that is not a portable fix. |
| Device seed/ID | Credential created by registration and used to generate three device-auth OTPs. | Stored only temporarily in a research session and deregistered afterward. |
| Authy backup password | User-chosen password used to encrypt authenticator backup seeds. | Yes, in hidden local input; used only for decryption. |
| TwoFac vault passkey | Existing key used to unlock/re-encrypt imported accounts in TwoFac. | Yes, through existing unlock flow. |

---

## UX flows and states

### Compose: “Import or migrate from Authy”

Add a source selection near Add Account, not Settings backup:

1. **Choose method**
   - Re-enroll each service (recommended).
   - Import a local file.
   - Paste exported content or URIs.
   - Assisted capture/requested-data guidance.
2. **Safety acknowledgement**
   - Authy stays installed.
   - Only standard TOTP migrates.
   - Authy proprietary/7-digit apps require service re-enrollment.
   - Files and clipboard may contain raw secrets.
3. **Input state**
   - file selection with size/type validation;
   - paste box;
   - detect format and list accepted evidence without echoing full content.
4. **Password state**, only for encrypted payloads:
   - backup password hidden;
   - busy/cancel;
   - wrong/corrupt/unsupported classification;
   - no password retention.
5. **Preview state**
   - counts: total/importable/unsupported/invalid/duplicates;
   - issuer, account name, digits/period;
   - masked secret/reveal once;
   - unsupported reason;
   - per-row select/skip.
6. **Confirmation state**
   - unlock TwoFac if needed;
   - confirm selected count;
   - show “do not delete Authy until verification.”
7. **Progress/partial failure**
   - commit via bulk operation;
   - stable row/indices for storage failures;
   - no automatic retry that duplicates successful writes.
8. **Verification/cleanup**
   - generate TwoFac code;
   - compare against service/Authy;
   - list skipped Authy apps;
   - delete plaintext files, clear clipboard, remove proxy/certificate if used.

`AccountsViewModel` should not own format detection. Add an `AuthyMigrationViewModel` or `ImporterViewModel` in `composeApp/commonMain` with a dedicated UI state. Keep `AccountsViewModel` responsible for account list refresh after a successful commit.

Accessibility/localization: all strings go in `strings_accounts.xml` and translated resource sets, with error states usable by screen readers and no secret-bearing `contentDescription`.

### CLI command proposals

```text
2fac accounts migrate authy
    # Guided official re-enrollment checklist; optionally opens one-account add.

2fac accounts import-authy
    --file <path> | --stdin
    --format auto|plain-json|encrypted-json|otpauth|requested-csv
    --password-prompt (default for encrypted formats)
    --current-passkey-prompt
    --dry-run
    --preview
    --select <index,index,...> / --skip <...>
    --allow-partial
```

For machine use:

```text
2fac accounts import-authy --file export.json --json-result
```

Result JSON must contain counts, source format, warning/error codes, sanitized account labels, and indices—never passwords or seeds. A nonzero exit distinguishes malformed input, password/KDF failure, unsupported-only input, unlock failure, and partial storage failure.

The interactive TUI can expose:

1. “Import from Authy file” action.
2. Source/file path entry or platform-specific picker where available.
3. Hidden backup password prompt.
4. Paginated preview rows.
5. Select all/importable by default, unsupported skipped.
6. verification/cleanup instructions.

Keep `backup import` reserved for TwoFac backups. Introduce a separate `ImportCommand` namespace rather than overloading backup semantics.

### Official re-enrollment workflow

For each service:

- log in using an existing Authy code;
- prefer adding a standard authenticator method in the service settings rather than disabling existing 2FA;
- scan a fresh enrollment QR with TwoFac or paste its URI;
- enter the generated code on the service to confirm enrollment;
- disable/remove the old Authy method only after backup/recovery methods are secure;
- mark the service as verified in the local, non-secret checklist.

Do not persist a checklist with phone numbers, usernames, or issuer-specific secret data. A checklist is optional ephemeral UI state.

---

## Module and file roadmap

All paths below are proposed and exact names may be adjusted during implementation.

### `sharedLib`

- Create `src/commonMain/.../importer/authy/AuthyImportModels.kt`.
- Create `src/commonMain/.../importer/authy/AuthyFormatDetector.kt`.
- Create `src/commonMain/.../importer/authy/AuthyEncryptedPayloadParser.kt`.
- Create `src/commonMain/.../importer/authy/AuthyCryptoCompat.kt`.
- Create `src/commonMain/.../importer/authy/AuthyImportService.kt`.
- Refactor `importer/adapters/AuthyImportAdapter.kt` to delegate plaintext parsing.
- Add `AuthyUriLinesImportAdapter.kt`, `AuthyDecryptedTokensAdapter.kt`, and later `AuthyRequestedDataCsvAdapter.kt`, or keep them internal to the service to avoid unnecessary public API.
- Add a small public preview/session boundary for UI consumers; keep parser, crypto, URI/session secret storage, and warning generation implementation-internal.
- Add `TwoFacLib.previewBulkImport`/bulk commit behavior only if the service cannot safely orchestrate existing `addAccounts`; retain all storage mutation in `sharedLib`.
- Add no private-protocol HTTP implementation in the initial production milestones.
- Add common tests:
  - `AuthyImportAdapterTest` regression;
  - encrypted vector: current IV + old zero IV;
  - base32 and hex plaintext seeds;
  - PBKDF2 iteration values represented in fixtures;
  - corrupt Base64, IV, block length, padding, wrong password, empty/invalid seed;
  - unknown keys, missing optional labels, duplicated IDs;
  - unsupported proprietary `apps`/7-digit records;
  - input/iteration bounds and cancellation;
  - no secrets in model `toString()` or error messages.
- Add target tests or provider tests for JVM, Native/OpenSSL, and Wasm/WebCrypto; use known vectors rather than each target generating its own expected value.
- If public types are added, update `sharedLib/api/sharedLib.api` and `sharedLib/api/sharedLib.klib.api` through the normal ABI process.

### `composeApp`

- Add `src/commonMain/.../importer/AuthyFileReader.kt` as a generic `expect`/`actual` local input abstraction that checks type and platform metadata/size before allocating a full file. Do not rely on a backup picker that calls `readBytes()`/`arrayBuffer()` before enforcing the import cap.
- Reuse/generalize the current backup picker actuals under Android/iOS/Desktop/Wasm only after adding pre-read bounds and `.json`/`.txt`/`.csv` support:
  - `LocalAuthyImportPicker.android.kt`
  - `LocalAuthyImportPicker.ios.kt`
  - `LocalAuthyImportPicker.jvm.kt`
  - `LocalAuthyImportPicker.wasmJs.kt`
- Add `viewmodels/AuthyMigrationViewModel.kt`, keeping decrypted URIs in a short-lived non-navigation session only.
- Add `screens/AuthyMigrationScreen.kt` and small preview/password/cleanup components under `components/authy/`.
- Route from `AddAccountScreen.kt`, not from backup restore.
- After commit, trigger companion sync and refresh the account list through one existing coordinator path; do not duplicate account insertion UI logic.
- Add resource strings to `strings_accounts.xml` and all supported locales; no “upload” or “connect to Authy” copy for local-only flows.
- Add common ViewModel tests for source choice, password error, cancel, preview classification, commit selection, partial persistence, and state clearing.
- Add picker/platform smoke tests per target (cancel, unsupported file type, large file).
- Only in M6, add an explicitly platform-bound `composeApp` HTTP transport; never expose a release UI control before gate approval.

### `cliApp`

- Add `commands/AuthyImportCommand.kt` under `accounts`.
- Add `commands/AuthyMigrateCommand.kt` (official checklist) if separate from help.
- Add a `cli/importer/ConsoleImportPresenter.kt` that masks secrets, formats preview tables, and reads hidden passwords.
- Add a read-bounded file/stdin source adapter in native common code, with platform path handling kept minimal.
- Add TUI states/actions/screens:
  - add `AUTHY_IMPORT` to `TuiScreenId`;
  - implement `AuthyImportScreen : TuiScreen`;
  - add an `AuthyImportScreenState` field to `TuiAppState`;
  - add explicit `TuiAction` cases;
  - define asynchronous orchestration in `TuiApp` for file reads/password input, because the current action application is synchronous.
- Add tests to `AddCommandTest.kt` regression and new `AuthyImportCommandTest.kt`, with no real network/credentials.
- Live-client research, if allowed, goes into a disabled command or separate build feature rather than the normal release binary. Native engine selection and Ktor dependencies need target tests.

### Website/docs

- Update `website/src/pages/migrate/MigrateAuthyPage.vue` after implementation: currently it over-promotes old scripts and says manual is the only reliable method. Replace with a supported-options matrix, threat copy, iOS capture links, rooted Android “not in TwoFac,” and proprietary-app warning.
- Add a migration help page/content for encrypted payload fields and cleanup, but do not publish captured protocol endpoints, attestation bypasses, or private endpoint replay instructions in primary user documentation.
- Add release notes and a maintenance/compatibility status page for whichever live/assisted methods, if any, ship.

---

## Dependencies and platform decisions

### Baseline crypto dependency

The repository already uses `cryptography-kotlin 0.6.0`, with JDK, OpenSSL, and WebCrypto providers. The first technical spike must prove:

- PBKDF2 with SHA1 and arbitrary caller-provided iteration count;
- AES-CBC raw IV support and unpadding;
- byte output parity on JVM/Native/Wasm;
- predictable CPU/memory behavior for high iteration counts.

Do not add a second crypto dependency until that spike fails. If AES-CBC is unsupported on one target/provider, use a narrow platform `expect/actual AuthyDecryptor` rather than exposing a platform-specific AES library to UI code. Wasm WebCrypto PBKDF2 uses an asynchronous API and may keep the interface suspend.

### CSV dependency

Prefer a tiny, strict internal CSV parser if requested-data fields are simple. Add a library only if quoted multiline cells, BOMs, CRLF, and escaped quotes cannot be safely handled in a small tested parser. A CSV request export must be capped before reading.

### HTTP for a live client

No release work should add HTTP solely to satisfy live Authy migration. If M6 is approved, record:

- Ktor common core + engine versions for JVM/Android, Darwin, Native Linux/macOS/Windows, and Wasm;
- TLS/certificate behavior and redirect policy;
- CORS impossibility for Wasm;
- credential storage (prefer in-memory, never default persistent);
- request/response redaction;
- proxy use disabled except in a dedicated companion;
- fake transport as the sole test dependency.

Because the CLI is Kotlin/Native and the Compose app spans JVM/Native/Wasm, “HTTP is in common code” means transport-neutral protocol state, not one engine working everywhere.

### Platform matrix

| Capability | Android | iOS | Desktop/JVM | Web/Wasm | CLI Native |
|---|---:|---:|---:|---:|---:|
| Official re-enrollment + QR | Yes | Yes | Yes | Yes | URI/paste; no app camera |
| Paste/plain JSON | Yes | Yes | Yes | Yes | Yes/stdin |
| Encrypted file decryption | Spike | Spike | Yes expected | Spike | Spike |
| File picker | Existing FileKit path | Existing FileKit path | Existing FileKit path | Browser interop | Native file/stdin |
| iOS capture companion instructions | User handoff | User handoff | Guide/possible companion | Guide only | Result-file import |
| Rooted extraction | No product access | N/A | N/A | N/A | Imported file only |
| Live private client | Research engine + attestation gates | Research engine; likely user-agent/integrity concerns | Research-first only | Not planned/CORS | Research engine, platform-specific |

---

## Legal, terms, and maintenance gates

No assisted-capture or live-client capability may move from research to release without written decisions for:

1. **Terms and authorization:** Is operating an unofficial client/capturing the user's own session permitted for this distribution model? Obtain qualified legal review appropriate to intended jurisdictions. This roadmap does not assert permission.
2. **Trademark/affiliation copy:** Clearly state no affiliation with Twilio/Authy. Do not imply official API/export support.
3. **Attestation and client identity:** Reproducing an attestation or mobile integrity secret, bypassing checks, or relabeling a non-attested client as official is a release blocker.
4. **Account safety:** Test suspension, registration limits, push/SMS cost, deregistration semantics, and recovery on dedicated accounts. Never test against users' only recovery factor.
5. **Data portability wording:** Make jurisdiction and controller response conditional; request code/templates should not guarantee results or a specific field schema.
6. **Supply-chain trust:** If referencing community companions/tools, require reviewed source, reproducible release/build, signatures/checksums, minimal network access, and a revocation/update procedure.
7. **TLS interception:** Proxy companion must pass security review for CA key lifetime, capture scope, plaintext handling, local network access, update checks, crash cleanup, and certificate removal.
8. **Support policy:** Public compatibility status, last-tested Authy version/device date, a kill switch/feature flag, telemetry-free diagnostics, incident response owner, and a deprecation path.
9. **Store/packaging:** Mobile app-store policies concerning network instrumentation, root access, VPN/proxy configuration, and sensitive data handling must be reviewed.
10. **License compatibility:** Reimplement documented formats/crypto; do not copy GPL code (for example `authexodus`) into this project without a compatible licensing decision.

## Decision gates

| Gate | Required answer before proceeding |
|---|---|
| D1 — Format | Which exact files are in-scope: raw API JSON, already-decrypted JSON, URI lines, and requested CSV? Accept/reject examples with fixtures. |
| D2 — Crypto | Does `cryptography-kotlin` support PBKDF2-SHA1 + raw-IV AES-CBC on all required targets? If no, which target gets an actual? |
| D3 — Public ABI | Keep richer preview APIs internal, or intentionally publish a new `@PublicApi` contract and update ABI dumps? |
| D4 — File UX | Generalize backup pickers or build a separate import picker? |
| D5 — KDF bounds | What per-token and whole-batch iteration/CPU caps and minimum warning thresholds protect Wasm/mobile without rejecting real exports? |
| D6 — Product integration | Does assisted iOS capture live in docs, a separately distributed companion, or never in TwoFac? |
| D7 — GDPR | Are requested-data fixtures representative and is the legal copy approved? Is missing iteration count handled by confirmation or an explicit option? |
| D8 — Live client | Is there a verified stable route that does not forge/bypass integrity, create unacceptable account risk, or rely on a short-lived attestation? Legal/security owners must approve; default outcome is no. |
| D9 — Rooted Android | Reconfirm that only importing a file is in scope; no code accesses `com.authy.authy` or asks the user to root. |
| D10 — Release scope | Which platforms must ship together? Baseline local import need not wait for unsupported live-client targets. |

---

## Milestones and checkbox roadmap

### M0 — Validate scope and fixtures

- [ ] Record the D1-D10 decisions and name legal/security/maintenance owners.
- [ ] Collect **synthetic or user-consented sanitized fixtures only** for:
  - current encrypted `authenticator_tokens` JSON with `unique_iv`;
  - legacy zero-IV encrypted JSON;
  - wrapper and list variants;
  - current plaintext Authy adapter format;
  - line-separated `otpauth://`;
  - unsupported Authy apps;
  - requested-data CSV with BOM/quoted fields where available.
- [ ] Remove/replace any fixture that contains a real account name, phone, token, logo URL, or identifier.
- [ ] Verify field and crypto assumptions against at least two independent source implementations and at least one known synthetic vector.
- [ ] Document why Twilio application keys/Verify APIs are not an Authy consumer export path.
- [ ] Write compatibility status language: local file import is supported; live protocol is unsupported unless separately approved.

**Exit criterion:** format/crypto test vectors exist, terminology is agreed, and implementation has no dependency on private live endpoints.

### M1 — Shared preview and plaintext import foundation

- [ ] Resolve D3 and introduce a deliberately small public preview/session contract plus internal parser/crypto implementation; add format detection.
- [ ] Make `AuthyImportAdapter` delegate to the normalized plaintext parser and stop silently accepting malformed records.
- [ ] Add wrapper/list aliases, plaintext URI lines, and `decrypted_authenticator_tokens` parsing.
- [ ] Add per-item dispositions and warnings for invalid and duplicate records.
- [ ] Add strict bounds and secret-redacting errors.
- [ ] Refactor `TwoFacLib` import path to use validated bulk import and preserve partial indices safely.
- [ ] Add common tests and ABI validation if public types are introduced.

**Exit criterion:** plaintext/paste/file data can be detected, previewed, safely committed, and tested in shared code.

### M2 — Encrypted Authy compatibility crypto

- [ ] Implement `AuthyCryptoCompat` separately from vault `DefaultCryptoTools`.
- [ ] Add dynamic PBKDF2-SHA1, 256-bit output, AES-256-CBC, current/zero IV handling, strict PKCS#7 validation.
- [ ] Normalize base32, hex, and documented raw textual seed representations.
- [ ] Add KDF/token/batch bounds, cooperative cancellation, and bounded concurrency.
- [ ] Validate byte parity on JVM, Native/OpenSSL, and Wasm/WebCrypto or add target-specific actuals.
- [ ] Classify wrong password/corrupt payload without leaking plaintext or detailed crypto data.
- [ ] Add no external network call and no temporary disk output.

**Exit criterion:** all encrypted synthetic fixtures round-trip on supported build/test targets and security tests fail on malformed/unbounded inputs.

### M3 — CLI import and official migration

- [ ] Add `2fac accounts import-authy` file/stdin/preview/dry-run flow.
- [ ] Add a hidden password prompt; prohibit password command arguments and redact machine-result output. If export data comes through `--stdin`, read the password from a separate controlling console/TTY or explicit FD; never consume payload and prompt from the same stream.
- [ ] Add a guided `migrate authy` official re-enrollment command/checklist.
- [ ] Add equivalent TUI actions/states with preview and cleanup.
- [ ] Preserve stable indices and retry guidance for partial storage writes.
- [ ] Add command/TUI tests covering all error classes and cancellation.
- [ ] Confirm CLI native builds for macOS, Linux, and Windows.

**Exit criterion:** CLI can import encrypted/plaintext Authy payloads or guide re-enrollment with no network dependency.

### M4 — Compose GUI import and official migration

- [ ] Create or generalize the local import picker for all Compose targets.
- [ ] Add `AuthyMigrationViewModel` and a source-password-preview-confirm-cleanup screen.
- [ ] Route entry from Add Account while keeping TwoFac backup restore separate.
- [ ] Mask/reveal secrets safely; clear sensitive state on cancel/finish/background as appropriate.
- [ ] Add accessible warning and unsupported-app states; localize all strings.
- [ ] Trigger account refresh and companion sync once after commit.
- [ ] Add common ViewModel tests and platform picker smoke tests, including pre-read rejection of oversized files.
- [ ] Update website migration guidance to match the supported UI.

**Exit criterion:** Android, iOS, Desktop, and Web/Wasm provide the same local import capabilities or display an explicit, understandable target limitation.

### M5 — Requested data and extra export adapters

- [ ] Add a separate requested-data CSV detector/parser with BOM, CRLF, quotes, and malformed-row handling.
- [ ] Confirm KDF iteration representation against approved real/sanitized fixtures; never silently apply a source-wide constant for unknown data.
- [ ] Support URI text and common decrypted wrapper/list formats first.
- [ ] Optionally support 2FAS/Bitwarden/Aegis-derived exports as adapters only if the normalized TOTP shape is unambiguous.
- [ ] Add legal/privacy copy and a clearly non-guaranteed “request data from Twilio” guide.
- [ ] Add CSV/format tests and warning for accounts with missing issuer/algorithm/period metadata.

**Exit criterion:** requested files can be safely parsed without implying a legal guarantee or relying on inconsistent undocumented defaults.

### M6 — iOS assisted workflow decision and live-client spike

- [ ] Publish safe capture prerequisites: own devices/account, controlled network, iPhone/iPad, backups enabled, known password, no public Wi-Fi, proxy/certificate cleanup.
- [ ] Decide whether TwoFac only imports files from the companion tools or ships/links a separately distributed reviewed companion.
- [ ] Do not include a general proxy in the main mobile app.
- [ ] If a live-client spike is approved, keep it non-shipping and behind compile-time/branch flags.
- [ ] Implement fake-transport protocol tests: query/registration start/poll/complete/fetch/deregister, timeout, rejection, error 60000, throttling.
- [ ] Measure the exact minimum user-supplied values; reject a plan whose only “fix” is using a copied/forged mobile client secret or attestation token.
- [ ] Test only owned test accounts, with explicit account/device deregistration and lockout response plan.
- [ ] Security/legal review all request fingerprints, stored values, endpoint use, and terms.
- [ ] If no verified durable approach emerges, close M6 as “not approved” and record it; do not degrade safe release milestones.

**Exit criterion:** one documented decision—either an approved narrowly scoped companion/experiment, or explicit rejection of live client and bundled capture.

### M7 — Hardening, acceptance, and release

- [ ] Verify no password/secret is logged, persisted, copied into analytics, retained in navigation state, or included in error reports.
- [ ] Run secret-pattern log/capture review on success, wrong password, cancellation, crash, and low-memory cases.
- [ ] Add secret cleanup UX for plaintext files, clipboard, proxy, CA profile, and source-device settings.
- [ ] Test standard TOTP verification against a reference implementation and, where user-consented, the actual service.
- [ ] Test mixed batches and ensure proprietary apps are skipped, not converted.
- [ ] Run KMP provider/crypto tests and CLI native/build acceptance.
- [ ] Run accessibility, localization, cancellation, offline, and low-end-device tests.
- [ ] Obtain legal/security/store policy approval for every non-local method that ships.
- [ ] Publish source evidence, last-tested status, known failure states, cleanup instructions, and escalation/support path.

**Exit criterion:** privacy/security acceptance passes, supported platforms are documented, and no shipped text promises live Authy compatibility.

---

## Test matrix

| Test area | Required coverage |
|---|---|
| Format detection | Plain list, object wrapper, `authenticator_tokens`, deleted tokens, encrypted/decrypted variants, unknown/multiple candidate roots, malformed JSON/CSV, line URIs, stdin. |
| Crypto | SHA1 PBKDF2 known vectors; current and zero IV; Base64; PKCS#7; wrong password; truncation; changed IV/salt/ciphertext/rounds; seed conversion. |
| Bounds | Large body, too many records, high iterations, deep nesting, huge field, high concurrency, cancellation at each async boundary. |
| Classification | Standard 6/8-digit 30s TOTP, invalid digits/period, HOTP variants (if accepted), duplicate, proprietary Authy app regardless of displayed digits/period, unknown algorithm/account type. |
| Secret handling | Masked preview, no `toString`/logs, safe cancellation, state/background/process cleanup, machine JSON never contains secrets. |
| Storage | Validate entire batch before first write, stable indices, duplicate skip, partial persistence, refresh/sync failure does not re-import successes. |
| CLI | File/stdin, hidden prompt, dry-run, selection, partial failure, JSON output, Windows/Linux/macOS path behavior. |
| Compose | File picker cancellation, paste, password dialog, accessibility, lock/unlock, refresh, companion sync, all locales. |
| Cross-platform crypto | Same fixed fixtures on JVM, Native/OpenSSL, and Wasm/WebCrypto. |
| Live spike only | Synthetic mock transport for 60000, attestation required, SMS/push rejection, timeout, rate limit, device deregistration, server body redaction; no real endpoint in CI. |

---

## Explicit non-goals

- Providing an official or guaranteed Authy export API.
- Turning a Twilio Authy Application API key or Verify API key into a consumer vault credential.
- Bypassing/forging attestation, device-integrity checks, TLS pinning, or app identity.
- Automating phone-number lookup, account takeover, or registration for accounts the user does not control.
- Rooting or unlocking Android, reading another app's sandbox, hooking Authy, or shipping Aegis's old rooted-database path.
- Shipping a general-purpose MITM proxy in the main TwoFac app.
- Persisting Authy device seeds, attestation tokens, backup passwords, or raw decrypted exports.
- Converting Authy proprietary 7-digit/server-backed apps into generic TOTP.
- Claiming that a copied old `api_key`, a mobile app version/user-agent, or a `client_secret` fixes error 60000 permanently.
- Auto-uploading secrets to server-side conversion, analytics, crash reporting, support, or AI services.
- Replacing service-specific official re-enrollment or recovery-code setup.
- Retaining or deleting the Authy account automatically on the user's behalf.

## Risks and mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| Wrong password creates plausible padding/seed | Partial/wrong import or confusion | Strong parser, masked metadata preview, compare codes, user verification, do not label CBC authenticated. |
| High KDF rounds freeze Wasm/mobile | UI/device denial of service | Hard bounds, source-size cap, background/cancellable work, fewer concurrent decryptions, tests. |
| Authy fields/iterations change | Migration failure | Versionless tolerant detection but strict required fields; fixtures; maintenance notice; fall back to re-enrollment. |
| CA/capture tool handles unrelated traffic | Severe privacy loss | Narrow host capture, short-lived key, trusted local network, explicit cleanup, companion-only scope. |
| Private client account suspension/lockout | User loses access | Do not ship by default; owned test accounts; re-enrollment fallback; no coercive/repeated registration. |
| 7-digit Authy apps are treated as ordinary TOTP | Codes fail and user may delete Authy | Classification and warning, no silent conversion, verification checklist. |
| Plaintext file remains on disk | Credential theft | Warn before decryption, no automatic output, cleanup instructions/checklist, optional secure-delete is platform-best-effort. |
| API/attestation workaround becomes an abuse primitive | Harm and legal/store risk | Local-only account ownership checks, no forge/bypass, fake tests, feature flag, legal/security gate and kill switch. |
| Format adapter imports secrets from unrelated JSON | Data corruption/privacy | Require Authy evidence fields, preview type/source, reject ambiguous roots, explicit source selection. |

## Recommended acceptance criteria

A local-import release is ready only when:

1. A user can choose file or paste, see an accurate masked preview, and decrypt an encrypted fixture with the backup password.
2. Standard TOTP records import through the vault; invalid, duplicate, and proprietary records are clearly skipped.
3. The user can cancel at any stage without writing accounts.
4. Passwords/seeds are absent from logs, snapshots, shell arguments, result JSON, and persistent state.
5. CLI and GUI share the same format classification and crypto results.
6. JVM, Native, and Wasm provider parity is demonstrated, with target-specific limitations explicit.
7. Official re-enrollment remains the default and the UI keeps Authy available until codes are verified.
8. The product makes no claim that a live client or old desktop tool works.
9. Website help, cleanup instructions, and localization match the shipped flow.
10. Live client/capture/root automation remains disabled unless all D6-D9 and legal/security gates are explicitly passed.

## Source index

### Official and legal

- Twilio: [Authy Desktop End of Life](https://help.twilio.com/articles/22771146070299-User-guide-End-of-Life-EOL-for-Twilio-Authy-Desktop-app)
- Twilio: [Authy API overview and API-key model](https://www.twilio.com/docs/authy/api)
- EUR-Lex official legal text: [GDPR Article 20](https://eur-lex.europa.eu/eli/reg/2016/679/art_20/oj/eng)

### Consumer protocol and failure evidence

- [`alexzorin/authy` archived project and warning](https://github.com/alexzorin/authy)
- [`alexzorin/authy` issue #33: error 60000 / attestation missing](https://github.com/alexzorin/authy/issues/33)
- [`alexzorin/authy/authy.go`](https://github.com/alexzorin/authy/blob/master/authy.go) and [`crypto.go`](https://github.com/alexzorin/authy/blob/master/crypto.go)
- [`token2/authy-migration` warning and issue #12](https://github.com/token2/authy-migration/issues/12)

### Active capture/manual/decryption approaches

- [`BrenoFariasdaSilva/Authy-iOS-MiTM`](https://github.com/BrenoFariasdaSilva/Authy-iOS-MiTM)
- [`FranckRnt/AuthEx`](https://github.com/FranckRnt/AuthEx)
- [`epaul6/Export-Authy-Tokens`](https://github.com/epaul6/Export-Authy-Tokens)
- [`pauliusdotpro/authy-extractor`](https://github.com/pauliusdotpro/authy-extractor)
- [`jeffcaldwellca/authexodus`](https://github.com/jeffcaldwellca/authexodus) and its [security model](https://github.com/jeffcaldwellca/authexodus/blob/main/SECURITY.md)
- [`serbbil/Authy-GDPR-Export-Decryption`](https://github.com/serbbil/Authy-GDPR-Export-Decryption)
- Aegis rooted importer history: [PR #107](https://github.com/beemdevelopment/Aegis/pull/107)

### Local architecture

- `sharedLib/src/commonMain/kotlin/tech/arnav/twofac/lib/importer/adapters/AuthyImportAdapter.kt`
- `sharedLib/src/commonMain/kotlin/tech/arnav/twofac/lib/importer/ImportAdapter.kt`
- `sharedLib/src/commonMain/kotlin/tech/arnav/twofac/lib/importer/ImporterJson.kt`
- `sharedLib/src/commonMain/kotlin/tech/arnav/twofac/lib/TwoFacLib.kt`
- `sharedLib/src/commonMain/kotlin/tech/arnav/twofac/lib/crypto/DefaultCryptoTools.kt`
- `sharedLib/src/commonTest/kotlin/tech/arnav/twofac/lib/importer/AuthyImportAdapterTest.kt`
- `composeApp/src/commonMain/kotlin/tech/arnav/twofac/screens/AddAccountScreen.kt`
- `composeApp/src/commonMain/kotlin/tech/arnav/twofac/viewmodels/AccountsViewModel.kt`
- `composeApp/src/commonMain/kotlin/tech/arnav/twofac/backup/LocalBackupPicker.kt`
- `composeApp/src/commonMain/kotlin/tech/arnav/twofac/viewmodels/SettingsViewModel.kt`
- `composeApp/build.gradle.kts`
- `cliApp/src/commonMain/kotlin/tech/arnav/twofac/cli/commands/AddCommand.kt`
- `cliApp/src/commonMain/kotlin/tech/arnav/twofac/cli/commands/AccountsCommand.kt`
- `cliApp/src/commonMain/kotlin/tech/arnav/twofac/cli/tui/TuiApp.kt`
- `website/src/pages/migrate/MigrateAuthyPage.vue`
- `sharedLib/AGENTS.md`, `composeApp/AGENTS.md`, `cliApp/AGENTS.md`

All community tools above are evidence sources, not dependencies or endorsements. Their status, compatibility, licenses, and safety must be rechecked before linking or recommending them in a release.
