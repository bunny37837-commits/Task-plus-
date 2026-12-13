package com.taskpulse.app.worker

import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import com.taskpulse.app.TaskPulseApp
import com.taskpulse.app.alert.AlertActivity
import com.taskpulse.app.overlay.OverlayService
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class TaskAlarmReceiver : BroadcastReceiver() {
    private val tag = "TaskAlarmReceiver"

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra("TASK_ID", -1)
        val rev = intent.getStringExtra("REV") ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val actions = EntryPointAccessors.fromApplication(context.applicationContext,
                    TaskAlarmReceiverEntryPoint::class.java).actions()
                when (intent.action) {
                    ACTION_COMPLETE -> actions.complete(id, rev)
                    ACTION_SNOOZE -> actions.snooze(id, rev, intent.getIntExtra("SNOOZE_MINUTES", 10))
                    ACTION_DISMISS -> actions.deliver(id, rev) { ExactAlarmScheduler.retire(context, id, rev) }
                    ACTION_TASK_ALARM -> actions.deliver(id, rev) { task ->
                        val overlay = task.showOverlay && Settings.canDrawOverlays(context)
                        val locked = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
                            !context.getSystemService(PowerManager::class.java).isInteractive
                        val service = Intent(context, OverlayService::class.java).apply {
                            putExtra("TASK_ID", id)
                            putExtra("REV", rev)
                            putExtra("TASK_TITLE", task.title)
                            putExtra("TASK_DESC", task.description)
                            putExtra("TASK_SOUND", task.reminderSound)
                            putExtra("TASK_VIBRATE", task.vibrate)
                        }
                        val started = overlay && !locked && runCatching {
                            ExactAlarmScheduler.live.add(rev)
                            context.startForegroundService(service) != null
                        }.getOrDefault(false)
                        if (!started) ExactAlarmScheduler.live.remove(rev)
                        postNotification(context, id, task.title, task.description, task.showOverlay && !started,
                            task.vibrate, task.reminderSound, rev, started)
                    }
                }
            } catch (e: Exception) {
                Log.e(tag, "Reminder delivery failed", e)
            } finally { pending.finish() }
        }
    }

    fun postNotification(
        context: Context,
        taskId: Long,
        title: String,
        desc: String,
        fullScreen: Boolean,
        vibrate: Boolean,
        sound: String,
        rev: String,
        overlayActive: Boolean = false,
    ) {
        val canUseFullScreenIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            context.getSystemService(NotificationManager::class.java)
                .canUseFullScreenIntent()
                .also { allowed ->
                    Log.i(tag, "Full-screen intent eligibility: allowed=$allowed, taskId=$taskId")
                }
        } else {
            Log.i(tag, "Full-screen intent eligibility: allowed=true, taskId=$taskId, api=<34")
            true
        }

        val requestCode = taskRequestCode(taskId)

        val fullScreenIntent = Intent(context, AlertActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            data = android.net.Uri.parse("taskpulse://alert/$taskId/$rev")
            putExtra("REV", rev)
            putExtra("TASK_ID", taskId)
            putExtra("TASK_TITLE", title)
            putExtra("TASK_DESC", desc)
        }

        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            requestCode,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            fullScreenPendingIntentOptions()
        )

        val completeIntent = Intent(context, TaskAlarmReceiver::class.java).apply {
            action = ACTION_COMPLETE
            data = android.net.Uri.parse("taskpulse://alert/$taskId/$rev")
            putExtra("REV", rev)
            putExtra("TASK_ID", taskId)
        }
        val snoozeIntent = Intent(context, TaskAlarmReceiver::class.java).apply {
            action = ACTION_SNOOZE
            data = android.net.Uri.parse("taskpulse://alert/$taskId/$rev")
            putExtra("REV", rev)
            putExtra("TASK_ID", taskId)
            putExtra("SNOOZE_MINUTES", DEFAULT_SNOOZE_MINUTES)
        }

        val dismissIntent = Intent(context, TaskAlarmReceiver::class.java).apply {
            action = ACTION_DISMISS
            data = android.net.Uri.parse("taskpulse://alert/$taskId/$rev")
            putExtra("REV", rev)
            putExtra("TASK_ID", taskId)
        }

        val completePendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode xor 0x1A2B,
            completeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode xor 0x2B3C,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val dismissPendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode xor 0x3C4D,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val manager = context.getSystemService(NotificationManager::class.java)
        val channelId = "task_${sound}_${vibrate}"
        if (manager.getNotificationChannel(channelId) == null) {
            val channel = android.app.NotificationChannel(channelId,
                "Reminders · $sound" + if (vibrate) " · vibrate" else "", NotificationManager.IMPORTANCE_HIGH)
            channel.enableVibration(vibrate)
            val tone = when (sound) {
                "silent" -> null
                "alarm" -> android.provider.Settings.System.DEFAULT_ALARM_ALERT_URI
                else -> android.provider.Settings.System.DEFAULT_NOTIFICATION_URI
            }
            channel.setSound(tone, android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_ALARM).build())
            manager.createNotificationChannel(channel)
        }
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(if (desc.isBlank()) "Task reminder" else desc)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setOngoing(false)
            .setContentIntent(fullScreenPendingIntent)
            .setDeleteIntent(dismissPendingIntent)
            .addAction(0, "Complete", completePendingIntent)
            .addAction(0, "Snooze ${DEFAULT_SNOOZE_MINUTES}m", snoozePendingIntent)

        if (overlayActive) {
            builder.setSilent(true)
            builder.setDefaults(0)
            builder.setVibrate(longArrayOf(0L))
        }

        if (fullScreen && canUseFullScreenIntent) {
            builder.setFullScreenIntent(fullScreenPendingIntent, true)
        }

        Log.i(
            tag,
            "Posting fallback notification: taskId=$taskId, requestedFullScreen=$fullScreen, " +
                "effectiveFullScreen=${fullScreen && canUseFullScreenIntent}, vibrate=$vibrate"
        )
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(requestCode, builder.build())
    }

    private fun fullScreenPendingIntentOptions() =
        ActivityOptions.makeBasic().apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                setPendingIntentCreatorBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                )
            }
        }.toBundle()

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface TaskAlarmReceiverEntryPoint {
        fun actions(): com.taskpulse.app.domain.usecase.ReminderActions
    }

    companion object {
        private const val ACTION_TASK_ALARM = "com.taskpulse.TASK_ALARM"
        const val ACTION_COMPLETE = "com.taskpulse.ACTION_COMPLETE_TASK"
        const val ACTION_SNOOZE = "com.taskpulse.ACTION_SNOOZE_TASK"
        const val ACTION_DISMISS = "com.taskpulse.ACTION_DISMISS_TASK_NOTIFICATION"
        const val DEFAULT_SNOOZE_MINUTES = 10
    }
}
