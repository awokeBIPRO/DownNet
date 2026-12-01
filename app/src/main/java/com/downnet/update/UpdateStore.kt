package com.downnet.update

import android.content.Context
import android.content.SharedPreferences

/** The changelog shown once after a self-update. */
data class WhatsNew(val versionCode: Long, val versionName: String, val changelog: String)

/**
 * The updater's own persistent state — kept out of the user's settings
 * because none of it is a setting, and it must survive the process deaths a
 * self-update causes.
 */
interface UpdateStore {
    var skippedVersionCode: Long?
    var lastCheckAt: Long
    var lastNotifiedVersionCode: Long?

    /** The last release a check offered, so the banner is right on the first frame after a restart. */
    var cachedRelease: UpdateManifest?

    /** A release whose install waits for "Install unknown apps" — granting it can kill the process (Android 11). */
    var pendingPermission: UpdateManifest?

    /** The release handed to PackageInstaller; read back by the new version to show what's new. */
    var installingRelease: UpdateManifest?

    var whatsNew: WhatsNew?
}

class PrefsUpdateStore(context: Context) : UpdateStore {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("updater", Context.MODE_PRIVATE)

    override var skippedVersionCode: Long?
        get() = prefs.getLong(K_SKIPPED, 0).takeIf { it > 0 }
        set(value) = edit { if (value == null) remove(K_SKIPPED) else putLong(K_SKIPPED, value) }

    override var lastCheckAt: Long
        get() = prefs.getLong(K_LAST_CHECK, 0)
        set(value) = edit { putLong(K_LAST_CHECK, value) }

    override var lastNotifiedVersionCode: Long?
        get() = prefs.getLong(K_NOTIFIED, 0).takeIf { it > 0 }
        set(value) = edit { if (value == null) remove(K_NOTIFIED) else putLong(K_NOTIFIED, value) }

    override var cachedRelease: UpdateManifest?
        get() = manifest(K_CACHED)
        set(value) = putManifest(K_CACHED, value)

    override var pendingPermission: UpdateManifest?
        get() = manifest(K_PENDING_PERMISSION)
        set(value) = putManifest(K_PENDING_PERMISSION, value)

    override var installingRelease: UpdateManifest?
        get() = manifest(K_INSTALLING)
        set(value) = putManifest(K_INSTALLING, value)

    override var whatsNew: WhatsNew?
        get() {
            val code = prefs.getLong(K_WHATS_NEW_CODE, 0).takeIf { it > 0 } ?: return null
            return WhatsNew(
                versionCode = code,
                versionName = prefs.getString(K_WHATS_NEW_NAME, null).orEmpty(),
                changelog = prefs.getString(K_WHATS_NEW_TEXT, null).orEmpty(),
            )
        }
        set(value) = edit {
            if (value == null) {
                remove(K_WHATS_NEW_CODE).remove(K_WHATS_NEW_NAME).remove(K_WHATS_NEW_TEXT)
            } else {
                putLong(K_WHATS_NEW_CODE, value.versionCode)
                    .putString(K_WHATS_NEW_NAME, value.versionName)
                    .putString(K_WHATS_NEW_TEXT, value.changelog)
            }
        }

    /** A record from an older schema simply reads as absent. */
    private fun manifest(key: String): UpdateManifest? =
        prefs.getString(key, null)?.let { runCatching { UpdateManifest.parse(it) }.getOrNull() }

    private fun putManifest(key: String, value: UpdateManifest?) = edit {
        if (value == null) remove(key) else putString(key, UpdateManifest.encode(value))
    }

    // commit(), not apply(): a self-update kills the process moments after
    // these writes, and apply() could lose them.
    private inline fun edit(block: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).commit()
    }

    private companion object {
        const val K_SKIPPED = "skipped_version_code"
        const val K_LAST_CHECK = "last_check_at"
        const val K_NOTIFIED = "last_notified_version_code"
        const val K_CACHED = "cached_release"
        const val K_PENDING_PERMISSION = "pending_permission_release"
        const val K_INSTALLING = "installing_release"
        const val K_WHATS_NEW_CODE = "whats_new_code"
        const val K_WHATS_NEW_NAME = "whats_new_name"
        const val K_WHATS_NEW_TEXT = "whats_new_text"
    }
}
