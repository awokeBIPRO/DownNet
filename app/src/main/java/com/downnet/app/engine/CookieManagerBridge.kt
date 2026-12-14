package com.downnet.app.engine

import android.content.Context
import android.webkit.CookieManager
import java.io.File

object CookieManagerBridge {
    private val SUPPORTED_DOMAINS = listOf(
        "https://www.instagram.com" to ".instagram.com",
        "https://x.com" to ".x.com",
        "https://twitter.com" to ".twitter.com",
        "https://www.youtube.com" to ".youtube.com",
        "https://www.tiktok.com" to ".tiktok.com",
        "https://www.reddit.com" to ".reddit.com"
    )

    fun cookiesFile(context: Context): File = File(context.filesDir, "downnet_cookies.txt")

    fun exportCookiesToNetscapeFile(context: Context): File? {
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return null
        val sb = StringBuilder("# Netscape HTTP Cookie File\n")
        var count = 0
        val expiry = (System.currentTimeMillis() / 1000L) + 31_536_000L

        for ((url, domain) in SUPPORTED_DOMAINS) {
            val raw = cm.getCookie(url) ?: continue
            raw.split(';').forEach { pair ->
                val trimmed = pair.trim()
                val idx = trimmed.indexOf('=')
                if (idx > 0) {
                    val name = trimmed.substring(0, idx).trim()
                    val value = trimmed.substring(idx + 1).trim()
                    if (name.isNotEmpty()) {
                        sb.append("$domain\tTRUE\t/\tTRUE\t$expiry\t$name\t$value\n")
                        count++
                    }
                }
            }
        }

        val file = cookiesFile(context)
        if (count == 0) {
            if (file.exists()) file.delete()
            return null
        }
        file.writeText(sb.toString())
        return file
    }

    fun hasSavedCookies(context: Context): Boolean {
        val file = cookiesFile(context)
        return file.exists() && file.length() > 40
    }

    fun clearAllCookies(context: Context) {
        runCatching {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
        }
        val file = cookiesFile(context)
        if (file.exists()) file.delete()
    }
}
