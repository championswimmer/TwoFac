---
name: iCloud Sync Across the macOS and iOS App Family
status: Planned
progress:
  - "[ ] Validate the Apple signing, container, and local-broker assumptions with a throwaway macOS build"
  - "[ ] Define the shared sync domain, encrypted payload, and schema-version policy"
  - "[ ] Build a reusable Apple CloudKit adapter and migrate the iOS iCloud transport"
  - "[ ] Add the signed macOS Desktop iCloud broker and persistent local IPC"
  - "[ ] Route macOS CLI iCloud backup/sync commands through the Desktop broker"
  - "[ ] Add opt-in encrypted account synchronization with deterministic conflict handling"
  - "[ ] Add migration, account-change, erase, recovery, and offline handling"
  - "[ ] Build the real-device integration and concurrency test matrix"
  - "[ ] Update release signing, provisioning, notarization, and installation flows"
  - "[ ] Document user recovery guarantees and ship the phased rollout"
---

# iCloud Sync Across the macOS and iOS App Family

## Goal

Let the same Apple iCloud account serve as the backup and synchronization boundary for:

- the iOS TwoFac app,
- the Compose Desktop app on macOS, and
- the native `2fac` CLI on macOS.

A backup made by any one of these clients must be listable and restorable by the others. An optional synchronization mode must also converge account additions, updates, and deletions without requiring manual file transfer. Linux and Windows CLI/Desktop builds must keep working without Apple APIs and without exposing incomplete iCloud capabilities.

This plan deliberately separates:

1. **Encrypted backup/recovery snapshots** — complete, versioned recovery artifacts that a user can explicitly list and restore.
2. **Live sync** — incremental, opt-in replication of account state across devices.

They use the same iCloud provider, Apple identity, container, and encryption design, but they are not the same operation. Calling a periodic snapshot restore "automatic sync" would not correctly handle deletes, concurrent edits, or acknowledged remote state.

## Research conclusion

### Apple can share one private iCloud namespace across different apps

The iOS app, macOS Desktop app, and a signed macOS broker may have different bundle IDs while accessing the same iCloud container. Every participating App ID must be associated with the exact same registered container and all targets must claim that container in their authorized entitlements.

Use the existing container:

- `iCloud.tech.arnav.twofac.app`

Do not assume the Desktop or CLI bundle ID produces a compatible default container. Always construct the Apple client with the explicit shared identifier rather than `CKContainer.default()`.

Use CloudKit's **private database** for the same-person iOS/macOS use case. CloudKit is structured, supports change tracking, conflict detection, tombstones, account status, and partial failures. A shared database and `CKShare` are for collaboration between different Apple accounts; the public database is not appropriate for 2FA account material.

Relevant Apple documentation:

- [Enabling CloudKit](https://developer.apple.com/documentation/cloudkit/enabling-cloudkit-in-your-app)
- [CKContainer and shared-container behavior](https://developer.apple.com/documentation/cloudkit/ckcontainer)
- [Explicit container initializer](https://developer.apple.com/documentation/cloudkit/ckcontainer/init(identifier:))
- [Configuring iCloud services](https://developer.apple.com/documentation/xcode/configuring-icloud-services)

### The macOS CLI should not directly be the iCloud principal

A raw standalone executable is the wrong long-term owner of restricted Apple entitlements. It has no standard bundle location for an authorizing macOS provisioning profile. Apple explicitly recommends wrapping a daemon or command-line executable in an app-like structure when it needs a restricted entitlement.

The supported, least-surprising architecture is:

- the signed and provisioned `TwoFac.app` owns macOS iCloud access;
- the macOS JVM app exposes a narrow local broker;
- the `2fac` process acts as an authenticated local client of that broker.

An app-wrapped Kotlin/Native CLI could theoretically own its own profile, but making that the direct client would create a second Apple application identity, duplicate synchronization state, and leave more execution-context questions around Terminal, SSH, LaunchAgent, and GUI-user login. It is therefore a fallback, not the initial design.

Relevant Apple documentation:

- [TN3125: entitlements and provisioning on macOS](https://developer.apple.com/documentation/technotes/tn3125-inside-code-signing-provisioning-profiles)
- [Signing a daemon with a restricted entitlement](https://developer.apple.com/documentation/xcode/signing-a-daemon-with-a-restricted-entitlement)
- [Embedding helper tools in sandboxed apps](https://developer.apple.com/documentation/xcode/embedding-a-helper-tool-in-a-sandboxed-app)
- [Creating distribution-signed macOS code](https://developer.apple.com/documentation/xcode/creating-distribution-signed-code-for-the-mac)

The CLI iCloud dependency must be explicit: `2fac backup --provider=icloud` on macOS requires TwoFac Desktop to be installed and signed with the matching team/container. On Linux and Windows the provider remains unavailable, while local backup continues to work.

### CloudKit is preferable to making the local vault a live iCloud Drive file

The existing iOS implementation writes discrete encrypted files into an iCloud Documents ubiquity container. That is suitable for immutable recovery snapshots, but a live SQLite/KStore file must not be placed in iCloud. iCloud file synchronization is eventually consistent and can create file versions/conflicts; it is not a transactional database.

CloudKit is the better final backend for live account synchronization because its private custom zones expose server change tokens and record change tags. Use `CKSyncEngine` where its Objective-C/Kotlin bindings are practical on the project's supported iOS 17+/macOS 14+ baseline; otherwise start with the same `CKDatabase`/`CKOperation` model and preserve the same repository contract. The initial backup snapshot milestone may use the existing file transport while CloudKit integration is validated.

Relevant documentation:

- [CKSyncEngine](https://developer.apple.com/documentation/cloudkit/cksyncengine-5sie5)
- [Record-zone change fetching and persisted change tokens](https://developer.apple.com/documentation/cloudkit/ckfetchrecordzonechangesoperation)
- [CloudKit conflict save policies](https://developer.apple.com/documentation/cloudkit/ckmodifyrecordsoperation/savepolicy)
- [Apple's CloudKit sync-engine sample](https://github.com/apple/sample-cloudkit-sync-engine)
- [iCloud file-management lifecycle](https://developer.apple.com/library/archive/documentation/FileManagement/Conceptual/FileSystemProgrammingGuide/iCloud/iCloud.html)
- [iCloud document/data conflict behavior](https://developer.apple.com/library/archive/technotes/tn2336/_index.html)

### Sensitive values need application encryption in addition to CloudKit

CloudKit can encrypt values on-device, and a `CKAsset` is encrypted by default. With Advanced Data Protection, those keys are available only to the account owner and authorized participants. This is valuable defense in depth, but TwoFac should not make a provider-availability claim that depends on the user's Apple protection mode.

For synchronized 2FA seeds:

- keep the existing encrypted local vault;
- add a random per-vault synchronization key;
- encrypt sync payloads with authenticated encryption before upload;
- place ciphertext in a CloudKit encrypted field or encrypted `CKAsset`;
- keep labels, issuers, OTP URIs, recovery codes, and secrets out of record names, predicates, analytics, and logs.

Do not reuse the current user's local vault unlock passkey as the sync key. A passkey can be different on each device and is not a reliable cloud key-distribution channel. Store the sync key in an iCloud-synchronizable Keychain item in a Keychain access group shared by the iOS and macOS app identities. This key is separate from the current device-only biometric passkey item.

Relevant Apple documentation:

- [CloudKit encrypted fields](https://developer.apple.com/documentation/cloudkit/ckrecord/encryptedvalues)
- [Encrypting CloudKit user data](https://developer.apple.com/documentation/cloudkit/encrypting-user-data)
- [Synchronizable Keychain items](https://developer.apple.com/documentation/security/ksecattrsynchronizable)
- [Sharing Keychain items among apps](https://developer.apple.com/documentation/security/sharing-access-to-keychain-items-among-a-collection-of-apps)

## Current repository state

The existing code already provides the right high-level backup boundary:

- `BackupService` and `BackupTransport` in `sharedLib` already provide provider-neutral create/list/inspect/restore operations.
- The encrypted backup payload is versioned in `BackupPayload` and supports already-encrypted account entries.
- iOS registers `ICloudBackupTransport` with provider ID `icloud`.
- The iOS host already has:
  - `com.apple.developer.ubiquity-container-identifiers` for `iCloud.tech.arnav.twofac.app`,
  - `com.apple.developer.icloud-services` with `CloudDocuments`.
- Desktop only registers the local transport.
- The CLI constructs its own local-only `BackupTransportRegistry` in `BackupCommand.kt`.
- The existing Compose Desktop build already signs an `.app`, supports `macos.entitlements`, and has a precedent for JNA loading of a macOS native dylib (`MacOSKeychainBackend`).
- The release workflow currently ships the macOS CLI as an unsigned/raw `2fac.kexe` and the Desktop as a separate DMG.

Important implementation gaps:

1. The iOS transport uses iCloud Documents, not CloudKit.
2. Backup IDs are generated as `epochSeconds + process-local sequence`; two applications can create the same name in the same second.
3. The iCloud files are currently in the user-visible `Documents` scope rather than app-private data scope.
4. `supportsAutomaticRestore = true` exists, but there is no trustworthy convergence model.
5. The backup payload does not carry tombstones, account mutation versions, or encrypted sync-key metadata.
6. The desktop macOS bundle has no iCloud entitlement/profile setup.
7. The CLI has no provider registry or macOS broker path.
8. Desktop currently has Keychain support, but no synchronizable key abstraction or authenticated IPC boundary.

## Target architecture

```mermaid
flowchart LR
    IOS["iOS TwoFacUIKit app"] --> IOSCloud["Apple CloudKit adapter"]
    IOSCloud --> Cloud["CloudKit private DB\nshared iCloud container"]

    Desktop["macOS TwoFac Desktop JVM app"] --> MacBridge["Native Apple bridge / broker"]
    MacBridge --> Cloud
    MacBridge --> IPC["Authenticated local Unix-socket IPC"]

    CLI["macOS 2fac CLI"] --> IPC
    CLI -->|other platforms| Local["Local backup transport only"]

    Cloud --> Snapshots["Encrypted BackupSnapshot records"]
    Cloud --> Accounts["Encrypted Account/Tombstone records"]
    Cloud --> Meta["Vault metadata and sync generation"]
```

### CloudKit layout

Use one private custom zone, for example `TwoFacSync-v1`, in container `iCloud.tech.arnav.twofac.app`.

Record types:

| Record type | Purpose | Important fields |
|---|---|---|
| `VaultMetadata` | Establish one sync generation and key identity | protocol version, opaque vault ID, key ID, creation generation |
| `BackupSnapshot` | Explicit immutable recovery artifact | snapshot ID, created time, schema version, payload size, integrity hash, encrypted `CKAsset` |
| `AccountState` | Latest encrypted account state for live sync | stable account UUID, ciphertext, content version, key ID, tombstone flag |
| `SyncConflict` | Preserve both candidates when an edit cannot be merged safely | source account ID, deterministic candidate IDs, encrypted candidate payloads |

The metadata remains non-sensitive. Do not put issuer, account label, OTP URI, or secret into record names, queryable fields, or zone names.

### Apple adapter boundary

`sharedLib` owns:

- the sync repository/service contract;
- sync records after decoding, not `CKRecord` types;
- payload encryption and schema models;
- deterministic state transitions;
- tombstone/conflict policy;
- CloudKit-provider-independent error categories.

Suggested shared contracts:

```kotlin
interface AppleICloudSyncClient {
    suspend fun accountStatus(): ICloudAccountStatus
    suspend fun listSnapshots(): SyncResult<List<CloudSnapshotDescriptor>>
    suspend fun uploadSnapshot(snapshot: EncryptedSnapshot): SyncResult<CloudSnapshotDescriptor>
    suspend fun downloadSnapshot(id: String): SyncResult<EncryptedSnapshot>
    suspend fun deleteSnapshot(id: String): SyncResult<Unit>
    suspend fun synchronize(request: SyncRequest): SyncResult<SyncReport>
    suspend fun eraseCloudData(request: EraseCloudRequest): SyncResult<Unit>
}
```

The interface should remain implementation-oriented rather than exposing CloudKit, Foundation, sockets, or callback types.

Platform implementation:

- **iOS**: direct `platform.CloudKit` adapter in `composeApp/src/iosMain`, or a small Swift/Objective-C facade if concurrency/Swift-only APIs justify it.
- **macOS Desktop**: a small native Objective-C/Swift dynamic library called by the JVM through JNI/JNA. It executes inside the provisioned `TwoFac.app` process, which is the entitlement owner. Existing `MacOSKeychainNative` is the local precedent.
- **macOS CLI**: no direct CloudKit adapter; a typed local IPC client calls the Desktop broker.

Do not put CloudKit API types in `commonMain`, and do not add an Apple dependency direction from `sharedLib` to `composeApp` or `cliApp`. Apple implementation code belongs in the Apple platform source sets/host bridge; reusable synchronization state and policy remains in `sharedLib`.

### Kotlin/Native integration decision

Direct `platform.CloudKit` is the first implementation choice for iOS and the Apple-native bridge. Kotlin/Native ships Apple platform libraries and already supports Objective-C interop.

Use a Swift package plus an Objective-C-compatible facade only if direct bindings make `CKSyncEngine`, callback cancellation, or actor ownership materially unsafe. Keep all CloudKit records, server change tokens, callback threading, and memory lifetime inside that adapter. Kotlin-facing types should be Foundation-compatible data/strings or serialized protocol values, not raw Swift-only structs.

Relevant integration references:

- [Kotlin/Native platform libraries](https://kotlinlang.org/docs/native-platform-libs.html)
- [Kotlin Objective-C interop](https://kotlinlang.org/docs/native-objc-interop.html)
- [Compose Desktop native distribution and macOS signing settings](https://kotlinlang.org/docs/multiplatform/compose-native-distribution.html)

## Encryption and key lifecycle

### Backup snapshots

Preserve the current manual encrypted-backup behavior for an initial cross-platform release. A user-created snapshot remains restorable with its existing backup passkey even if a live-sync key is later unavailable.

Before CloudKit rollout:

- make encrypted cloud backups the default, with a clear plaintext warning only for deliberate local/manual export;
- use a globally unique snapshot ID, such as UUIDv7 plus epoch milliseconds, rather than a process-local counter;
- store the schema version and a deterministic integrity hash in metadata;
- keep snapshots immutable once acknowledged;
- support legacy iCloud Documents backups in the migration reader.

### Live sync key

For live sync, create a random 256-bit `SyncRootKey` only after the user enables iCloud sync:

1. Read `VaultMetadata` from the CloudKit private zone.
2. If metadata exists, read the Keychain item identified by its key ID and retain ciphertext locally until the key arrives.
3. If no metadata exists, create a new opaque vault ID/key ID and create a CloudKit record with optimistic conflict checking.
4. If another device wins the first-record race, discard the losing candidate and use the winner's vault/key ID.
5. Store the sync key as a synchronizable Data Protection Keychain item in the common access group.
6. Derive purpose-specific keys for account payloads and snapshots using a stable KDF context; do not use the root key directly in multiple protocols.
7. Never persist a plaintext key beside ciphertext, in settings, logs, a local JSON file, or an IPC request.

Keychain synchronization is eventually consistent. Cloud records may arrive first. In that case show **waiting for sync key**, preserve ciphertext, and never interpret an unavailable key as an empty vault.

### Account-change safety

- User sign-out or Apple Account switch must stop the old account's in-flight work and invalidate its engine/checkpoints.
- Do not upload account A's queued ciphertext into account B.
- Default to purging or quarantining the old cloud state from active UI while preserving the local vault only according to an explicit policy.
- A new account is not treated as a fresh empty vault until the user explicitly confirms re-enrollment.
- A CloudKit zone missing after encryption-key reset is a recovery event, not permission to upload the local vault automatically.

### Rotation and recovery

Version the key ID and keep the old key until all supported records are rewrapped. Rotation must be resumable. Support a separately protected recovery export that does not require iCloud Keychain to be present. Live sync remains optional; a user can remain local-only and continue manual encrypted backup/restore.

## Backup and sync state machine

Keep local save state separate from cloud state.

```mermaid
stateDiagram-v2
    [*] --> LocalOnly
    LocalOnly --> Enrolling: user enables iCloud sync
    Enrolling --> WaitingForKey: cloud vault exists, key not yet local
    Enrolling --> Ready: key established
    WaitingForKey --> Ready: synchronizable key arrives
    Ready --> Syncing: explicit fetch/send or engine schedule
    Syncing --> Ready: acknowledged
    Syncing --> Attention: conflict / quota / account / protocol error
    Attention --> Ready: user resolves and retries
    Ready --> LocalOnly: user disables sync
    Ready --> Erasing: user requests cloud erase
    Erasing --> LocalOnly: cloud acknowledgment and local queue reset
```

Persist:

- each local account's stable UUID and mutation generation;
- encrypted pending operations/outbox;
- last acknowledged CloudKit record change tags;
- the opaque CloudKit engine state/change tokens;
- vault and key IDs;
- last successfully processed snapshot/operation ID;
- the Apple Account identity boundary, represented without storing account secrets.

A cloud acknowledgment is not the same as saving the local vault. UI and CLI output must report both when they differ.

## Conflict model

Immutable backup snapshots have no content conflicts because every snapshot receives a globally unique ID. Do not overwrite a snapshot by using a deterministic "latest" name.

For live `AccountState`:

- use the stable `accountID` as the record identity;
- save with `ifServerRecordUnchanged`;
- when the server record changed, fetch the server candidate and rebase the local mutation;
- if the change can be merged deterministically (for example, independent non-secret metadata), apply and retry;
- if the encrypted account secret or OTP parameters differ, preserve both candidates in `SyncConflict`/the local conflict queue and ask the user instead of silently losing either;
- use explicit tombstones for deletion; a tombstone must suppress resurrection by older offline data;
- do not compare device wall clocks alone;
- make replay idempotent so retries after a crash do not duplicate an account or resurrect a deletion.

Account creation on two offline peers with the same logical account may produce separate UUIDs. Deduplicate only after payload comparison, and retain a safe import-level conflict path if labels or OTP configuration differ.

## macOS Desktop broker design

The Desktop process remains the macOS iCloud owner:

1. On macOS startup, initialize the native CloudKit/Documents bridge only if the distribution is actually provisioned.
2. Start a local broker server on demand and when the app is already open.
3. Listen at a per-user path under the app's macOS app-group container; do not place the socket in `/tmp`.
4. Authenticate each request by macOS process identity and/or signed-code audit information. A file path and OS username are not sufficient.
5. Accept versioned commands:
   - iCloud status;
   - list, create, inspect, restore, and delete backup;
   - explicit sync fetch/send;
   - enable/disable sync;
   - local/cloud erase status.
6. Return typed provider-unavailable/authentication/quota/conflict responses, not raw native exceptions.
7. Apply request timeouts and keep the app/broker alive until CloudKit callbacks settle.
8. Never send a passkey, raw account URI, or unencrypted payload to a broker client unless the request contract explicitly requires a terminal-input flow and IPC peer authentication passes.

If Desktop is not running, the CLI should attempt to launch it in broker-only/background mode and wait for a bounded readiness period. If launching is not possible or no signed Desktop app exists, return an actionable provider-unavailable message. Never claim cloud completion for a request merely queued to a broker.

For an eventual Mac App Store build, keep XPC/sandbox requirements isolated. A sandboxed helper is a separate deployment exercise; the fallback `com.apple.security.inherit` pattern must not be mistaken for a generic entitlement grant.

## macOS packaging and entitlements

### Desktop `TwoFac.app`

Update `composeApp/macos.entitlements` and the App ID/profile rather than signing iCloud entitlements ad hoc:

- `com.apple.developer.icloud-services`: `CloudKit`;
- `com.apple.developer.icloud-container-identifiers`: `iCloud.tech.arnav.twofac.app`;
- shared `keychain-access-groups` using the actual Team ID;
- application-group entitlement if used for the IPC directory;
- retain only the JVM hardened-runtime exceptions that the chosen JDK/distribution actually needs.

Configure the Compose native distribution to embed the correct `Developer ID` provisioning profile (and its runtime profile) in the packaged app. Existing ad-hoc fallback can remain for local non-iCloud builds/tests, but release artifacts that advertise the iCloud provider must be rejected if profile/capability verification fails.

### macOS CLI

Keep the raw executable for Linux/Windows and for a local-only CLI package if desired. For macOS releases:

- publish the CLI as dependent on the installed, provisioned Desktop app for iCloud operations;
- do not sign a bare CLI with restricted iCloud entitlements and assume they work;
- add a macOS-specific startup check for Desktop bundle identity, embedded profile, and broker protocol version;
- retain offline/local commands when the broker or iCloud are unavailable.

If a future standalone-CLI distribution is required, validate an app-like `TwoFacCLI.app` wrapper through Apple DTS and a real Developer ID profile before shipping. The fallback wrapper must contain `Info.plist`, a matching bundle ID, `embedded.provisionprofile`, signed main executable, and the same container/access-group grants. It is not enough to rename the current `2fac.kexe`.

### iOS

Keep `iosApp` as the entitlement/signing owner. Add `CloudKit` to iCloud services, associate the app ID with the shared container, and add the required synchronized Keychain access group. The Compose framework must not claim iCloud entitlements itself; the host application process does.

## Migration path from the current iOS Documents transport

1. Ship a read-compatible snapshot descriptor for the existing `Documents/TwoFacBackups` files.
2. Fix new snapshot IDs to be globally unique while continuing to list old names.
3. Add a CloudKit `BackupSnapshot` transport behind the same provider ID and shared backup UI.
4. During a bounded transition, list a union of legacy Documents and CloudKit snapshots, labeling the legacy source in diagnostics only.
5. On an explicit migration command, re-encrypt/copy selected legacy snapshots to CloudKit without deleting the old file until upload acknowledgment.
6. Do not parse or restore an ambiguous document conflict/bounced file automatically; show it as a separate candidate or quarantine it.
7. After a supported migration window, stop writing to Documents. Keep the legacy reader until the documented minimum app version no longer needs it.
8. For new data scope, prefer app-private CloudKit records rather than user-facing iCloud Documents.

The current transport must lose its `supportsAutomaticRestore = true` flag until the opt-in live-sync engine exists and the first-run/non-empty-vault policy is implemented. Manual list/restore remains available.

## Module and file routing

### `sharedLib`

Add domain and policy code in `commonMain`:

- `backup/` extensions for globally unique snapshot descriptors and compatibility metadata;
- `icloud/` models for provider-independent account state, vault metadata, sync requests/reports, error categories, and conflict/tombstone policy;
- `security/` protocols for deriving sync payload keys from the platform-owned sync key;
- deterministic merge and state-machine tests in `commonTest`.

Extend `nativeMain` only with APIs that apply to all native builds. Use an Apple-specific source set for Foundation/CloudKit data if that code truly serves iOS and macOS; do not place Apple imports in generic `nativeMain`.

### `composeApp`

- `src/iosMain`: native iOS CloudKit adapter and DI registration.
- `src/desktopMain`: macOS broker server, macOS provider registration, JNA/native bridge, and settings sync state.
- `src/commonMain`: provider-unaware Settings UX and state. No Apple APIs here.
- `src/desktopMain/native/macos`: Objective-C/Swift `TwoFacICloud` bridge compiled as a signed distribution dependency.
- `composeApp/macos.entitlements`: iCloud, Keychain access group, and any approved local IPC entitlement.

### `cliApp`

- Refactor `BackupCommand` to resolve an injected `BackupTransportRegistry` instead of constructing `LocalFileBackupTransport` inline.
- Register local transport on every platform.
- Register a `MacOsDesktopICloudTransport` only in `macosMain`.
- Add provider-aware `backup list/export/import` and explicit `sync status/fetch/send` commands.
- Keep terminal prompts for restore/decrypt only; do not add Apple account or CloudKit UI to the raw executable.
- Keep macOS IPC protocol types either in a small `sharedLib` contract package or a versioned wire package with no Apple imports.

### `iosApp`

- update host entitlements, App ID/capability configuration, and provisioning;
- keep CloudKit schema deployment/configuration in release documentation;
- ensure remote-notification/background capability is present only if the selected sync engine requires it.

## Detailed delivery phases

### Phase 0 — entitlement and broker proof

1. Create a throwaway Development- and Developer-ID-signed `TwoFac.app` with:
   - the shared CloudKit container;
   - the macOS JNA Apple bridge;
   - a minimal probe that returns account status and writes/reads an encrypted test record.
2. Package and launch the signed app exactly as release users will.
3. Launch the macOS CLI while the app is open and while it is closed, then verify the background-start broker handshake.
4. Inspect with `codesign -d --entitlements :-`, the embedded profile, `spctl`, and notarization validation.
5. Test with an isolated development CloudKit container/user; do not use production records.

**Exit gate:** A released-shape `TwoFac.app` can perform a CloudKit operation from the real process, and the CLI can request that operation only through the local authenticated broker.

### Phase 1 — shared sync domain and compatibility

1. Add stable sync protocol models and typed errors.
2. Replace process-local backup sequence names with a globally unique ID.
3. Add snapshot metadata validation, checksum verification, and legacy filename parsing.
4. Add unit tests for old/new IDs, corrupt payloads, wrong key, schema rejection, and platform unavailable states.
5. Introduce a protocol version and compatibility matrix; no platform writes an unknown record version silently.

### Phase 2 — iOS CloudKit backup migration

1. Implement a native iOS CloudKit client behind `BackupTransport`.
2. Register the shared container explicitly.
3. Upload encrypted snapshots as `BackupSnapshot` records with encrypted assets and immutable metadata.
4. Preserve read/migration support for the current ubiquity-container documents.
5. Add list/inspect/download/delete and account-status handling.
6. Test physical-device upload, download, delete, offline delay, and account switch.

### Phase 3 — macOS Desktop CloudKit broker

1. Add the Apple native bridge and JNA facade.
2. Add required Desktop entitlements/provisioning and reject incomplete iCloud releases.
3. Add the local broker server and signed-code peer authentication.
4. Reuse shared `BackupService` through a provider-aware macOS registry.
5. Add Desktop Settings status: enabled, unavailable, waiting for key, last cloud acknowledgment, and action-required conflict.
6. Package and notarize a DMG containing the correct profile and native bridge.

### Phase 4 — macOS CLI provider routing

1. Replace the local-only service constructor with the CLI platform registry.
2. Add `--provider=local|icloud` to backup list/export/import.
3. Add macOS IPC-backed implementation of provider status/list/upload/download/delete.
4. Launch the Desktop broker when closed; enforce readiness/timeouts and exit only after acknowledged completion.
5. Add a non-interactive mode with explicit machine-readable error codes, while never accepting secrets through unprotected environment variables.
6. Regression-test local backup on macOS, Linux, and Windows.

### Phase 5 — encrypted live sync

1. Add the opt-in iCloud sync setting (off by default).
2. Implement synchronizable-key establishment and waiting/recovery states.
3. Create CloudKit zone/metadata and `AccountState` records.
4. Persist an outbox and server change tokens before acknowledging local edits.
5. Implement explicit fetch/send first; enable `CKSyncEngine` scheduling only after state persistence is proven.
6. Add deterministic account merges, conflicts, and deletion tombstones.
7. Do not auto-import into a non-empty local vault; make first enrollment a confirmation flow.
8. Add "disable sync", "keep local", "erase cloud", and "recover from snapshot" paths.

### Phase 6 — account, erase, and failure hardening

1. Handle `CKAccountStatus` and Apple Account changes.
2. Preserve local edits during network, quota, throttling, and partial failures.
3. Handle `zoneNotFound` and `CKErrorUserDidResetEncryptedDataKey` as explicit recovery states.
4. Implement cloud erase across every used zone/container and record partial failure for retry.
5. Ensure deleting cloud data cannot be silently repopulated by an offline peer.
6. Prevent stale in-flight callbacks from updating a new Apple Account session.
7. Keep old protocol readers working until the migration window is closed.

### Phase 7 — release and rollout

1. Version-control the CloudKit schema export and deployment procedure.
2. Deploy production schema before shipping clients that write it.
3. Add CI checks for entitlements, embedded profile, Team ID, container ID, broker protocol version, and notarization.
4. Make iCloud unavailable instead of crashing when the host profile is absent or the user has no Apple Account.
5. Roll out backup parity first, then opt-in live sync, then optional automatic scheduling.
6. Monitor only non-sensitive aggregate sync outcomes: latency, transport error category, and conflict count. Never log payload, key, account label, or record ciphertext.

## Test strategy

### Shared deterministic tests

- UUID/epoch backup names never collide across concurrent service instances.
- Old and new backup filename parsers remain compatible.
- Wrong backup passkey and wrong sync key fail without mutating local state.
- Corrupt or downgraded schema data is rejected.
- Concurrent create/update/delete replay converges deterministically.
- Delete-versus-edit never silently resurrects a deleted account.
- Reordered and duplicate CloudKit events are idempotent.
- A local commit remains pending after a crash before cloud acknowledgment.
- Zone/key/account change invalidates stale tokens and in-flight callbacks.
- An empty-vault and non-empty-vault enrollment take different safe paths.

### Signed Apple integration tests

Use real signed iOS and macOS distribution-shape hosts with disposable Apple Accounts.

- iOS snapshot -> Desktop restore.
- Desktop snapshot -> iOS restore.
- Desktop snapshot -> macOS CLI restore.
- CLI snapshot -> iOS and Desktop restore.
- Two clients create snapshots in the same second; both remain listable.
- iCloud-only placeholder/offline download returns a retryable result.
- iCloud signed out, quota exceeded, throttled, partial failure, revoked entitlement.
- Development versus production container mismatch.
- live sync across three peers with account creation, label edit, secret change, and deletion.
- cloud ciphertext arrives before the iCloud Keychain sync key.
- two offline fresh clients attempt first enrollment simultaneously.
- erased cloud zone with an older offline device reconnecting.
- app/CLI launch, app sleep/wake, network loss, reboot, and termination.
- iCloud Keychain off, Advanced Data Protection off/on, biometric denial, and clean-device recovery.

Simulators and ad-hoc Gradle test binaries are insufficient for entitlement, provisioning, profile, push, and physical-iCloud evidence. The final macOS artifact must be tested as a notarized/Developer-ID app shape.

### CLI/macOS broker tests

- reject untrusted or incompatible peer.
- reject stale protocol and malformed/corrupt requests.
- timeout without leaving a false success state.
- work after launching the broker from a closed UI.
- preserve all local-only commands when Desktop/iCloud is absent.
- inspect local IPC and logs for plaintext leakage.

## Release gates and acceptance criteria

The backup-parity milestone is complete only when:

1. an encrypted backup produced on iOS is restored in macOS Desktop and CLI;
2. an encrypted backup produced by Desktop or CLI is restored in iOS;
3. legacy iOS Documents snapshots remain readable;
4. no supported operation requires a raw, unprovisioned CLI to call CloudKit;
5. no live database file is placed in an iCloud-synchronized directory;
6. the release artifact's Team ID, container ID, profile, native bridge, and broker identity are machine-verified.

The live-sync milestone is complete only when:

1. account additions, edits, and deletions converge across iOS, Desktop, and CLI after an explicit sync;
2. zero acknowledged edits are lost in the deterministic offline/conflict test matrix;
3. a cloud account/key change cannot upload one user's pending data into another account;
4. undecryptable remote data is retained and surfaced rather than treated as empty state;
5. delete/erase is not undone by an older offline peer without explicit recovery confirmation;
6. clean-device recovery succeeds from both live sync and an encrypted snapshot;
7. users can disable sync and continue with local storage/manual backup.

## Risks and mitigations

| Risk | Mitigation |
|---|---|
| A standalone CLI's entitlement/profile is not valid | Keep CloudKit in the provisioned Desktop app and route the CLI through authenticated local IPC |
| iCloud Documents conflict damages a live vault | Never sync the live KStore/JSON file; use immutable snapshots and CloudKit records |
| Same-second snapshot name collision | Use UUID-based IDs and ignore the old process-local sequence for new snapshots |
| Silent loss of 2FA secret changes | Preserve competing encrypted candidates and require conflict resolution |
| Keychain data and CloudKit records arrive in different order | Keep ciphertext and explicit `WaitingForKey`; never convert that state into empty data |
| Two offline first devices create different sync roots | Establish the first root through an optimistic CloudKit record; loser adopts the winner |
| Apple Account change uploads stale data | Isolate account generations, cancel in-flight work, and require explicit re-enrollment/import |
| Production CloudKit schema rejects client writes | Version/export/deploy schema before client rollout and test old/new clients |
| Automatic background sync is mistaken for an SLA | Show local save, last cloud acknowledgment, and manual fetch/send separately |
| `CKSyncEngine` K/N interop proves impractical | Keep the repository contract and use lower-level Objective-C CloudKit operations behind the same adapter |
| Developer ID/CloudKit configuration drifts across release workflows | Verify entitlements/profile/container in CI and as a release gate |

## Recommended PR sequence

1. **Proof and contracts**: signed macOS broker probe, provider-independent sync models, UUID snapshot IDs.
2. **iOS backup parity**: CloudKit snapshot transport plus legacy iCloud Documents reader.
3. **Desktop broker**: macOS CloudKit bridge, profile/entitlements, authenticated IPC, desktop restore/backup.
4. **CLI routing**: provider registry refactor and macOS broker transport.
5. **Sync key and CloudKit schema**: Keychain access group, vault metadata, production schema version.
6. **Live account synchronization**: account records, outbox, change tokens, conflicts, tombstones.
7. **Account/erase/recovery hardening**: Apple Account transitions, key-reset recovery, cloud erase.
8. **Rollout**: release automation, user documentation, opt-in UI, telemetry without sensitive data.

This sequence delivers cross-platform backup/restore before attempting the substantially harder live synchronization semantics, while keeping every later phase behind the same `icloud` provider and container.
