package com.downnet.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(
    name = "settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * App settings as one hot [StateFlow]. The first value is read synchronously
 * (a few ms, once per process) so the theme and download defaults are right
 * on the very first frame — no light-to-dark flash, no Quick-mode race when a
 * share arrives on a cold start.
 */
class SettingsRepository(context: Context) {

    private val store = context.applicationContext.settingsStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val defaultsSerializer = MapSerializer(String.serializer(), PlatformDefault.serializer())

    private val initial: AppSettings = runBlocking(Dispatchers.IO) {
        runCatching { decode(store.data.first()) }.getOrDefault(AppSettings())
    }

    val settings: StateFlow<AppSettings> = store.data
        .catch { emit(emptyPreferences()) }
        .map(::decode)
        .stateIn(scope, SharingStarted.Eagerly, initial)

    val current: AppSettings get() = settings.value

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        store.edit { prefs ->
            val next = transform(decode(prefs))
            encode(next, prefs)
        }
    }

    /** Fire-and-forget variant for click handlers. */
    fun launchUpdate(transform: (AppSettings) -> AppSettings) {
        scope.launch { update(transform) }
    }

    private fun decode(p: Preferences): AppSettings {
        val d = AppSettings()
        return AppSettings(
            themeMode = enumOr(p[K.themeMode], d.themeMode),
            dynamicColor = p[K.dynamicColor] ?: d.dynamicColor,
            pureBlack = p[K.pureBlack] ?: d.pureBlack,
            downloadMode = enumOr(p[K.downloadMode], d.downloadMode),
            videoQuality = enumOr(p[K.videoQuality], d.videoQuality),
            codecPreference = enumOr(p[K.codecPreference], d.codecPreference),
            audioFormat = enumOr(p[K.audioFormat], d.audioFormat),
            maxConcurrentDownloads = (p[K.maxConcurrent] ?: d.maxConcurrentDownloads)
                .coerceIn(AppSettings.MIN_CONCURRENT, AppSettings.MAX_CONCURRENT),
            connectionsPerDownload = (p[K.connections] ?: d.connectionsPerDownload)
                .coerceIn(AppSettings.MIN_CONNECTIONS, AppSettings.MAX_CONNECTIONS),
            wifiOnly = p[K.wifiOnly] ?: d.wifiOnly,
            embedMetadata = p[K.embedMetadata] ?: d.embedMetadata,
            platformDefaults = p[K.platformDefaults]
                ?.let { runCatching { json.decodeFromString(defaultsSerializer, it) }.getOrNull() }
                ?: d.platformDefaults,
            filenameTemplate = enumOr(p[K.filenameTemplate], d.filenameTemplate),
            organizeByPlatform = p[K.organizeByPlatform] ?: d.organizeByPlatform,
            customFolderUri = p[K.customFolderUri],
            notifyOnComplete = p[K.notifyOnComplete] ?: d.notifyOnComplete,
            clipboardSuggestions = p[K.clipboardSuggestions] ?: d.clipboardSuggestions,
            autoCheckUpdates = p[K.autoCheckUpdates] ?: d.autoCheckUpdates,
            ytdlpNightly = p[K.ytdlpNightly] ?: d.ytdlpNightly,
            onboardingDone = p[K.onboardingDone] ?: d.onboardingDone,
            lastOfferedClip = p[K.lastOfferedClip],
        )
    }

    private fun encode(s: AppSettings, p: MutablePreferences) {
        p[K.themeMode] = s.themeMode.name
        p[K.dynamicColor] = s.dynamicColor
        p[K.pureBlack] = s.pureBlack
        p[K.downloadMode] = s.downloadMode.name
        p[K.videoQuality] = s.videoQuality.name
        p[K.codecPreference] = s.codecPreference.name
        p[K.audioFormat] = s.audioFormat.name
        p[K.maxConcurrent] = s.maxConcurrentDownloads
        p[K.connections] = s.connectionsPerDownload
        p[K.wifiOnly] = s.wifiOnly
        p[K.embedMetadata] = s.embedMetadata
        p[K.platformDefaults] = json.encodeToString(defaultsSerializer, s.platformDefaults)
        p[K.filenameTemplate] = s.filenameTemplate.name
        p[K.organizeByPlatform] = s.organizeByPlatform
        setOrRemove(p, K.customFolderUri, s.customFolderUri)
        p[K.notifyOnComplete] = s.notifyOnComplete
        p[K.clipboardSuggestions] = s.clipboardSuggestions
        p[K.autoCheckUpdates] = s.autoCheckUpdates
        p[K.ytdlpNightly] = s.ytdlpNightly
        p[K.onboardingDone] = s.onboardingDone
        setOrRemove(p, K.lastOfferedClip, s.lastOfferedClip)
    }

    private fun setOrRemove(p: MutablePreferences, key: Preferences.Key<String>, value: String?) {
        if (value == null) p.remove(key) else p[key] = value
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: fallback

    private object K {
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val pureBlack = booleanPreferencesKey("pure_black")
        val downloadMode = stringPreferencesKey("download_mode")
        val videoQuality = stringPreferencesKey("video_quality")
        val codecPreference = stringPreferencesKey("codec_preference")
        val audioFormat = stringPreferencesKey("audio_format")
        val maxConcurrent = intPreferencesKey("max_concurrent")
        val connections = intPreferencesKey("connections")
        val wifiOnly = booleanPreferencesKey("wifi_only")
        val embedMetadata = booleanPreferencesKey("embed_metadata")
        val platformDefaults = stringPreferencesKey("platform_defaults")
        val filenameTemplate = stringPreferencesKey("filename_template")
        val organizeByPlatform = booleanPreferencesKey("organize_by_platform")
        val customFolderUri = stringPreferencesKey("custom_folder_uri")
        val notifyOnComplete = booleanPreferencesKey("notify_on_complete")
        val clipboardSuggestions = booleanPreferencesKey("clipboard_suggestions")
        val autoCheckUpdates = booleanPreferencesKey("auto_check_updates")
        val ytdlpNightly = booleanPreferencesKey("ytdlp_nightly")
        val onboardingDone = booleanPreferencesKey("onboarding_done")
        val lastOfferedClip = stringPreferencesKey("last_offered_clip")
    }
}
