package ua.rytm.app.alarm

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Rings a shift alarm: loops the alarm sound and vibrates until «Вимкнути»,
 * «Ще 10 хв» or the 10-minute timeout. The sound is played here, not by the
 * notification, because Android cuts a notification's sound when the shade
 * opens. Type systemExempted: allowed to apps holding SCHEDULE_EXACT_ALARM.
 */
class ShiftAlarmService : Service() {
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { stopSelf() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val name = intent?.getStringExtra(ShiftAlarms.EXTRA_NAME).orEmpty()
        val time = intent?.getStringExtra(ShiftAlarms.EXTRA_TIME).orEmpty()
        ShiftAlarms.ensureRingChannel(this)
        val notification = ShiftAlarms.ringingNotification(this, name, time)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(ShiftAlarms.NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            } else {
                startForeground(ShiftAlarms.NOTIFICATION_ID, notification)
            }
        } catch (_: RuntimeException) {
            // Not allowed to run in the foreground right now: let the notification ring.
            ShiftAlarms.ringByNotification(this, name, time)
            stopSelf()
            return START_NOT_STICKY
        }
        stopRinging()
        startSound()
        startVibration()
        handler.postDelayed(timeout, ShiftAlarms.RING_TIMEOUT_MS)
        return START_NOT_STICKY
    }

    private fun startSound() {
        val candidates = listOf(RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE, RingtoneManager.TYPE_NOTIFICATION)
            .mapNotNull { RingtoneManager.getDefaultUri(it) }
        player = candidates.firstNotNullOfOrNull { play(it) }
    }

    private fun play(uri: Uri): MediaPlayer? {
        val mp = MediaPlayer()
        return try {
            mp.setAudioAttributes(ShiftAlarms.ALARM_AUDIO)
            mp.setDataSource(this, uri)
            mp.isLooping = true
            mp.prepare()
            mp.start()
            mp
        } catch (_: Exception) {
            mp.release()
            null
        }
    }

    private fun startVibration() {
        val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }
        if (v == null || !v.hasVibrator()) return
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 800, 600), 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(effect, ShiftAlarms.ALARM_AUDIO)
        }
        vibrator = v
    }

    private fun stopRinging() {
        handler.removeCallbacks(timeout)
        player?.run { runCatching { stop() }; release() }
        player = null
        vibrator?.cancel()
        vibrator = null
    }

    override fun onDestroy() {
        stopRinging()
        super.onDestroy()
    }
}
