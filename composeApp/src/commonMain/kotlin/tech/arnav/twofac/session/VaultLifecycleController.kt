package tech.arnav.twofac.session

class VaultLifecycleController(
    private val coordinator: VaultUnlockCoordinator,
) {
    suspend fun onApplicationStart(): VaultUnlockGateState = coordinator.initialize()

    fun onApplicationForeground(): VaultUnlockGateState =
        coordinator.onApplicationForeground()

    fun onPageHidden(): VaultUnlockGateState =
        coordinator.onApplicationForeground()

    fun onVaultReopened(): VaultUnlockGateState =
        coordinator.onVaultReEntry()
}
