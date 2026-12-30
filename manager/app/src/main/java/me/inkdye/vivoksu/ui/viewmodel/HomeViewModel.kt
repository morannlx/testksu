package me.inkdye.vivoksu.ui.viewmodel

import android.os.Build
import android.os.SystemClock
import android.system.Os
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.inkdye.vivoksu.BuildConfig
import me.inkdye.vivoksu.Natives
import me.inkdye.vivoksu.data.repository.SettingsRepository
import me.inkdye.vivoksu.data.repository.SettingsRepositoryImpl
import me.inkdye.vivoksu.getKernelVersion
import me.inkdye.vivoksu.ksuApp
import me.inkdye.vivoksu.ui.screen.home.HomeUiState
import me.inkdye.vivoksu.ui.screen.home.SystemInfo
import me.inkdye.vivoksu.ui.screen.home.getManagerVersion
import me.inkdye.vivoksu.ui.util.checkNewVersion
import me.inkdye.vivoksu.ui.util.getModuleCount
import me.inkdye.vivoksu.ui.util.getSELinuxStatusRaw
import me.inkdye.vivoksu.ui.util.module.LatestVersionInfo
import me.inkdye.vivoksu.ui.util.resolveDeviceName
import me.inkdye.vivoksu.ui.util.rootAvailable

class HomeViewModel(
    private val settingsRepo: SettingsRepository = SettingsRepositoryImpl()
) : ViewModel() {

    private companion object {
        const val UPDATE_CHECK_INTERVAL_MILLIS = 60 * 60 * 1_000L
        const val UPDATE_RETRY_INTERVAL_MILLIS = 5 * 60 * 1_000L
    }

    private val _uiState = MutableStateFlow(buildState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var updateCheckInProgress = false
    private var nextUpdateCheckAt = 0L

    fun refresh() {
        viewModelScope.launch {
            val baseState = withContext(Dispatchers.IO) { buildState() }
            _uiState.update { baseState.copy(latestVersionInfo = it.latestVersionInfo) }
            if (!baseState.checkUpdateEnabled || updateCheckInProgress ||
                SystemClock.elapsedRealtime() < nextUpdateCheckAt
            ) return@launch

            updateCheckInProgress = true
            try {
                val latestVersionInfo = checkNewVersion()
                val interval = if (latestVersionInfo.versionCode > 0) {
                    _uiState.update { it.copy(latestVersionInfo = latestVersionInfo) }
                    UPDATE_CHECK_INTERVAL_MILLIS
                } else {
                    UPDATE_RETRY_INTERVAL_MILLIS
                }
                nextUpdateCheckAt = SystemClock.elapsedRealtime() + interval
            } finally {
                updateCheckInProgress = false
            }
        }
    }

    private fun buildState(): HomeUiState {
        val kernelVersion = getKernelVersion()
        val isManager = try {
            Natives.isManager
        } catch (_: Throwable) {
            false
        }
        val ksuVersion = if (isManager) {
            try {
                Natives.version
            } catch (_: Throwable) {
                null
            }
        } else null
        val kernelUAPIVersion = if (isManager) {
            try {
                Natives.kernelUAPIVersion
            } catch (_: Throwable) {
                null
            }
        } else null
        val managerUAPIVersion = Natives.managerUAPIVersion
        val lkmMode = ksuVersion?.let {
            if (kernelVersion.isGKI()) {
                try {
                    Natives.isLkmMode
                } catch (_: Throwable) {
                    null
                }
            } else null
        }
        val isRootAvailable = try {
            rootAvailable()
        } catch (_: Throwable) {
            false
        }
        val managerVersion = getManagerVersion(ksuApp)

        return HomeUiState(
            kernelVersion = kernelVersion,
            ksuVersion = ksuVersion,
            lkmMode = lkmMode,
            isLkmBundled = lkmMode == true && Natives.isLkmBundled,
            isManager = isManager,
            isManagerPrBuild = BuildConfig.IS_PR_BUILD,
            isKernelPrBuild = try { Natives.isPrBuild } catch (_: Throwable) { false },
            requiresNewKernel = isManager && try { Natives.managerUAPIVersion > Natives.kernelUAPIVersion } catch (_: Throwable) { false },
            requiresNewManager = isManager && try { Natives.managerUAPIVersion < Natives.kernelUAPIVersion } catch (_: Throwable) { false },
            kernelUAPIVersion = kernelUAPIVersion,
            managerUAPIVersion = managerUAPIVersion,
            isRootAvailable = isRootAvailable,
            isSafeMode = try { Natives.isSafeMode } catch (_: Throwable) { false },
            isLateLoadMode = try { Natives.isLateLoadMode } catch (_: Throwable) { false },
            checkUpdateEnabled = settingsRepo.checkUpdate,
            latestVersionInfo = LatestVersionInfo(),
            currentManagerVersionCode = managerVersion.versionCode,
            systemInfo = SystemInfo(
                kernelVersion = Os.uname().release,
                managerVersion = "${managerVersion.versionName} (${managerVersion.versionCode}-${managerUAPIVersion})",
                deviceModel = resolveDeviceName(),
                fingerprint = Build.FINGERPRINT,
                selinuxStatus = getSELinuxStatusRaw(),
                seccompStatus = runCatching {
                    Os.prctl(21 /* PR_GET_SECCOMP */, 0, 0, 0, 0)
                }.getOrDefault(-1),
            ),
        )
    }
}
