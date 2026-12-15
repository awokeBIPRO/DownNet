package com.downnet.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.downnet.app.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "downnet_settings")

data class UserSettings(
    val defaultQuality: Int = QUALITY_BEST,
    val autoDownloadMode: Boolean = false,
    val oneTapShareMode: Boolean = false,
    val dynamicColor: Boolean = true,
    val reduceBlur: Boolean = false,
    val useCookies: Boolean = false,
    val includePrereleases: Boolean = false,
    val githubOwner: String = BuildConfig.GITHUB_OWNER,
    val githubRepo: String = BuildConfig.GITHUB_REPO,
    val ignoredUpdateVersion: String = "",
    val lastUpdateCheckMs: Long = 0L,
    val ytDlpVersion: String = "Bundled"
) {
    val qualityLabel: String
        get() = when {
            defaultQuality <= QUALITY_BEST -> "Best"
            defaultQuality >= 2160 -> "4K"
            else -> "${defaultQuality}p"
        }

    companion object {
        const val QUALITY_BEST = 0
    }
}

class SettingsStore(private val context: Context) {
    private object Keys {
        val DEFAULT_QUALITY = intPreferencesKey("default_quality")
        val AUTO_DOWNLOAD_MODE = booleanPreferencesKey("auto_download_mode")
        val ONE_TAP_SHARE = booleanPreferencesKey("one_tap_share")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val REDUCE_BLUR = booleanPreferencesKey("reduce_blur")
        val USE_COOKIES = booleanPreferencesKey("use_cookies")
        val INCLUDE_PRERELEASES = booleanPreferencesKey("include_prereleases")
        val GITHUB_OWNER = stringPreferencesKey("github_owner")
        val GITHUB_REPO = stringPreferencesKey("github_repo")
        val IGNORED_VERSION = stringPreferencesKey("ignored_update_version")
        val LAST_UPDATE_CHECK = longPreferencesKey("last_update_check_ms")
        val YTDLP_VERSION = stringPreferencesKey("ytdlp_version")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            defaultQuality = prefs[Keys.DEFAULT_QUALITY] ?: UserSettings.QUALITY_BEST,
            autoDownloadMode = prefs[Keys.AUTO_DOWNLOAD_MODE] ?: false,
            oneTapShareMode = prefs[Keys.ONE_TAP_SHARE] ?: false,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
            reduceBlur = prefs[Keys.REDUCE_BLUR] ?: false,
            useCookies = prefs[Keys.USE_COOKIES] ?: false,
            includePrereleases = prefs[Keys.INCLUDE_PRERELEASES] ?: false,
            githubOwner = prefs[Keys.GITHUB_OWNER]?.takeIf { it.isNotBlank() } ?: BuildConfig.GITHUB_OWNER,
            githubRepo = prefs[Keys.GITHUB_REPO]?.takeIf { it.isNotBlank() } ?: BuildConfig.GITHUB_REPO,
            ignoredUpdateVersion = prefs[Keys.IGNORED_VERSION] ?: "",
            lastUpdateCheckMs = prefs[Keys.LAST_UPDATE_CHECK] ?: 0L,
            ytDlpVersion = prefs[Keys.YTDLP_VERSION] ?: "Bundled"
        )
    }

    suspend fun current(): UserSettings = settingsFlow.first()

    suspend fun setDefaultQuality(height: Int) {
        context.dataStore.edit { it[Keys.DEFAULT_QUALITY] = height }
    }

    suspend fun setAutoDownloadMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_DOWNLOAD_MODE] = enabled }
    }

    suspend fun setOneTapShareMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ONE_TAP_SHARE] = enabled }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setReduceBlur(enabled: Boolean) {
        context.dataStore.edit { it[Keys.REDUCE_BLUR] = enabled }
    }

    suspend fun setUseCookies(enabled: Boolean) {
        context.dataStore.edit { it[Keys.USE_COOKIES] = enabled }
    }

    suspend fun setIncludePrereleases(enabled: Boolean) {
        context.dataStore.edit { it[Keys.INCLUDE_PRERELEASES] = enabled }
    }

    suspend fun setGithubRepo(owner: String, repo: String) {
        context.dataStore.edit {
            it[Keys.GITHUB_OWNER] = owner.trim()
            it[Keys.GITHUB_REPO] = repo.trim().ifBlank { "DownNet" }
        }
    }

    suspend fun setIgnoredUpdateVersion(version: String) {
        context.dataStore.edit { it[Keys.IGNORED_VERSION] = version }
    }

    suspend fun setLastUpdateCheckMs(ms: Long) {
        context.dataStore.edit { it[Keys.LAST_UPDATE_CHECK] = ms }
    }

    suspend fun setYtDlpVersion(version: String) {
        context.dataStore.edit { it[Keys.YTDLP_VERSION] = version }
    }
}
