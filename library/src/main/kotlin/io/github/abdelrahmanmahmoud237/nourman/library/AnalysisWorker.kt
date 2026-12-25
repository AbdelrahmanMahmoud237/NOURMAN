// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Hears songs while the phone charges, a few minutes at a time as Android wants it, or right away and until the end if the user asks for it.
 * Then a notification shows how far it is and can stop it.
 */
internal class AnalysisWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    private val library get() = (applicationContext as? LibraryHost)?.library

    override suspend fun doWork(): Result {
        val library = library ?: return Result.failure()
        if (inputData.getBoolean(BY_USER, false)) {
            coroutineScope {
                val shown = launch {
                    while (true) {
                        // Without the notification it goes on as long as Android lets it.
                        try { setForeground(getForegroundInfo()) } catch (e: IllegalStateException) { Log.w("nourman", "No notification: ${e.javaClass.simpleName}") }
                        delay(3.seconds)
                    }
                }
                library.analyze(byUser = true, first = inputData.getLong(FIRST, 0))
                shown.cancel()
            }
        } else if (withTimeoutOrNull(9.minutes) { library.analyze(byUser = false) } == null) {
            schedule(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        }
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val app = applicationContext
        app.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.listening_channel), NotificationManager.IMPORTANCE_LOW))
        val count = library?.analysisCountNow()
        val notification = NotificationCompat.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_listening).setOngoing(true).setOnlyAlertOnce(true)
            .setContentTitle(app.getString(R.string.listening))
            .setContentIntent(app.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
                android.app.PendingIntent.getActivity(app, 0, it, android.app.PendingIntent.FLAG_IMMUTABLE)
            })
            .addAction(0, app.getString(R.string.listening_stop), WorkManager.getInstance(app).createCancelPendingIntent(id))
            .apply {
                if (count != null) setContentText(app.getString(R.string.listening_progress, count.songs - count.left, count.songs)).setProgress(count.songs, count.songs - count.left, false)
            }.build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(NOTIFICATION, notification)
    }

    companion object {
        private const val NAME = "analysis"
        private const val BY_USER = "by_user"
        private const val FIRST = "first"
        private const val CHANNEL = "listening"
        private const val NOTIFICATION = 2001

        /** Waits for the charger. */
        fun schedule(context: Context, policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                NAME, policy, OneTimeWorkRequestBuilder<AnalysisWorker>().setConstraints(Constraints.Builder().setRequiresCharging(true).build()).build(),
            )
        }

        fun startNow(context: Context, first: Long?) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                NAME, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<AnalysisWorker>().setInputData(workDataOf(BY_USER to true, FIRST to first)).setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build(),
            )
        }

        fun stop(context: Context) { WorkManager.getInstance(context).cancelUniqueWork(NAME) }
    }
}
