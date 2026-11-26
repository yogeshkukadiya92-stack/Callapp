package com.callflow.app.core.performance

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Debug
import android.os.Process
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class LiteModeSetting {
    AUTO,
    ALWAYS_ON,
    ALWAYS_OFF,
}

data class MemorySnapshot(
    val appUsedRamMb: Int,
    val appHeapLimitMb: Int,
    val deviceAvailableRamMb: Long,
    val deviceTotalRamMb: Long,
    val isLowRamDevice: Boolean,
    val isLiteActive: Boolean,
    val activeSetting: LiteModeSetting,
)

@Singleton
class PerformanceManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs: SharedPreferences = context.getSharedPreferences("callflow_performance_v1", Context.MODE_PRIVATE)
    private val activityManager: ActivityManager? = runCatching { context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager }.getOrNull()

    private fun computeIsDeviceLowRam(): Boolean = runCatching {
        val am = activityManager ?: return@runCatching false
        val memoryInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memoryInfo)
        val totalMb = memoryInfo.totalMem / (1024 * 1024)
        am.isLowRamDevice || totalMb <= 3500 || am.memoryClass <= 192
    }.getOrDefault(false)

    val isDeviceLowRam: Boolean by lazy {
        computeIsDeviceLowRam()
    }

    private val _isLiteMode = MutableStateFlow(resolveInitialLiteMode())
    val isLiteMode: StateFlow<Boolean> = _isLiteMode.asStateFlow()

    private val _memorySnapshot = MutableStateFlow(readSnapshot())
    val memorySnapshot: StateFlow<MemorySnapshot> = _memorySnapshot.asStateFlow()

    private fun resolveInitialLiteMode(): Boolean {
        val settingName = prefs.getString(KEY_LITE_SETTING, LiteModeSetting.AUTO.name) ?: LiteModeSetting.AUTO.name
        val setting = runCatching { LiteModeSetting.valueOf(settingName) }.getOrDefault(LiteModeSetting.AUTO)
        return when (setting) {
            LiteModeSetting.ALWAYS_ON -> true
            LiteModeSetting.ALWAYS_OFF -> false
            LiteModeSetting.AUTO -> computeIsDeviceLowRam()
        }
    }

    fun getSetting(): LiteModeSetting {
        val settingName = prefs.getString(KEY_LITE_SETTING, LiteModeSetting.AUTO.name) ?: LiteModeSetting.AUTO.name
        return runCatching { LiteModeSetting.valueOf(settingName) }.getOrDefault(LiteModeSetting.AUTO)
    }

    fun setSetting(setting: LiteModeSetting) {
        prefs.edit().putString(KEY_LITE_SETTING, setting.name).apply()
        val newLiteMode = when (setting) {
            LiteModeSetting.ALWAYS_ON -> true
            LiteModeSetting.ALWAYS_OFF -> false
            LiteModeSetting.AUTO -> isDeviceLowRam
        }
        _isLiteMode.value = newLiteMode
        refreshSnapshot()
    }

    fun refreshSnapshot() {
        _memorySnapshot.value = readSnapshot()
    }

    fun readSnapshot(): MemorySnapshot {
        return runCatching {
            val am = activityManager
            val memoryInfo = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(memoryInfo)
            val heapLimitMb = am?.memoryClass ?: 256
            val runtime = Runtime.getRuntime()
            val usedHeapMb = ((runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)).toInt()

            MemorySnapshot(
                appUsedRamMb = maxOf(usedHeapMb, 1),
                appHeapLimitMb = heapLimitMb,
                deviceAvailableRamMb = memoryInfo.availMem / (1024 * 1024),
                deviceTotalRamMb = memoryInfo.totalMem / (1024 * 1024),
                isLowRamDevice = isDeviceLowRam,
                isLiteActive = _isLiteMode.value,
                activeSetting = getSetting(),
            )
        }.getOrDefault(
            MemorySnapshot(
                appUsedRamMb = 32,
                appHeapLimitMb = 256,
                deviceAvailableRamMb = 2048,
                deviceTotalRamMb = 4096,
                isLowRamDevice = false,
                isLiteActive = false,
                activeSetting = LiteModeSetting.AUTO,
            )
        )
    }

    fun cleanMemoryNow(): MemorySnapshot {
        // Explicit hint to release unused memory
        System.gc()
        System.runFinalization()
        val snapshot = readSnapshot()
        _memorySnapshot.value = snapshot
        return snapshot
    }

    fun onTrimMemory(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        ) {
            cleanMemoryNow()
        }
    }

    companion object {
        private const val KEY_LITE_SETTING = "lite_mode_setting"
    }
}
