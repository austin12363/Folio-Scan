package com.folioscan.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.folioscan.data.models.ModelCatalog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.enginePrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "folioscan_engine_prefs",
)

enum class DarkThemeMode(val storageValue: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark"),
    ;

    companion object {
        fun fromStorageValue(value: String?): DarkThemeMode =
            entries.firstOrNull { it.storageValue == value } ?: SYSTEM
    }
}

/**
 * Snapshot of persisted on-device engine, parsing, and appearance preferences.
 */
data class EnginePreferencesState(
    val activeModelId: String = DEFAULT_MODEL_ID,
    val vulkanEnabled: Boolean = true,
    val isolatedProcess: Boolean = true,
    val maxCropResolution: Int = DEFAULT_MAX_CROP_RESOLUTION,
    val softGrayscaleDefault: Boolean = true,
    val darkThemeMode: DarkThemeMode = DarkThemeMode.SYSTEM,
    val githubToken: String = "",
    val setupCompleted: Boolean = false,
    val recognizeCharts: Boolean = true,
    val recognizeSeals: Boolean = true,
    val autoMergeMultiPage: Boolean = true,
    /** `0` = Auto (`availableProcessors().coerceIn(2, 6)`), else explicit thread count (`2`, `4`, `6`). */
    val cpuThreads: Int = 0,
) {
    companion object {
        const val DEFAULT_MODEL_ID = ModelCatalog.MODEL_ID_PADDLE_VL_1_8
        const val DEFAULT_MAX_CROP_RESOLUTION = 1600
        const val HIGH_MAX_CROP_RESOLUTION = 2048

        fun normalizeCropResolution(value: Int): Int =
            if (value >= HIGH_MAX_CROP_RESOLUTION) HIGH_MAX_CROP_RESOLUTION else DEFAULT_MAX_CROP_RESOLUTION

        fun normalizeCpuThreads(value: Int): Int = when {
            value <= 0 -> 0
            else -> value.coerceIn(1, 8)
        }
    }
}

/**
 * DataStore-backed preferences manager for PaddleOCR-VL-1.8 parsing defaults and theme controls.
 */
class EnginePreferences(private val context: Context) {

    private object Keys {
        val ACTIVE_MODEL_ID = stringPreferencesKey("active_model_id")
        val VULKAN_ENABLED = booleanPreferencesKey("vulkan_enabled")
        val ISOLATED_PROCESS = booleanPreferencesKey("isolated_process")
        val MAX_CROP_RESOLUTION = intPreferencesKey("max_crop_resolution")
        val SOFT_GRAYSCALE_DEFAULT = booleanPreferencesKey("soft_grayscale_default")
        val DARK_THEME_MODE = stringPreferencesKey("dark_theme_mode")
        val GITHUB_TOKEN = stringPreferencesKey("github_token")
        val SETUP_COMPLETED = booleanPreferencesKey("setup_completed")
        val RECOGNIZE_CHARTS = booleanPreferencesKey("recognize_charts")
        val RECOGNIZE_SEALS = booleanPreferencesKey("recognize_seals")
        val AUTO_MERGE_MULTI_PAGE = booleanPreferencesKey("auto_merge_multi_page")
        val CPU_THREADS = intPreferencesKey("cpu_threads")
    }

    val preferences: Flow<EnginePreferencesState> = context.enginePrefsDataStore.data
        .catch { error ->
            if (error is IOException) {
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs ->
            EnginePreferencesState(
                activeModelId = ModelCatalog.MODEL_ID_PADDLE_VL_1_8,
                vulkanEnabled = prefs[Keys.VULKAN_ENABLED] ?: true,
                isolatedProcess = prefs[Keys.ISOLATED_PROCESS] ?: true,
                maxCropResolution = EnginePreferencesState.normalizeCropResolution(
                    prefs[Keys.MAX_CROP_RESOLUTION] ?: EnginePreferencesState.DEFAULT_MAX_CROP_RESOLUTION,
                ),
                softGrayscaleDefault = prefs[Keys.SOFT_GRAYSCALE_DEFAULT] ?: true,
                darkThemeMode = DarkThemeMode.fromStorageValue(prefs[Keys.DARK_THEME_MODE]),
                githubToken = prefs[Keys.GITHUB_TOKEN] ?: "",
                setupCompleted = prefs[Keys.SETUP_COMPLETED] ?: false,
                recognizeCharts = prefs[Keys.RECOGNIZE_CHARTS] ?: true,
                recognizeSeals = prefs[Keys.RECOGNIZE_SEALS] ?: true,
                autoMergeMultiPage = prefs[Keys.AUTO_MERGE_MULTI_PAGE] ?: true,
                cpuThreads = EnginePreferencesState.normalizeCpuThreads(prefs[Keys.CPU_THREADS] ?: 0),
            )
        }

    suspend fun setActiveModelId(modelId: String) {
        context.enginePrefsDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_MODEL_ID] = ModelCatalog.MODEL_ID_PADDLE_VL_1_8
        }
    }

    suspend fun setVulkanEnabled(enabled: Boolean) {
        context.enginePrefsDataStore.edit { prefs ->
            prefs[Keys.VULKAN_ENABLED] = enabled
        }
    }

    suspend fun setIsolatedProcess(enabled: Boolean) {
        context.enginePrefsDataStore.edit { prefs ->
            prefs[Keys.ISOLATED_PROCESS] = enabled
        }
    }

    suspend fun setMaxCropResolution(maxDimensionPx: Int) {
        val normalized = EnginePreferencesState.normalizeCropResolution(maxDimensionPx)
        context.enginePrefsDataStore.edit { prefs ->
            prefs[Keys.MAX_CROP_RESOLUTION] = normalized
        }
    }

    suspend fun setSoftGrayscaleDefault(enabled: Boolean) {
        context.enginePrefsDataStore.edit { prefs ->
            prefs[Keys.SOFT_GRAYSCALE_DEFAULT] = enabled
        }
    }

    suspend fun setDarkThemeMode(mode: DarkThemeMode) {
        context.enginePrefsDataStore.edit { prefs ->
            prefs[Keys.DARK_THEME_MODE] = mode.storageValue
        }
    }

    suspend fun setGithubToken(token: String) {
        context.enginePrefsDataStore.edit { prefs ->
            prefs[Keys.GITHUB_TOKEN] = token.trim()
        }
    }

    suspend fun setSetupCompleted(completed: Boolean) {
        context.enginePrefsDataStore.edit { prefs ->
            prefs[Keys.SETUP_COMPLETED] = completed
        }
    }

    suspend fun setRecognizeCharts(enabled: Boolean) {
        context.enginePrefsDataStore.edit { prefs ->
            prefs[Keys.RECOGNIZE_CHARTS] = enabled
        }
    }

    suspend fun setRecognizeSeals(enabled: Boolean) {
        context.enginePrefsDataStore.edit { prefs ->
            prefs[Keys.RECOGNIZE_SEALS] = enabled
        }
    }

    suspend fun setAutoMergeMultiPage(enabled: Boolean) {
        context.enginePrefsDataStore.edit { prefs ->
            prefs[Keys.AUTO_MERGE_MULTI_PAGE] = enabled
        }
    }

    suspend fun setCpuThreads(threads: Int) {
        context.enginePrefsDataStore.edit { prefs ->
            prefs[Keys.CPU_THREADS] = EnginePreferencesState.normalizeCpuThreads(threads)
        }
    }

    suspend fun resetDefaults() {
        context.enginePrefsDataStore.edit { prefs ->
            prefs.clear()
        }
    }
}
