---
name: Periodic Vault Password Reauthentication
status: Completed
progress:
  - "[x] Define the shared policy, deadline, clock, and vault lock contract (#190)"
  - "[x] Centralize forced-password enforcement across vault routes and lifecycle (#191)"
  - "[x] Add device-local settings persistence, UX, and localization (#192)"
  - "[x] Enforce the policy in Android and iOS secure unlock (#193)"
  - "[x] Enforce the policy in desktop and browser secure unlock (#194)"
  - "[x] Add migration, lifecycle, bypass, and security coverage (#195)"
  - "[x] Integrate all workstreams and run relevant cross-platform validation (#196)"
---

# Periodic Vault Password Reauthentication

Implement the [periodic password epic](https://github.com/championswimmer/TwoFac/issues/196)
as an opt-in, per-installation policy. The allowed values are Off, 2, 7, 15, 30,
and 90 days. Only a successful manual vault password/passkey verification
starts or resets an interval; biometrics, device credentials, WebAuthn, cached
sessions, enrollment, and backup operations do not.

The implementation is split along the six child issues to keep the shared
security invariant separate from target-specific integration:

1. **#190 — Shared policy and lock contract.** Represent intervals as a typed
   domain model, use an injectable clock, fail safe on material rollback, and
   expose an explicit in-memory vault lock operation that preserves encrypted
   storage.
2. **#191 — Common enforcement.** Add one authoritative unlock decision and
   route startup, foreground, account, backup/import/export, and companion sync
   access through it. Clear stale decrypted state before display.
3. **#192 — Settings UX.** Persist only non-secret policy metadata per install,
   provide the supported choices and next-due date, authenticate enabling when
   no recent manual verification exists, and localize the UI.
4. **#193 and #194 — Secure unlock integrations.** Gate Keystore/Keychain,
   desktop secure storage, and WebAuthn retrieval on the common decision.
5. **#195 — Verification.** Cover exact boundaries, every interval, restart,
   lifecycle recovery, cancellation, rollback, corruption, password changes,
   reset/restore, caches, and sensitive routes. Security verification must
   confirm no OS authentication is treated as manual password verification and
   no plaintext secret is added to preferences.

CLI continues to require the vault password. Wear/watch companions use
independently persisted synced snapshots and remain outside this epic's
invalidation behavior.

## Verification notes and defined behavior

- Deadlines are based only on the installation's local device clock and a
  persisted maximum-observation timestamp. The policy detects material
  backward clock movement, but it is not server-attested and cannot distinguish
  a user-controlled clock that has remained consistently in the past.
- Manual password/passkey verification of the vault is the only operation that
  resets the deadline. Secure-device, cached, biometric, WebAuthn, enrollment,
  backup, restore, and import operations cannot reset it merely by succeeding.
- Disabling the policy keeps the last successful manual-verification metadata.
  Re-enabling uses that timestamp for the newly selected interval, so an old
  verification can make the policy immediately due. Shortening an enabled
  interval is enforced immediately. There is no separate password-change
  workflow in the app; a future workflow must clear/re-enroll secure
  credentials and explicitly record a successful manual verification through
  the coordinator.
- Deleting all local storage is an intentional locked-vault recovery route. It
  does not decrypt data, clears local decrypted/cached UI state and secure
  passkey credentials, returns the policy to Off, and locks the vault. The next
  enablement therefore requires a fresh manual verification.
- The CLI remains manual-password-only. Wear OS and watchOS receive
  independently persisted snapshots; this periodic policy prevents new
  phone/browser sync after expiry, but it does not invalidate snapshots already
  stored on a disconnected companion.
