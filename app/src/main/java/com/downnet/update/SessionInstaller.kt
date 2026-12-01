package com.downnet.update

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.util.Log
import androidx.core.content.IntentCompat
import com.downnet.update.UpdateFailure.Kind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Installs a verified update through a PackageInstaller session — ported
 * from morphe-manager's SessionInstaller, reduced to the self-update case.
 *
 * Silent first: on Android 12+ an app that installed itself and declares
 * UPDATE_PACKAGES_WITHOUT_USER_ACTION may update without the dialog. OEM
 * builds that refuse (HyperOS) abort the session instead of asking, so the
 * install is repeated once with the dialog and silent attempts stop for the
 * rest of the process. A successful self-update kills this process before
 * any status arrives; the new version picks up from MY_PACKAGE_REPLACED.
 */
class SessionInstaller(
    private val context: Context,
    private val foreground: ForegroundTracker,
) : ApkInstaller {

    private sealed interface Status {
        data class Final(val code: Int, val message: String?) : Status

        /** The session disappeared without its status broadcast (seen on some OEM builds). */
        data object Vanished : Status
    }

    private sealed interface SessionResult {
        data object Success : SessionResult
        data object Cancelled : SessionResult
        data class SilentRefused(val message: String?) : SessionResult
        data class Failed(val failure: UpdateFailure) : SessionResult
    }

    private val waiting = ConcurrentHashMap<Int, CompletableDeferred<Status>>()
    private val confirmationShown: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var silentRefused = false

    override suspend fun install(apk: File): InstallOutcome {
        if (!apk.isFile) return InstallOutcome.Failed(UpdateFailure(Kind.APK_MISSING))
        return try {
            val silent = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !silentRefused
            val first = commit(apk, requireUserAction = !silent)
            val result = if (first is SessionResult.SilentRefused) {
                silentRefused = true
                Log.w(TAG, "Silent update refused (${first.message}); asking with the system dialog")
                commit(apk, requireUserAction = true)
            } else {
                first
            }
            when (result) {
                SessionResult.Success -> InstallOutcome.Success
                // A refusal right after the dialog was asked for is the user saying no.
                SessionResult.Cancelled, is SessionResult.SilentRefused -> InstallOutcome.Cancelled
                is SessionResult.Failed -> InstallOutcome.Failed(result.failure)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // createSession/openWrite report a full disk this way.
            InstallOutcome.Failed(UpdateFailure(Kind.INSTALL_STORAGE, e.message))
        } catch (e: SecurityException) {
            InstallOutcome.Failed(UpdateFailure(Kind.INSTALL_BLOCKED, e.message))
        } catch (e: RuntimeException) {
            InstallOutcome.Failed(UpdateFailure(Kind.INSTALL_FAILED, e.message ?: e.javaClass.simpleName))
        } finally {
            // However it ended, a confirmation nobody answered must not outlive the session.
            foreground.cancelPendingAction()
            UpdateNotifications.cancelConfirmation(context)
        }
    }

    /** Session status, delivered by [InstallStatusReceiver]. */
    fun onStatus(intent: Intent) {
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, intent.getIntExtra(EXTRA_SESSION, -1))
        val code = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        if (code == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            confirmationShown += sessionId
            val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
            if (confirm == null) {
                Log.w(TAG, "Session $sessionId wants confirmation but carried no intent")
                return
            }
            requestConfirmation(confirm)
            return
        }
        val waiter = waiting[sessionId]
        if (waiter == null) {
            Log.i(TAG, "Status $code for session $sessionId that no install awaits ($message)")
            return
        }
        waiter.complete(Status.Final(code, message))
    }

    @SuppressLint("RequestInstallPackagesPolicy")
    private suspend fun commit(apk: File, requireUserAction: Boolean): SessionResult {
        val installer = context.packageManager.packageInstaller
        val size = apk.length()
        val sessionId = withContext(Dispatchers.IO) { installer.createSession(sessionParams(size, requireUserAction)) }
        val status = CompletableDeferred<Status>()
        waiting[sessionId] = status
        try {
            withContext(Dispatchers.IO) {
                installer.openSession(sessionId).use { session ->
                    session.openWrite("base.apk", 0, size).use { out ->
                        apk.inputStream().use { it.copyTo(out, COPY_BUFFER) }
                        session.fsync(out)
                    }
                    session.commit(statusIntent(sessionId).intentSender)
                }
            }
            val ended = coroutineScope {
                val watchdog = launch { awaitSessionGone(installer, sessionId, status) }
                try {
                    status.await()
                } finally {
                    watchdog.cancel()
                }
            }
            return classify(ended, sessionId, requireUserAction)
        } catch (t: Throwable) {
            // Cancellation included: a session left behind keeps the whole APK
            // staged until the system expires it.
            runCatching { installer.abandonSession(sessionId) }
            throw t
        } finally {
            waiting.remove(sessionId)
            confirmationShown.remove(sessionId)
        }
    }

    private fun sessionParams(size: Long, requireUserAction: Boolean) =
        PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(size)
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            setOriginatingUid(Process.myUid())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(
                    if (requireUserAction) {
                        PackageInstaller.SessionParams.USER_ACTION_REQUIRED
                    } else {
                        PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED
                    },
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setPackageSource(PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                // Keeps future updates silent: we stay the update owner.
                setRequestUpdateOwnership(true)
            }
        }

    // Explicit component, so the mutable PendingIntent (the system fills in
    // the status extras) can't be redirected anywhere else.
    private fun statusIntent(sessionId: Int): PendingIntent {
        val intent = Intent(context, InstallStatusReceiver::class.java)
            .setAction(ACTION_INSTALL_STATUS)
            .putExtra(EXTRA_SESSION, sessionId)
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(context, sessionId, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
    }

    private fun classify(status: Status, sessionId: Int, requireUserAction: Boolean): SessionResult {
        val dialogShown = requireUserAction || sessionId in confirmationShown
        return when (status) {
            Status.Vanished -> if (dialogShown) SessionResult.Cancelled else SessionResult.SilentRefused("session ended without a status")
            is Status.Final -> when (status.code) {
                PackageInstaller.STATUS_SUCCESS -> SessionResult.Success
                PackageInstaller.STATUS_FAILURE_ABORTED ->
                    if (dialogShown) SessionResult.Cancelled else SessionResult.SilentRefused(status.message)
                PackageInstaller.STATUS_FAILURE_BLOCKED ->
                    if (dialogShown) SessionResult.Failed(InstallStatus.failure(status.code, status.message))
                    else SessionResult.SilentRefused(status.message)
                else -> SessionResult.Failed(InstallStatus.failure(status.code, status.message))
            }
        }
    }

    // Some systems end a session without its status broadcast, which would
    // leave the install waiting forever.
    private suspend fun awaitSessionGone(installer: PackageInstaller, sessionId: Int, status: CompletableDeferred<Status>) {
        while (withContext(Dispatchers.IO) { installer.getSessionInfo(sessionId) } != null) {
            delay(WATCH_POLL_MS)
        }
        delay(GONE_GRACE_MS)
        status.complete(Status.Vanished)
    }

    @SuppressLint("UnsafeIntentLaunch") // the intent comes from the system PackageInstaller
    private fun requestConfirmation(confirm: Intent) {
        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (foreground.isResumed && launch(confirm)) return
        // Android drops activity starts from the background, so the dialog
        // waits in a notification; opening DownNet brings it up as well.
        UpdateNotifications.showConfirmation(context, confirm)
        foreground.runOnNextResume {
            UpdateNotifications.cancelConfirmation(context)
            launch(confirm)
        }
    }

    private fun launch(intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (e: RuntimeException) {
        Log.w(TAG, "Could not open the install confirmation", e)
        false
    }

    private companion object {
        const val TAG = "DownNetUpdater"
        const val ACTION_INSTALL_STATUS = "com.downnet.update.INSTALL_STATUS"
        const val EXTRA_SESSION = "com.downnet.update.extra.SESSION"
        const val COPY_BUFFER = 1 shl 16
        const val WATCH_POLL_MS = 2_000L
        const val GONE_GRACE_MS = 5_000L
    }
}

/** PackageInstaller failure codes → [UpdateFailure]. */
internal object InstallStatus {
    fun failure(code: Int, message: String?): UpdateFailure = UpdateFailure(
        kind = when (code) {
            PackageInstaller.STATUS_FAILURE_BLOCKED -> Kind.INSTALL_BLOCKED
            PackageInstaller.STATUS_FAILURE_CONFLICT -> Kind.INSTALL_CONFLICT
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> Kind.INSTALL_INCOMPATIBLE
            PackageInstaller.STATUS_FAILURE_INVALID -> Kind.INSTALL_INVALID
            PackageInstaller.STATUS_FAILURE_STORAGE -> Kind.INSTALL_STORAGE
            STATUS_FAILURE_TIMEOUT -> Kind.INSTALL_TIMEOUT
            else -> Kind.INSTALL_FAILED
        },
        detail = message?.takeIf { it.isNotBlank() },
    )

    /** PackageInstaller.STATUS_FAILURE_TIMEOUT, added in API 34. */
    private const val STATUS_FAILURE_TIMEOUT = 8
}
