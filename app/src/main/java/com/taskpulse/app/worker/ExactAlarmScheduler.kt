package com.taskpulse.app.worker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.taskpulse.app.domain.model.Task
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ExactAlarmScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val alarmManager: AlarmManager,
) : com.taskpulse.app.domain.usecase.AlarmPort {
    private val TAG = "ExactAlarmScheduler"

    fun hasExactAlarmPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            alarmManager.canScheduleExactAlarms()
    }

    fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.startActivity(
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
    }

    override fun scheduleOrReport(task: Task): Boolean {
        if (schedule(task)) return true
        requestRecovery()
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(context, "Reminder not scheduled. Check Alarms & reminders in Settings.",
                android.widget.Toast.LENGTH_LONG).show()
        }
        return false
    }

    fun requestRecovery() {
        androidx.work.WorkManager.getInstance(context).enqueueUniqueWork(
            "reschedule_tasks", androidx.work.ExistingWorkPolicy.KEEP,
            androidx.work.OneTimeWorkRequestBuilder<RescheduleTasksWorker>()
                .setInitialDelay(15, java.util.concurrent.TimeUnit.SECONDS).build()
        )
    }

    override fun schedule(task: Task): Boolean {
        if (!hasExactAlarmPermission()) {
            Log.w(TAG, "No exact alarm permission for task ${task.id}")
            return false
        }

        return try {
            val triggerAt = task.snoozedUntil ?: task.scheduledDateTime
            val triggerTime = triggerAt
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()

            Log.d(
                TAG,
                "Scheduling alarm: taskId=${task.id}, title=${task.title}, triggerAt=$triggerTime, " +
                    "showOverlay=${task.showOverlay}, vibrate=${task.vibrate}, " +
                    "snoozedUntil=${task.snoozedUntil}"
            )

            val intent = Intent(context, TaskAlarmReceiver::class.java).apply {
                action = "com.taskpulse.TASK_ALARM"
                putExtra("TASK_ID", task.id)
                putExtra("REV", task.revision)
                putExtra("TASK_SOUND", task.reminderSound)
                putExtra("TASK_DESC", task.description)
                putExtra("TASK_SHOW_OVERLAY", task.showOverlay)
                putExtra("TASK_VIBRATE", task.vibrate)
            }

            val pendingIntent = PendingIntent.getBroadcast(
                context,
                taskRequestCode(task.id),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val details = PendingIntent.getActivity(context, taskRequestCode(task.id),
                Intent(context, com.taskpulse.app.MainActivity::class.java).putExtra("DETAIL", task.id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val alarmInfo = AlarmManager.AlarmClockInfo(triggerTime, details)
            alarmManager.setAlarmClock(alarmInfo, pendingIntent)

            Log.i(TAG, "Alarm scheduled successfully: taskId=${task.id}, triggerAt=$triggerTime")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule alarm: taskId=${task.id}", e)
            false
        }
    }

    override fun isShowing(task: Task) = task.revision in live
    companion object {
        val live = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        fun retire(context: Context, id: Long, rev: String) {
            live.remove(rev)
            context.getSystemService(android.app.NotificationManager::class.java).cancel(taskRequestCode(id))
            context.sendBroadcast(Intent("com.taskpulse.STOP_ALERT").setPackage(context.packageName)
                .putExtra("TASK_ID", id).putExtra("REV", rev))
        }
    }

    override fun cancel(task: Task) {
        val taskId = task.id
        retire(context, taskId, task.revision)
        try {
            val intent = Intent(context, TaskAlarmReceiver::class.java).apply {
                action = "com.taskpulse.TASK_ALARM"
            }
            val pi = PendingIntent.getBroadcast(
                context,
                taskRequestCode(taskId),
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            ) ?: return
            alarmManager.cancel(pi)
            pi.cancel()
            Log.i(TAG, "Cancelled alarm: taskId=$taskId")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to cancel alarm: taskId=$taskId", e)
        }
    }
}
