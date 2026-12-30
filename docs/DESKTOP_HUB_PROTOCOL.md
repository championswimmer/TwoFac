# Desktop Hub protocol

The KMP source of truth is `tech.arnav.twofac.lib.hub`. Messages are JSON serialized with `HubProtocolCodec`; streams use `HubFrameCodec` and `HubFrameDecoder`.

## Wire format

Each message is a UTF-8 JSON `request`, `response`, or `event` envelope. The message contains `protocolVersion`, correlation `id`, `type`, `method`, and the operation's `params`, `result`, or structured `error`. Requests can contain `clientId` and a `sessionToken`; credentials are never echoed in response models.

A frame is a 4-byte little-endian unsigned payload length followed by the JSON bytes. Empty frames and payloads over 1 MiB are invalid. A decoder accepts fragmented headers, fragmented payloads, and multiple complete frames in one chunk.

The current protocol is `1.0`. Receivers accept compatible `1.x` versions and reject malformed versions or unknown major versions. JSON decoding is strict: unknown envelope and descriptor fields fail instead of being silently ignored.

## Operations and events

Read operations are `hub.ping`, `hub.getStatus`, `accounts.list`, and `accounts.getOtps`. Pairing uses `hub.pairClient`. Session operations are `vault.unlockBiometric`, `vault.unlockManual`, and `vault.lock`. Mutations are `accounts.add`, `accounts.addBatch`, `accounts.delete`, and `accounts.updateColor`.

`hub.subscribe` enables `vault.locked`, `vault.unlocked`, `accounts.changed`, and `hub.shuttingDown` events. Desktop remains the authority for vault unlock policy, including periodic manual reauthentication.

`accounts.list` and `accounts.getOtps` response models expose only display metadata and short-lived generated codes. `otpauth://` URIs are accepted on add/import requests, but raw seeds, encrypted account blobs, password/passkey material, and sensitive request credentials are never standard response fields.

### Browser vault import

The extension unlocks the local source with the browser vault password. This password is not a Desktop unlock credential. With an approved pairing and an unlocked Desktop vault, the extension sends the source accounts using `accounts.addBatch`.

A successful batch returns `accountIds` in input order, one ID per input account. Success means every input resolves to a persisted Desktop account, whether newly added or already present on retry. Repeating the same batch is idempotent. An error or an interrupted response does not prove that no writes occurred, and a partial import is not a successful result.

Before offering to erase the local vault, the extension checks that the returned IDs cover the entire batch and are present in a fresh `accounts.list` response. Failure to verify leaves the source intact. Erasure is a separate, user-confirmed operation on browser storage and must not proceed if the source changed since verification. The import does not require a Desktop endpoint that exports raw seeds.

## Client trust and credentials

`hub.pairClient` accepts a `clientType` (`CLI`, `CHROME_EXTENSION`, `FIREFOX_EXTENSION`, or `OTHER`) and a `displayName` in addition to the request envelope's `clientId`. Desktop must have the corresponding integration switch enabled, then waits for an explicit in-app allow/deny decision. The successful result returns a random `sessionToken` once. Paired clients persist that token using their platform's protected storage and send it on every request after `hub.ping` and `hub.pairClient`. A same-user, peer-verified CLI may identify itself with `clientType = CLI` and use its enabled Desktop CLI integration without pairing; its client ID is still tombstoned after revocation, and it may optionally pair for a token-backed session.

Desktop stores only a salted hash of the token. Enabling an integration is required but does not bypass authorization; every paired request is checked against the client record, token hash, and current integration switch. Revocation or disabling an integration disconnects active sessions and invalidates the credential. Unknown, revoked, or missing credentials receive `PAIRING_REQUIRED`; disabled or invalid credentials receive `UNAUTHORIZED_CLIENT`. Pairing and manual-password unlock attempts are rate-limited independently per client.

`hub.ping` remains unauthenticated for discovery. It does not expose account or vault state. All account, event-subscription, vault, and status operations require either a valid paired token or the enabled, peer-verified same-user CLI path.

## Discovery

Desktop writes `desktop-hub.json` in TwoFac's user AppData directory. The strict schema is:

- `schemaVersion`
- `protocolVersion`
- `desktopVersion`
- `executablePath`
- `endpoint` (Unix socket path on macOS/Linux or named pipe on Windows)
- `pid`
- `updatedAtEpochMillis`

`DesktopHubDiscovery.detect` classifies evidence without performing I/O:

- `DESKTOP_RUNNING`: valid descriptor, endpoint reachable, descriptor PID running, and `hub.ping` succeeds.
- `DESKTOP_INSTALLED_NOT_RUNNING`: installation or descriptor exists, but endpoint/PID/ping evidence is incomplete or stale.
- `DESKTOP_NOT_INSTALLED`: neither installation nor a descriptor is present.

Thin clients supply platform-specific installation, process, and endpoint evidence to that state machine. For browser extensions, missing native-messaging registration is separate from a host response that reports `DESKTOP_INSTALLED_NOT_RUNNING`. Auto mode falls back to the browser vault when the native host is missing. A stopped installation with `canLaunchDesktop` offers an explicit **Open Desktop** action, which calls the host-only `hub.launchDesktop` method. Discovery never launches Desktop by itself.

When `vault.locked` arrives, extension views clear their displayed Desktop account data and codes immediately. The extension must not use cached Desktop codes as a standalone fallback. Standalone uses its own browser vault and sends no Hub requests; the PWA does not use the native-messaging channel. See [native messaging setup and verification](NATIVE_MESSAGING.md).
