# TwoFac native messaging host

TwoFac's small Kotlin/Native executable (`twofac-native-host`) connects the browser extension to the Desktop Hub. It uses browser native-messaging framing: a four-byte little-endian length followed by one UTF-8 JSON message. Browsers launch it with `stdio`; it does not open a network listener or read the vault directly.

The host and desktop exchange the shared `HubRequest`/`HubResponse` contract. Chrome-family requests identify `CHROME_EXTENSION`. Firefox requests must explicitly identify `FIREFOX_EXTENSION` on every request, including after pairing; an omitted client type is normalized to `CHROME_EXTENSION`. `hub.launchDesktop` is a host-only method. Offline `hub.ping`, `hub.getStatus`, and launch responses report a `result.state` (`DESKTOP_NOT_INSTALLED`, `DESKTOP_INSTALLED_NOT_RUNNING`, or `DESKTOP_RUNNING`) and `result.canLaunchDesktop`.

## Use the extension with Desktop

1. Install the packaged TwoFac Desktop app and the matching Chrome or Firefox extension. In Desktop Settings → **Desktop Hub & Connected Clients**, turn on **Enable Browser Extension sync**. Restart the browser after registration changes.
2. Open the extension in **Auto** mode. If the native host is missing, the extension opens its standalone browser vault. If the host finds Desktop installed but not running, the extension offers **Open Desktop** when the host can launch it. Select it, or start Desktop yourself. The extension does not launch Desktop in the background.
3. When Desktop asks to pair the extension, approve only the request you started. Pairing does not unlock the Desktop vault. Unlock with the Desktop vault password, or use biometrics when Desktop offers them. If Desktop requires manual reauthentication, enter the Desktop password even if biometrics are configured.
4. Once connected and unlocked, the extension shows Desktop accounts and codes. Locking Desktop clears them from the extension, including a Chrome side panel that stays open. Enable the Desktop tray icon if you want the Hub to remain available after closing the main window.

**Standalone** uses the browser vault without connecting to Desktop. In extension Settings, switch between **Auto** and **Standalone**, re-pair with Desktop, or start an import of the browser vault. These controls are extension-only; the web app/PWA stays standalone.

### Bring an existing browser vault to Desktop

If the extension finds an existing browser vault when switching to Desktop, choose one of these options:

| Choice | What happens |
| --- | --- |
| Import into Desktop | Enter the **browser vault password** to read the source vault. The Desktop vault must be unlocked separately. The extension uploads the accounts in a batch and verifies them against the Desktop account list. |
| Use Desktop and keep the browser vault archived | Use the Desktop vault without copying or deleting the local browser accounts. |
| Use Standalone | Keep using the browser vault without connecting to Desktop. |

Import does not automatically delete the browser vault. The option to erase the local copy is available only after the extension verifies the whole batch on Desktop, and erasure must be confirmed while the source is unchanged. If the import is interrupted or cannot be verified, keep the browser copy and retry from Settings once Desktop is available. Retrying the same batch does not duplicate accounts already imported by that batch.

## Build and package

Link the host for the current development OS:

```sh
./gradlew --max-workers=2 -Dorg.gradle.jvmargs=-Xmx2g \
  :nativeHost:linkDebugExecutableLinuxX64
```

Use `linkDebugExecutableMacosArm64` or `linkDebugExecutableMingwX64` on macOS or Windows. Kotlin/Native writes `.kexe` on Linux/macOS and `.exe` on Windows below `nativeHost/build/bin/<target>/{debug,release}Executable/`.

The Compose packaging task copies the release host, removes the `.kexe` suffix, and places it beside the jpackage launcher:

- Linux: `bin/TwoFac` and `bin/twofac-native-host`
- macOS: `TwoFac.app/Contents/MacOS/TwoFac` and `twofac-native-host`
- Windows: `TwoFac.exe` and `twofac-native-host.exe`

The build finalizer also normalizes the POSIX launcher directory and executables to mode `0755`. This is required because the host refuses a group- or world-writable launcher. The jpackage runtime includes `jdk.net`, which the desktop's Linux `UnixDomainSocketAddress` peer-credential check needs.

```sh
./gradlew --max-workers=2 -Dorg.gradle.jvmargs=-Xmx2g \
  :composeApp:createDistributable
```

This task leaves a runnable distributable with the helper already present. `packageDeb`, `packageMsi`, and `packageDmg` (and their release variants) include the helper from the matching distributable directory before package assembly/signing. This #213 workflow does not replace the broader release/signing automation tracked separately as #216.

## Browser registration

TwoFac registers its native-messaging manifests automatically. Normal desktop startup synchronizes registration from the saved browser-integration setting, and changing the browser-integration toggle applies or removes it immediately. Registration is limited to detected, installed browsers and uses an absolute path to the packaged helper. Release registration uses host name `tech.arnav.twofac.host`. A generated Chromium manifest has this shape:

```json
{
  "name": "tech.arnav.twofac.host",
  "description": "TwoFac desktop integration",
  "path": "/absolute/path/to/twofac-native-host",
  "type": "stdio",
  "allowed_origins": [
    "chrome-extension://albmfcdjbemaakmaemedjdnlmbbggkbg/"
  ]
}
```

Firefox uses the same host name, `path`, and `type`, but `allowed_extensions` contains only `twofac@arnav.tech`. The Chrome store ID is `albmfcdjbemaakmaemedjdnlmbbggkbg`; no Edge store ID is known, so do not invent or register a wildcard Edge origin.

Automatic registration locations are:

| OS | Chrome-family | Firefox |
| --- | --- | --- |
| Linux | `~/.config/google-chrome/NativeMessagingHosts/tech.arnav.twofac.host.json` (also the equivalent installed Chromium-family profile locations) | `~/.mozilla/native-messaging-hosts/tech.arnav.twofac.host.json` |
| macOS | `~/Library/Application Support/Google/Chrome/NativeMessagingHosts/tech.arnav.twofac.host.json` (also detected Chromium-family profiles) | `~/Library/Application Support/Mozilla/NativeMessagingHosts/tech.arnav.twofac.host.json` |
| Windows | `%LOCALAPPDATA%\TwoFac\NativeMessagingHosts\tech.arnav.twofac.host.chromium.json`; `HKCU\Software\Google\Chrome\NativeMessagingHosts\tech.arnav.twofac.host` (and equivalent detected Chromium-family keys) point to it | `%LOCALAPPDATA%\TwoFac\NativeMessagingHosts\tech.arnav.twofac.host.firefox.json`; `HKCU\Software\Mozilla\NativeMessagingHosts\tech.arnav.twofac.host` points to it |

The table is descriptive, not a manual installation procedure. TwoFac writes these private manifests/keys; when browser integration is disabled, startup or the toggle removes the known entries. Restart a browser after its registration changes. Package installers do not need a separate native-messaging registration step.

Do not broaden `allowed_origins`/`allowed_extensions`, use `127.0.0.1`, disable descriptor checks, or weaken the Unix peer/process and executable ownership checks. The fixed extension IDs are part of the trust boundary.

## Development extension

Stage both unpacked extensions:

```sh
./gradlew :composeApp:stageChromeExtension :composeApp:stageFirefoxExtension
```

- **Chrome:** Open `chrome://extensions`, enable **Developer mode**, and use **Load unpacked** to select `composeApp/build/extension/chrome-unpacked`. Copy the ID Chrome assigned it.
- **Firefox:** Temporarily load `composeApp/build/extension/firefox-unpacked/manifest.json`. The generated manifest declares `twofac@arnav.tech`; Firefox does not use Chrome's unpacked ID or Chrome's side panel.

Do not create a debug native-messaging manifest by hand. Start TwoFac with the actual unpacked Chrome extension ID so the runtime registrar writes a development-only manifest for detected browsers, then enable browser integration. The debug registrar requires this ID even if you are testing only Firefox; the Firefox allowlist still uses the fixed Firefox ID. Replace `YOUR_UNPACKED_EXTENSION_ID` with the ID you copied:

```sh
./gradlew :composeApp:run \
  -Ptwofac.nativeHost.debugExtensionId=YOUR_UNPACKED_EXTENSION_ID
```

Only the `run` task receives `twofac.nativeHost.debugPath` and `twofac.nativeHost.debugExtensionId` JVM properties. The debug host is linked and normalized first, and runtime registration uses both properties. Production ignores the debug extension override and uses the release IDs. No production task receives a host path override.

The migration helper holds its verified snapshot only in memory. Closing the popup or migration view intentionally forgets that verification; repeat the password-verified, idempotent import before erasing after reopening.

## Troubleshooting

| What you see | What to check |
| --- | --- |
| **Auto** shows the local vault even though Desktop is installed | Check that browser sync is enabled and restart the browser. Check the [registration location](#browser-registration), exact extension ID, and absolute helper path. An unpacked Chrome build needs debug registration for its actual ID. |
| Desktop is stopped but **Open Desktop** is missing or does not work | Start Desktop directly and reopen the extension. Test **Open Desktop** with the packaged build: the host needs a trusted launcher beside it, which a loose debug helper may not have. |
| The extension cannot pair or a previously paired extension no longer connects | Check the Desktop browser-sync switch, then use re-pair in extension Settings and approve the new request on Desktop. Revoking a client or disabling its integration invalidates its old credential. |
| Pairing works but no Desktop codes appear | Check whether the Desktop vault is locked or requires manual reauthentication. Use the Desktop password when prompted. Biometric unlock is available only when Desktop reports it is ready. |
| Import fails or the erase option is unavailable | Use the browser vault password for the source, verify Desktop is unlocked, and retry the import. Do not clear browser storage to work around a failed verification. If the source changed after verification, re-import and verify the new contents before erasing. |
| A Flatpak or Snap browser cannot reach the host | See [Flatpak and Snap limitations](#flatpak-and-snap-limitations). Do not broaden the extension allowlist or disable sandboxing. |

## Manual verification

Use a test Desktop vault and disposable browser profiles with distinct test accounts. Run the extension checks in Chrome and Firefox; test the Chrome popup and side panel separately and use the Firefox popup. Use the packaged Desktop build for the stopped-host launch check.

| Check | Expected result |
| --- | --- |
| Start in **Auto** with no registered native host. | The extension opens its local browser vault; it does not attempt to launch Desktop. |
| Enable registration, restart the browser, and quit Desktop completely without removing registration. Open the extension, then select **Open Desktop**. | A launchable stopped installation offers **Open Desktop** instead of silently switching to the local vault. Desktop starts only after the explicit action. |
| Start pairing, first deny the Desktop request, then retry and approve. Revoke the paired client on Desktop and try again using re-pair in extension Settings. | Denial grants no vault access. Approval pairs the extension. Revocation prevents reuse of the old credential; re-pair requires a new approval. |
| Try manual unlock while Desktop is locked. If biometric unlock is configured and available, lock again and try biometrics. Repeat when Desktop requires manual reauthentication. | A wrong password or cancelled biometric prompt leaves codes hidden. A valid unlock shows Desktop codes. Manual reauthentication requires the Desktop password. |
| With Desktop codes visible, lock Desktop. In Chrome, also check the open side panel and reopen the popup. | The open extension view clears Desktop accounts and codes immediately. Reopening the other surface does not bring back stale codes. |
| Toggle **Standalone** and then **Auto** in extension Settings. | Standalone uses only the browser vault, even while Desktop is running. Auto can reconnect to Desktop. |
| Seed a browser vault and exercise each choice separately: import, use Desktop and archive the browser vault, and use Standalone. | Import makes the test accounts appear on Desktop after the browser password is accepted. Archiving leaves the local vault intact without importing; Standalone continues to show browser accounts. |
| Trigger import from extension Settings. Interrupt it before verification, then retry the same source. Test keeping the source and confirming erasure on separate test copies. | Failed or unverified import leaves the source intact. Verified retry does not duplicate already imported accounts. Erasure is optional and refused if the source changed after verification; erasing a verified, unchanged source leaves the Desktop copies available. |
| Open the web app at [web.twofac.app](https://web.twofac.app) with Desktop running, then repeat with Desktop stopped. | The web app/PWA stays on its own browser vault and offers no Desktop launch, pairing, or import controls. |

## Smoke tests and PR CI

The focused PR workflow links and executes the debug host on Linux x64, macOS arm64, and Windows x64. Run the local equivalent on Linux with:

```sh
./gradlew --max-workers=2 -Dorg.gradle.jvmargs=-Xmx2g \
  :nativeHost:linkDebugExecutableLinuxX64
python3 scripts/smoke-native-host.py \
  --binary nativeHost/build/bin/linuxX64/debugExecutable/twofac-native-host.kexe
```

The smoke test checks:

- little-endian framed JSON input and output;
- time to the first response;
- offline ping/status and launch availability results;
- clean process exit at browser stdin EOF;
- on Linux, a same-user private Unix-socket Desktop Hub that relays an unsolicited `accounts.changed` event before a correlated response; and
- on Linux, explicit desktop launch through a fixed harmless `TwoFac` sibling which writes only a marker and isolated discovery document.

Linux/macOS tests set temporary `HOME` and AppDirs directories. Linux additionally isolates `XDG_DATA_HOME` and `XDG_RUNTIME_DIR`. The Windows native AppDirs implementation resolves known folders through `SHGetKnownFolderPath`, so environment variables alone are not an isolation boundary; the smoke refuses to run if the real TwoFac AppData directory already exists and CI relies on a fresh ephemeral Windows runner profile. It never reads or writes an actual vault.

## Flatpak and Snap limitations

Host manifests installed under a user's normal browser profile cannot provide a host executable inside an unrelated Flatpak or Snap sandbox. Absolute paths outside that sandbox may also be hidden by confinement. A packaged browser may require its own native-messaging portal, permissions, and package-specific manifest layout; a host manifest in the host distribution alone is not sufficient.

Installing the regular DEB/MSI/DMG desktop app does not automatically bridge either sandbox. Do not propose disabling sandboxing, copying vault data into a browser profile, or adding broad host origins. Browser/package-specific integration must retain the same exact extension trust list and private, local IPC checks.
