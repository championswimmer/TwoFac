import assert from "node:assert/strict";
import test, { afterEach } from "node:test";

const bridge = await import("../src/native-bridge.mts");
const locationDescriptor = Object.getOwnPropertyDescriptor(globalThis, "location");
const chromeDescriptor = Object.getOwnPropertyDescriptor(globalThis, "chrome");
const browserDescriptor = Object.getOwnPropertyDescriptor(globalThis, "browser");

class Event {
  listeners = new Set();
  addListener(listener) { this.listeners.add(listener); }
  emit(...args) { for (const listener of [...this.listeners]) listener(...args); }
}

class FakePort {
  onMessage = new Event();
  onDisconnect = new Event();
  sent = [];
  disconnected = false;
  postMessage(message) { this.sent.push(message); }
  disconnect() { if (!this.disconnected) { this.disconnected = true; this.onDisconnect.emit(); } }
}

const setLocation = (protocol) => Object.defineProperty(globalThis, "location", {
  configurable: true,
  value: { protocol },
});

const installRuntime = (protocol = "chrome-extension:", apiName = "chrome") => {
  const ports = [];
  setLocation(protocol);
  Object.defineProperty(globalThis, apiName, {
    configurable: true,
    value: {
      runtime: {
        id: "twofac-extension-id",
        connect: ({ name }) => {
          const port = new FakePort();
          port.name = name;
          ports.push(port);
          return port;
        },
      },
    },
  });
  return ports;
};

const restore = (name, descriptor) => {
  if (descriptor) Object.defineProperty(globalThis, name, descriptor);
  else delete globalThis[name];
};

afterEach(() => {
  bridge.disconnect();
  restore("location", locationDescriptor);
  restore("chrome", chromeDescriptor);
  restore("browser", browserDescriptor);
});

test("Web PWA is explicitly unsupported without touching extension APIs", async () => {
  setLocation("https:");
  assert.equal(bridge.isSupported(), false);
  assert.deepEqual(await bridge.request("{}"), { value: "UNSUPPORTED" });
  assert.deepEqual(await bridge.preference("mode"), { value: null });
});

test("start registers events and request returns the exact background response", async () => {
  const ports = installRuntime();
  const events = [];
  bridge.start((event) => events.push(event));
  assert.equal(ports.length, 1);
  assert.equal(ports[0].name, "twofac-native-bridge");

  const json = '{"protocolVersion":"1.0","id":"ping","type":"request","method":"hub.ping"}';
  const pending = bridge.request(json);
  const sent = ports[0].sent[0];
  assert.equal(sent.kind, "request");
  assert.equal(sent.json, json);
  ports[0].onMessage.emit({
    kind: "response",
    requestId: sent.requestId,
    response: '{"id":"ping","type":"response","method":"hub.ping","result":{}}',
  });
  assert.equal((await pending).value,
    '{"id":"ping","type":"response","method":"hub.ping","result":{}}');

  ports[0].onMessage.emit({
    kind: "event",
    event: '{"id":"event","type":"event","method":"accounts.changed"}',
  });
  assert.deepEqual(events, ['{"id":"event","type":"event","method":"accounts.changed"}']);
});

test("preference messages round trip and disconnecting the view is reusable", async () => {
  const ports = installRuntime("moz-extension:", "browser");
  bridge.start(() => {});

  const getting = bridge.preference("migration");
  const getMessage = ports[0].sent.at(-1);
  ports[0].onMessage.emit({ kind: "preference", requestId: getMessage.requestId, value: "pending" });
  assert.deepEqual(await getting, { value: "pending" });

  const setting = bridge.setPreference("mode", "standalone");
  const setMessage = ports[0].sent.at(-1);
  assert.deepEqual({ key: setMessage.key, value: setMessage.value }, { key: "mode", value: "standalone" });
  ports[0].onMessage.emit({ kind: "preference", requestId: setMessage.requestId, value: true });
  assert.deepEqual(await setting, { success: true });

  bridge.disconnect();
  assert.equal(ports[0].disconnected, true);
  const second = bridge.request("{\"id\":\"again\",\"method\":\"hub.ping\"}");
  assert.equal(ports.length, 2);
  const message = ports[1].sent.at(-1);
  ports[1].onMessage.emit({ kind: "response", requestId: message.requestId, response: "HOST_NOT_FOUND" });
  assert.deepEqual(await second, { value: "HOST_NOT_FOUND" });
});

test("preference mutation propagates a false success result", async () => {
  const ports = installRuntime();
  bridge.start(() => {});
  const setting = bridge.setPreference("migration", "imported");
  const message = ports[0].sent.at(-1);
  ports[0].onMessage.emit({ kind: "preference", requestId: message.requestId, value: false });
  assert.deepEqual(await setting, { success: false });
});

test("background port loss resolves pending requests and reports DISCONNECTED", async () => {
  const ports = installRuntime();
  const events = [];
  bridge.start((event) => events.push(event));
  const pending = bridge.request("{\"id\":\"lost\",\"method\":\"hub.ping\"}");
  ports[0].disconnect();
  assert.deepEqual(await pending, { value: "DISCONNECTED" });
  assert.deepEqual(events, ["DISCONNECTED"]);
});
