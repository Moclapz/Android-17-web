package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.wasmdroidPrefs by preferencesDataStore(name = "wasmdroid_settings")

enum class StageMode { CLOUD, LOCAL }
enum class AppThemeMode { AUTO, DARK, LIGHT }

data class AppSettings(
    val lowRamEcoMode: Boolean = true,
    val targetCpus: Int = 4,
    val targetResolution: String = "1080p",
    val allowUdpRelay: Boolean = true,
    val keepScreenAwake: Boolean = true,
    val stageMode: StageMode = StageMode.CLOUD,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val relayPort: Int = 6001,
    val localServerPort: Int = 8497
) {
    val wispCreditWindow: Int get() = if (lowRamEcoMode) 64 else 128
    val wispBufferBytes: Int get() = if (lowRamEcoMode) 32768 else 65536
    val maxIoThreads: Int get() = if (lowRamEcoMode) 4 else 6
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val LOW_RAM_ECO = booleanPreferencesKey("low_ram_eco")
        val TARGET_CPUS = intPreferencesKey("target_cpus")
        val TARGET_RES = stringPreferencesKey("target_res")
        val ALLOW_UDP = booleanPreferencesKey("allow_udp")
        val KEEP_AWAKE = booleanPreferencesKey("keep_awake")
        val STAGE_MODE = stringPreferencesKey("stage_mode")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val RELAY_PORT = intPreferencesKey("relay_port")
        val LOCAL_PORT = intPreferencesKey("local_port")
    }

    val settingsFlow: Flow<AppSettings> = context.wasmdroidPrefs.data.map { prefs ->
        AppSettings(
            lowRamEcoMode = prefs[Keys.LOW_RAM_ECO] ?: true,
            targetCpus = prefs[Keys.TARGET_CPUS] ?: 4,
            targetResolution = prefs[Keys.TARGET_RES] ?: "1080p",
            allowUdpRelay = prefs[Keys.ALLOW_UDP] ?: true,
            keepScreenAwake = prefs[Keys.KEEP_AWAKE] ?: true,
            stageMode = runCatching { StageMode.valueOf(prefs[Keys.STAGE_MODE] ?: "CLOUD") }
                .getOrDefault(StageMode.CLOUD),
            themeMode = runCatching { AppThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: "DARK") }
                .getOrDefault(AppThemeMode.DARK),
            relayPort = prefs[Keys.RELAY_PORT] ?: 6001,
            localServerPort = prefs[Keys.LOCAL_PORT] ?: 8497
        )
    }

    suspend fun setLowRamEcoMode(enabled: Boolean) {
        context.wasmdroidPrefs.edit { it[Keys.LOW_RAM_ECO] = enabled }
    }

    suspend fun setTargetCpus(cpus: Int) {
        context.wasmdroidPrefs.edit { it[Keys.TARGET_CPUS] = cpus }
    }

    suspend fun setTargetResolution(res: String) {
        context.wasmdroidPrefs.edit { it[Keys.TARGET_RES] = res }
    }

    suspend fun setAllowUdpRelay(enabled: Boolean) {
        context.wasmdroidPrefs.edit { it[Keys.ALLOW_UDP] = enabled }
    }

    suspend fun setKeepScreenAwake(enabled: Boolean) {
        context.wasmdroidPrefs.edit { it[Keys.KEEP_AWAKE] = enabled }
    }

    suspend fun setStageMode(mode: StageMode) {
        context.wasmdroidPrefs.edit { it[Keys.STAGE_MODE] = mode.name }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.wasmdroidPrefs.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun applyHelioG81Preset() {
        context.wasmdroidPrefs.edit {
            it[Keys.LOW_RAM_ECO] = true
            it[Keys.TARGET_CPUS] = 4
            it[Keys.TARGET_RES] = "1080p"
            it[Keys.ALLOW_UDP] = true
            it[Keys.KEEP_AWAKE] = true
            it[Keys.RELAY_PORT] = 6001
            it[Keys.LOCAL_PORT] = 8497
        }
    }
}
