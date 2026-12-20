package com.folioscan.data.models

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Snapshot of physical RAM headroom and Vulkan 1.3 GPU capability for on-device PaddleOCR sizing.
 */
data class DeviceMemorySnapshot(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val lowMemory: Boolean,
    val ramTierGb: Int,
    val supportsVulkan: Boolean,
    val supportsVulkan13: Boolean,
    val recommendedModelId: String,
) {
    /**
     * Returns true when running [spec] risks aggressive LMK pressure on this device.
     */
    fun isCautionFor(spec: ModelSpec): Boolean {
        val totalRamGb = (totalRamMb + 512L) / 1024L
        return lowMemory ||
            totalRamGb < spec.recommendedMinRamGb ||
            availableRamMb < spec.ramRequiredMb
    }

    /**
     * Human-readable guidance string for the Models screen banner.
     */
    fun cautionMessageFor(spec: ModelSpec): String? {
        if (!isCautionFor(spec)) return null
        val availableGb = availableRamMb / 1024.0
        val availText = "%.1f".format(availableGb)
        val fallbackToken = ModelCatalog.findById(recommendedModelId)?.token ?: "PP-STRUCT-V3"
        return "${spec.token} needs ~${spec.ramLabel} peak RAM ($availText GB free on ~${ramTierGb} GB device). " +
            "Consider $fallbackToken or keeping Isolated :ocr enabled."
    }
}

/**
 * Inspects [ActivityManager] RAM telemetry and [PackageManager] Vulkan 1.3 feature flags.
 */
class DeviceMemoryMonitor(private val context: Context) {

    fun snapshot(): DeviceMemorySnapshot {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memoryInfo)

        val totalMb = (memoryInfo.totalMem / BYTES_PER_MB).coerceAtLeast(0L)
        val availMb = (memoryInfo.availMem / BYTES_PER_MB).coerceAtLeast(0L)
        val tierGb = classifyRamTierGb(totalMb)

        val pm = context.packageManager
        val hasVulkanLevel = pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)
        val hasVulkan13 = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, VULKAN_1_3_VERSION)
        } else {
            false
        }

        val recommendedId = when {
            tierGb >= 8 && !memoryInfo.lowMemory -> ModelCatalog.MODEL_ID_PADDLE_VL
            tierGb >= 4 -> ModelCatalog.MODEL_ID_PP_STRUCTURE_V3
            else -> ModelCatalog.MODEL_ID_PP_OCR_V5
        }

        return DeviceMemorySnapshot(
            totalRamMb = totalMb,
            availableRamMb = availMb,
            lowMemory = memoryInfo.lowMemory,
            ramTierGb = tierGb,
            supportsVulkan = hasVulkanLevel || hasVulkan13,
            supportsVulkan13 = hasVulkan13,
            recommendedModelId = recommendedId,
        )
    }

    private fun classifyRamTierGb(totalRamMb: Long): Int = when {
        totalRamMb >= 14_000L -> 16
        totalRamMb >= 10_500L -> 12
        totalRamMb >= 7_000L -> 8
        totalRamMb >= 5_000L -> 6
        totalRamMb >= 3_200L -> 4
        else -> ((totalRamMb + 512L) / 1024L).toInt().coerceAtLeast(1)
    }

    companion object {
        private const val BYTES_PER_MB = 1024L * 1024L

        /** Vulkan API version encoding for 1.3.0: `(1 << 22) | (3 << 12) | 0`. */
        const val VULKAN_1_3_VERSION: Int = (1 shl 22) or (3 shl 12)
    }
}
