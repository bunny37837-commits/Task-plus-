package com.taskpulse.app.presentation.settings

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.taskpulse.app.domain.model.*
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.taskpulse.app.data.datastore.AppDataStore
import com.taskpulse.app.presentation.ui.theme.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsState(
    val darkTheme: Boolean = true,
    val vibrateDefault: Boolean = true,
    val showOverlayDefault: Boolean = true,
    val autoRescheduleMissed: Boolean = false,
    val geminiApiKeyInput: String = "",
    val edited: Boolean = false,
    val hasGeminiApiKey: Boolean = false,
    val apiSaveMessage: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val appDataStore: AppDataStore,
) : ViewModel() {
    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            appDataStore.darkThemeFlow.collect { value ->
                _state.update { it.copy(darkTheme = value) }
            }
        }
        viewModelScope.launch {
            appDataStore.geminiApiKeyFlow.collect { key ->
                _state.update { it.copy(geminiApiKeyInput = key, edited = false, hasGeminiApiKey = key.isNotBlank()) }
            }
        }
        viewModelScope.launch {
            appDataStore.defaultVibrateFlow.collect { value ->
                _state.update { it.copy(vibrateDefault = value) }
            }
        }
        viewModelScope.launch {
            appDataStore.defaultShowOverlayFlow.collect { value ->
                _state.update { it.copy(showOverlayDefault = value) }
            }
        }
        viewModelScope.launch {
            appDataStore.autoRescheduleMissedFlow.collect { value ->
                _state.update { it.copy(autoRescheduleMissed = value) }
            }
        }
    }

    fun setDarkTheme(v: Boolean) = viewModelScope.launch {
        appDataStore.setDarkTheme(v)
    }
    fun setVibrateDefault(v: Boolean) = viewModelScope.launch {
        appDataStore.setDefaultVibrate(v)
    }
    fun setShowOverlayDefault(v: Boolean) = viewModelScope.launch {
        appDataStore.setDefaultShowOverlay(v)
    }
    fun setAutoReschedule(v: Boolean) = viewModelScope.launch {
        appDataStore.setAutoRescheduleMissed(v)
    }
    fun setGeminiApiKeyInput(v: String) = _state.update {
        it.copy(geminiApiKeyInput = v, edited = true, apiSaveMessage = null)
    }

    fun saveGeminiApiKey() = viewModelScope.launch {
        appDataStore.setGeminiApiKey(_state.value.geminiApiKeyInput)
        _state.update { it.copy(edited = false, apiSaveMessage = if (it.geminiApiKeyInput.isBlank()) "Key removed" else "Key saved locally · not validated") }
    }
}

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var refreshTick by remember { mutableIntStateOf(0) }

    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        refreshTick++
        onPauseOrDispose { }
    }
    val exactAlarmGranted = remember(refreshTick) { hasExactAlarmPermission(context) }
    val overlayGranted = remember(refreshTick) { hasOverlayPermission(context) }
    val fullScreenIntentGranted = remember(refreshTick) { hasFullScreenIntentPermission(context) }
    val notificationsGranted = remember(refreshTick) { hasNotificationPermission(context) }
    val batteryIgnored = remember(refreshTick) { isIgnoringBatteryOptimizations(context) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = TextPrimary)
            }
            Text("Settings", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
        }

        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsSection("Reminder Reliability") {
                PermissionStatusRow("On-time reminders", exactAlarmGranted)
                HorizontalDivider(color = BorderColor)
                PermissionStatusRow("Reminder notifications", notificationsGranted)
                HorizontalDivider(color = BorderColor)
                PermissionStatusRow("Show over other apps", overlayGranted)
                HorizontalDivider(color = BorderColor)
                PermissionStatusRow("Full-screen urgent alerts", fullScreenIntentGranted)
                HorizontalDivider(color = BorderColor)
                PermissionStatusRow("Reliable background reminders", batteryIgnored)
            }

            SettingsSection("Permission Actions") {
                SettingsActionButton("Open Alarms & reminders") {
                    openExactAlarmSettings(context)
                }
                Spacer(Modifier.height(8.dp))
                SettingsActionButton("Open Overlay settings") {
                    openOverlaySettings(context)
                }
                Spacer(Modifier.height(8.dp))
                SettingsActionButton("Open Full-screen alert settings") {
                    openFullScreenIntentSettings(context)
                }
                Spacer(Modifier.height(8.dp))
                SettingsActionButton("Open Notification settings") {
                    openNotificationSettings(context)
                }
                Spacer(Modifier.height(8.dp))
                SettingsActionButton("Open Battery settings") {
                    openBatterySettings(context)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { refreshTick++ },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, BorderColor),
                ) {
                    Text("Refresh permission status", color = TextPrimary)
                }
            }

            SettingsSection("Appearance") {
                SettingsToggle("Dark Theme", state.darkTheme, viewModel::setDarkTheme)
            }

            SettingsSection("Reminders") {
                SettingsToggle("Vibrate by default", state.vibrateDefault, viewModel::setVibrateDefault)
                HorizontalDivider(color = BorderColor)
                SettingsToggle("Show overlay by default", state.showOverlayDefault, viewModel::setShowOverlayDefault)
                HorizontalDivider(color = BorderColor)
                SettingsToggle("Reschedule missed repeating reminders", state.autoRescheduleMissed, viewModel::setAutoReschedule)
            }

            SettingsSection("AI (Gemini)") {
                var revealApiKey by remember { mutableStateOf(false) }

                Text(
                    "Gemini is used by Smart Scheduler. Add your key below (saved locally on this device).",
                    fontSize = 12.sp,
                    color = TextSecondary,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    if (state.edited) "Unsaved changes" else if (state.hasGeminiApiKey) "Saved locally · not validated" else "Local scheduling · no saved key",
                    fontSize = 12.sp,
                    color = if (state.hasGeminiApiKey) Success else Danger,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.geminiApiKeyInput,
                    onValueChange = viewModel::setGeminiApiKeyInput,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("AIza...") },
                    label = { Text("Gemini API key") },
                    visualTransformation = if (revealApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { revealApiKey = !revealApiKey }) {
                            Icon(
                                imageVector = if (revealApiKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (revealApiKey) "Hide API key" else "Show API key",
                            )
                        }
                    },
                )
                Spacer(Modifier.height(8.dp))
                SettingsActionButton("Save Gemini API key") {
                    viewModel.saveGeminiApiKey()
                }
                state.apiSaveMessage?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, fontSize = 12.sp, color = Success)
                }
            }

            SettingsSection("About") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Version", fontSize = 14.sp, color = TextPrimary)
                    Text("1.0.0", fontSize = 14.sp, color = TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun PermissionStatusRow(label: String, granted: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 14.sp, color = TextPrimary)
        Text(
            text = if (granted) "Granted" else "Missing",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (granted) Success else Danger,
        )
    }
}

@Composable
private fun SettingsActionButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = PrimaryPurple),
    ) {
        Text(label, color = androidx.compose.ui.graphics.Color.White)
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            title,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextMuted,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = SurfaceCard,
            border = BorderStroke(1.dp, BorderColor),
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp), content = content)
        }
    }
}

@Composable
private fun SettingsToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 14.sp, color = TextPrimary)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedTrackColor = PrimaryPurple),
        )
    }
}

private fun hasOverlayPermission(context: Context): Boolean {
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
}

private fun hasExactAlarmPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    val alarmManager = context.getSystemService(AlarmManager::class.java)
    return alarmManager.canScheduleExactAlarms()
}

private fun hasNotificationPermission(context: Context): Boolean {
    val manager = context.getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled() || manager.notificationChannels.any {
            it.id.startsWith("task_") && it.importance == NotificationManager.IMPORTANCE_NONE
        }) return false
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.POST_NOTIFICATIONS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
}

private fun hasFullScreenIntentPermission(context: Context): Boolean {
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
        context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
}

private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
    val pm = context.getSystemService(PowerManager::class.java)
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

private fun openOverlaySettings(context: Context) {
    context.startActivity(
        Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

private fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.startActivity(
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

private fun openFullScreenIntentSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                data = Uri.parse("package:${context.packageName}")
            }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

private fun openNotificationSettings(context: Context) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
    }
    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun openBatterySettings(context: Context) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
    } else {
        Intent(Settings.ACTION_SETTINGS)
    }
    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
