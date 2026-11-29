---
name: linux-desktop-run
description: Build, run, drive and screenshot the Compose Desktop app (composeApp) on Linux, including headless Xvfb setups.
---
# Skill: Run the desktop app on Linux (headless or not)

Verified: `:composeApp:desktopJar` builds and `:composeApp:run` launches; no source fixes needed.
On a machine with a real desktop session, just `./gradlew :composeApp:run`. The rest is for headless/Xvfb (agents, CI).

## Build

`./gradlew :composeApp:desktopJar` (compile check) or `./gradlew :composeApp:run` (launch).

## Headless launch + screenshots

Needs `Xvfb`, `import` (ImageMagick), `python3` with pip. No sudo required.

```bash
setsid nohup .agents/skills/linux-desktop-run/scripts/launch.sh /some/workdir >/dev/null 2>&1 </dev/null &
sleep 60      # first paint takes ~45-60s; a black frame may just mean "not yet"
DISPLAY=:98 import -window root shot.png                       # full screen
DISPLAY=:98 import -window root -crop 790x570+48+48 +repage app.png   # app window
```

Interact (XTEST via python-xlib, `<workdir>/pylib` is created by launch.sh):

```bash
DISPLAY=:98 python3 -I scripts/inp.py <workdir>/pylib c:443,320 "mypasskey" c:602,442
```

`c:x,y` clicks at root coordinates; any other arg is typed. Window sits at +48+48, ~790x570.
Look at every screenshot: a fully black frame means a failed launch (see gotchas).

## Gotchas (all hit for real)

1. **`Cannot create Linux GL context`** on Xvfb -> set `SKIKO_RENDER_API=SOFTWARE_COMPAT` (launch.sh does).
2. **No window manager** -> the window stays `IsUnMapped`, screenshot is black. `scripts/minwm.py` is a tiny
   WM that just maps windows (no apt/sudo needed).
3. **Tray hang**: if saved `desktop_settings.json` has `trayIconEnabled=true`, `LinuxNativeTray`
   (dorkbox SystemTray) blocks the EDT detecting the desktop env without D-Bus -> window never paints.
   Fix: set `XDG_DATA_HOME` to a scratch dir for a fresh state (default is tray off). Never edit the user's
   real `~/.local/share/TwoFac`.
4. **Killing processes**: `pkill -f MainKt` / `pgrep -f` inside a Bash tool call matches the calling shell
   and kills it (exit 144). Kill the launch group instead: find the pgid with
   `ps -eo pgid,args | grep 'Xvfb :98'` (launch.sh `exec`s gradlew, so its own name disappears from ps) and
   run `kill -- -<pgid>`. Never run `kill -- -` with an empty pgid.
5. Fresh data dir -> first screen is the "Enter Passkey" dialog ("No account store found"): entering any
   passkey creates the store and lands on an empty Home. Bottom nav: Home / Accounts / Settings.

6. **UI freezes ("Adding..." forever, countdown stuck)**: Skiko's native `getCurrentSystemTheme` blocks on D-Bus
   in a headless session. launch.sh sets `DBUS_SESSION_BUS_ADDRESS=unix:path=/nonexistent` and
   `GSETTINGS_BACKEND=memory` so it fails fast. If it still hangs, `jstack <pid>` and read the `AWT-EventQueue-0` stack.
7. Click coordinates are root coordinates = window crop + (48,48). Useful targets (790x570 window): bottom nav
   Home/Accounts/Settings at (176|442|756, 590); Accounts "+" FAB (794,494); first account row (398,221).
   Screenshots for docs live in `docs/screenshots/linux-NN-*.png` (same numbering as android-/ios-);
   use a short workdir like `/tmp/twofac-linux` so the Settings screen's storage path is clean.

## Cleanup

Kill the process group as in gotcha 4 (stops Xvfb, WM and the app); the workdir (default `build/linux-run`, gitignored
under `build/`) can be deleted.
