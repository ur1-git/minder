package com.minder.reminders.alarm

import android.content.Intent
import android.os.Bundle
import android.content.SharedPreferences
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minder.reminders.ui.theme.MinderTheme
import java.time.format.DateTimeFormatter

class RingingActivity : ComponentActivity() {
    private var alarmId by mutableStateOf("")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        alarmId = intent.getStringExtra("id").orEmpty()
        setContent {
            MinderTheme {
                val store = remember { AlarmStore(this) }
                var alarm by remember(alarmId) { mutableStateOf(store.get(alarmId)) }
                DisposableEffect(alarmId) {
                    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> alarm = store.get(alarmId) }
                    store.preferences.registerOnSharedPreferenceChangeListener(listener)
                    onDispose { store.preferences.unregisterOnSharedPreferenceChangeListener(listener) }
                }
                LaunchedEffect(alarm) { if (alarm?.state != AlarmState.RINGING) finish() }
                fun sendAction(action: String) {
                    val ringing = alarm ?: return
                    sendBroadcast(Intent(this@RingingActivity, AlarmReceiver::class.java)
                        .setAction(action).putExtra("id", ringing.id).putExtra("trigger", ringing.triggerAt()))
                }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text("IT’S TIME", color = MaterialTheme.colorScheme.primary, letterSpacing = 4.sp)
                        Spacer(Modifier.height(28.dp))
                        Text(alarm?.time?.format(DateTimeFormatter.ofPattern("HH:mm")).orEmpty(), fontSize = 80.sp)
                        Text(alarm?.label?.ifBlank { "Alarm" }.orEmpty(), fontSize = 28.sp, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(40.dp))
                        Button(onClick = { sendAction(AlarmScheduler.SNOOZE) },
                            enabled = AlarmScheduler(this@RingingActivity).canSchedule(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                            Text("Snooze ${AlarmSettings(this@RingingActivity).snoozeMinutes} min", fontSize = 20.sp)
                        }
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { sendAction(AlarmScheduler.DISMISS) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Dismiss", fontSize = 20.sp) }
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { sendAction(AlarmScheduler.MISS) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Miss", fontSize = 20.sp) }
                        Spacer(Modifier.height(12.dp))
                        Text(if (alarm?.isRepeating == true) "Dismiss to schedule the next repeat" else "Dismiss to complete and delete", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        alarmId = intent.getStringExtra("id").orEmpty()
    }
}
