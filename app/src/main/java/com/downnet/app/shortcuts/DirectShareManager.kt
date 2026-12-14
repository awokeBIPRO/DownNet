package com.downnet.app.shortcuts

import android.content.Context
import android.content.Intent
import androidx.core.app.Person
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.downnet.app.R
import com.downnet.app.ShareReceiverActivity

/**
 * Publishes Direct Share targets so Android promotes DownNet into the
 * top row of the system Share Sheet alongside contacts.
 */
object DirectShareManager {
    const val SHORTCUT_QUICK_DOWNLOAD = "downnet_quick_download"
    const val SHORTCUT_AUDIO_ONLY = "downnet_audio_only"

    private const val CAT_QUICK = "com.downnet.app.category.QUICK_DOWNLOAD"
    private const val CAT_AUDIO = "com.downnet.app.category.AUDIO_DOWNLOAD"

    fun publishShortcuts(context: Context) {
        val quickIntent = Intent(context, ShareReceiverActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "text/plain"
            putExtra(ShareReceiverActivity.EXTRA_SHORTCUT_MODE, SHORTCUT_QUICK_DOWNLOAD)
        }
        val audioIntent = Intent(context, ShareReceiverActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "text/plain"
            putExtra(ShareReceiverActivity.EXTRA_SHORTCUT_MODE, SHORTCUT_AUDIO_ONLY)
        }

        val quickShortcut = ShortcutInfoCompat.Builder(context, SHORTCUT_QUICK_DOWNLOAD)
            .setShortLabel("Quick Download")
            .setLongLabel("DownNet • Quick Download")
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_download))
            .setIntent(quickIntent)
            .setLongLived(true)
            .setRank(0)
            .setPerson(Person.Builder().setName("Quick Download").build())
            .setCategories(setOf(CAT_QUICK))
            .build()

        val audioShortcut = ShortcutInfoCompat.Builder(context, SHORTCUT_AUDIO_ONLY)
            .setShortLabel("Audio Only")
            .setLongLabel("DownNet • Audio Only")
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_audio))
            .setIntent(audioIntent)
            .setLongLived(true)
            .setRank(1)
            .setPerson(Person.Builder().setName("Audio Only").build())
            .setCategories(setOf(CAT_AUDIO))
            .build()

        runCatching {
            ShortcutManagerCompat.pushDynamicShortcut(context, quickShortcut)
            ShortcutManagerCompat.pushDynamicShortcut(context, audioShortcut)
        }
    }

    fun reportShortcutUsed(context: Context, shortcutId: String) {
        runCatching {
            ShortcutManagerCompat.reportShortcutUsed(context, shortcutId)
        }
    }
}
