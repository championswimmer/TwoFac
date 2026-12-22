package tech.arnav.twofac.session

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.security.PasswordReauthenticationEvaluation
import tech.arnav.twofac.lib.security.PasswordReauthenticationEvaluator
import tech.arnav.twofac.lib.security.PasswordReauthenticationPolicy
import tech.arnav.twofac.lib.security.PasswordReauthenticationReason
import tech.arnav.twofac.lib.security.VaultUnlockSource
import kotlin.concurrent.Volatile

interface PasswordReauthenticationPolicyProvider {
    val isReady: Boolean
    fun load(): PasswordReauthenticationPolicy
    fun save(policy: PasswordReauthenticationPolicy)
    suspend fun initialize()
    suspend fun flush()
}

class InMemoryPasswordReauthenticationPolicyProvider(
    initialPolicy: PasswordReauthenticationPolicy = PasswordReauthenticationPolicy(),
) : PasswordReauthenticationPolicyProvider {
    private var policy = initialPolicy

    override val isReady: Boolean = true

    override fun load(): PasswordReauthenticationPolicy = policy

    override fun save(policy: PasswordReauthenticationPolicy) {
        this.policy = policy
    }

    override suspend fun initialize() = Unit

    override suspend fun flush() = Unit
}

enum class VaultAccessTrigger {
    APPLICATION_START,
    APPLICATION_FOREGROUND,
    VAULT_RE_ENTRY,
    VAULT_ACCESS,
}

enum class VaultAccessDecision {
    ALLOWED,
    LOCKED,
    MANUAL_VERIFICATION_REQUIRED,
}

data class VaultUnlockGateState(
    val decision: VaultAccessDecision,
    val reason: PasswordReauthenticationReason?,
    val deadlineAtEpochSeconds: Long?,
    val trigger: VaultAccessTrigger,
) {
    val isAccessAllowed: Boolean get() = decision == VaultAccessDecision.ALLOWED
    val isLocked: Boolean get() = !isAccessAllowed
    val requiresManualVerification: Boolean
        get() = decision == VaultAccessDecision.MANUAL_VERIFICATION_REQUIRED
    val permitsNonManualUnlock: Boolean
        get() = reason != null && !requiresManualVerification
}

sealed interface VaultUnlockEvent {
    data class Locked(
        val reason: PasswordReauthenticationReason?,
        val trigger: VaultAccessTrigger,
    ) : VaultUnlockEvent

    data class Unlocked(
        val source: VaultUnlockSource,
    ) : VaultUnlockEvent
}

sealed interface VaultUnlockResult {
    data class Succeeded(val source: VaultUnlockSource) : VaultUnlockResult
    data object ManualVerificationRequired : VaultUnlockResult
    data object Cancelled : VaultUnlockResult
    data class Failed(val message: String) : VaultUnlockResult
}

/**
 * Common, authoritative gate for the decrypted vault.
 *
 * Platform code supplies lifecycle callbacks and secure-unlock outcomes, while this
 * coordinator owns policy decisions and the actual [TwoFacLib] lock state.
 */
class VaultUnlockCoordinator(
    private val twoFacLib: TwoFacLib,
    private val policyProvider: PasswordReauthenticationPolicyProvider =
        InMemoryPasswordReauthenticationPolicyProvider(),
    private val evaluator: PasswordReauthenticationEvaluator = PasswordReauthenticationEvaluator(),
) {
    @Volatile
    private var unlockInProgress = false

    private val _state = MutableStateFlow(
        evaluateState(VaultAccessTrigger.APPLICATION_START, emitLockEvent = false)
    )
    val state: StateFlow<VaultUnlockGateState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<VaultUnlockEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<VaultUnlockEvent> = _events.asSharedFlow()

    fun onApplicationStart(): VaultUnlockGateState =
        evaluateAccess(VaultAccessTrigger.APPLICATION_START)

    fun onApplicationForeground(): VaultUnlockGateState =
        evaluateAccess(VaultAccessTrigger.APPLICATION_FOREGROUND)

    fun onForeground(): VaultUnlockGateState = onApplicationForeground()

    fun onVaultReEntry(): VaultUnlockGateState =
        evaluateAccess(VaultAccessTrigger.VAULT_RE_ENTRY)

    fun onVaultAccess(): VaultUnlockGateState =
        evaluateAccess(VaultAccessTrigger.VAULT_ACCESS)

    fun onLifecycleAccess(): VaultUnlockGateState = onVaultAccess()

    fun evaluateAccess(trigger: VaultAccessTrigger): VaultUnlockGateState =
        evaluateState(trigger, emitLockEvent = true).also { _state.value = it }

    suspend fun initialize(): VaultUnlockGateState {
        policyProvider.initialize()
        return evaluateAccess(VaultAccessTrigger.APPLICATION_START).also {
            policyProvider.flush()
        }
    }

    suspend fun updatePolicy(
        policy: PasswordReauthenticationPolicy,
    ): VaultUnlockGateState {
        policyProvider.initialize()
        policyProvider.save(policy)
        var state: VaultUnlockGateState? = null
        try {
            policyProvider.flush()
        } finally {
            state = evaluateAccess(VaultAccessTrigger.VAULT_ACCESS)
        }
        return requireNotNull(state)
    }

    suspend fun resetPolicyAfterStorageReset() {
        try {
            policyProvider.initialize()
            policyProvider.save(PasswordReauthenticationPolicy())
            policyProvider.flush()
        } finally {
            twoFacLib.lock()
            _state.value = VaultUnlockGateState(
                decision = VaultAccessDecision.LOCKED,
                reason = PasswordReauthenticationReason.DISABLED,
                deadlineAtEpochSeconds = null,
                trigger = VaultAccessTrigger.VAULT_ACCESS,
            )
            _events.tryEmit(
                VaultUnlockEvent.Locked(
                    PasswordReauthenticationReason.DISABLED,
                    VaultAccessTrigger.VAULT_ACCESS,
                ),
            )
        }
    }

    /**
     * Runs a platform secure/cached prompt only after the policy has permitted a
     * non-manual source. A null result represents failure or user cancellation.
     */
    suspend fun attemptUnlock(
        source: VaultUnlockSource,
        passkeyProvider: suspend () -> String?,
    ): VaultUnlockResult {
        val access = onVaultAccess()
        if (
            source != VaultUnlockSource.MANUAL_PASSWORD &&
            access.requiresManualVerification
        ) {
            return VaultUnlockResult.ManualVerificationRequired
        }
        val passkey = passkeyProvider()
        if (passkey.isNullOrBlank()) return VaultUnlockResult.Cancelled
        return unlock(passkey, source)
    }

    suspend fun unlock(
        passkey: String,
        source: VaultUnlockSource,
    ): VaultUnlockResult {
        val access = onVaultAccess()
        if (source != VaultUnlockSource.MANUAL_PASSWORD && access.requiresManualVerification) {
            return VaultUnlockResult.ManualVerificationRequired
        }
        if (passkey.isBlank()) return VaultUnlockResult.Cancelled

        unlockInProgress = true
        try {
            twoFacLib.unlock(passkey)
            twoFacLib.getAllAccounts()
        } catch (cancellation: CancellationException) {
            twoFacLib.lock()
            updateLockedState(VaultAccessTrigger.VAULT_ACCESS, null)
            throw cancellation
        } catch (failure: Throwable) {
            twoFacLib.lock()
            updateLockedState(VaultAccessTrigger.VAULT_ACCESS, null)
            if (failure is Error) throw failure
            return VaultUnlockResult.Failed(failure.message ?: "Failed to unlock vault")
        } finally {
            unlockInProgress = false
        }

        val policy = policyProvider.load()
        policyProvider.save(
            evaluator.recordSuccessfulUnlock(policy, source)
        )
        policyProvider.flush()
        val state = evaluateState(
            trigger = VaultAccessTrigger.VAULT_ACCESS,
            emitLockEvent = true,
        )
        _state.value = state
        if (state.isAccessAllowed) {
            _events.tryEmit(VaultUnlockEvent.Unlocked(source))
            return VaultUnlockResult.Succeeded(source)
        }

        twoFacLib.lock()
        return VaultUnlockResult.ManualVerificationRequired
    }

    fun lock() {
        twoFacLib.lock()
        updateLockedState(VaultAccessTrigger.VAULT_ACCESS, null)
    }

    private fun evaluateState(
        trigger: VaultAccessTrigger,
        emitLockEvent: Boolean,
    ): VaultUnlockGateState {
        if (!policyProvider.isReady) {
            twoFacLib.lock()
            return VaultUnlockGateState(
                decision = VaultAccessDecision.LOCKED,
                reason = null,
                deadlineAtEpochSeconds = null,
                trigger = trigger,
            )
        }
        if (unlockInProgress) {
            return VaultUnlockGateState(
                decision = VaultAccessDecision.LOCKED,
                reason = _state.value.reason,
                deadlineAtEpochSeconds = _state.value.deadlineAtEpochSeconds,
                trigger = trigger,
            )
        }
        val evaluation = evaluator.evaluate(policyProvider.load())
        policyProvider.save(evaluation.updatedPolicy)
        val decision = if (evaluation.requiresManualVerification) {
            twoFacLib.lock()
            VaultAccessDecision.MANUAL_VERIFICATION_REQUIRED
        } else if (twoFacLib.isUnlocked()) {
            VaultAccessDecision.ALLOWED
        } else {
            VaultAccessDecision.LOCKED
        }
        val state = evaluation.toState(decision, trigger)
        if (emitLockEvent && state.isLocked) {
            _events.tryEmit(VaultUnlockEvent.Locked(state.reason, trigger))
        }
        return state
    }

    private fun updateLockedState(
        trigger: VaultAccessTrigger,
        reason: PasswordReauthenticationReason?,
    ) {
        val current = _state.value
        _state.value = VaultUnlockGateState(
            decision = VaultAccessDecision.LOCKED,
            reason = reason ?: current.reason,
            deadlineAtEpochSeconds = current.deadlineAtEpochSeconds,
            trigger = trigger,
        )
        _events.tryEmit(VaultUnlockEvent.Locked(_state.value.reason, trigger))
    }

    private fun PasswordReauthenticationEvaluation.toState(
        decision: VaultAccessDecision,
        trigger: VaultAccessTrigger,
    ) = VaultUnlockGateState(
        decision = decision,
        reason = reason,
        deadlineAtEpochSeconds = deadlineAtEpochSeconds,
        trigger = trigger,
    )
}
