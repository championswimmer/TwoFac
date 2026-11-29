#!/bin/bash
# Launch the TwoFac desktop app headlessly on Xvfb with a throwaway data dir.
# Usage: launch.sh [workdir]   (default: ./build/linux-run)  — run from anywhere.
# Output: $WORK/run.log ; screenshots: import -window root out.png  (DISPLAY=:98)
set -e
SK="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$SK/../../../.." && pwd)"
WORK="${1:-$REPO/build/linux-run}"
mkdir -p "$WORK/xdg" "$WORK/pylib"
[ -d "$WORK/pylib/Xlib" ] || python3 -m pip install -q --target "$WORK/pylib" python-xlib
Xvfb :98 -screen 0 1280x800x24 +extension GLX +render -noreset >/dev/null 2>&1 &
sleep 2
export DISPLAY=:98
export XDG_DATA_HOME="$WORK/xdg"        # fresh settings/accounts; avoids tray hang + keeps real data safe
export SKIKO_RENDER_API=SOFTWARE_COMPAT  # no GL context on Xvfb
export DBUS_SESSION_BUS_ADDRESS=unix:path=/nonexistent GSETTINGS_BACKEND=memory  # else Skiko theme lookup blocks the UI thread on D-Bus
python3 -I "$SK/minwm.py" "$WORK/pylib" >"$WORK/wm.log" 2>&1 &
cd "$REPO"
exec ./gradlew :composeApp:run --console=plain >"$WORK/run.log" 2>&1
