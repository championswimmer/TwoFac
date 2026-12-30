type ExtensionPort = {
  postMessage: (message: unknown) => void;
  disconnect: () => void;
  onMessage: { addListener: (listener: (message: unknown) => void) => void };
  onDisconnect: { addListener: (listener: () => void) => void };
};

type ExtensionRuntime = {
  id?: string;
  connect?: (connectionInfo: { name: string }) => ExtensionPort;
};

type ExtensionGlobals = typeof globalThis & {
  browser?: { runtime?: ExtensionRuntime };
  chrome?: { runtime?: ExtensionRuntime };
};

type PendingCall = {
  kind: "request" | "preference";
  resolve: (value: string | boolean | null) => void;
  timer: ReturnType<typeof setTimeout>;
};

const UNSUPPORTED = "UNSUPPORTED";
const DISCONNECTED = "DISCONNECTED";
const VIEW_PORT_NAME = "twofac-native-bridge";
const REQUEST_TIMEOUT_MS = 25_000;
const PAIR_TIMEOUT_MS = 125_000;

const extensionGlobals = globalThis as ExtensionGlobals;
let viewPort: ExtensionPort | undefined;
let eventCallback: ((event: string) => void) | undefined;
let nextRequestId = 0;
const pending = new Map<string, PendingCall>();

const runtime = (): ExtensionRuntime | undefined =>
  extensionGlobals.browser?.runtime ?? extensionGlobals.chrome?.runtime;

export const isSupported = (): boolean => {
  const protocol = globalThis.location?.protocol;
  return Boolean(runtime()?.id && runtime()?.connect) &&
    (protocol === "chrome-extension:" || protocol === "moz-extension:");
};

const requestId = (): string => `native-bridge-${Date.now()}-${++nextRequestId}`;

const failPending = (): void => {
  for (const call of pending.values()) {
    clearTimeout(call.timer);
    call.resolve(DISCONNECTED);
  }
  pending.clear();
};

const onBackgroundMessage = (message: unknown): void => {
  if (!message || typeof message !== "object" || Array.isArray(message)) return;
  const envelope = message as Record<string, unknown>;
  if (envelope.kind === "event" && typeof envelope.event === "string") {
    try {
      eventCallback?.(envelope.event);
    } catch {
      // A view callback must not tear down the shared background connection.
    }
    return;
  }

  const id = typeof envelope.requestId === "string" ? envelope.requestId : null;
  if (!id) return;
  const call = pending.get(id);
  if (!call) return;

  if (call.kind === "request" && envelope.kind === "response" && typeof envelope.response === "string") {
    clearTimeout(call.timer);
    pending.delete(id);
    call.resolve(envelope.response);
  } else if (call.kind === "preference" && envelope.kind === "preference") {
    clearTimeout(call.timer);
    pending.delete(id);
    if (typeof envelope.value === "string" || typeof envelope.value === "boolean") call.resolve(envelope.value);
    else call.resolve(null);
  }
};

const connectView = (): ExtensionPort | undefined => {
  if (viewPort) return viewPort;
  if (!isSupported()) return undefined;
  try {
    const port = runtime()?.connect?.({ name: VIEW_PORT_NAME });
    if (!port) return undefined;
    viewPort = port;
    port.onMessage.addListener(onBackgroundMessage);
    port.onDisconnect.addListener(() => {
      if (viewPort !== port) return;
      viewPort = undefined;
      failPending();
      try {
        eventCallback?.(DISCONNECTED);
      } catch {
        // Callback isolation is intentionally best-effort.
      }
    });
    return port;
  } catch {
    return undefined;
  }
};

export const start = (onEvent: (event: string) => void): void => {
  eventCallback = onEvent;
  connectView();
};

export const request = async (json: string): Promise<{ value: string }> => {
  if (!isSupported()) return { value: UNSUPPORTED };
  const port = connectView();
  if (!port) return { value: DISCONNECTED };

  let timeout = REQUEST_TIMEOUT_MS;
  try {
    const envelope = JSON.parse(json) as { method?: unknown };
    if (envelope.method === "hub.pairClient") timeout = PAIR_TIMEOUT_MS;
  } catch {
    // The background owns envelope validation and returns DISCONNECTED.
  }

  const id = requestId();
  const response = new Promise<string>((resolve) => {
    const timer = setTimeout(() => {
      if (!pending.delete(id)) return;
      resolve(DISCONNECTED);
    }, timeout);
    pending.set(id, {
      kind: "request",
      resolve: (value) => resolve(typeof value === "string" ? value : DISCONNECTED),
      timer,
    });
  });

  try {
    port.postMessage({ kind: "request", requestId: id, json });
  } catch {
    const call = pending.get(id);
    if (call) {
      clearTimeout(call.timer);
      pending.delete(id);
      call.resolve(DISCONNECTED);
    }
    return { value: DISCONNECTED };
  }
  return { value: await response };
};

const preferenceCall = async (kind: "preference.get" | "preference.set", key: string, value?: string): Promise<string | boolean | null> => {
  if (!isSupported()) return null;
  const port = connectView();
  if (!port) return null;
  const id = requestId();
  const response = new Promise<string | boolean | null>((resolve) => {
    const timer = setTimeout(() => {
      if (!pending.delete(id)) return;
      resolve(null);
    }, REQUEST_TIMEOUT_MS);
    pending.set(id, { kind: "preference", resolve, timer });
  });

  try {
    port.postMessage(value === undefined
      ? { kind, requestId: id, key }
      : { kind, requestId: id, key, value });
  } catch {
    const call = pending.get(id);
    if (call) {
      clearTimeout(call.timer);
      pending.delete(id);
      call.resolve(null);
    }
  }
  return response;
};

export const preference = async (key: string): Promise<{ value: string | null }> => {
  const result = await preferenceCall("preference.get", key);
  return { value: typeof result === "string" ? result : null };
};

export const setPreference = async (key: string, value: string): Promise<{ success: boolean }> => ({
  success: (await preferenceCall("preference.set", key, value)) === true,
});

export const disconnect = (): void => {
  const port = viewPort;
  viewPort = undefined;
  if (!port) return;
  try {
    port.disconnect();
  } catch {
    // Reusing the bridge after a failed disconnect is still safe.
  }
  failPending();
};
