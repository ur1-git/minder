package com.minder.reminders.alarm

import android.app.*
import android.content.Context
import android.content.Intent
import android.media.*
import android.net.Uri
import android.os.*
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import com.minder.reminders.R

/** A foreground service owns ringing; the activity can close without silencing the alarm. */
class AlarmService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var fallback: ToneGenerator? = null
    private var progressive = false
    private var soundStarted = 0L
    private var fallbackVolume = -1

    private fun volume(): Float {
        if (!progressive) return 1f
        val progress = ((SystemClock.elapsedRealtime() - soundStarted) / 30_000f).coerceIn(0f, 1f)
        return 0.1f + 0.9f * progress
    }

    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var focus: AudioFocusRequest? = null
    private val posted = mutableSetOf<Int>()
    private var foregroundId = SERVICE_ID
    private val tick = object : Runnable {
        override fun run() { reconcile(); if (posted.isNotEmpty()) handler.postDelayed(this, 1000) }
    }
    private val fallbackTick = object : Runnable {
        override fun run() {
            val percent = (volume() * 100).toInt()
            if (percent != fallbackVolume) {
                fallback?.release()
                fallback = ToneGenerator(AudioManager.STREAM_ALARM, percent)
                fallbackVolume = percent
            }
            fallback?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 800)
            if (fallback != null) handler.postDelayed(this, 1500)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(CHANNEL, "Ringing alarms", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Time-sensitive alarms with a full-screen dismiss screen"
            setSound(null, null) // Sound is owned by the service, on the alarm audio stream.
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Meet the foreground deadline even if a dismiss raced with startup.
        val first = AlarmStore(this).all().firstOrNull { it.state == AlarmState.RINGING }
        Log.i("AlarmDelivery", "Service start: ringing=${first != null}")
        if (first != null) {
            foregroundId = notificationId(first.id)
            startForeground(foregroundId, notification(first))
            posted.add(foregroundId)
        } else {
            startForeground(SERVICE_ID, NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_alarm).setContentTitle("Alarm")
                .setCategory(NotificationCompat.CATEGORY_ALARM).setOngoing(true).build())
        }
        handler.removeCallbacks(tick)
        tick.run()
        return START_STICKY
    }

    private fun reconcile() {
        val store = AlarmStore(this)
        val now = System.currentTimeMillis()
        store.all().filter { it.state == AlarmState.RINGING && now >= it.startedAt + AlarmPolicy.RING_DURATION }
            .forEach { AlarmScheduler(this).finishOccurrence(it, now) }
        val alarms = store.all().filter { it.state == AlarmState.RINGING }
        val notifications = getSystemService(NotificationManager::class.java)
        val active = alarms.map { notificationId(it.id) }.toSet()
        if (alarms.isEmpty()) { Log.i("AlarmDelivery", "No ringing alarms; stopping"); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return }
        if (foregroundId !in active) {
            val first = alarms.first()
            foregroundId = notificationId(first.id)
            startForeground(foregroundId, notification(first))
            posted.add(foregroundId)
        }
        (posted - active).forEach { notifications.cancel(it) }
        posted.retainAll(active)
        alarms.forEach { alarm ->
            val id = notificationId(alarm.id)
            if (id !in posted) {
                notifications.notify(id, notification(alarm))
                posted.add(id)
            }
        }
        if (wakeLock?.isHeld != true) {
            wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "minder:ringing")
                .apply { acquire(AlarmPolicy.RING_DURATION + 60_000) }
        }
        if (player == null && fallback == null) startSound()
        else if (progressive) volume().let { player?.setVolume(it, it) }
    }

    private fun notification(alarm: Alarm): Notification {
        val screen = screenIntent(this, alarm.id)
        val dismiss = PendingIntent.getBroadcast(this, 0, Intent(this, AlarmReceiver::class.java)
            .setAction(AlarmScheduler.DISMISS).setData(Uri.parse("minder://dismiss/${alarm.id}"))
            .putExtra("id", alarm.id).putExtra("trigger", alarm.triggerAt()), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val snooze = PendingIntent.getBroadcast(this, 0, Intent(this, AlarmReceiver::class.java)
            .setAction(AlarmScheduler.SNOOZE).setData(Uri.parse("minder://snooze/${alarm.id}"))
            .putExtra("id", alarm.id).putExtra("trigger", alarm.triggerAt()), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val trigger = alarm.triggerAt()
        val miss = PendingIntent.getBroadcast(this, 0, Intent(this, AlarmReceiver::class.java)
            .setAction(AlarmScheduler.MISS).setData("minder://miss/${alarm.id}/$trigger".toUri())
            .putExtra("id", alarm.id).putExtra("trigger", trigger), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(alarm.label.ifBlank { "Alarm" }).setContentText("Time’s up · Tap to open")
            .setCategory(NotificationCompat.CATEGORY_ALARM).setPriority(NotificationCompat.PRIORITY_MAX)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(screen).setFullScreenIntent(screen, true)
            .addAction(0, "Snooze ${AlarmSettings(this).snoozeMinutes} min", snooze)
            .addAction(0, "Dismiss", dismiss)
            .addAction(0, "Miss", miss).build()
    }

    private fun startSound() {
        progressive = AlarmSettings(this).progressiveAlarms
        soundStarted = SystemClock.elapsedRealtime()
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        val audio = getSystemService(AudioManager::class.java)
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes).setOnAudioFocusChangeListener { }.build()
            .also { audio.requestAudioFocus(it) }
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        try {
            player = MediaPlayer()
            player?.let { media ->
                media.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
                media.setAudioAttributes(attributes)
                media.setDataSource(this, sound)
                media.isLooping = true
                media.prepare()
                volume().let { media.setVolume(it, it) }
                media.start()
                Log.i("AlarmDelivery", "Alarm audio playing=${media.isPlaying}")
            }
        } catch (error: Exception) {
            Log.e("AlarmDelivery", "Alarm ringtone failed; using fallback", error)
            player?.release(); player = null
            fallbackTick.run()
        }
        @Suppress("DEPRECATION")
        vibrator = getSystemService(VIBRATOR_SERVICE) as Vibrator
        if (AlarmSettings(this).vibrate) vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 500), 0), attributes)
    }

    override fun onDestroy() {
        Log.i("AlarmDelivery", "Service destroyed")
        handler.removeCallbacksAndMessages(null)
        player?.release(); player = null
        fallback?.release(); fallback = null
        vibrator?.cancel()
        focus?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        if (wakeLock?.isHeld == true) wakeLock?.release()
        posted.forEach { getSystemService(NotificationManager::class.java).cancel(it) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null

    companion object {
        private const val CHANNEL = "ringing_alarms"
        private const val SERVICE_ID = 1
        fun notificationId(id: String) = (id.hashCode() and 0x3fffffff) + 100
        fun screenIntent(context: Context, id: String): PendingIntent {
            val intent = Intent(context, RingingActivity::class.java).setData(Uri.parse("minder://ring/$id"))
                .putExtra("id", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val options = if (Build.VERSION.SDK_INT >= 35) ActivityOptions.makeBasic().apply {
                setPendingIntentCreatorBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            }.toBundle() else null
            return PendingIntent.getActivity(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE, options)
        }
        fun resumeIfRinging(context: Context) {
            if (AlarmStore(context).all().any { it.state == AlarmState.RINGING }) {
                androidx.core.content.ContextCompat.startForegroundService(context, Intent(context, AlarmService::class.java))
            }
        }

        fun refresh(context: Context) {
            val store = AlarmStore(context)
            if (store.all().none { it.state == AlarmState.RINGING }) {
                context.stopService(Intent(context, AlarmService::class.java))
            }
            // A running service reconciles overlapping alarms on its next tick.
        }
    }
}
