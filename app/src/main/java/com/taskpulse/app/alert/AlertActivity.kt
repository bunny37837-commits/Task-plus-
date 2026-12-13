package com.taskpulse.app.alert

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.material3.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.taskpulse.app.domain.model.*
import com.taskpulse.app.domain.repository.TaskRepository
import com.taskpulse.app.overlay.OverlayScreen
import com.taskpulse.app.worker.TaskAlarmReceiver
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@AndroidEntryPoint
class AlertActivity : ComponentActivity() {
    @Inject lateinit var repo: TaskRepository
    private var payload by mutableStateOf(Intent())
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        payload = intent
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        payload = intent
        setContent {
            val data = payload
            val id = data.getLongExtra("TASK_ID", -1L)
            val rev = data.getStringExtra("REV")
            key(rev) {
                var task by remember { mutableStateOf<Task?>(null) }
                LaunchedEffect(rev) {
                    repo.getAllTasks().collect { rows ->
                        task = rows.firstOrNull { it.id == id && it.revision == rev && it.active }
                        if (task == null && payload === data) finish()
                    }
                }
                fun respond(action: String, minutes: Int = 10) {
                    sendBroadcast(Intent(this@AlertActivity, TaskAlarmReceiver::class.java)
                        .setAction(action).putExtra("TASK_ID", id).putExtra("REV", rev)
                        .putExtra("SNOOZE_MINUTES", minutes))
                    finish()
                }
                task?.let { t ->
                    MaterialTheme(colorScheme = darkColorScheme()) {
                        Column(Modifier.fillMaxSize().systemBarsPadding()) {
                            TextButton(onClick = { respond(TaskAlarmReceiver.ACTION_DISMISS) }) { Text("Dismiss") }
                            Box(Modifier.weight(1f)) {
                                OverlayScreen(t.title, t.description,
                                    { respond(TaskAlarmReceiver.ACTION_SNOOZE, it) },
                                    { respond(TaskAlarmReceiver.ACTION_COMPLETE) })
                            }
                        }
                    }
                }
            }
        }
    }
}
