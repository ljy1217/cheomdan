package kr.cheomdan.ai

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import java.io.File

/**
 * Best-effort, local reminder scheduler; no exact alarms, network, wake-lock or boot permission.
 * The job isn't persisted across reboot. Reopen the app (or return to foreground) to re-plan
 * pending reminders; overdue items will remain in local history even without notifications.
 */
class ReminderJob : JobService() {
    @Volatile private var running: JobParameters? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = params
        val app = applicationContext
        Thread({
            val success = runCatching {
                val tools = store(app)
                val due = tools.claimDue()
                due.forEach { reminder ->
                    // If the scheduler ended this attempt, keep the saved due record without a duplicate retry.
                    val posted = running === params && runCatching { post(app, reminder) }.getOrDefault(false)
                    tools.finishDelivery(reminder.id, posted)
                }
            }.isSuccess
            Handler(Looper.getMainLooper()).post {
                if (running === params) {
                    running = null
                    jobFinished(params, false)
                    // Corrupt/unwritable store must not trigger an infinite background retry loop.
                    if (success) schedule(app)
                }
            }
        }, "cheomdan-reminder").start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        if (running?.jobId == params.jobId) running = null
        // Retry unclaimed reminders after the OS recovers. The store prevents already claimed IDs from repeating.
        return true
    }

    companion object {
        private const val JOB_ID = 58_121
        private const val CHANNEL_ID = "personal_reminder"
        private const val NOTIFICATION_ID = 58_122
        private const val DUE_KEY = "reminder_due_epoch"

        fun store(context: Context): ReminderTools =
            ReminderTools(File(File(context.applicationContext.filesDir, "cheomdan-ai"), "reminders.json"))

        /** True means the OS accepted scheduling (or no pending reminder remains); not proof of future delivery. */
        fun schedule(context: Context): Boolean = runCatching {
            val app = context.applicationContext
            val scheduler = app.getSystemService(JobScheduler::class.java)
            val next = store(app).nextDue()
            if (next == null) {
                scheduler.cancel(JOB_ID)
                return@runCatching true
            }
            if (scheduler.getPendingJob(JOB_ID)?.extras?.getLong(DUE_KEY, -1L) == next)
                return@runCatching true
            val latency = (next - System.currentTimeMillis()).coerceAtLeast(0L)
            val info = JobInfo.Builder(JOB_ID, ComponentName(app, ReminderJob::class.java))
                .setMinimumLatency(latency)
                .setExtras(PersistableBundle().apply { putLong(DUE_KEY, next) })
                .setPersisted(false)
                .build()
            scheduler.schedule(info) == JobScheduler.RESULT_SUCCESS
        }.getOrDefault(false)

        /** Checks runtime permission plus OS/channel switches. Never prompts the user from the background. */
        fun notificationsAllowed(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
            val manager = context.getSystemService(NotificationManager::class.java)
            return manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
        }

        private fun post(context: Context, reminder: ReminderRecord): Boolean {
            if (!notificationsAllowed(context)) return false
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "첨단 AI 개인 예약", NotificationManager.IMPORTANCE_DEFAULT))
            if (!notificationsAllowed(context)) return false
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE
            )
            val redacted = Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("첨단 AI")
                .setContentText("예약 시간이 되었습니다.")
                .setContentIntent(open)
                .build()
            val notification = Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("첨단 AI 예약 알림")
                .setContentText(reminder.title)
                .setStyle(Notification.BigTextStyle().bigText(reminder.title))
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(redacted)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build()
            // Unique tag, same ID and no repeated claim/attempt for a previously arrived reminder.
            manager.notify(reminder.id, NOTIFICATION_ID, notification)
            return true
        }
    }
}
