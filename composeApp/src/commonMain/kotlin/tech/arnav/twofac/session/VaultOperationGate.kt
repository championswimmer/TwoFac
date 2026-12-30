package tech.arnav.twofac.session

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Serializes read-modify-write vault operations across Desktop UI and IPC callers. */
class VaultOperationGate {
    private val mutex = Mutex()

    suspend fun <T> transact(operation: suspend () -> T): T = mutex.withLock {
        operation()
    }
}

/** In-process notifications used by Desktop Hub to reflect UI mutations. */
class VaultEventBus {
    private val _accountsChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 16)
    val accountsChanged: SharedFlow<Unit> = _accountsChanged.asSharedFlow()

    fun notifyAccountsChanged() {
        _accountsChanged.tryEmit(Unit)
    }
}
