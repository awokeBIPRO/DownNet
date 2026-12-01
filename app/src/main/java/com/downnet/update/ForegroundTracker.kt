package com.downnet.update

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.util.concurrent.atomic.AtomicInteger

/**
 * Tracks whether a DownNet screen has focus — the only time Android lets the
 * app open the install confirmation itself — and runs work that must wait
 * for the user to come back (morphe-manager's foreground heuristic).
 *
 * Resumed rather than started: a started activity can sit unfocused in split
 * screen, where a notification is the better way to reach the user.
 */
class ForegroundTracker : Application.ActivityLifecycleCallbacks {

    private val resumed = AtomicInteger()

    @Volatile
    private var pending: (() -> Unit)? = null

    val isResumed: Boolean get() = resumed.get() > 0

    /** Runs [action] once, the next time a DownNet screen resumes. Replaces any earlier action. */
    fun runOnNextResume(action: () -> Unit) {
        pending = action
    }

    fun cancelPendingAction() {
        pending = null
    }

    override fun onActivityResumed(activity: Activity) {
        resumed.incrementAndGet()
        pending?.let { action ->
            pending = null
            action()
        }
    }

    override fun onActivityPaused(activity: Activity) {
        resumed.updateAndGet { (it - 1).coerceAtLeast(0) }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
