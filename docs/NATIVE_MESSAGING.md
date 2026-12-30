# TwoFac native messaging host

TwoFac's small Kotlin/Native executable (`twofac-native-host`) connects the browser extension to the Desktop Hub. It uses browser native-messaging framing: a four-byte little-endian length followed by one UTF-8 JSON message. Browsers launch it with `stdio`; it does not open a network listener or read the vault directly.

The host and desktop exchange the shared `HubRequest`/`HubResponse` contract. Browser requests must identify `CHROME_EXTENSION` unless a Firefox pairing request explicitly identifies `FIREFOX_EXTENSION`. `hub.launchDesktop` is a host-only method. Offline `hub.ping`, `hub.getStatus`, and launch responses report a `result.state` (`DESKTOP_NOT_INSTALLED`, `DESKTOP_INSTALLED_NOT_RUNNING`, or `DESKTOP_RUNNING`) and `result.canLaunchDesktop`.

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

Release registration must use host name `tech.arnav.twofac` and an absolute executable path. A Chrome manifest has this shape:

```json
{
  "name": "tech.arnav.twofac",
  "description": "TwoFac desktop integration",
  "path": "/absolute/path/to/twofac-native-host",
  "type": "stdio",
  "allowed_origins": [
    "chrome-extension://albmfcdjbemaakmaemedjdnlmbbggkbg/"
  ]
}
```

Firefox uses the same host name, `path`, and `type`, but `allowed_extensions` contains only `twofac@arnav.tech`. The Chrome store ID is `albmfcdjbemaakmaemedjdnlmbbggkbg`; no Edge store ID is known, so do not invent or register a wildcard Edge origin.

Registration locations for unpackaged/manual installs are:

| OS | Chrome-family | Firefox |
| --- | --- | --- |
| Linux | `~/.config/google-chrome/NativeMessagingHosts/tech.arnav.twofac.json` (Chromium: `~/.config/chromium/NativeMessagingHosts/`) | `~/.mozilla/native-messaging-hosts/tech.arnav.twofac.json` |
| macOS | `~/Library/Application Support/Google/Chrome/NativeMessagingHosts/tech.arnav.twofac.json` | `~/Library/Application Support/Mozilla/NativeMessagingHosts/tech.arnav.twofac.json` |
| Windows | `HKCU\Software\Google\Chrome\NativeMessagingHosts\tech.arnav.twofac` points to the manifest path | `HKCU\Software\Mozilla\NativeMessagingHosts\tech.arnav.twofac` points to the manifest path |

On Windows, the default value of each registry key is the full manifest path. Package installers should register the installed path rather than copying a hard-coded build path. Restart the browser after registration, and remove the manifest/registry key when uninstalling an unpackaged host.

Do not broaden `allowed_origins`/`allowed_extensions`, use `127.0.0.1`, disable descriptor checks, or weaken the Unix peer/process and executable ownership checks. The fixed extension IDs are part of the trust boundary.

## Development extension

Register a development-only host manifest whose single origin is the unpacked extension's actual ID. Then opt into the native host for `:composeApp:run`:

```sh
./gradlew :composeApp:run \
  -Ptwofac.nativeHost.debugExtensionId=<unpacked-extension-id>
```

Only the `run` task receives `twofac.nativeHost.debugPath` and `twofac.nativeHost.debugExtensionId` JVM properties. The debug host is linked and normalized first. No production task receives a host path or development extension override.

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
