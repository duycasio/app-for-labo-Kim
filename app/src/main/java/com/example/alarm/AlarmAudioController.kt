package com.example.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

import com.example.R

/**
 * Plays continuous looping "KENG!" metallic bell sound from res/raw/order_keng.wav
 * (fallback to Android default alarm/ringtone/notification/ToneGenerator) on AudioAttributes.USAGE_ALARM.
 */
object AlarmAudioController {

    private const val TAG = "AlarmAudioController"
    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var toneGenerator: ToneGenerator? = null
    private var toneHandler: Handler? = null
    private var toneRunnable: Runnable? = null

    fun defaultAlarmUri(context: Context? = null): Uri? {
        if (context != null) {
            return Uri.parse("android.resource://${context.packageName}/${R.raw.order_keng}")
        }
        return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    }

    @Synchronized
    fun start(context: Context) {
        val appContext = context.applicationContext
        acquireWakeLock(appContext)
        startSound(appContext)
        startVibration(appContext)
    }

    @Synchronized
    fun stop() {
        stopSound()
        stopVibration()
        releaseWakeLock()
    }

    private fun startSound(appContext: Context) {
        stopSound()
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        // 1. Primary: bundled loud metallic bell "KENG!" (res/raw/order_keng.wav)
        if (tryStartRawKeng(appContext, attributes)) {
            return
        }

        // 2. Fallback: Android system default alarm / ringtone / notification
        val candidateUris = listOfNotNull(
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
        ).distinct()

        for (uri in candidateUris) {
            var player: MediaPlayer? = null
            try {
                player = MediaPlayer().apply {
                    setAudioAttributes(attributes)
                    setDataSource(appContext, uri)
                    isLooping = true
                    setVolume(1.0f, 1.0f)
                    prepare()
                    start()
                }
                mediaPlayer = player
                Log.d(TAG, "Đang phát chuông báo thức dự phòng hệ thống: $uri")
                return
            } catch (e: Exception) {
                Log.w(TAG, "Không phát được URI $uri: ${e.message}")
                try {
                    player?.release()
                } catch (_: Exception) {
                }
            }
        }

        startToneFallback()
    }

    private fun tryStartRawKeng(appContext: Context, attributes: AudioAttributes): Boolean {
        var player: MediaPlayer? = null
        return try {
            val afd = appContext.resources.openRawResourceFd(R.raw.order_keng)
            afd.use {
                player = MediaPlayer().apply {
                    setAudioAttributes(attributes)
                    setDataSource(it.fileDescriptor, it.startOffset, it.length)
                    isLooping = true
                    setVolume(1.0f, 1.0f)
                    prepare()
                    start()
                }
            }
            mediaPlayer = player
            Log.d(TAG, "Đang phát chuông keng (R.raw.order_keng) lặp lại liên tục trên USAGE_ALARM")
            true
        } catch (e: Exception) {
            Log.w(TAG, "Không phát được R.raw.order_keng: ${e.message}")
            try {
                player?.release()
            } catch (_: Exception) {
            }
            false
        }
    }

    private fun startToneFallback() {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_ALARM, 100)
            toneGenerator = tg
            val handler = Handler(Looper.getMainLooper())
            toneHandler = handler
            val runnable = object : Runnable {
                override fun run() {
                    try {
                        toneGenerator?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 600)
                        handler.postDelayed(this, 900L)
                    } catch (_: Exception) {
                    }
                }
            }
            toneRunnable = runnable
            handler.post(runnable)
            Log.d(TAG, "Đang phát chuông dự phòng qua ToneGenerator STREAM_ALARM")
        } catch (e: Exception) {
            Log.e(TAG, "Không thể phát âm thanh báo thức dự phòng", e)
        }
    }

    private fun stopSound() {
        try {
            mediaPlayer?.apply {
                if (isPlaying) stop()
                release()
            }
        } catch (_: Exception) {
        } finally {
            mediaPlayer = null
        }

        toneRunnable?.let { toneHandler?.removeCallbacks(it) }
        toneRunnable = null
        toneHandler = null
        try {
            toneGenerator?.stopTone()
            toneGenerator?.release()
        } catch (_: Exception) {
        } finally {
            toneGenerator = null
        }
    }

    private fun startVibration(appContext: Context) {
        stopVibration()
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = appContext.getSystemService(VibratorManager::class.java)
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

        val pattern = longArrayOf(0L, 600L, 300L, 600L, 300L)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = VibrationEffect.createWaveform(pattern, 0)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val attrs = android.os.VibrationAttributes.Builder()
                        .setUsage(android.os.VibrationAttributes.USAGE_ALARM)
                        .build()
                    vibrator?.vibrate(effect, attrs)
                } else {
                    @Suppress("DEPRECATION")
                    val audioAttrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .build()
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(effect, audioAttrs)
                }
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(pattern, 0)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Rung thất bại", e)
        }
    }

    private fun stopVibration() {
        try {
            vibrator?.cancel()
        } catch (_: Exception) {
        }
    }

    private fun acquireWakeLock(appContext: Context) {
        if (wakeLock?.isHeld == true) return
        val pm = appContext.getSystemService(PowerManager::class.java)
        wakeLock = pm?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "LaboShipper::OrderAlarmWakeLock",
        )?.apply {
            acquire(5 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        } finally {
            wakeLock = null
        }
    }
}
