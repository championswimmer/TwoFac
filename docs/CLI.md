# TwoFac CLI

The CLI supports a single, interactive TUI when started without arguments and one-shot commands for scripting. In its default `auto` mode it uses the installed Desktop app's native Hub when available, avoiding concurrent access to the same encrypted account file.

## Backend selection

A normal invocation reads the saved backend from the CLI config. The modes are:

- `auto` (default): use a trusted Desktop Hub when running; otherwise use the standalone local vault.
- `desktop`: require the Desktop Hub and fail if it is unavailable or untrusted.
- `standalone`: require local-file mode. File backups and maintenance remain blocked while Desktop is running.

Set the future default with:

```bash
twofac storage --use-backend=auto
twofac storage --use-backend=desktop
twofac storage --use-backend=standalone
```

Global flags override the saved default for one invocation. Place them before the command:

```bash
twofac --desktop display
twofac --standalone accounts add 'otpauth://...'
twofac --backend=auto --launch-desktop
twofac --launch-desktop info
```

`--launch-desktop` asks an installed Desktop build to start before Hub detection. An unavailable, incompatible, or rejected Hub is never silently substituted with direct file access; choose `--standalone` explicitly only after Desktop is stopped.

## Commands

```bash
twofac                 # interactive TUI
twofac display         # print OTPs; live updates when attached to a terminal
twofac accounts add URI
twofac accounts remove ACCOUNT_ID
twofac lock            # lock the active vault, including Desktop
twofac info            # show platform, mode, and Hub endpoint/state
twofac storage --use-backend=auto
twofac storage delete
twofac storage clean
twofac storage reinitialize
twofac storage backup export [--encrypted] [-o DIR]
twofac storage backup import [-f FILE] [-i DIR]
```

Passkeys are never persisted. A passkey option is optional; the CLI requests one only after trying the active session/biometric unlock policy and only if an unlock prompt is actually required.

Backups and destructive `storage` commands are local-file operations. They are deliberately rejected while Desktop is running, even if `--standalone` was supplied. Stop Desktop and retry. `clean` and `reinitialize` use storage-layer reinitialization rather than writing an account file from the command layer.

## TUI

The home screen shows an active mode badge (`desktop` or `standalone`), lock state, and endpoint. Useful keys are:

- Up/Down: select an account
- Enter: open the selected account
- `/` or `f`: filter
- `n`: add an account
- `l`: lock the active vault (including a remote Desktop vault)
- `u`: unlock
- `s`: settings
- `q`: quit

Hub lock, shutdown, or disconnect events immediately clear rendered OTPs and account metadata. Account-change events trigger an OTP/account refresh. Changes to the default backend on the settings screen apply to the next invocation.

## Verification

Linux native verification:

```bash
./gradlew :cliApp:linuxX64Test
```

The Hub is an OS-native integration. macOS and Windows transport behavior requires testing on those hosts; a Linux test run does not verify those endpoints.
