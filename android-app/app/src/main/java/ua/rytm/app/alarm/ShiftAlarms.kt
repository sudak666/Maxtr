package ua.rytm.app.alarm

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import ua.rytm.app.MainActivity
import ua.rytm.app.R
import ua.rytm.app.RytmApplication
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Alarm before a shift (Supershift's "Shift Alarms"): a time per shift type,
 * set on this phone only. One system alarm clock is kept for the next ringing
 * shift and moved whenever the calendar, the types or the times change.
 *
 * It rings from [ShiftAlarmService], which plays the alarm sound itself:
 * Android silences a notification's own sound as soon as the shade is opened.
 * A full-screen alarm needs USE_FULL_SCREEN_INTENT, which Play grants only to
 * clock and calling apps, so the alarm is a heads-up notification.
 */
object ShiftAlarms {
    const val CHANNEL_ID = "shift_alarm"
    const val RING_CHANNEL_ID = "shift_alarm_ring"
    const val ACTION_FIRE = "ua.rytm.app.alarm.FIRE"
    const val ACTION_SNOOZE = "ua.rytm.app.alarm.SNOOZE"
    const val ACTION_DISMISS = "ua.rytm.app.alarm.DISMISS"
    const val EXTRA_NAME = "name"
    const val EXTRA_TIME = "time"
    const val SNOOZE_MINUTES = 10L
    internal const val NOTIFICATION_ID = 7301
    private const val RC_NEXT = 7301
    private const val RC_SNOOZED = 7302
    private const val RC_SNOOZE_ACTION = 7303
    private const val RC_DISMISS_ACTION = 7304
    private const val RC_OPEN = 7305
    internal const val RING_TIMEOUT_MS = 10 * 60_000L
    private val TIME = DateTimeFormatter.ofPattern("HH:mm")

    fun canScheduleExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun notificationsAllowed(context: Context): Boolean =
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** Keeps the next alarm in step with everything it depends on, while the process lives. */
    @OptIn(FlowPreview::class)
    fun observe(app: RytmApplication) {
        val auth = callbackFlow {
            val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser?.uid) }
            FirebaseAuth.getInstance().addAuthStateListener(listener)
            awaitClose { FirebaseAuth.getInstance().removeAuthStateListener(listener) }
        }
        combine(
            auth,
            app.shiftsRepository.shiftTypes,
            app.shiftsRepository.shiftsByDate,
            app.shiftsRepository.autoFillSchedule,
            app.settingsStore.shiftAlarmEntries,
        ) { _, _, _, _, _ -> }
            .debounce(1_000)
            .onEach { runCatching { reschedule(app) } }
            .launchIn(app.appScope)
    }

    suspend fun reschedule(app: RytmApplication) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        val planned = uid?.let {
            val profileId = app.activeProfileStore.getActiveProfileId(uid)
            val dataUid = app.activeProfileStore.getActiveProfileOwnerUid(uid) ?: uid
            val alarms = app.settingsStore.shiftAlarms(dataUid, profileId).first()
            if (alarms.isEmpty()) null else ShiftAlarmPlanner.next(
                LocalDateTime.now(),
                app.shiftsRepository.shiftsByDate.first(),
                app.shiftsRepository.shiftTypes.first(),
                app.shiftsRepository.autoFillSchedule.first(),
                alarms,
            )
        }
        set(app, planned)
    }

    private fun set(context: Context, planned: PlannedShiftAlarm?) {
        val am = context.getSystemService(AlarmManager::class.java)
        if (planned == null || !canScheduleExact(context)) {
            am.cancel(fireIntent(context, RC_NEXT, "", ""))
            return
        }
        val millis = planned.at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        setAlarmClock(context, millis, fireIntent(context, RC_NEXT, planned.typeName, planned.at.format(TIME)))
    }

    private fun setAlarmClock(context: Context, millis: Long, operation: PendingIntent) {
        val show = PendingIntent.getActivity(context, RC_OPEN, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // SecurityException when exact alarms were revoked a moment ago.
        runCatching { context.getSystemService(AlarmManager::class.java).setAlarmClock(AlarmManager.AlarmClockInfo(millis, show), operation) }
    }

    private fun fireIntent(context: Context, requestCode: Int, name: String, time: String): PendingIntent =
        PendingIntent.getBroadcast(
            context, requestCode,
            Intent(context, ShiftAlarmReceiver::class.java).setAction(ACTION_FIRE).putExtra(EXTRA_NAME, name).putExtra(EXTRA_TIME, time),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun actionIntent(context: Context, action: String, requestCode: Int, name: String, time: String): PendingIntent =
        PendingIntent.getBroadcast(
            context, requestCode,
            Intent(context, ShiftAlarmReceiver::class.java).setAction(action).putExtra(EXTRA_NAME, name).putExtra(EXTRA_TIME, time),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    fun snooze(context: Context, name: String, time: String) {
        dismiss(context)
        if (!canScheduleExact(context)) return
        val millis = System.currentTimeMillis() + SNOOZE_MINUTES * 60_000
        setAlarmClock(context, millis, fireIntent(context, RC_SNOOZED, name, time))
    }

    fun dismiss(context: Context) {
        context.stopService(Intent(context, ShiftAlarmService::class.java))
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    /** Silent channel: the service plays the sound, so opening the shade cannot cut it. */
    internal fun ensureRingChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(RING_CHANNEL_ID, context.getString(R.string.shift_alarm_channel), NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(channel)
        // The old sounding channel only comes back if the service ever fails to start.
        nm.deleteNotificationChannel(CHANNEL_ID)
    }

    private fun ensureSoundChannel(context: Context) {
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val channel = NotificationChannel(CHANNEL_ID, context.getString(R.string.shift_alarm_channel), NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(sound, ALARM_AUDIO)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 800, 600, 800)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    internal val ALARM_AUDIO: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private fun builder(context: Context, channelId: String, name: String, time: String): NotificationCompat.Builder {
        val open = PendingIntent.getActivity(
            context, RC_OPEN,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val dismiss = actionIntent(context, ACTION_DISMISS, RC_DISMISS_ACTION, name, time)
        return NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_rytm)
            .setColor(ContextCompat.getColor(context, R.color.ic_launcher_background))
            .setContentTitle(name.ifBlank { context.getString(R.string.shift_alarm_label) })
            .setContentText(context.getString(R.string.shift_alarm_text, time))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.shift_alarm_dismiss), dismiss)
            .addAction(0, context.getString(R.string.shift_alarm_snooze, SNOOZE_MINUTES.toInt()), actionIntent(context, ACTION_SNOOZE, RC_SNOOZE_ACTION, name, time))
    }

    /** The service's notification: stays until «Вимкнути», «Ще 10 хв» or the timeout; a swipe (Android 14+) also silences. */
    internal fun ringingNotification(context: Context, name: String, time: String): Notification =
        builder(context, RING_CHANNEL_ID, name, time)
            .setOngoing(true)
            .setDeleteIntent(actionIntent(context, ACTION_DISMISS, RC_DISMISS_ACTION, name, time))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()

    fun ring(context: Context, name: String, time: String) {
        if (!notificationsAllowed(context)) return
        // systemExempted is allowed only while the exact-alarm permission is held.
        if (canScheduleExact(context)) {
            val intent = Intent(context, ShiftAlarmService::class.java).putExtra(EXTRA_NAME, name).putExtra(EXTRA_TIME, time)
            val started = runCatching { ContextCompat.startForegroundService(context, intent) }.isSuccess
            if (started) return
        }
        ringByNotification(context, name, time)
    }

    /**
     * Fallback when the service cannot start: the notification itself rings.
     * Android silences a notification's sound when the shade is opened, which
     * is why this is not the main path.
     */
    internal fun ringByNotification(context: Context, name: String, time: String) {
        ensureSoundChannel(context)
        val notification = builder(context, CHANNEL_ID, name, time)
            .setAutoCancel(true)
            .setTimeoutAfter(RING_TIMEOUT_MS)
            .build()
        // Repeats the sound until it is dismissed, opened or times out.
        notification.flags = notification.flags or Notification.FLAG_INSISTENT
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS revoked between the check above and here.
        }
    }
}

private fun BroadcastReceiver.runAsync(block: suspend () -> Unit) {
    val pending = goAsync()
    CoroutineScope(Dispatchers.IO).launch {
        try { runCatching { block() } } finally { pending.finish() }
    }
}

/** The app's own alarm actions; not exported. */
class ShiftAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val name = intent.getStringExtra(ShiftAlarms.EXTRA_NAME).orEmpty()
        val time = intent.getStringExtra(ShiftAlarms.EXTRA_TIME).orEmpty()
        when (intent.action) {
            ShiftAlarms.ACTION_FIRE -> {
                // A signed-out phone keeps no alarms; the reschedule below cancels it.
                if (FirebaseAuth.getInstance().currentUser != null) ShiftAlarms.ring(context, name, time)
                val app = context.applicationContext as RytmApplication
                runAsync { ShiftAlarms.reschedule(app) }
            }
            ShiftAlarms.ACTION_SNOOZE -> ShiftAlarms.snooze(context, name, time)
            ShiftAlarms.ACTION_DISMISS -> ShiftAlarms.dismiss(context)
        }
    }
}

/** System events that clear or shift alarms: reboot, app update, clock or zone change, permission change. */
class ShiftAlarmRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as RytmApplication
        runAsync { ShiftAlarms.reschedule(app) }
    }
}
