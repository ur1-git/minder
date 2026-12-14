package com.minder.reminders.ui.alarms

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.minder.reminders.alarm.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import java.time.ZoneId

@Composable
internal fun AlarmScreen() {
    val context = LocalContext.current
    val lifecycle = (context as ComponentActivity).lifecycle
    val editor = remember { AlarmEditor(context.applicationContext) }
    val alarms = editor.alarms
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var undoJob by remember { mutableStateOf<Job?>(null) }
    var settingsOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val haptics = rememberAlarmHaptics()
    var revision by remember { mutableIntStateOf(0) }
    var requestedAlarmId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { revision++ }
    DisposableEffect(Unit) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> editor.reload() }
        editor.preferences.registerOnSharedPreferenceChangeListener(listener)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) focus.clearFocus()
            if (event == Lifecycle.Event.ON_RESUME) {
                editor.restore()
                AlarmService.resumeIfRinging(context)
                editor.reload()
                revision++
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            editor.preferences.unregisterOnSharedPreferenceChangeListener(listener)
            lifecycle.removeObserver(observer)
        }
    }
    val notifications = remember(revision) {
        context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }
    val fullScreen = remember(revision) {
        Build.VERSION.SDK_INT < 34 || context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
    }
    val exact = remember(revision) { editor.canSchedule() }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(editor.message) {
        editor.message?.let { snackbar.showSnackbar(it); editor.message = null }
    }
    val zone = ZoneId.systemDefault()
    val nextSkipExpiry = alarms.mapNotNull { it.skippedTime?.atZone(zone)?.toInstant()?.toEpochMilli() }.minOrNull()
    LaunchedEffect(nextSkipExpiry) {
        if (nextSkipExpiry != null) {
            var remaining = nextSkipExpiry - System.currentTimeMillis()
            while (remaining > 0) {
                delay(remaining)
                remaining = nextSkipExpiry - System.currentTimeMillis()
            }
            editor.restore()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                haptics.action()
                focus.clearFocus()
                requestedAlarmId = editor.add()
            }, modifier = Modifier.testTag("add-alarm").semantics { contentDescription = "Add alarm" },
                containerColor = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(24.dp)) {
                Text("+", fontSize = 36.sp)
            }
        },
        floatingActionButtonPosition = FabPosition.Center
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val permissionHeight = maxHeight * 0.3f
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { focus.clearFocus(); settingsOpen = true }, modifier = Modifier.testTag("settings")) { Text("Settings") }
                }
                Column(Modifier.heightIn(max = permissionHeight).verticalScroll(rememberScrollState())) {
                    if (Build.VERSION.SDK_INT >= 31 && !exact) {
                        PermissionCard("Allow precise alarms", "Your alarms are saved, but need this access to ring on time.") {
                            context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")))
                        }
                    }
                    if (!notifications) {
                        PermissionCard("Allow alarm notifications", "Show ringing alarms and the dismiss action.") {
                            if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                            }
                        }
                    }
                    if (Build.VERSION.SDK_INT >= 34 && !fullScreen) {
                        PermissionCard("Allow full-screen alarms", "Show the alarm over your lock screen when it rings.") {
                            context.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}")))
                        }
                    }
                }
                if (alarms.isEmpty()) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("No alarms", fontSize = 23.sp)
                        Spacer(Modifier.height(12.dp))
                        Text("Tap + to add an alarm",
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
                if (alarms.isNotEmpty()) {
                    AlarmCarousel(
                        alarms = alarms, requestedAlarmId = requestedAlarmId,
                        onRequestHandled = { if (requestedAlarmId == it) requestedAlarmId = null },
                        onSchedule = editor::updateSchedule, onTime = editor::updateTime, onLabel = editor::rename,
                        onSkip = editor::toggleSkip,
                        onDelete = { id ->
                            focus.clearFocus()
                            editor.delete(id)?.let { deleted ->
                                undoJob?.cancel()
                                undoJob = scope.launch {
                                    snackbar.currentSnackbarData?.dismiss()
                                    if (snackbar.showSnackbar("Alarm deleted", actionLabel = "Undo", withDismissAction = true,
                                            duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                                        editor.undoDelete(deleted)
                                        requestedAlarmId = deleted.id
                                    }
                                }
                            }
                        },
                        onOpen = { AlarmService.screenIntent(context, it).send() },
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                    Spacer(Modifier.height(80.dp))
                }
            }
        }
    }
    if (settingsOpen) AlarmSettingsDialog { settingsOpen = false }
}

@Composable
private fun PermissionCard(title: String, text: String, onClick: () -> Unit) {
    val haptics = rememberAlarmHaptics()
    Surface(modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(20.dp), onClick = { haptics.action(); onClick() }) {
        Column(Modifier.padding(20.dp)) {
            Text(title, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}


@Composable
private fun AlarmSettingsDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { AlarmSettings(context) }
    var minutes by remember { mutableIntStateOf(settings.snoozeMinutes) }
    var progressive by remember { mutableStateOf(settings.progressiveAlarms) }
    var vibrate by remember { mutableStateOf(settings.vibrate) }
    AlertDialog(onDismissRequest = onClose,
        title = { Text("Settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Snooze duration", style = MaterialTheme.typography.titleSmall)
                AlarmSettings.SNOOZE_OPTIONS.forEach { duration ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = minutes == duration, modifier = Modifier.semantics { contentDescription = "$duration minute snooze" }, onClick = { minutes = duration; settings.snoozeMinutes = duration })
                        Text("$duration minutes")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Vibrate with alarms", modifier = Modifier.weight(1f))
                    Switch(checked = vibrate, onCheckedChange = { vibrate = it; settings.vibrate = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Progressive alarms", modifier = Modifier.weight(1f))
                    Switch(checked = progressive, onCheckedChange = { progressive = it; settings.progressiveAlarms = it })
                }
                TextButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text("Android notification settings") }
                Text("Alarm sound uses your system alarm tone and alarm volume.", style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = { TextButton(onClick = onClose) { Text("Done") } })
}
