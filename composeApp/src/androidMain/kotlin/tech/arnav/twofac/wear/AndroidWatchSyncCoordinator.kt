package tech.arnav.twofac.wear

import android.content.Context
import android.util.Log
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.CapabilityInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import tech.arnav.twofac.companion.CompanionSyncCoordinator
import tech.arnav.twofac.companion.buildCompanionSyncSnapshot
import tech.arnav.twofac.companion.loadCompanionSyncSourceAccounts
import tech.arnav.twofac.lib.TwoFacLib
import tech.arnav.twofac.lib.watchsync.WatchSyncContract
import tech.arnav.twofac.session.VaultUnlockCoordinator
import java.util.concurrent.TimeUnit
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

class AndroidWatchSyncCoordinator(
    private val appContext: Context,
    private val twoFacLib: TwoFacLib,
    private val dataLayerClient: WearSyncDataLayerClient,
    private val vaultUnlockCoordinator: VaultUnlockCoordinator = VaultUnlockCoordinator(twoFacLib),
) : CompanionSyncCoordinator {

    override val companionDisplayName: String = "Wear OS Watch"

    private val _companionActiveFlow = MutableStateFlow(false)
    override val companionActiveFlow: StateFlow<Boolean> = _companionActiveFlow

    private val capabilityListener =
        CapabilityClient.OnCapabilityChangedListener { capabilityInfo: CapabilityInfo ->
            val hasCompanion = capabilityInfo.nodes.isNotEmpty()
            _companionActiveFlow.value = hasCompanion
        }

    init {
        try {
            if (dataLayerClient.isAvailable) {
                dataLayerClient.capabilityClient.addListener(
                    capabilityListener,
                    WatchSyncContract.WATCH_CAPABILITY,
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register capability listener", e)
        }
    }

    override suspend fun isCompanionActive(): Boolean {
        val active = runCatching { dataLayerClient.hasReachableWatchCompanion() }.getOrDefault(false)
        _companionActiveFlow.value = active
        return active
    }

    override suspend fun forceDiscoverCompanion(): Boolean {
        val active = runCatching { dataLayerClient.forceDiscoverWatchCompanion() }.getOrDefault(false)
        _companionActiveFlow.value = active
        return active
    }

    @OptIn(ExperimentalTime::class)
    override suspend fun syncNow(manual: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!vaultUnlockCoordinator.onVaultAccess().isAccessAllowed) {
            Log.w(TAG, "Sync aborted: vault reauthentication is required.")
            return@withContext false
        }
        if (!twoFacLib.isUnlocked()) {
            Log.w(TAG, "Sync aborted: library is locked. Unlock TwoFac before syncing to watch.")
            return@withContext false
        }
        if (!dataLayerClient.hasReachableWatchCompanion()) {
            Log.w(TAG, "Sync aborted: no reachable watch companion.")
            return@withContext false
        }
        val sourceAccounts = loadCompanionSyncSourceAccounts(twoFacLib) {
            Log.w(TAG, "Sync aborted: no accounts available to sync.")
        } ?: return@withContext false
        val snapshot = buildCompanionSyncSnapshot(
            sourceAccounts = sourceAccounts,
            generatedAtEpochSec = Clock.System.now().epochSeconds,
        )
        runCatching { dataLayerClient.publishSnapshot(snapshot, manual) }
            .onFailure { Log.w(TAG, "Sync failed while publishing snapshot.", it) }
            .getOrDefault(false)
    }

    override suspend fun onAccountsUnlocked() {
        updatePeriodicSyncSchedule()
        syncNow(manual = false)
    }

    override suspend fun onAccountsChanged() {
        updatePeriodicSyncSchedule()
        syncNow(manual = false)
    }

    private suspend fun updatePeriodicSyncSchedule() {
        val workManager = WorkManager.getInstance(appContext)
        val hasAccounts = vaultUnlockCoordinator.onVaultAccess().isAccessAllowed &&
            runCatching { twoFacLib.getAllAccounts().isNotEmpty() }.getOrDefault(false)
        if (!hasAccounts) {
            workManager.cancelUniqueWork(WATCH_SYNC_PERIODIC_WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<WatchSyncWorker>(
            WATCH_SYNC_PERIODIC_INTERVAL_MINUTES,
            TimeUnit.MINUTES,
        ).build()
        workManager.enqueueUniquePeriodicWork(
            WATCH_SYNC_PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }
}

const val WATCH_SYNC_PERIODIC_WORK_NAME = "twofac-watch-sync-periodic"
const val WATCH_SYNC_PERIODIC_INTERVAL_MINUTES = 30L
private const val TAG = "AndroidWatchSync"
