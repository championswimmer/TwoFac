#!/usr/bin/env python3
"""Linux black-box smoke tests for the CLI's Desktop Hub backend."""

from __future__ import annotations

import argparse
import errno
import fcntl
import json
import os
import pty
import select
import signal
import socket
import struct
import subprocess
import sys
import tempfile
import termios
import threading
import time
from pathlib import Path
from typing import Any, BinaryIO

PROTOCOL = "1.0"
FRAME_LIMIT = 1_048_576
COMMAND_TIMEOUT = 8.0
DISPLAY_TIMEOUT = 8.0
EVENT_CLEAR_TIMEOUT = 2.0
PTY_ROWS = 30
PTY_COLUMNS = 100
EVENT_METHODS = ("vault.locked", "hub.shuttingDown")
OTP = "481592"
ACCOUNT = {
    "accountId": "smoke-account",
    "accountLabel": "smoke@example.test",
    "nextCodeAt": 4_102_444_800,
    "issuer": "TwoFac Smoke",
    "color": "blue",
}


def frame(message: dict[str, Any]) -> bytes:
    payload = json.dumps(message, separators=(",", ":")).encode()
    assert 0 < len(payload) <= FRAME_LIMIT
    return struct.pack("<I", len(payload)) + payload


def read_exact(stream: BinaryIO, size: int) -> bytes | None:
    data = bytearray()
    while len(data) < size:
        chunk = stream.read(size - len(data))
        if not chunk:
            return None
        data.extend(chunk)
    return bytes(data)


def read_frame(stream: BinaryIO) -> dict[str, Any] | None:
    header = read_exact(stream, 4)
    if header is None:
        return None
    length = struct.unpack("<I", header)[0]
    assert 0 < length <= FRAME_LIMIT, f"invalid frame length {length}"
    payload = read_exact(stream, length)
    assert payload is not None, "truncated frame payload"
    return json.loads(payload)


def isolated_environment(root: Path) -> dict[str, str]:
    """Create every directory an AppDirs/Linux CLI or Desktop Hub may consult."""
    paths = {
        "HOME": root / "home",
        "XDG_DATA_HOME": root / "data",
        "XDG_CONFIG_HOME": root / "config",
        "XDG_CACHE_HOME": root / "cache",
        "XDG_STATE_HOME": root / "state",
        "XDG_RUNTIME_DIR": root / "runtime",
        "TMPDIR": root / "tmp",
    }
    for path in paths.values():
        path.mkdir(parents=True, mode=0o700)
    env = os.environ.copy()
    env.update({key: str(path) for key, path in paths.items()})
    env.update({"TERM": "xterm-256color", "NO_COLOR": "1", "COLUMNS": "100", "LINES": "30"})
    return env


def descriptor(executable: Path, endpoint: Path) -> dict[str, Any]:
    return {
        "schemaVersion": 1,
        "protocolVersion": PROTOCOL,
        "desktopVersion": "smoke-fixture",
        "executablePath": str(executable),
        "endpoint": str(endpoint),
        "pid": os.getpid(),
        "updatedAtEpochMillis": int(time.time() * 1000),
    }


def write_descriptor(path: Path, value: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, mode=0o700)
    path.write_text(json.dumps(value, separators=(",", ":")), encoding="utf-8")
    path.chmod(0o600)


class FixtureHub:
    """Strict, repeatable Unix-socket implementation of the shared Hub wire protocol."""

    def __init__(self, endpoint: Path, *, authorized: bool = True, event: str | None = None) -> None:
        assert event is None or event in EVENT_METHODS
        self.endpoint = endpoint
        self.authorized = authorized
        self.live_event = event
        self.ready = threading.Event()
        self.stopping = threading.Event()
        self.event_sent = threading.Event()
        self.event_sent_at: float | None = None
        self.error: BaseException | None = None
        self.account = {**ACCOUNT, "nextCodeAt": int(time.time()) + 30}
        self.requests: list[dict[str, Any]] = []
        self._lock = threading.Lock()
        self._event_scheduled = False
        self._otp_served = False
        self._server: socket.socket | None = None
        self._thread = threading.Thread(target=self._serve, name="cli-hub-fixture", daemon=True)

    def start(self) -> "FixtureHub":
        self._thread.start()
        assert self.ready.wait(COMMAND_TIMEOUT), "fixture socket was not created"
        if self.error:
            raise AssertionError("fixture failed to start") from self.error
        return self

    def stop(self) -> None:
        self.stopping.set()
        if self._server is not None:
            self._server.close()
        self._thread.join(COMMAND_TIMEOUT)
        assert not self._thread.is_alive(), "fixture socket did not stop"
        if self.error:
            raise AssertionError("fixture protocol failed") from self.error

    def methods(self) -> list[str]:
        with self._lock:
            return [str(request.get("method")) for request in self.requests]

    def _serve(self) -> None:
        try:
            self.endpoint.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
            if self.endpoint.exists():
                self.endpoint.unlink()
            server = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
            self._server = server
            server.bind(str(self.endpoint))
            self.endpoint.chmod(0o600)
            server.listen(8)
            server.settimeout(0.15)
            self.ready.set()
            while not self.stopping.is_set():
                try:
                    connection, _ = server.accept()
                except socket.timeout:
                    continue
                except OSError as error:
                    if self.stopping.is_set() or error.errno == errno.EBADF:
                        break
                    raise
                threading.Thread(
                    target=self._connection,
                    args=(connection,),
                    name="cli-hub-connection",
                    daemon=True,
                ).start()
        except BaseException as error:
            self.error = error
            self.ready.set()
        finally:
            self.endpoint.unlink(missing_ok=True)

    def _connection(self, connection: socket.socket) -> None:
        try:
            with connection, connection.makefile("rb") as stream:
                while not self.stopping.is_set():
                    request = read_frame(stream)
                    if request is None:
                        return
                    self._record_and_validate(request)
                    response = self._response(request)
                    connection.sendall(frame(response))
                    self._maybe_schedule_event(connection)
        except (BrokenPipeError, ConnectionResetError):
            pass
        except BaseException as error:
            self.error = error

    def _record_and_validate(self, request: dict[str, Any]) -> None:
        assert request.get("protocolVersion") == PROTOCOL, request
        assert request.get("type") == "request", request
        assert isinstance(request.get("id"), str) and request["id"], request
        method = request.get("method")
        assert method in {
            "hub.ping", "hub.getStatus", "accounts.list", "accounts.getOtps",
            "hub.subscribe", "vault.unlockManual", "accounts.delete",
            "accounts.add", "accounts.addBatch", "accounts.updateColor",
        }, request
        if method != "hub.ping":
            assert request.get("clientType") == "CLI", request
            assert request.get("clientId"), request
        with self._lock:
            self.requests.append(request)

    def _response(self, request: dict[str, Any]) -> dict[str, Any]:
        method = request["method"]
        error: dict[str, Any] | None = None
        if method != "hub.ping" and not self.authorized:
            error = {
                "code": "UNAUTHORIZED_CLIENT",
                "message": "CLI integration denied by smoke fixture",
                "retryable": False,
            }

        if error is not None:
            return self._reply(request, error=error)
        if method == "hub.ping":
            result: dict[str, Any] = {
                "protocolVersion": PROTOCOL,
                "desktopVersion": "smoke-fixture",
            }
        elif method == "hub.getStatus":
            result = {
                "desktopVersion": "smoke-fixture",
                "protocolVersion": PROTOCOL,
                "vaultState": "UNLOCKED",
                "secureUnlockAvailable": False,
                "pairingStatus": "not_applicable",
            }
        elif method == "accounts.list":
            result = {"accounts": [self.account]}
        elif method == "accounts.getOtps":
            assert request.get("params") == {"accountId": self.account["accountId"]}, request
            self._otp_served = True
            result = {
                "account": self.account,
                "codes": {"currentOTP": OTP, "nextOTP": "604817"},
                "nextCodeAt": self.account["nextCodeAt"],
            }
        elif method == "hub.subscribe":
            result = {}
        else:
            raise AssertionError(f"unexpected protected operation from fail-closed test: {request}")
        return self._reply(request, result=result)

    @staticmethod
    def _reply(
        request: dict[str, Any],
        *,
        result: dict[str, Any] | None = None,
        error: dict[str, Any] | None = None,
    ) -> dict[str, Any]:
        response: dict[str, Any] = {
            "protocolVersion": PROTOCOL,
            "id": request["id"],
            "type": "response",
            "method": request["method"],
        }
        if error is not None:
            response["error"] = error
        else:
            response["result"] = result
        return response

    def _maybe_schedule_event(self, connection: socket.socket) -> None:
        if self.live_event is None or self._event_scheduled:
            return
        methods = self.methods()
        if not self._otp_served or "hub.subscribe" not in methods:
            return
        self._event_scheduled = True

        def send() -> None:
            try:
                time.sleep(0.20)
                params = {"state": "LOCKED"} if self.live_event == "vault.locked" else {}
                self.event_sent_at = time.monotonic()
                self.event_sent.set()
                time.sleep(0.10)  # let the PTY reader establish the pre-event boundary
                connection.sendall(frame({
                    "protocolVersion": PROTOCOL,
                    "id": "smoke-event",
                    "type": "event",
                    "method": self.live_event,
                    "params": params,
                }))
            except (BrokenPipeError, OSError):
                pass

        threading.Thread(target=send, name="cli-hub-event", daemon=True).start()


def run_command(binary: Path, arguments: list[str], env: dict[str, str], cwd: Path) -> subprocess.CompletedProcess[bytes]:
    return subprocess.run(
        [str(binary), *arguments],
        cwd=cwd,
        env=env,
        stdin=subprocess.DEVNULL,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        timeout=COMMAND_TIMEOUT,
        check=False,
    )


def output_text(completed: subprocess.CompletedProcess[bytes]) -> str:
    return completed.stdout.decode(errors="replace")


def run_interactive(
    binary: Path,
    arguments: list[str],
    env: dict[str, str],
    cwd: Path,
    hub: FixtureHub,
) -> tuple[int, bytes, bytes]:
    master, slave = pty.openpty()
    terminal_size = struct.pack("HHHH", PTY_ROWS, PTY_COLUMNS, 0, 0)
    fcntl.ioctl(slave, termios.TIOCSWINSZ, terminal_size)
    process = subprocess.Popen(
        [str(binary), *arguments],
        cwd=cwd,
        env=env,
        stdin=slave,
        stdout=slave,
        stderr=slave,
        start_new_session=True,
    )
    os.close(slave)
    started = time.monotonic()
    capture = bytearray()
    event_offset: int | None = None
    try:
        while process.poll() is None:
            if hub.event_sent.is_set() and event_offset is None:
                event_offset = len(capture)
            readable, _, _ = select.select([master], [], [], 0.05)
            if readable:
                try:
                    capture.extend(os.read(master, 65_536))
                except OSError as error:
                    if error.errno != errno.EIO:
                        raise
            if time.monotonic() - started >= DISPLAY_TIMEOUT:
                os.killpg(process.pid, signal.SIGKILL)
                process.wait()
                raise AssertionError(f"CLI did not exit after hub event: {bytes(capture)!r}")
        while True:
            readable, _, _ = select.select([master], [], [], 0)
            if not readable:
                break
            try:
                capture.extend(os.read(master, 65_536))
            except OSError as error:
                if error.errno == errno.EIO:
                    break
                raise
    finally:
        os.close(master)
        if process.poll() is None:
            os.killpg(process.pid, signal.SIGKILL)
            process.wait()
    if event_offset is None and hub.event_sent.is_set():
        event_offset = len(capture)
    return process.returncode, bytes(capture), bytes(capture[event_offset or len(capture):])


def start_fixture(binary: Path, root: Path, env: dict[str, str], *, authorized: bool = True, event: str | None = None) -> FixtureHub:
    endpoint = Path(env["XDG_RUNTIME_DIR"]) / "twofac" / "hub.sock"
    descriptor_path = Path(env["XDG_DATA_HOME"]) / "TwoFac" / "desktop-hub.json"
    write_descriptor(descriptor_path, descriptor(binary, endpoint))
    return FixtureHub(endpoint, authorized=authorized, event=event).start()


def assert_mode_info(binary: Path, root: Path, env: dict[str, str], hub: FixtureHub) -> None:
    before = len(hub.methods())
    standalone = run_command(binary, ["--standalone", "info"], env, root / "cwd")
    standalone_text = output_text(standalone).lower()
    assert standalone.returncode == 0, standalone_text
    assert "vault mode" in standalone_text and "standalone" in standalone_text, standalone_text
    assert len(hub.methods()) == before, "--standalone info contacted the Desktop Hub"

    automatic = run_command(binary, ["info"], env, root / "cwd")
    automatic_text = output_text(automatic).lower()
    assert automatic.returncode == 0, automatic_text
    assert "vault mode" in automatic_text and "desktop hub" in automatic_text, automatic_text
    assert "desktop state" in automatic_text and "desktop_running" in automatic_text, automatic_text
    methods = hub.methods()[before:]
    assert methods[:2] == ["hub.ping", "hub.subscribe"], methods


def assert_session_reuse(binary: Path, root: Path, env: dict[str, str], event: str) -> None:
    hub = start_fixture(binary, root, env, event=event)
    try:
        code, output, tail = run_interactive(binary, ["display"], env, root / "cwd", hub)
        text = output.decode(errors="replace")
        assert hub.event_sent.is_set(), "display never subscribed through the event point"
        assert hub.event_sent_at is not None
        assert time.monotonic() - hub.event_sent_at <= EVENT_CLEAR_TIMEOUT, f"display did not clear promptly after {event}"
        assert code == 0, text
        assert "enter passkey" not in text.lower() and "password" not in text.lower(), text
        methods = hub.methods()
        assert methods[:2] == ["hub.ping", "hub.subscribe"], methods
        assert {"hub.getStatus", "accounts.list", "accounts.getOtps"} <= set(methods), methods
        assert "vault.unlockManual" not in methods, methods
        assert ACCOUNT["accountLabel"].encode() in output, output
        assert " ".join(OTP).encode() in output, output
        assert "otps cleared" in text.lower(), text
        assert b"\x1b[" in tail, f"display was not cleared after {event}: {output!r}"
    finally:
        hub.stop()


def assert_fails_closed(binary: Path, root: Path, env: dict[str, str]) -> None:
    hub = start_fixture(binary, root, env, authorized=False)
    try:
        code, output, _ = run_interactive(binary, ["display"], env, root / "cwd", hub)
        text = output.decode(errors="replace")
        assert code != 0, text
        assert any(word in text.lower() for word in ("unauthorized", "authorization", "denied", "forbidden")), text
        assert OTP not in text and ACCOUNT["accountLabel"] not in text, text
        methods = hub.methods()
        assert "hub.ping" in methods and "hub.subscribe" in methods, methods
        assert not {"hub.getStatus", "accounts.list", "accounts.getOtps", "vault.unlockManual"} & set(methods), methods
    finally:
        hub.stop()


def assert_destructive_guard(binary: Path, root: Path, env: dict[str, str], hub: FixtureHub) -> None:
    storage = Path(env["XDG_DATA_HOME"]) / "TwoFac" / "accounts.json"
    storage.write_text("[\n]\n", encoding="utf-8")
    storage.chmod(0o600)
    before = storage.read_bytes()
    result = run_command(binary, ["storage", "clean", "--yes"], env, root / "cwd")
    text = output_text(result).lower()
    assert result.returncode != 0, f"desktop mode allowed destructive storage operation: {text}"
    assert storage.read_bytes() == before, f"desktop mode changed local vault: {text}"
    assert "desktop" in text or "hub" in text or "guard" in text or "not allowed" in text, text


def run_suite(binary: Path) -> None:
    if not sys.platform.startswith("linux"):
        raise AssertionError("this smoke test is for Linux")
    if not binary.is_file():
        raise AssertionError(f"CLI binary does not exist: {binary}")
    if not os.access(binary, os.X_OK):
        raise AssertionError(f"CLI binary is not executable: {binary}")

    with tempfile.TemporaryDirectory(prefix="twofac-cli-hub-smoke-") as temporary:
        root = Path(temporary)
        (root / "cwd").mkdir(mode=0o700)
        env = isolated_environment(root / "isolated")
        hub = start_fixture(binary, root, env)
        try:
            assert_mode_info(binary, root, env, hub)
            assert_destructive_guard(binary, root, env, hub)
        finally:
            hub.stop()

        for event in EVENT_METHODS:
            event_root = root / event.replace(".", "-")
            event_root.mkdir(mode=0o700)
            (event_root / "cwd").mkdir(mode=0o700)
            event_env = isolated_environment(event_root / "isolated")
            assert_session_reuse(binary, event_root, event_env, event)

        auth_root = root / "authorization"
        auth_root.mkdir(mode=0o700)
        (auth_root / "cwd").mkdir(mode=0o700)
        auth_env = isolated_environment(auth_root / "isolated")
        assert_fails_closed(binary, auth_root, auth_env)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--binary", required=True, type=Path, help="path to the Linux CLI executable")
    return parser.parse_args()


def main() -> int:
    arguments = parse_args()
    binary = arguments.binary.resolve()
    run_suite(binary)
    print("CLI Desktop Hub smoke tests passed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
