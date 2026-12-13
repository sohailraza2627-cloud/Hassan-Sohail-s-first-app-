package com.example.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.R
import com.example.data.local.AcademyDatabase
import com.example.data.local.PreferencesRepository
import java.util.Calendar
import java.util.concurrent.TimeUnit

class ReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val snapshot = PreferencesRepository(applicationContext).readStartupSnapshot()
            if (!snapshot.session.isAuthenticated || !snapshot.remindersEnabled) {
                return Result.success()
            }
            val db = AcademyDatabase.getInstance(applicationContext)
            val activeStudents = db.studentDao().getAllActive()
            val todayKey = FormatUtils.currentDateKey()
            val markedIds = db.attendanceDao().getByDateOnce(todayKey)
                .map { it.studentId }
                .toSet()
            val unmarkedCount = activeStudents.count { it.id !in markedIds }

            val pendingCharges = db.feeChargeDao().getAllPendingOnce()
            val pendingFeesCount = pendingCharges.size
            val pendingFeesTotal = pendingCharges.sumOf { it.remainingAmount }

            if (unmarkedCount > 0 || pendingFeesCount > 0) {
                postReminderNotification(
                    unmarkedCount = unmarkedCount,
                    pendingFeesCount = pendingFeesCount,
                    pendingFeesTotal = pendingFeesTotal
                )
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun postReminderNotification(
        unmarkedCount: Int,
        pendingFeesCount: Int,
        pendingFeesTotal: Long
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureNotificationChannel(applicationContext)

        val message = when {
            unmarkedCount > 0 && pendingFeesCount > 0 ->
                applicationContext.getString(
                    R.string.reminder_notif_both,
                    unmarkedCount,
                    FormatUtils.formatCurrency(pendingFeesTotal)
                )
            unmarkedCount > 0 ->
                applicationContext.getString(R.string.reminder_notif_attendance, unmarkedCount)
            else ->
                applicationContext.getString(
                    R.string.reminder_notif_fees,
                    pendingFeesCount,
                    FormatUtils.formatCurrency(pendingFeesTotal)
                )
        }

        val launchIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(applicationContext.getString(R.string.reminder_notif_title))
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        NotificationManagerCompat.from(applicationContext).notify(NOTIFICATION_ID, notification)
    }

    companion object {
        const val CHANNEL_ID = "academy_daily_reminders"
        const val NOTIFICATION_ID = 1001

        fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.reminder_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = context.getString(R.string.reminder_channel_desc)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }
}

object ReminderScheduler {
    private const val UNIQUE_WORK_NAME = "academy_daily_reminder"

    fun scheduleDailyReminder(context: Context, hourOfDay: Int) {
        ReminderWorker.ensureNotificationChannel(context)
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hourOfDay.coerceIn(0, 23))
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (!after(now)) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        val initialDelayMs = (target.timeInMillis - now.timeInMillis).coerceAtLeast(60_000L)

        val request = PeriodicWorkRequestBuilder<ReminderWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun cancelDailyReminder(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
    }

    fun cancelNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(ReminderWorker.NOTIFICATION_ID)
    }
}
