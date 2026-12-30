#!/usr/bin/env python3
"""Black-box native-messaging smoke tests for the TwoFac native host."""

from __future__ import annotations

import argparse
import json
import os
import queue
import shutil
import socket
import struct
import subprocess
import sys
import tempfile
import threading
import time
from statistics import median
from pathlib import Path
from typing import Any, BinaryIO

MAX_STARTUP_SECONDS = 5.0
MAX_STARTUP_MEDIAN_SECONDS = 0.050
STARTUP_ATTEMPTS = 5
FRAME_TIMEOUT_SECONDS = 5.0
EOF_TIMEOUT_SECONDS = 5.0


def encode_frame(payload: dict[str, Any]) -> bytes:
    body = json.dumps(payload, separators=(",", ":")).encode("utf-8")
    return struct.pack("<I", len(body)) + body


def read_exact(stream: BinaryIO, size: int) -> bytes | None:
    chunks = bytearray()
    while len(chunks) < size:
        chunk = stream.read(size - len(chunks))
        if not chunk:
            return None
        chunks.extend(chunk)
    return bytes(chunks)


def read_frame(stream: BinaryIO) -> dict[str, Any] | None:
    header = read_exact(stream, 4)
    if header is None:
        return None
    length = struct.unpack("<I", header)[0]
    if length <= 0 or length > 1_048_576:
        raise AssertionError(f"invalid native-messaging frame length: {length}")
    body = read_exact(stream, length)
    if body is None:
        raise AssertionError("native host closed stdout in the middle of a frame")
    return json.loads(body.decode("utf-8"))


def start_reader(stream: BinaryIO) -> queue.Queue[dict[str, Any] | BaseException | None]:
    frames: queue.Queue[dict[str, Any] | BaseException | None] = queue.Queue()

    def consume() -> None:
        try:
            while True:
                frame = read_frame(stream)
                frames.put(frame)
                if frame is None:
                    return
        except BaseException as error:
            frames.put(error)

    threading.Thread(target=consume, name="native-host-stdout", daemon=True).start()
    return frames


def next_message(
    frames: queue.Queue[dict[str, Any] | BaseException | None],
    timeout: float = FRAME_TIMEOUT_SECONDS,
) -> dict[str, Any]:
    item = frames.get(timeout=timeout)
    if isinstance(item, BaseException):
        raise item
    if item is None:
        raise AssertionError("native host closed stdout before the expected message")
    return item


def send_request(process: subprocess.Popen[bytes], request: dict[str, Any]) -> None:
    if process.stdin is None:
        raise AssertionError("native host stdin was not piped")
    process.stdin.write(encode_frame(request))
    process.stdin.flush()


def response_to(
    process: subprocess.Popen[bytes],
    frames: queue.Queue[dict[str, Any] | BaseException | None],
    request: dict[str, Any],
    *,
    events: list[dict[str, Any]] | None = None,
) -> dict[str, Any]:
    send_request(process, request)
    while True:
        message = next_message(frames)
        if message.get("type") == "event":
            if events is not None:
                events.append(message)
            continue
        if message.get("type") == "response" and message.get("id") == request["id"]:
            return message
        raise AssertionError(f"unexpected native-host message: {message}")


def hub_request(identifier: str, method: str) -> dict[str, Any]:
    return {
        "protocolVersion": "1.0",
        "id": identifier,
        "type": "request",
        "method": method,
        "clientType": "CHROME_EXTENSION",
    }


def launch_request(identifier: str = "smoke-launch") -> dict[str, Any]:
    request = hub_request(identifier, "hub.launchDesktop")
    return request


def assert_availability(message: dict[str, Any], state: str, can_launch: bool) -> None:
    assert message.get("error") is None, message
    result = message.get("result")
    assert isinstance(result, dict), message
    assert result.get("state") == state, message
    assert result.get("canLaunchDesktop") is can_launch, message


def isolated_environment(root: Path) -> dict[str, str]:
    env = os.environ.copy()
    home = root / "home"
    runtime = root / "runtime"
    data = root / "data"
    config = root / "config"
    appdata = root / "appdata"
    for directory in (home, runtime, data, config, appdata):
        directory.mkdir(parents=True, exist_ok=True, mode=0o700)
    env.update(
        {
            "HOME": str(home),
            "XDG_DATA_HOME": str(data),
            "XDG_CONFIG_HOME": str(config),
            "XDG_RUNTIME_DIR": str(runtime),
        }
    )
    if os.name != "nt":
        # Windows known-folder APIs require the real user profile. A fresh CI
        # profile plus assert_no_real_windows_state provides the isolation.
        env.update(
            {
                "USERPROFILE": str(home),
                "APPDATA": str(appdata),
                "LOCALAPPDATA": str(root / "localappdata"),
            }
        )
    return env


def copy_host(binary: Path, install_dir: Path) -> Path:
    install_dir.mkdir(parents=True, mode=0o700)
    installed_name = "twofac-native-host.exe" if os.name == "nt" else "twofac-native-host"
    installed = install_dir / installed_name
    shutil.copy2(binary, installed)
    if os.name != "nt":
        installed.chmod(0o700)
    return installed


def start_host(binary: Path, env: dict[str, str]) -> subprocess.Popen[bytes]:
    started = time.monotonic()
    process = subprocess.Popen(
        [str(binary)],
        stdin=subprocess.PIPE,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        env=env,
    )
    process._twofac_started = started  # type: ignore[attr-defined]
    return process


def finish_host(process: subprocess.Popen[bytes]) -> None:
    if process.stdin is not None:
        process.stdin.close()
    try:
        return_code = process.wait(timeout=EOF_TIMEOUT_SECONDS)
    except subprocess.TimeoutExpired as error:
        process.kill()
        process.wait()
        raise AssertionError("native host did not exit promptly at stdin EOF") from error
    stderr = process.stderr.read() if process.stderr is not None else b""
    assert return_code == 0, f"native host exited {return_code}: {stderr.decode(errors='replace')}"
    assert stderr == b"", f"native host wrote to stderr: {stderr.decode(errors='replace')}"


def abort_host(process: subprocess.Popen[bytes]) -> None:
    if process.poll() is None:
        process.kill()
        process.wait()


def test_offline(binary: Path, root: Path) -> None:
    installed = copy_host(binary, root / "offline-install")
    env = isolated_environment(root / "offline-home")
    startup_elapsed: list[float] = []

    for attempt in range(STARTUP_ATTEMPTS):
        process = start_host(installed, env)
        frames = start_reader(process.stdout)  # type: ignore[arg-type]
        started = process._twofac_started  # type: ignore[attr-defined]
        try:
            ping = response_to(process, frames, hub_request(f"offline-ping-{attempt}", "hub.ping"))
            elapsed = time.monotonic() - started
            startup_elapsed.append(elapsed)
            assert elapsed < MAX_STARTUP_SECONDS, f"native host startup took {elapsed:.3f}s"
            assert_availability(ping, "DESKTOP_NOT_INSTALLED", False)

            # Keep same-process follow-up traffic on the first port so framing and
            # request correlation are exercised after the initial response.
            if attempt == 0:
                status = response_to(process, frames, hub_request("offline-status", "hub.getStatus"))
                assert_availability(status, "DESKTOP_NOT_INSTALLED", False)
                launch = response_to(process, frames, launch_request("offline-launch"))
                assert_availability(launch, "DESKTOP_NOT_INSTALLED", False)
            finish_host(process)
        except BaseException as failure:
            process.kill()
            process.wait()
            stderr = process.stderr.read() if process.stderr is not None else b""
            raise AssertionError(
                "offline host failed "
                f"(exit={process.returncode}, stderr={stderr.decode(errors='replace')!r})"
            ) from failure

    startup_milliseconds = [elapsed * 1000 for elapsed in startup_elapsed]
    startup_median = median(startup_elapsed)
    print(f"offline cold process startup to response: {startup_milliseconds[0]:.1f} ms")
    print(
        "offline independent process startup timings (ms): "
        + ", ".join(f"{elapsed:.1f}" for elapsed in startup_milliseconds)
        + f"; median {startup_median * 1000:.1f} ms"
    )
    assert startup_median < MAX_STARTUP_MEDIAN_SECONDS, (
        f"native host median process startup took {startup_median * 1000:.1f} ms"
    )


def descriptor(dummy: Path, endpoint: Path) -> dict[str, Any]:
    return {
        "schemaVersion": 1,
        "protocolVersion": "1.0",
        "desktopVersion": "smoke-fixture",
        "executablePath": str(dummy),
        "endpoint": str(endpoint),
        "pid": os.getpid(),
        "updatedAtEpochMillis": int(time.time() * 1000),
    }


def write_descriptor(path: Path, value: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
    path.write_text(json.dumps(value, separators=(",", ":")), encoding="utf-8")
    path.chmod(0o600)


class FixtureServer:
    def __init__(self, endpoint: Path) -> None:
        self.endpoint = endpoint
        self.ready = threading.Event()
        self.error: BaseException | None = None
        self.requests: list[dict[str, Any]] = []
        self.thread = threading.Thread(target=self._serve, name="desktop-hub-fixture", daemon=True)

    def start(self) -> None:
        self.thread.start()
        if not self.ready.wait(FRAME_TIMEOUT_SECONDS):
            raise AssertionError("Unix socket fixture did not become ready")
        if self.error is not None:
            raise self.error

    def join(self) -> None:
        self.thread.join(FRAME_TIMEOUT_SECONDS)
        if self.thread.is_alive():
            raise AssertionError("Unix socket fixture did not shut down")
        if self.error is not None:
            raise self.error

    def _serve(self) -> None:
        endpoint_dir = self.endpoint.parent
        endpoint_dir.mkdir(parents=True, mode=0o700)
        endpoint_dir.chmod(0o700)
        server = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        try:
            if self.endpoint.exists():
                self.endpoint.unlink()
            server.bind(str(self.endpoint))
            os.chmod(self.endpoint, 0o600)
            server.listen(1)
            self.ready.set()
            connection, _ = server.accept()
            with connection, connection.makefile("rb") as stream:
                pushed = False
                while True:
                    request = read_frame(stream)
                    if request is None:
                        return
                    self.requests.append(request)
                    if not pushed:
                        connection.sendall(encode_frame({
                            "protocolVersion": "1.0",
                            "id": "fixture-unsolicited",
                            "type": "event",
                            "method": "accounts.changed",
                            "params": {"accountIds": []},
                        }))
                        pushed = True
                    method = request["method"]
                    if method == "hub.ping":
                        result = {"protocolVersion": "1.0", "desktopVersion": "smoke-fixture"}
                    elif method == "hub.getStatus":
                        result = {
                            "desktopVersion": "smoke-fixture",
                            "protocolVersion": "1.0",
                            "vaultState": "EMPTY",
                            "secureUnlockAvailable": False,
                            "pairingStatus": "not_applicable",
                        }
                    else:
                        raise AssertionError(f"unexpected fixture request: {request}")
                    connection.sendall(encode_frame({
                        "protocolVersion": "1.0",
                        "id": request["id"],
                        "type": "response",
                        "method": method,
                        "result": result,
                    }))
        except BaseException as error:
            self.error = error
            self.ready.set()
        finally:
            server.close()
            self.endpoint.unlink(missing_ok=True)


def test_linux_socket(binary: Path, root: Path) -> None:
    env = isolated_environment(root / "socket-home")
    install_dir = root / "socket-install"
    installed = copy_host(binary, install_dir)
    dummy = install_dir / "TwoFac"
    dummy.write_text("#!/bin/sh\nexit 99\n", encoding="utf-8")
    dummy.chmod(0o700)

    data_dir = Path(env["XDG_DATA_HOME"]) / "TwoFac"
    endpoint = Path(env["XDG_RUNTIME_DIR"]) / "twofac" / "hub.sock"
    descriptor_path = data_dir / "desktop-hub.json"
    write_descriptor(descriptor_path, descriptor(dummy, endpoint))
    server = FixtureServer(endpoint)
    server.start()

    process = start_host(installed, env)
    frames = start_reader(process.stdout)  # type: ignore[arg-type]
    events: list[dict[str, Any]] = []
    try:
        ping = response_to(process, frames, hub_request("socket-ping", "hub.ping"), events=events)
        assert ping.get("result", {}).get("desktopVersion") == "smoke-fixture", ping
        status = response_to(process, frames, hub_request("socket-status", "hub.getStatus"), events=events)
        assert status.get("result", {}).get("vaultState") == "EMPTY", status
        assert len(events) == 1 and events[0]["method"] == "accounts.changed", events
        finish_host(process)
        server.join()
    except BaseException:
        abort_host(process)
        server.join()
        raise
    assert len(server.requests) == 2, server.requests


def test_linux_launch(binary: Path, root: Path) -> None:
    env = isolated_environment(root / "launch-home")
    install_dir = root / "launch-install"
    installed = copy_host(binary, install_dir)
    dummy = install_dir / "TwoFac"
    marker = root / "desktop-launched"
    descriptor_path = Path(env["XDG_DATA_HOME"]) / "TwoFac" / "desktop-hub.json"
    descriptor_template = root / "launch-descriptor.json"
    endpoint = Path(env["XDG_RUNTIME_DIR"]) / "twofac" / "hub.sock"
    write_descriptor(descriptor_template, descriptor(dummy, endpoint))
    dummy.write_text(
        "#!/bin/sh\n"
        "printf launched > \"$TWOFAC_SMOKE_LAUNCH_MARKER\"\n"
        "mkdir -p \"$(dirname \"$TWOFAC_SMOKE_DESCRIPTOR_PATH\")\"\n"
        "cp \"$TWOFAC_SMOKE_DESCRIPTOR_TEMPLATE\" \"$TWOFAC_SMOKE_DESCRIPTOR_PATH\"\n",
        encoding="utf-8",
    )
    dummy.chmod(0o700)
    env.update({
        "TWOFAC_SMOKE_LAUNCH_MARKER": str(marker),
        "TWOFAC_SMOKE_DESCRIPTOR_TEMPLATE": str(descriptor_template),
        "TWOFAC_SMOKE_DESCRIPTOR_PATH": str(descriptor_path),
    })

    server = FixtureServer(endpoint)
    server.start()
    process = start_host(installed, env)
    frames = start_reader(process.stdout)  # type: ignore[arg-type]
    try:
        launch = response_to(process, frames, launch_request("explicit-launch"))
        assert_availability(launch, "DESKTOP_RUNNING", True)
        assert marker.read_text(encoding="utf-8") == "launched"
        finish_host(process)
        server.join()
    except BaseException:
        abort_host(process)
        server.join()
        raise


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser()
    parser.add_argument("--binary", required=True, type=Path, help="path to the linked native host")
    return parser.parse_args()


def assert_fresh_known_appdata() -> None:
    candidates: list[Path] = []
    if os.name == "nt":
        roots = [os.environ.get("APPDATA"), os.environ.get("LOCALAPPDATA")]
        candidates.extend(Path(root) / "tech.arnav" / "TwoFac" for root in roots if root)
    elif sys.platform == "darwin":
        home = Path(os.environ.get("HOME", ""))
        support = home / "Library" / "Application Support"
        candidates.extend([
            support / "tech.arnavTwoFac",
            support / "tech.arnav" / "TwoFac",
            support / "TwoFac",
        ])
    live = [path for path in candidates if path.exists()]
    if live:
        raise AssertionError(
            "Smoke refuses to inspect a live TwoFac known-folder directory: "
            + ", ".join(map(str, live))
        )


def main() -> int:
    args = parse_args()
    binary = args.binary.resolve()
    if not binary.is_file():
        raise AssertionError(f"native host does not exist: {binary}")
    assert_fresh_known_appdata()
    with tempfile.TemporaryDirectory(prefix="twofac-native-host-smoke-") as temporary:
        root = Path(temporary)
        test_offline(binary, root)
        if sys.platform.startswith("linux"):
            test_linux_socket(binary, root)
            test_linux_launch(binary, root)
    print("native host smoke tests passed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
