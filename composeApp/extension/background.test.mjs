import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import test from "node:test";
import vm from "node:vm";

const source = await readFile(new URL("./background.js", import.meta.url), "utf8");
const manifest = JSON.parse(await readFile(new URL("./manifest.base.json", import.meta.url), "utf8"));

class Event {
  listeners = new Set();
  addListener(listener) { this.listeners.add(listener); }
  emit(...args) { for (const listener of [...this.listeners]) listener(...args); }
}

class FakePort {
  constructor(name, sender) {
    this.name = name;
    this.sender = sender;
    this.onMessage = new Event();
    this.onDisconnect = new Event();
    this.sent = [];
    this.disconnected = false;
  }
  postMessage(message) { if (this.disconnected) throw new Error("closed"); this.sent.push(message); }
  disconnect() {
    if (this.disconnected) return;
    this.disconnected = true;
    this.onDisconnect.emit();
  }
  emit(message) { this.onMessage.emit(message); }
}

const flush = async () => {
  await new Promise((resolve) => setImmediate(resolve));
  await new Promise((resolve) => setImmediate(resolve));
};

const fixture = ({
  firefox = false,
  fakeTimers = false,
  randomUUID = () => "stable-client-id",
  deferIdentity = false,
  deferTokenWrite = false,
  failPreferenceWrite = false,
} = {}) => {
  const nativePorts = [];
  const storage = {};
  const connectEvent = new Event();
  const callbacks = new Map();
  let timerId = 0;
  const runtime = {
    id: "twofac-extension-id",
    onConnect: connectEvent,
    lastError: undefined,
    getURL: (path) => `${firefox ? "moz-extension" : "chrome-extension"}://twofac-extension-id/${path}`,
    connectNative: (name) => {
      const port = new FakePort(name, undefined);
      nativePorts.push(port);
      return port;
    },
  };
  const identityReads = [];
  const tokenWrites = [];
  const local = {
    get(keys, callback) {
      const names = Array.isArray(keys) ? keys : [keys];
      const result = {};
      for (const key of names) if (key in storage) result[key] = storage[key];
      if (deferIdentity && names.includes("twofac.native.clientId")) {
        identityReads.push(() => callback?.(result));
        return Promise.resolve(result);
      }
      callback?.(result);
      return Promise.resolve(result);
    },
    set(items, callback) {
      if (deferTokenWrite && "twofac.native.sessionToken" in items) {
        return new Promise((resolve) => {
          tokenWrites.push(() => {
            Object.assign(storage, items);
            callback?.();
            resolve();
          });
        });
      }
      if (failPreferenceWrite && Object.keys(items).some((key) => key.startsWith("twofac.native.preference."))) {
        runtime.lastError = { message: "storage quota exceeded" };
        callback?.();
        runtime.lastError = undefined;
        return Promise.resolve();
      }
      Object.assign(storage, items);
      callback?.();
      return Promise.resolve();
    },
  };
  const globals = {
    URL,
    Uint8Array,
    [firefox ? "browser" : "chrome"]: {
      runtime,
      storage: { local },
      ...(firefox ? {} : { sidePanel: undefined }),
    },
    crypto: { randomUUID },
    setTimeout: fakeTimers
      ? (callback, delay) => { const id = ++timerId; callbacks.set(id, { callback, delay }); return id; }
      : setTimeout,
    clearTimeout: fakeTimers
      ? (id) => callbacks.delete(id)
      : clearTimeout,
  };
  vm.runInNewContext(source, globals, { filename: "background.js" });

  const connectView = (page = "popup.html", trusted = true) => {
    const port = new FakePort("twofac-native-bridge", {
      id: "twofac-extension-id",
      url: `${firefox ? "moz-extension" : "chrome-extension"}://twofac-extension-id/${trusted ? page : "evil.html"}`,
    });
    connectEvent.emit(port);
    return port;
  };

  const releaseIdentity = () => {
    for (const release of identityReads.splice(0)) release();
  };
  const releaseTokenWrites = () => {
    for (const release of tokenWrites.splice(0)) release();
  };

  return { runtime, storage, nativePorts, connectView, callbacks, releaseIdentity, releaseTokenWrites };
};

const request = (port, id, method, extra = {}) => port.emit({
  kind: "request",
  requestId: `transport-${id}`,
  json: JSON.stringify({
    protocolVersion: "1.0",
    id,
    type: "request",
    method,
    ...extra,
  }),
});

const responseFor = (port, message, requestId) =>
  port.sent.find((value) => value.kind === "response" && value.requestId === requestId)?.response;

test("Chrome and Firefox manifests retain nativeMessaging", () => {
  assert.ok(manifest.permissions.includes("nativeMessaging"));
  const chrome = new Set(manifest.permissions);
  const firefox = new Set(manifest.permissions.filter((permission) => permission !== "sidePanel"));
  assert.ok(chrome.has("nativeMessaging"));
  assert.ok(firefox.has("nativeMessaging"));
});

test("only trusted popup and sidepanel ports are accepted", () => {
  const { connectView, nativePorts } = fixture();
  const untrusted = connectView("popup.html", false);
  assert.equal(untrusted.disconnected, true);
  request(untrusted, "ignored", "hub.ping");
  assert.equal(nativePorts.length, 0);

  const popup = connectView();
  const sidepanel = connectView("sidepanel.html");
  assert.equal(popup.disconnected, false);
  assert.equal(sidepanel.disconnected, false);
});

test("simultaneous views remap identical Hub IDs and restore them per response", async () => {
  const { connectView, nativePorts } = fixture();
  const popup = connectView();
  const sidepanel = connectView("sidepanel.html");

  request(popup, "wasm-1", "hub.ping");
  request(sidepanel, "wasm-1", "hub.launchDesktop");
  await flush();

  const [pingWire, launchWire] = nativePorts[0].sent;
  assert.notEqual(pingWire.id, "wasm-1");
  assert.notEqual(launchWire.id, "wasm-1");
  assert.notEqual(pingWire.id, launchWire.id);

  nativePorts[0].emit({
    protocolVersion: "1.0",
    id: launchWire.id,
    type: "response",
    method: "hub.launchDesktop",
    result: { state: "RUNNING", canLaunchDesktop: false },
  });
  nativePorts[0].emit({
    protocolVersion: "1.0",
    id: pingWire.id,
    type: "response",
    method: "hub.ping",
    result: { desktopVersion: "1.0.0" },
  });

  const popupResponse = JSON.parse(responseFor(popup, popup.sent, "transport-wasm-1"));
  const sidepanelResponse = JSON.parse(responseFor(sidepanel, sidepanel.sent, "transport-wasm-1"));
  assert.equal(popupResponse.id, "wasm-1");
  assert.equal(popupResponse.method, "hub.ping");
  assert.equal(sidepanelResponse.id, "wasm-1");
  assert.equal(sidepanelResponse.method, "hub.launchDesktop");
});

test("an abandoned view cannot open a native port after identity loading completes", async () => {
  const { connectView, nativePorts, releaseIdentity } = fixture({ deferIdentity: true });
  const view = connectView();
  request(view, "abandoned", "hub.ping");
  view.disconnect();

  releaseIdentity();
  await flush();
  assert.equal(nativePorts.length, 0);
});

test("pair disconnect during finalization identity await does not acknowledge or persist", async () => {
  const { connectView, storage, nativePorts } = fixture();
  const view = connectView();
  request(view, "pair-identity-disconnect", "hub.pairClient", { params: { clientType: "CHROME_EXTENSION" } });
  await flush();
  const native = nativePorts[0];

  native.emit({
    protocolVersion: "1.0",
    id: native.sent[0].id,
    type: "response",
    method: "hub.pairClient",
    result: { clientId: "stable-client-id", sessionToken: "never-persisted" },
  });
  native.disconnect();
  await flush();

  assert.equal(storage["twofac.native.sessionToken"], undefined);
  assert.equal(responseFor(view, view.sent, "transport-pair-identity-disconnect"), "DISCONNECTED");
});

test("pair token saved before a disconnect remains persisted without a success acknowledgement", async () => {
  const { connectView, storage, nativePorts, releaseTokenWrites } = fixture({ deferTokenWrite: true });
  const view = connectView();
  request(view, "pair-write-disconnect", "hub.pairClient", { params: { clientType: "CHROME_EXTENSION" } });
  await flush();
  const native = nativePorts[0];

  native.emit({
    protocolVersion: "1.0",
    id: native.sent[0].id,
    type: "response",
    method: "hub.pairClient",
    result: { clientId: "stable-client-id", sessionToken: "saved-despite-disconnect" },
  });
  await flush();
  native.disconnect();
  releaseTokenWrites();
  await flush();

  assert.equal(storage["twofac.native.sessionToken"], "saved-despite-disconnect");
  assert.equal(responseFor(view, view.sent, "transport-pair-write-disconnect"), "DISCONNECTED");
});

test("request injection is stable, browser-specific, and pair responses are sanitized", async () => {
  const { connectView, storage, nativePorts } = fixture();
  const view = connectView();
  request(view, "pair", "hub.pairClient", {
    clientId: "attacker-controlled",
    clientType: "CLI",
    sessionToken: "caller-token",
    params: { clientType: "CHROME_EXTENSION", displayName: "caller-name" },
  });
  await flush();

  const sent = nativePorts[0].sent[0];
  assert.equal(sent.clientId, "stable-client-id");
  assert.equal(sent.clientType, "CHROME_EXTENSION");
  assert.equal(sent.sessionToken, undefined);
  assert.deepEqual({ ...sent.params }, {
    clientType: "CHROME_EXTENSION",
    displayName: "TwoFac Chrome Extension",
  });

  nativePorts[0].emit({
    protocolVersion: "1.0",
    id: sent.id,
    type: "response",
    method: "hub.pairClient",
    result: { clientId: "stable-client-id", sessionToken: "approved-token" },
  });
  await flush();

  assert.equal(storage["twofac.native.sessionToken"], "approved-token");
  const result = JSON.parse(responseFor(view, view.sent, "transport-pair"));
  assert.equal(result.id, "pair");
  assert.deepEqual(result.result, {});
  assert.equal(JSON.stringify(result).includes("approved-token"), false);
});

test("pairing survives popup focus loss, persists approval, and then disconnects when idle", async () => {
  const { connectView, storage, nativePorts } = fixture({ randomUUID: () => "persisted-client-id" });
  const popup = connectView();
  const sidepanel = connectView("sidepanel.html");
  request(popup, "pair-focus", "hub.pairClient", { params: { clientType: "CHROME_EXTENSION" } });
  await flush();
  const native = nativePorts[0];

  popup.disconnect();
  assert.equal(native.disconnected, false);
  native.emit({
    protocolVersion: "1.0",
    id: native.sent[0].id,
    type: "response",
    method: "hub.pairClient",
    result: { clientId: "persisted-client-id", sessionToken: "approval-after-focus" },
  });
  await flush();

  assert.equal(storage["twofac.native.sessionToken"], "approval-after-focus");
  assert.ok(sidepanel.sent.some((message) => message.event === "PREFERENCES_CHANGED"));
  assert.equal(native.disconnected, false, "another open view keeps the native port reusable");

  sidepanel.disconnect();
  assert.equal(native.disconnected, true);
});

test("launch is sent before the view closes and remains pending for a response", async () => {
  const { connectView, nativePorts } = fixture({ firefox: true });
  const view = connectView();
  request(view, "launch", "hub.launchDesktop");
  await flush();
  const native = nativePorts[0];
  assert.equal(native.sent[0].method, "hub.launchDesktop");
  assert.equal(native.sent[0].clientType, "FIREFOX_EXTENSION");

  view.disconnect();
  assert.equal(native.disconnected, false);
  native.emit({ protocolVersion: "1.0", id: native.sent[0].id, type: "response", method: "hub.launchDesktop", result: { state: "RUNNING" } });
  await flush();
  assert.equal(native.disconnected, true);
});

test("Chrome and Firefox missing-host errors are distinct from host exit", async () => {
  for (const fixtureOptions of [{}, { firefox: true }]) {
    const { connectView, runtime, nativePorts } = fixture(fixtureOptions);
    const view = connectView();
    request(view, "missing", "hub.ping");
    await flush();
    const native = nativePorts[0];
    const message = fixtureOptions.firefox
      ? "No such native application tech.arnav.twofac.host"
      : "Specified native messaging host not found";
    if (fixtureOptions.firefox) native.error = new Error(message);
    else runtime.lastError = { message };
    native.disconnect();
    runtime.lastError = undefined;
    assert.equal(responseFor(view, view.sent, "transport-missing"), "HOST_NOT_FOUND");
    assert.ok(view.sent.some((item) => item.event === "HOST_NOT_FOUND"));
  }

  const { connectView, nativePorts } = fixture();
  const view = connectView();
  request(view, "exit", "hub.ping");
  await flush();
  nativePorts[0].disconnect();
  assert.equal(responseFor(view, view.sent, "transport-exit"), "DISCONNECTED");
});

test("preferences stay extension-only, validate keys, and notify only other views", async () => {
  const { connectView, storage } = fixture();
  const popup = connectView();
  const sidepanel = connectView("sidepanel.html");
  popup.emit({ kind: "preference.set", requestId: "set-mode", key: "mode", value: "standalone" });
  await flush();
  assert.equal(storage["twofac.native.preference.mode"], "standalone");
  assert.ok(sidepanel.sent.some((message) => message.event === "PREFERENCES_CHANGED"));
  assert.equal(popup.sent.some((message) => message.event === "PREFERENCES_CHANGED"), false);

  popup.emit({ kind: "preference.get", requestId: "get-mode", key: "mode" });
  await flush();
  assert.equal(popup.sent.find((message) => message.requestId === "get-mode")?.value, "standalone");

  popup.emit({ kind: "preference.set", requestId: "secret", key: "otp", value: "123456" });
  await flush();
  assert.equal("twofac.native.preference.otp" in storage, false);
  assert.equal(popup.sent.find((message) => message.requestId === "secret")?.value, false);
});

test("preference storage failure returns a failed boolean mutation result", async () => {
  const { connectView, storage } = fixture({ failPreferenceWrite: true });
  const view = connectView();
  view.emit({ kind: "preference.set", requestId: "set-fails", key: "mode", value: "standalone" });
  await flush();

  assert.equal(view.sent.find((message) => message.requestId === "set-fails")?.value, false);
  assert.equal(storage["twofac.native.preference.mode"], undefined);
});

test("raw Hub events are forwarded and request timeouts close the native port", async () => {
  const { connectView, nativePorts, callbacks } = fixture({ fakeTimers: true });
  const view = connectView();
  request(view, "event-test", "hub.ping");
  await flush();
  const native = nativePorts[0];
  native.emit({
    protocolVersion: "1.0",
    id: "event",
    type: "event",
    method: "accounts.changed",
    params: { accountIds: [] },
  });
  assert.equal(view.sent.find((message) => message.kind === "event")?.event,
    JSON.stringify({
      protocolVersion: "1.0",
      id: "event",
      type: "event",
      method: "accounts.changed",
      params: { accountIds: [] },
    }));

  const timer = [...callbacks.values()][0];
  assert.equal(timer.delay, 20_000);
  timer.callback();
  assert.equal(native.disconnected, true);
  assert.equal(responseFor(view, view.sent, "transport-event-test"), "DISCONNECTED");
});

test("pair timeout is long enough for Desktop approval and persists no early token", async () => {
  const { connectView, storage, nativePorts, callbacks } = fixture({ fakeTimers: true });
  const view = connectView();
  request(view, "pair-timeout", "hub.pairClient", { params: { clientType: "CHROME_EXTENSION" } });
  await flush();
  const timer = [...callbacks.values()][0];
  assert.equal(timer.delay, 100_000);
  view.disconnect();
  assert.equal(nativePorts[0].disconnected, false);
  timer.callback();
  assert.equal(nativePorts[0].disconnected, true);
  assert.equal(storage["twofac.native.sessionToken"], undefined);
});
