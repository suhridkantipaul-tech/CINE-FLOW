package com.example.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.cineFlowDataStore: DataStore<Preferences> by preferencesDataStore(name = "cineflow_prefs")

data class CustomLutMetadata(
    val id: String,
    val name: String,
    val filePath: String,
    val category: String = "Imported",
    val description: String = "Imported 3D .cube LUT"
)

data class PersistedAppPreferences(
    val performanceProfile: PerformanceProfile = PerformanceProfile.BALANCED,
    val favoriteLutIds: Set<String> = setOf("cinematic_teal_orange", "kodak_film", "natural_skin"),
    val activeLutId: String? = null,
    val activeLutIntensity: Float = 0.85f,
    val savedColorPresets: List<SavedColorPreset> = emptyList(),
    val customLuts: List<CustomLutMetadata> = emptyList(),
    val monitoring: MonitoringSettings = MonitoringSettings(),
    val preferredCodec: VideoCodec = VideoCodec.H264,
    val preferredResolution: VideoResolution = VideoResolution.FHD_1080P,
    val preferredFps: Int = 30,
    val logModeEnabled: Boolean = false,
    val logMonitoringRec709Enabled: Boolean = true,
    val audioRecordingEnabled: Boolean = true
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val PERF_PROFILE = stringPreferencesKey("perf_profile")
        val FAVORITE_LUTS = stringSetPreferencesKey("favorite_luts")
        val ACTIVE_LUT_ID = stringPreferencesKey("active_lut_id")
        val ACTIVE_LUT_INTENSITY = floatPreferencesKey("active_lut_intensity")
        val COLOR_PRESETS_JSON = stringPreferencesKey("color_presets_json")
        val CUSTOM_LUTS_JSON = stringPreferencesKey("custom_luts_json")
        val PREFERRED_CODEC = stringPreferencesKey("preferred_codec")
        val PREFERRED_RES = stringPreferencesKey("preferred_res")
        val PREFERRED_FPS = intPreferencesKey("preferred_fps")

        val MON_HISTOGRAM = booleanPreferencesKey("mon_histogram")
        val MON_PEAKING = booleanPreferencesKey("mon_peaking")
        val MON_EXPOSURE = booleanPreferencesKey("mon_exposure")
        val MON_GRID = booleanPreferencesKey("mon_grid")
        val MON_CENTER = booleanPreferencesKey("mon_center")
        val MON_LEVEL = booleanPreferencesKey("mon_level")
        val MON_SAFE_AREA = booleanPreferencesKey("mon_safe_area")
        val MON_AUDIO = booleanPreferencesKey("mon_audio")
        val MON_FPS = booleanPreferencesKey("mon_fps")
        val LOG_MODE_ENABLED = booleanPreferencesKey("log_mode_enabled")
        val LOG_MONITOR_REC709 = booleanPreferencesKey("log_monitor_rec709")
        val AUDIO_RECORDING_ENABLED = booleanPreferencesKey("audio_recording_enabled")
    }

    val preferencesFlow: Flow<PersistedAppPreferences> = context.cineFlowDataStore.data.map { prefs ->
        PersistedAppPreferences(
            performanceProfile = prefs[Keys.PERF_PROFILE]?.let { name ->
                PerformanceProfile.entries.firstOrNull { it.name == name }
            } ?: PerformanceProfile.BALANCED,
            favoriteLutIds = prefs[Keys.FAVORITE_LUTS] ?: setOf("cinematic_teal_orange", "kodak_film", "natural_skin"),
            activeLutId = prefs[Keys.ACTIVE_LUT_ID]?.takeIf { it.isNotBlank() },
            activeLutIntensity = prefs[Keys.ACTIVE_LUT_INTENSITY] ?: 0.85f,
            savedColorPresets = decodeColorPresets(prefs[Keys.COLOR_PRESETS_JSON]),
            customLuts = decodeCustomLuts(prefs[Keys.CUSTOM_LUTS_JSON]),
            monitoring = MonitoringSettings(
                showHistogram = prefs[Keys.MON_HISTOGRAM] ?: true,
                showFocusPeaking = prefs[Keys.MON_PEAKING] ?: false,
                showExposureMeter = prefs[Keys.MON_EXPOSURE] ?: true,
                showGridLines = prefs[Keys.MON_GRID] ?: true,
                showCenterMarker = prefs[Keys.MON_CENTER] ?: true,
                showLevelIndicator = prefs[Keys.MON_LEVEL] ?: true,
                showSafeArea = prefs[Keys.MON_SAFE_AREA] ?: false,
                showAudioMeter = prefs[Keys.MON_AUDIO] ?: true,
                showFpsCounter = prefs[Keys.MON_FPS] ?: true
            ),
            preferredCodec = prefs[Keys.PREFERRED_CODEC]?.let { name ->
                VideoCodec.entries.firstOrNull { it.name == name }
            } ?: VideoCodec.H264,
            preferredResolution = prefs[Keys.PREFERRED_RES]?.let { name ->
                VideoResolution.entries.firstOrNull { it.name == name }
            } ?: VideoResolution.FHD_1080P,
            preferredFps = prefs[Keys.PREFERRED_FPS] ?: 30,
            logModeEnabled = prefs[Keys.LOG_MODE_ENABLED] ?: false,
            logMonitoringRec709Enabled = prefs[Keys.LOG_MONITOR_REC709] ?: true,
            audioRecordingEnabled = prefs[Keys.AUDIO_RECORDING_ENABLED] ?: true
        )
    }

    suspend fun setPerformanceProfile(profile: PerformanceProfile) {
        context.cineFlowDataStore.edit { it[Keys.PERF_PROFILE] = profile.name }
    }

    suspend fun setActiveLut(lutId: String?, intensity: Float) {
        context.cineFlowDataStore.edit {
            it[Keys.ACTIVE_LUT_ID] = lutId ?: ""
            it[Keys.ACTIVE_LUT_INTENSITY] = intensity
        }
    }

    suspend fun toggleFavoriteLut(lutId: String) {
        context.cineFlowDataStore.edit { prefs ->
            val current = prefs[Keys.FAVORITE_LUTS]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(lutId)) current.remove(lutId)
            prefs[Keys.FAVORITE_LUTS] = current
        }
    }

    suspend fun saveColorPreset(preset: SavedColorPreset) {
        context.cineFlowDataStore.edit { prefs ->
            val list = decodeColorPresets(prefs[Keys.COLOR_PRESETS_JSON]).toMutableList()
            list.removeAll { it.id == preset.id }
            list.add(0, preset)
            prefs[Keys.COLOR_PRESETS_JSON] = encodeColorPresets(list)
        }
    }

    suspend fun deleteColorPreset(presetId: String) {
        context.cineFlowDataStore.edit { prefs ->
            val list = decodeColorPresets(prefs[Keys.COLOR_PRESETS_JSON]).filterNot { it.id == presetId }
            prefs[Keys.COLOR_PRESETS_JSON] = encodeColorPresets(list)
        }
    }

    suspend fun addCustomLut(lut: CustomLutMetadata) {
        context.cineFlowDataStore.edit { prefs ->
            val list = decodeCustomLuts(prefs[Keys.CUSTOM_LUTS_JSON]).toMutableList()
            list.removeAll { it.id == lut.id }
            list.add(0, lut)
            prefs[Keys.CUSTOM_LUTS_JSON] = encodeCustomLuts(list)
        }
    }

    suspend fun removeCustomLut(lutId: String) {
        context.cineFlowDataStore.edit { prefs ->
            val list = decodeCustomLuts(prefs[Keys.CUSTOM_LUTS_JSON]).filterNot { it.id == lutId }
            prefs[Keys.CUSTOM_LUTS_JSON] = encodeCustomLuts(list)
        }
    }

    suspend fun updateMonitoring(monitoring: MonitoringSettings) {
        context.cineFlowDataStore.edit { prefs ->
            prefs[Keys.MON_HISTOGRAM] = monitoring.showHistogram
            prefs[Keys.MON_PEAKING] = monitoring.showFocusPeaking
            prefs[Keys.MON_EXPOSURE] = monitoring.showExposureMeter
            prefs[Keys.MON_GRID] = monitoring.showGridLines
            prefs[Keys.MON_CENTER] = monitoring.showCenterMarker
            prefs[Keys.MON_LEVEL] = monitoring.showLevelIndicator
            prefs[Keys.MON_SAFE_AREA] = monitoring.showSafeArea
            prefs[Keys.MON_AUDIO] = monitoring.showAudioMeter
            prefs[Keys.MON_FPS] = monitoring.showFpsCounter
        }
    }

    suspend fun setVideoFormat(resolution: VideoResolution, fps: Int, codec: VideoCodec) {
        context.cineFlowDataStore.edit { prefs ->
            prefs[Keys.PREFERRED_RES] = resolution.name
            prefs[Keys.PREFERRED_FPS] = fps
            prefs[Keys.PREFERRED_CODEC] = codec.name
        }
    }

    suspend fun setLogSettings(logEnabled: Boolean, rec709MonitorEnabled: Boolean) {
        context.cineFlowDataStore.edit { prefs ->
            prefs[Keys.LOG_MODE_ENABLED] = logEnabled
            prefs[Keys.LOG_MONITOR_REC709] = rec709MonitorEnabled
        }
    }

    suspend fun setAudioRecordingEnabled(enabled: Boolean) {
        context.cineFlowDataStore.edit { prefs ->
            prefs[Keys.AUDIO_RECORDING_ENABLED] = enabled
        }
    }

    private fun encodeColorPresets(presets: List<SavedColorPreset>): String {
        val arr = JSONArray()
        presets.forEach { p ->
            val g = p.grading
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("exposure", g.exposure.toDouble())
                put("contrast", g.contrast.toDouble())
                put("saturation", g.saturation.toDouble())
                put("temperature", g.temperature.toDouble())
                put("tint", g.tint.toDouble())
                put("highlights", g.highlights.toDouble())
                put("shadows", g.shadows.toDouble())
                put("whites", g.whites.toDouble())
                put("blacks", g.blacks.toDouble())
                put("vibrance", g.vibrance.toDouble())
                put("sharpness", g.sharpness.toDouble())
                put("fade", g.fade.toDouble())
                put("vignette", g.vignette.toDouble())
            })
        }
        return arr.toString()
    }

    private fun decodeColorPresets(json: String?): List<SavedColorPreset> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        SavedColorPreset(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            grading = ColorGradingSettings(
                                exposure = o.optDouble("exposure", 0.0).toFloat(),
                                contrast = o.optDouble("contrast", 0.0).toFloat(),
                                saturation = o.optDouble("saturation", 0.0).toFloat(),
                                temperature = o.optDouble("temperature", 0.0).toFloat(),
                                tint = o.optDouble("tint", 0.0).toFloat(),
                                highlights = o.optDouble("highlights", 0.0).toFloat(),
                                shadows = o.optDouble("shadows", 0.0).toFloat(),
                                whites = o.optDouble("whites", 0.0).toFloat(),
                                blacks = o.optDouble("blacks", 0.0).toFloat(),
                                vibrance = o.optDouble("vibrance", 0.0).toFloat(),
                                sharpness = o.optDouble("sharpness", 0.15).toFloat(),
                                fade = o.optDouble("fade", 0.0).toFloat(),
                                vignette = o.optDouble("vignette", 0.0).toFloat()
                            )
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encodeCustomLuts(luts: List<CustomLutMetadata>): String {
        val arr = JSONArray()
        luts.forEach { lut ->
            arr.put(JSONObject().apply {
                put("id", lut.id)
                put("name", lut.name)
                put("filePath", lut.filePath)
                put("category", lut.category)
                put("description", lut.description)
            })
        }
        return arr.toString()
    }

    private fun decodeCustomLuts(json: String?): List<CustomLutMetadata> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        CustomLutMetadata(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            filePath = o.getString("filePath"),
                            category = o.optString("category", "Imported"),
                            description = o.optString("description", "Imported 3D .cube LUT")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
