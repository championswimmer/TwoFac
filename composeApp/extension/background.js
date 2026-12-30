(() => {
    const HOST_NAME = "tech.arnav.twofac.host";
    const VIEW_PORT_NAME = "twofac-native-bridge";
    const CLIENT_ID_KEY = "twofac.native.clientId";
    const SESSION_TOKEN_KEY = "twofac.native.sessionToken";
    const PREFERENCE_PREFIX = "twofac.native.preference.";
    const REQUEST_TIMEOUT_MS = 20_000;
    const PAIR_REQUEST_TIMEOUT_MS = 100_000;
    const VALID_PREFERENCES = {
        mode: new Set(["auto", "standalone"]),
        migration: new Set(["archived", "imported", "pending"]),
    };

    const sidePanelApi = globalThis.chrome?.sidePanel;
    if (sidePanelApi && typeof sidePanelApi.setPanelBehavior === "function") {
        const result = sidePanelApi.setPanelBehavior({ openPanelOnActionClick: false });
        if (result && typeof result.catch === "function") result.catch(() => {});
    }

    const extensionRuntime = globalThis.browser?.runtime ?? globalThis.chrome?.runtime;
    const extensionStorage = globalThis.browser?.storage ?? globalThis.chrome?.storage;
    if (!extensionRuntime || !extensionStorage) return;

    const usingFirefox = extensionRuntime.getURL("popup.html").startsWith("moz-extension:");
    const clientType = usingFirefox ? "FIREFOX_EXTENSION" : "CHROME_EXTENSION";
    const clientDisplayName = usingFirefox ? "TwoFac Firefox Extension" : "TwoFac Chrome Extension";
    const viewPorts = new Set();
    const pending = new Map();
    let nativePort = null;
    let identityPromise = null;
    let identity = null;
    let nextWireId = 0;

    const getRuntimeError = () => extensionRuntime.lastError?.message ?? null;

    const storageGet = async (key) => {
        const area = extensionStorage.local;
        if (globalThis.browser?.storage?.local === area) return (await area.get(key)) ?? {};
        return new Promise((resolve, reject) => {
            area.get(key, (items) => {
                const error = getRuntimeError();
                if (error) reject(new Error(error));
                else resolve(items ?? {});
            });
        });
    };

    const storageSet = async (items) => {
        const area = extensionStorage.local;
        if (globalThis.browser?.storage?.local === area) {
            await area.set(items);
            return;
        }
        await new Promise((resolve, reject) => {
            area.set(items, () => {
                const error = getRuntimeError();
                if (error) reject(new Error(error));
                else resolve();
            });
        });
    };

    const randomClientId = () => {
        if (typeof globalThis.crypto?.randomUUID === "function") return globalThis.crypto.randomUUID();
        const bytes = new Uint8Array(16);
        globalThis.crypto.getRandomValues(bytes);
        return Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("");
    };

    const loadIdentity = () => {
        if (identityPromise) return identityPromise;
        identityPromise = (async () => {
            const stored = await storageGet([CLIENT_ID_KEY, SESSION_TOKEN_KEY]);
            const clientId = typeof stored[CLIENT_ID_KEY] === "string" && stored[CLIENT_ID_KEY]
                ? stored[CLIENT_ID_KEY]
                : randomClientId();
            const sessionToken = typeof stored[SESSION_TOKEN_KEY] === "string" && stored[SESSION_TOKEN_KEY]
                ? stored[SESSION_TOKEN_KEY]
                : null;
            identity = { clientId, sessionToken };
            if (stored[CLIENT_ID_KEY] !== clientId) await storageSet({ [CLIENT_ID_KEY]: clientId });
            return identity;
        })().catch((error) => {
            identityPromise = null;
            throw error;
        });
        return identityPromise;
    };

    const postToView = (port, message) => {
        try {
            port.postMessage(message);
            return true;
        } catch {
            viewPorts.delete(port);
            return false;
        }
    };

    const broadcast = (event, except = null) => {
        for (const port of viewPorts) {
            if (port !== except) postToView(port, { kind: "event", event });
        }
    };

    const resolvePending = (entry, response) => {
        if (pending.get(entry.wireId) !== entry) return;
        clearTimeout(entry.timer);
        pending.delete(entry.wireId);
        if (entry.viewPort) {
            postToView(entry.viewPort, { kind: "response", requestId: entry.requestId, response });
        }
    };

    const disconnectNativePort = (silent = false) => {
        const port = nativePort;
        if (!port) return;
        nativePort = null;
        if (silent) port.__twofacSilentDisconnect = true;
        try {
            port.disconnect();
        } catch {
            // A native host that already exited has nothing left to disconnect.
        }
    };

    const releaseUnusedNativePort = () => {
        if (viewPorts.size === 0 && pending.size === 0) disconnectNativePort(true);
    };

    const missingHostMessage = (message) => {
        const text = String(message ?? "").toLowerCase();
        return /specified native messaging host .*not found|native messaging host .*not found/.test(text) ||
            /native (?:messaging )?(?:application|host).*(?:not installed|does not exist|could not be found)/.test(text) ||
            /no such native (?:application|host)/.test(text) ||
            /(?:could not|cannot) (?:find|locate).*native/.test(text) ||
            /failed to start native messaging host/.test(text);
    };

    const failAllPending = (status) => {
        const entries = [...pending.values()];
        for (const entry of entries) {
            if (!entry.finalizing) resolvePending(entry, status);
        }
    };

    const onNativeDisconnect = (port) => {
        const errorMessage = getRuntimeError() ?? port.error?.message ?? port.error?.toString?.() ?? null;
        port.__twofacDisconnected = true;
        if (nativePort === port) nativePort = null;
        if (port.__twofacSilentDisconnect) return;
        const status = missingHostMessage(errorMessage) ? "HOST_NOT_FOUND" : "DISCONNECTED";
        failAllPending(status);
        broadcast(status);
    };

    const ensureNativePort = () => {
        if (nativePort) return nativePort;
        const port = extensionRuntime.connectNative(HOST_NAME);
        nativePort = port;
        port.onMessage.addListener((message) => void onNativeMessage(port, message));
        port.onDisconnect.addListener(() => onNativeDisconnect(port));
        return port;
    };

    const sanitizePairResponse = (response) => {
        if (!response || typeof response !== "object" || Array.isArray(response)) return response;
        const sanitized = { ...response };
        delete sanitized.sessionToken;
        if (Object.prototype.hasOwnProperty.call(sanitized, "result")) sanitized.result = {};
        return sanitized;
    };

    const canFinalizePair = (entry, port) =>
        pending.get(entry.wireId) === entry &&
        entry.port === port &&
        nativePort === port &&
        !port.__twofacDisconnected;

    const onNativeMessage = async (port, message) => {
        if (!message || typeof message !== "object" || Array.isArray(message)) return;
        if (message.type === "event") {
            broadcast(JSON.stringify(message));
            return;
        }
        if (message.type !== "response" || typeof message.id !== "string") return;

        const entry = pending.get(message.id);
        if (!entry || entry.port !== port) return;
        let response = { ...message, id: entry.originalId };
        if (entry.method === "hub.pairClient") {
            clearTimeout(entry.timer);
            entry.finalizing = true;
            const result = message.result;
            if (!message.error && result && typeof result === "object" && !Array.isArray(result)) {
                const token = typeof result.sessionToken === "string" ? result.sessionToken : "";
                const pairedClientId = result.clientId;
                const currentIdentity = await loadIdentity().catch(() => identity);
                if (!canFinalizePair(entry, port)) {
                    resolvePending(entry, "DISCONNECTED");
                    releaseUnusedNativePort();
                    return;
                }
                if (token && currentIdentity && pairedClientId === currentIdentity.clientId) {
                    try {
                        await storageSet({ [SESSION_TOKEN_KEY]: token });
                        currentIdentity.sessionToken = token;
                        broadcast("PREFERENCES_CHANGED", entry.viewPort);
                    } catch {
                        // Never expose or acknowledge a token that could not be persisted.
                        resolvePending(entry, "DISCONNECTED");
                        releaseUnusedNativePort();
                        return;
                    }
                    if (!canFinalizePair(entry, port)) {
                        resolvePending(entry, "DISCONNECTED");
                        releaseUnusedNativePort();
                        return;
                    }
                }
            }
            response = sanitizePairResponse(response);
        }
        resolvePending(entry, JSON.stringify(response));
        releaseUnusedNativePort();
    };

    const onRequestTimeout = (entry) => {
        if (pending.get(entry.wireId) !== entry) return;
        failAllPending("DISCONNECTED");
        disconnectNativePort(true);
        broadcast("DISCONNECTED");
    };

    const sendRequest = async (viewPort, requestId, json) => {
        let request;
        try {
            request = JSON.parse(json);
            if (!request || typeof request !== "object" || Array.isArray(request) ||
                typeof request.id !== "string" || typeof request.method !== "string") {
                throw new Error("Invalid request envelope");
            }
        } catch {
            postToView(viewPort, { kind: "response", requestId, response: "DISCONNECTED" });
            return;
        }

        const wireId = `twofac-${Date.now()}-${++nextWireId}`;
        const entry = {
            wireId,
            originalId: request.id,
            requestId,
            viewPort,
            method: request.method,
            retainAfterViewDisconnect: request.method === "hub.pairClient" || request.method === "hub.launchDesktop",
            finalizing: false,
            timer: null,
        };
        const timeout = request.method === "hub.pairClient" ? PAIR_REQUEST_TIMEOUT_MS : REQUEST_TIMEOUT_MS;
        entry.timer = setTimeout(() => onRequestTimeout(entry), timeout);
        pending.set(wireId, entry);

        try {
            const state = await loadIdentity();
            if (pending.get(wireId) !== entry) return;

            const envelope = { ...request, id: wireId, clientId: state.clientId, clientType };
            if (state.sessionToken) envelope.sessionToken = state.sessionToken;
            else delete envelope.sessionToken;
            if (request.method === "hub.pairClient") {
                envelope.params = { clientType, displayName: clientDisplayName };
            }

            try {
                const port = ensureNativePort();
                entry.port = port;
                port.postMessage(envelope);
            } catch (error) {
                resolvePending(entry, missingHostMessage(error?.message) ? "HOST_NOT_FOUND" : "DISCONNECTED");
                disconnectNativePort(true);
            }
        } catch {
            resolvePending(entry, "DISCONNECTED");
        }
    };

    const isAllowedPreference = (key, value) =>
        typeof key === "string" && Object.prototype.hasOwnProperty.call(VALID_PREFERENCES, key) &&
        (value === undefined || VALID_PREFERENCES[key].has(value));

    const handlePreferenceGet = async (viewPort, requestId, key) => {
        if (!isAllowedPreference(key)) {
            postToView(viewPort, { kind: "preference", requestId, value: null });
            return;
        }
        try {
            const stored = await storageGet(PREFERENCE_PREFIX + key);
            const value = stored[PREFERENCE_PREFIX + key];
            postToView(viewPort, { kind: "preference", requestId, value: typeof value === "string" ? value : null });
        } catch {
            postToView(viewPort, { kind: "preference", requestId, value: null });
        }
    };

    const handlePreferenceSet = async (viewPort, requestId, key, value) => {
        if (!isAllowedPreference(key, value)) {
            postToView(viewPort, { kind: "preference", requestId, value: false });
            return;
        }
        const storageKey = PREFERENCE_PREFIX + key;
        try {
            const stored = await storageGet(storageKey);
            if (stored[storageKey] !== value) {
                await storageSet({ [storageKey]: value });
                broadcast("PREFERENCES_CHANGED", viewPort);
            }
            postToView(viewPort, { kind: "preference", requestId, value: true });
        } catch {
            postToView(viewPort, { kind: "preference", requestId, value: false });
        }
    };

    const trustedViewUrl = (urlValue) => {
        if (typeof urlValue !== "string" || typeof extensionRuntime.getURL !== "function") return false;
        try {
            const actual = new URL(urlValue);
            const popup = new URL(extensionRuntime.getURL("popup.html"));
            const sidepanel = new URL(extensionRuntime.getURL("sidepanel.html"));
            return !actual.search && !actual.hash &&
                ((actual.origin === popup.origin && actual.pathname === popup.pathname) ||
                    (actual.origin === sidepanel.origin && actual.pathname === sidepanel.pathname));
        } catch {
            return false;
        }
    };

    extensionRuntime.onConnect.addListener((port) => {
        if (port.name !== VIEW_PORT_NAME ||
            port.sender?.id !== extensionRuntime.id ||
            !trustedViewUrl(port.sender?.url)) {
            try {
                port.disconnect();
            } catch {
                // Ignore a caller that raced with an already closed port.
            }
            return;
        }

        viewPorts.add(port);
        port.onMessage.addListener((message) => {
            if (!message || typeof message !== "object") return;
            if (message.kind === "request" && typeof message.requestId === "string" && typeof message.json === "string") {
                void sendRequest(port, message.requestId, message.json);
            } else if (message.kind === "preference.get" && typeof message.requestId === "string") {
                void handlePreferenceGet(port, message.requestId, message.key);
            } else if (message.kind === "preference.set" && typeof message.requestId === "string") {
                void handlePreferenceSet(port, message.requestId, message.key, message.value);
            }
        });
        port.onDisconnect.addListener(() => {
            viewPorts.delete(port);
            for (const [wireId, entry] of pending) {
                if (entry.viewPort === port) {
                    if (entry.retainAfterViewDisconnect) entry.viewPort = null;
                    else {
                        clearTimeout(entry.timer);
                        pending.delete(wireId);
                    }
                }
            }
            releaseUnusedNativePort();
        });
    });
})();
