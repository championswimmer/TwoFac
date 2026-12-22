package tech.arnav.twofac.session

import kotlinx.coroutines.test.runTest
import tech.arnav.twofac.session.interop.WebAuthnCapabilities
import tech.arnav.twofac.session.interop.WebAuthnClient
import tech.arnav.twofac.session.interop.WebAuthnOperationResult
import tech.arnav.twofac.session.interop.WebAuthnOperationStatus
import tech.arnav.twofac.session.interop.WebCryptoClient
import tech.arnav.twofac.session.interop.WebCryptoEncryptResult
import tech.arnav.twofac.session.interop.WebStorageClient
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.security.PasswordReauthenticationClock
import tech.arnav.twofac.lib.security.PasswordReauthenticationEvaluator
import tech.arnav.twofac.lib.security.PasswordReauthenticationInterval
import tech.arnav.twofac.lib.security.PasswordReauthenticationPolicy
import tech.arnav.twofac.lib.security.VaultUnlockSource
import tech.arnav.twofac.lib.storage.MemoryStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrowserSessionManagerTest {
    @Test
    fun defaultManagerSmokeTestFunctionsRunInBrowser() = runTest {
        val manager = BrowserSessionManager()

        manager.setRememberPasskey(false)
        manager.clearPasskey()

        // Smoke check in real browser runtime: should execute without throwing.
        manager.isAvailable()
        manager.isSecureUnlockAvailable()
        assertNull(manager.getSavedPasskey())
    }

    @Test
    fun managerUnavailableWhenWebAuthnNotSupported() {
        val storage = FakeStorageClient()
        val client = FakeWebAuthnClient(
            supported = false,
            capabilities = supportedCapabilities(),
            createResult = WebAuthnOperationResult(
                status = WebAuthnOperationStatus.SUCCESS,
                credentialId = "cred-1"
            ),
            authenticateResult = successfulAuthResult(),
        )
        val manager = BrowserSessionManager(
            storageClient = storage,
            webAuthnClient = client,
            webCryptoClient = FakeWebCryptoClient(),
            encryptedPasskeyStore = FakeEncryptedPasskeyStore(),
        )

        assertFalse(manager.isAvailable())
        manager.setRememberPasskey(true)
        assertFalse(manager.isRememberPasskeyEnabled())
    }

    @Test
    fun enrollPersistsEncryptedBlobAndUnlockDecryptsPasskey() = runTest {
        val storage = FakeStorageClient()
        val encryptedStore = FakeEncryptedPasskeyStore()
        val cryptoClient = FakeWebCryptoClient(decryptResult = "pass-123")
        val client = FakeWebAuthnClient(
            supported = true,
            capabilities = supportedCapabilities(),
            createResult = WebAuthnOperationResult(
                status = WebAuthnOperationStatus.SUCCESS,
                credentialId = "cred-1"
            ),
            authenticateResult = successfulAuthResult(),
        )
        val manager = BrowserSessionManager(
            storageClient = storage,
            webAuthnClient = client,
            webCryptoClient = cryptoClient,
            encryptedPasskeyStore = encryptedStore,
        )

        manager.setRememberPasskey(true)
        assertFalse(manager.isPasskeyEnrolled())
        assertTrue(manager.enrollPasskey("pass-123"))
        assertEquals(SecureUnlockOutcome.SUCCESS, manager.lastEnrollOutcome)
        assertTrue(manager.isPasskeyEnrolled())
        val storedPayload = encryptedStore.value
        assertNotNull(storedPayload)
        assertFalse(storedPayload.contains("pass-123"))

        val unlockedPasskey = manager.getSavedPasskey()
        assertEquals("pass-123", unlockedPasskey)
        assertEquals("cred-1", client.lastAuthenticateCredentialId)
        assertFalse(storage.snapshot.values.contains("pass-123"))
        assertTrue((cryptoClient.lastEncryptContext ?: "").contains("cred-1"))
        assertTrue((cryptoClient.lastDecryptContext ?: "").contains("cred-1"))
    }

    @Test
    fun enrollSkipsAuthenticateWhenCreateReturnsPrf() = runTest {
        val encryptedStore = FakeEncryptedPasskeyStore()
        val cryptoClient = FakeWebCryptoClient()
        val client = FakeWebAuthnClient(
            supported = true,
            capabilities = supportedCapabilities(),
            // Create result already has PRF output
            createResult = WebAuthnOperationResult(
                status = WebAuthnOperationStatus.SUCCESS,
                credentialId = "cred-1",
                prfFirstOutputBase64Url = "cHJmLWtleS1ieXRlcw",
            ),
            authenticateResult = successfulAuthResult(),
        )
        val manager = BrowserSessionManager(
            storageClient = FakeStorageClient(),
            webAuthnClient = client,
            webCryptoClient = cryptoClient,
            encryptedPasskeyStore = encryptedStore,
        )

        manager.setRememberPasskey(true)
        assertTrue(manager.enrollPasskey("pass-123"))
        assertEquals(SecureUnlockOutcome.SUCCESS, manager.lastEnrollOutcome)
        // authenticate should NOT have been called since PRF came from createCredential
        assertNull(client.lastAuthenticateCredentialId)
    }

    @Test
    fun enrollCallsAuthenticateWhenCreateLacksPrf() = runTest {
        val encryptedStore = FakeEncryptedPasskeyStore()
        val client = FakeWebAuthnClient(
            supported = true,
            capabilities = supportedCapabilities(),
            // Create result has no PRF output
            createResult = WebAuthnOperationResult(
                status = WebAuthnOperationStatus.SUCCESS,
                credentialId = "cred-1",
                prfFirstOutputBase64Url = null,
            ),
            authenticateResult = successfulAuthResult(),
        )
        val manager = BrowserSessionManager(
            storageClient = FakeStorageClient(),
            webAuthnClient = client,
            webCryptoClient = FakeWebCryptoClient(),
            encryptedPasskeyStore = encryptedStore,
        )

        manager.setRememberPasskey(true)
        assertTrue(manager.enrollPasskey("pass-123"))
        // authenticate should have been called as a fallback to get PRF
        assertEquals("cred-1", client.lastAuthenticateCredentialId)
    }

    @Test
    fun isPasskeyEnrolledReturnsFalseWhenNotEnrolled() {
        val manager = BrowserSessionManager(
            storageClient = FakeStorageClient(),
            webAuthnClient = FakeWebAuthnClient(
                supported = true,
                capabilities = supportedCapabilities(),
                createResult = WebAuthnOperationResult(
                    status = WebAuthnOperationStatus.SUCCESS,
                    credentialId = "cred-1",
                ),
                authenticateResult = successfulAuthResult(),
            ),
            webCryptoClient = FakeWebCryptoClient(),
            encryptedPasskeyStore = FakeEncryptedPasskeyStore(),
        )

        manager.setRememberPasskey(true)
        assertFalse(manager.isPasskeyEnrolled())
    }

    @Test
    fun isPasskeyEnrolledReturnsFalseAfterClear() = runTest {
        val encryptedStore = FakeEncryptedPasskeyStore()
        val manager = BrowserSessionManager(
            storageClient = FakeStorageClient(),
            webAuthnClient = FakeWebAuthnClient(
                supported = true,
                capabilities = supportedCapabilities(),
                createResult = WebAuthnOperationResult(
                    status = WebAuthnOperationStatus.SUCCESS,
                    credentialId = "cred-1",
                ),
                authenticateResult = successfulAuthResult(),
            ),
            webCryptoClient = FakeWebCryptoClient(),
            encryptedPasskeyStore = encryptedStore,
        )

        manager.setRememberPasskey(true)
        assertTrue(manager.enrollPasskey("pass-123"))
        assertTrue(manager.isPasskeyEnrolled())

        manager.clearPasskey()
        assertFalse(manager.isPasskeyEnrolled())
    }

    @Test
    fun unlockCancelledMapsToExplicitOutcome() = runTest {
        val storage = FakeStorageClient()
        val encryptedStore = FakeEncryptedPasskeyStore()
        val client = FakeWebAuthnClient(
            supported = true,
            capabilities = supportedCapabilities(),
            createResult = WebAuthnOperationResult(
                status = WebAuthnOperationStatus.SUCCESS,
                credentialId = "cred-1"
            ),
            authenticateResult = successfulAuthResult(),
        )
        val manager = BrowserSessionManager(
            storageClient = storage,
            webAuthnClient = client,
            webCryptoClient = FakeWebCryptoClient(),
            encryptedPasskeyStore = encryptedStore,
        )

        manager.setRememberPasskey(true)
        assertTrue(manager.enrollPasskey("pass-123"))

        client.authenticateResult =
            WebAuthnOperationResult(status = WebAuthnOperationStatus.CANCELLED)
        val attempt = manager.unlockWithOutcome()

        assertEquals(SecureUnlockOutcome.CANCELLED, attempt.outcome)
        assertEquals(SecureUnlockOutcome.CANCELLED, manager.lastUnlockOutcome)
        assertNull(attempt.passkey)
    }

    @Test
    fun clearPasskeyRemovesEncryptedBlob() = runTest {
        val encryptedStore = FakeEncryptedPasskeyStore()
        val manager = BrowserSessionManager(
            storageClient = FakeStorageClient(),
            webAuthnClient = FakeWebAuthnClient(
                supported = true,
                capabilities = supportedCapabilities(),
                createResult = WebAuthnOperationResult(
                    status = WebAuthnOperationStatus.SUCCESS,
                    credentialId = "cred-1",
                ),
                authenticateResult = successfulAuthResult(),
            ),
            webCryptoClient = FakeWebCryptoClient(),
            encryptedPasskeyStore = encryptedStore,
        )

        manager.setRememberPasskey(true)
        assertTrue(manager.enrollPasskey("pass-123"))
        assertNotNull(encryptedStore.value)

        manager.clearPasskey()
        assertNull(encryptedStore.value)
        assertNull(manager.getSavedPasskey())
    }

    @Test
    fun enrollFailsWhenPrfOutputMissing() = runTest {
        val encryptedStore = FakeEncryptedPasskeyStore()
        val manager = BrowserSessionManager(
            storageClient = FakeStorageClient(),
            webAuthnClient = FakeWebAuthnClient(
                supported = true,
                capabilities = supportedCapabilities(),
                createResult = WebAuthnOperationResult(
                    status = WebAuthnOperationStatus.SUCCESS,
                    credentialId = "cred-1",
                ),
                authenticateResult = WebAuthnOperationResult(status = WebAuthnOperationStatus.SUCCESS),
            ),
            webCryptoClient = FakeWebCryptoClient(),
            encryptedPasskeyStore = encryptedStore,
        )

        manager.setRememberPasskey(true)
        assertFalse(manager.enrollPasskey("pass-123"))
        assertEquals(SecureUnlockOutcome.UNAVAILABLE, manager.lastEnrollOutcome)
        assertNull(encryptedStore.value)
    }

    @Test
    fun retainedSessionCacheSkipsRepeatedAuthWhenPolicyEnabled() = runTest {
        val cache = FakeSessionPasskeyCache()
        val client = FakeWebAuthnClient(
            supported = true,
            capabilities = supportedCapabilities(),
            createResult = WebAuthnOperationResult(
                status = WebAuthnOperationStatus.SUCCESS,
                credentialId = "cred-1",
                prfFirstOutputBase64Url = "cHJmLWtleS1ieXRlcw",
            ),
            authenticateResult = successfulAuthResult(),
        )
        val manager = BrowserSessionManager(
            storageClient = FakeStorageClient(),
            webAuthnClient = client,
            webCryptoClient = FakeWebCryptoClient(),
            encryptedPasskeyStore = FakeEncryptedPasskeyStore(),
            sessionPasskeyCache = cache,
            sessionRetentionSupported = true,
        )

        manager.setRememberPasskey(true)
        manager.setSecureUnlockRetentionPolicy(SecureUnlockRetentionPolicy.RETAIN_FOR_CURRENT_SESSION)
        assertTrue(manager.enrollPasskey("pass-123"))
        assertEquals("pass-123", cache.value)

        client.lastAuthenticateCredentialId = null
        val unlockedPasskey = manager.getSavedPasskey()

        assertEquals("pass-123", unlockedPasskey)
        assertNull(client.lastAuthenticateCredentialId)
    }

    @Test
    fun unsupportedSessionRetentionFallsBackToPromptEveryTime() = runTest {
        val cache = FakeSessionPasskeyCache(initialValue = "cached-passkey")
        val client = FakeWebAuthnClient(
            supported = true,
            capabilities = supportedCapabilities(),
            createResult = WebAuthnOperationResult(
                status = WebAuthnOperationStatus.SUCCESS,
                credentialId = "cred-1",
                prfFirstOutputBase64Url = "cHJmLWtleS1ieXRlcw",
            ),
            authenticateResult = successfulAuthResult(),
        )
        val manager = BrowserSessionManager(
            storageClient = FakeStorageClient(),
            webAuthnClient = client,
            webCryptoClient = FakeWebCryptoClient(),
            encryptedPasskeyStore = FakeEncryptedPasskeyStore(),
            sessionPasskeyCache = cache,
            sessionRetentionSupported = false,
        )

        manager.setRememberPasskey(true)
        manager.setSecureUnlockRetentionPolicy(SecureUnlockRetentionPolicy.RETAIN_FOR_CURRENT_SESSION)
        assertEquals(
            SecureUnlockRetentionPolicy.PROMPT_EVERY_TIME,
            manager.getSecureUnlockRetentionPolicy(),
        )
        assertNull(cache.value)

        assertTrue(manager.enrollPasskey("pass-123"))
        val unlockedPasskey = manager.getSavedPasskey()

        assertEquals("pass-123", unlockedPasskey)
        assertEquals("cred-1", client.lastAuthenticateCredentialId)
        assertNull(cache.value)
    }

    @Test
    fun duePolicyBlocksCacheAndWebAuthnBeforeUse() = runTest {
        val cache = FakeSessionPasskeyCache(initialValue = "password")
        val client = FakeWebAuthnClient(
            supported = true,
            capabilities = supportedCapabilities(),
            createResult = successfulCreateResult(),
            authenticateResult = successfulAuthResult(),
        )
        val encryptedStore = FakeEncryptedPasskeyStore()
        val library = lockedLibrary()
        val coordinator = coordinator(
            library = library,
            policy = expiredPolicy(),
            now = 200_000L,
        )
        val manager = BrowserSessionManager(
            storageClient = FakeStorageClient(),
            webAuthnClient = client,
            webCryptoClient = FakeWebCryptoClient(),
            encryptedPasskeyStore = encryptedStore,
            sessionPasskeyCache = cache,
            sessionRetentionSupported = true,
            vaultUnlockCoordinator = coordinator,
        )
        manager.setRememberPasskey(true)
        manager.setSecureUnlockRetentionPolicy(SecureUnlockRetentionPolicy.RETAIN_FOR_CURRENT_SESSION)

        val attempt = manager.unlockWithOutcome()

        assertEquals(SecureUnlockOutcome.MANUAL_VERIFICATION_REQUIRED, attempt.outcome)
        assertNull(attempt.passkey)
        assertEquals(0, cache.readCount)
        assertEquals(0, encryptedStore.readCount)
        assertNull(client.lastAuthenticateCredentialId)
        assertFalse(library.isUnlocked())
    }

    @Test
    fun cachedUnlockIsGatedAsSecureAndDoesNotResetManualDeadline() = runTest {
        val cache = FakeSessionPasskeyCache(initialValue = "password")
        val provider = InMemoryPasswordReauthenticationPolicyProvider(
            PasswordReauthenticationPolicy(
                interval = PasswordReauthenticationInterval.TWO_DAYS,
                lastSuccessfulManualVerificationAtEpochSeconds = 100L,
            )
        )
        val library = lockedLibrary()
        val coordinator = VaultUnlockCoordinator(
            library,
            provider,
            PasswordReauthenticationEvaluator(FixedClock(101L)),
        )
        val client = FakeWebAuthnClient(
            supported = true,
            capabilities = supportedCapabilities(),
            createResult = successfulCreateResult(),
            authenticateResult = successfulAuthResult(),
        )
        val manager = BrowserSessionManager(
            storageClient = FakeStorageClient(),
            webAuthnClient = client,
            webCryptoClient = FakeWebCryptoClient(),
            encryptedPasskeyStore = FakeEncryptedPasskeyStore(),
            sessionPasskeyCache = cache,
            sessionRetentionSupported = true,
            vaultUnlockCoordinator = coordinator,
        )
        manager.setRememberPasskey(true)
        manager.setSecureUnlockRetentionPolicy(SecureUnlockRetentionPolicy.RETAIN_FOR_CURRENT_SESSION)

        val saved = manager.getSavedPasskeyForUnlock()

        assertEquals(SecureUnlockOutcome.SUCCESS, manager.lastUnlockOutcome)
        assertEquals("password", saved?.passkey)
        assertEquals(VaultUnlockSource.CACHED_SESSION, saved?.source)
        assertEquals(1, cache.readCount)
        assertNull(client.lastAuthenticateCredentialId)
        assertEquals(100L, provider.load().lastSuccessfulManualVerificationAtEpochSeconds)
        assertTrue(library.isUnlocked())
    }

    @Test
    fun browserRestartReadsPersistentEncryptedMetadataOnlyAfterGate() = runTest {
        val storage = FakeStorageClient()
        val encryptedStore = FakeEncryptedPasskeyStore()
        val client = FakeWebAuthnClient(
            supported = true,
            capabilities = supportedCapabilities(),
            createResult = successfulCreateResult(),
            authenticateResult = successfulAuthResult(),
        )
        val first = BrowserSessionManager(
            storageClient = storage,
            webAuthnClient = client,
            webCryptoClient = FakeWebCryptoClient(),
            encryptedPasskeyStore = encryptedStore,
        )
        first.setRememberPasskey(true)
        assertTrue(first.enrollPasskey("password"))
        assertTrue(encryptedStore.value != null)

        val restarted = BrowserSessionManager(
            storageClient = storage,
            webAuthnClient = client,
            webCryptoClient = FakeWebCryptoClient(decryptResult = "password"),
            encryptedPasskeyStore = encryptedStore,
            vaultUnlockCoordinator = coordinator(
                library = lockedLibrary(),
                policy = expiredPolicy(),
                now = 200_000L,
            ),
        )
        val attempt = restarted.unlockWithOutcome()

        assertEquals(SecureUnlockOutcome.MANUAL_VERIFICATION_REQUIRED, attempt.outcome)
        assertTrue(encryptedStore.value != null)
        assertFalse(storage.snapshot.values.any { it == "password" })

        client.lastAuthenticateCredentialId = null
        val offPolicyRestart = BrowserSessionManager(
            storageClient = storage,
            webAuthnClient = client,
            webCryptoClient = FakeWebCryptoClient(decryptResult = "password"),
            encryptedPasskeyStore = encryptedStore,
            vaultUnlockCoordinator = coordinator(
                library = lockedLibrary(),
                policy = PasswordReauthenticationPolicy(),
                now = 200_000L,
            ),
        )

        assertEquals(
            SecureUnlockOutcome.SUCCESS,
            offPolicyRestart.unlockWithOutcome().outcome,
        )
        assertEquals("cred-1", client.lastAuthenticateCredentialId)
    }

    @Test
    fun visibilityPagehideAndRestorationReevaluatePolicy() = runTest {
        val clock = FixedClock(1_000L)
        val library = lockedLibrary()
        val coordinator = VaultUnlockCoordinator(
            library,
            InMemoryPasswordReauthenticationPolicyProvider(
                PasswordReauthenticationPolicy(
                    interval = PasswordReauthenticationInterval.TWO_DAYS,
                    lastSuccessfulManualVerificationAtEpochSeconds = 1L,
                )
            ),
            PasswordReauthenticationEvaluator(clock),
        )
        val lifecycle = BrowserVaultLifecycle(
            coordinator = VaultLifecycleController(coordinator),
            eventSource = FakeBrowserLifecycleEventSource(),
        )
        lifecycle.process("HIDDEN")
        assertFalse(coordinator.state.value.requiresManualVerification)

        clock.now = 200_000L
        library.unlock("password")
        assertTrue(lifecycle.process("FOREGROUND").requiresManualVerification)
        assertFalse(library.isUnlocked())

        library.unlock("password")
        assertTrue(lifecycle.process("RESTORED").requiresManualVerification)
        assertFalse(library.isUnlocked())

        library.unlock("password")
        assertTrue(lifecycle.process("PAGEHIDE").requiresManualVerification)
        assertFalse(library.isUnlocked())

        library.unlock("password")
        assertTrue(lifecycle.process("POPUP_REOPENED").requiresManualVerification)
        assertFalse(library.isUnlocked())
    }

    private fun supportedCapabilities(): WebAuthnCapabilities {
        return WebAuthnCapabilities(
            publicKeyCredentialAvailable = true,
            userVerifyingAuthenticatorAvailable = true,
            clientCapabilitiesAvailable = true,
            prfSupported = true,
        )
    }

    private fun successfulAuthResult(): WebAuthnOperationResult {
        return WebAuthnOperationResult(
            status = WebAuthnOperationStatus.SUCCESS,
            prfFirstOutputBase64Url = "cHJmLWtleS1ieXRlcw",
        )
    }

    private fun successfulCreateResult() = WebAuthnOperationResult(
        status = WebAuthnOperationStatus.SUCCESS,
        credentialId = "cred-1",
    )

    private suspend fun lockedLibrary(): TwoFacLib =
        TwoFacLib.initialise(MemoryStorage()).also {
            it.unlock("password")
            it.lock()
        }

    private fun expiredPolicy() = PasswordReauthenticationPolicy(
        interval = PasswordReauthenticationInterval.TWO_DAYS,
        lastSuccessfulManualVerificationAtEpochSeconds = 1L,
    )

    private fun coordinator(
        library: TwoFacLib,
        policy: PasswordReauthenticationPolicy,
        now: Long,
    ) = VaultUnlockCoordinator(
        library,
        InMemoryPasswordReauthenticationPolicyProvider(policy),
        PasswordReauthenticationEvaluator(FixedClock(now)),
    )
}

private class FakeSessionPasskeyCache(
    initialValue: String? = null,
) : SessionPasskeyCache {
    var value: String? = initialValue
    var readCount = 0
        private set

    override suspend fun read(): String? {
        readCount++
        return value
    }

    override fun write(passkey: String) {
        value = passkey
    }

    override fun clear() {
        value = null
    }
}

private class FakeStorageClient : WebStorageClient {
    private val values = mutableMapOf<String, String>()
    val snapshot: Map<String, String> get() = values.toMap()

    override fun isAvailable(): Boolean = true

    override fun getItem(key: String): String? = values[key]

    override fun setItem(key: String, value: String) {
        values[key] = value
    }

    override fun removeItem(key: String) {
        values.remove(key)
    }
}

private class FakeEncryptedPasskeyStore : EncryptedPasskeyStore {
    var value: String? = null
    var readCount = 0
        private set

    override suspend fun read(): String? {
        readCount++
        return value
    }

    override suspend fun write(value: String): Boolean {
        this.value = value
        return true
    }

    override fun clear() {
        value = null
    }
}

private class FixedClock(
    var now: Long,
) : PasswordReauthenticationClock {
    override fun nowEpochSeconds(): Long = now
}

private class FakeBrowserLifecycleEventSource : BrowserLifecycleEventSource {
    override fun takeEvent(): String? = null
}

private class FakeWebCryptoClient(
    var encryptResult: WebCryptoEncryptResult? = WebCryptoEncryptResult(
        saltBase64Url = "c2FsdA",
        nonceBase64Url = "bm9uY2U",
        ciphertextBase64Url = "Y2lwaGVydGV4dA",
    ),
    var decryptResult: String? = "pass-123",
) : WebCryptoClient {
    var lastEncryptContext: String? = null
    var lastDecryptContext: String? = null

    override suspend fun encrypt(
        plaintext: String,
        prfFirstOutputBase64Url: String,
        context: String,
    ): WebCryptoEncryptResult? {
        lastEncryptContext = context
        return encryptResult
    }

    override suspend fun decrypt(
        encryptedResult: WebCryptoEncryptResult,
        prfFirstOutputBase64Url: String,
        context: String,
    ): String? {
        lastDecryptContext = context
        return decryptResult
    }
}

private class FakeWebAuthnClient(
    private val supported: Boolean,
    private val capabilities: WebAuthnCapabilities,
    private val createResult: WebAuthnOperationResult,
    var authenticateResult: WebAuthnOperationResult,
) : WebAuthnClient {
    var lastAuthenticateCredentialId: String? = null

    override fun isSupported(): Boolean = supported

    override suspend fun queryCapabilities(): WebAuthnCapabilities = capabilities

    override suspend fun createCredential(): WebAuthnOperationResult = createResult

    override suspend fun authenticate(credentialId: String?): WebAuthnOperationResult {
        lastAuthenticateCredentialId = credentialId
        return authenticateResult
    }
}
