---
name: Periodic Vault Password Reauthentication
status: In Progress
progress:
  - "[x] Define the shared policy, deadline, clock, and vault lock contract (#190)"
  - "[ ] Centralize forced-password enforcement across vault routes and lifecycle (#191)"
  - "[x] Add device-local settings persistence, UX, and localization (#192)"
  - "[ ] Enforce the policy in Android and iOS secure unlock (#193)"
  - "[ ] Enforce the policy in desktop and browser secure unlock (#194)"
  - "[ ] Add migration, lifecycle, bypass, and security coverage (#195)"
  - "[ ] Integrate all workstreams and run relevant cross-platform validation (#196)"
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
