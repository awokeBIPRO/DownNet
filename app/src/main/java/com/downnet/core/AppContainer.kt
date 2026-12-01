package com.downnet.core

import android.content.Context
import com.downnet.core.settings.SettingsRepository
import com.downnet.core.urlnorm.ShortLinkResolver
import com.downnet.download.DownloadRepository
import com.downnet.extract.ExtractorRegistry
import com.downnet.extract.ytdlp.YtDlp
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Manual DI container. Small app, one owner — a framework would only add a
 * version matrix to keep green. Grow into Hilt only if this stops being
 * trivially navigable.
 *
 * Section markers keep parallel work on separate modules from colliding in
 * one hunk; add new members inside your module's section.
 */
class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext

    // ===== core =====
    /** Shared client for API-shaped traffic (short-link unwrapping, IG APIs). */
    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    val settings: SettingsRepository by lazy { SettingsRepository(appContext) }

    val shortLinkResolver: ShortLinkResolver by lazy { ShortLinkResolver(httpClient) }
    // ===== end core =====

    // ===== extraction =====
    val ytdlp: YtDlp by lazy { YtDlp(appContext) }

    val extractorRegistry: ExtractorRegistry by lazy { ExtractorRegistry(ytdlp) }
    // ===== end extraction =====

    // ===== download engine =====
    val downloads: DownloadRepository by lazy { DownloadRepository(appContext, httpClient) }
    // ===== end download engine =====

    // ===== updater =====
    /** Self-update from GitHub Releases; creating it wipes the update staging directory. */
    val updater: com.downnet.update.UpdaterModule by lazy {
        com.downnet.update.UpdaterModule(appContext, httpClient)
    }
    // ===== end updater =====

    // ===== accounts =====
    // ===== end accounts =====
}
