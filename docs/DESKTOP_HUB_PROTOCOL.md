# Desktop Hub protocol

The KMP source of truth is `tech.arnav.twofac.lib.hub`. Messages are JSON serialized with `HubProtocolCodec`; streams use `HubFrameCodec` and `HubFrameDecoder`.

## Wire format

Each message is a UTF-8 JSON `request`, `response`, or `event` envelope. The message contains `protocolVersion`, correlation `id`, `type`, `method`, and the operation's `params`, `result`, or structured `error`. Requests can contain `clientId` and a session `token`; credentials are never echoed in response models.

A frame is a 4-byte little-endian unsigned payload length followed by the JSON bytes. Empty frames and payloads over 1 MiB are invalid. A decoder accepts fragmented headers, fragmented payloads, and multiple complete frames in one chunk.

The current protocol is `1.0`. Receivers accept compatible `1.x` versions and reject malformed versions or unknown major versions. JSON decoding is strict: unknown envelope and descriptor fields fail instead of being silently ignored.

## Operations and events

Read operations are `hub.ping`, `hub.getStatus`, `accounts.list`, and `accounts.getOtps`. Session operations are `vault.unlockBiometric`, `vault.unlockManual`, and `vault.lock`. Mutations are `accounts.add`, `accounts.addBatch`, `accounts.delete`, and `accounts.updateColor`.

`hub.subscribe` enables `vault.locked`, `vault.unlocked`, `accounts.changed`, and `hub.shuttingDown` events. Desktop remains the authority for vault unlock policy, including periodic manual reauthentication.

`accounts.list` and `accounts.getOtps` response models expose only display metadata and short-lived generated codes. `otpauth://` URIs are accepted on add/import requests, but raw seeds, encrypted account blobs, password/passkey material, and sensitive request credentials are never standard response fields.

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

Thin clients supply platform-specific installation, process, and endpoint evidence to that state machine.
