package com.example.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.formatVnd

class OrderAlarmService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_ALARM -> {
                stopAlarmAndSelf()
                return START_NOT_STICKY
            }
            else -> {
                val payload = OrderAlarmPayload.fromIntent(intent)
                createAlarmNotificationChannel(this)
                val notification = buildAlarmNotification(this, payload)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceCompat.startForeground(
                        this,
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                AlarmAudioController.start(applicationContext)
                launchIncomingActivityIfPermitted(this, payload)
                return START_STICKY
            }
        }
    }

    private fun stopAlarmAndSelf() {
        AlarmAudioController.stop()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        stopSelf()
    }

    override fun onDestroy() {
        AlarmAudioController.stop()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "OrderAlarmService"
        const val CHANNEL_ID = "labo_new_order_alarm_keng_v3"
        const val NOTIFICATION_ID = 9001
        const val ACTION_START_ALARM = "com.example.alarm.START_ALARM"
        const val ACTION_STOP_ALARM = "com.example.alarm.STOP_ALARM"
        private const val REQUEST_FULL_SCREEN = 101
        private const val REQUEST_ACCEPT = 102
        private const val REQUEST_REJECT = 103

        fun start(context: Context, payload: OrderAlarmPayload) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, OrderAlarmService::class.java).apply {
                action = ACTION_START_ALARM
                payload.writeToIntent(this)
            }
            try {
                ContextCompat.startForegroundService(appContext, intent)
            } catch (e: Exception) {
                Log.w(TAG, "Không thể chạy ForegroundService từ nền, dùng fallback notification + audio", e)
                AlarmAudioController.start(appContext)
                postFallbackNotification(appContext, payload)
                launchIncomingActivityIfPermitted(appContext, payload)
            }
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            AlarmAudioController.stop()
            try {
                appContext.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
            } catch (_: Exception) {
            }
            try {
                appContext.stopService(Intent(appContext, OrderAlarmService::class.java))
            } catch (_: Exception) {
            }
        }

        private fun launchIncomingActivityIfPermitted(context: Context, payload: OrderAlarmPayload) {
            val canOverlay = Settings.canDrawOverlays(context)
            val isForeground = AppVisibilityTracker.isAppForeground(context)
            if (isForeground || canOverlay) {
                try {
                    val activityIntent = buildIncomingOrderIntent(context, payload)
                    context.startActivity(activityIntent)
                } catch (e: Exception) {
                    Log.w(TAG, "Không thể mở trực tiếp IncomingOrderActivity: ${e.message}")
                }
            }
        }

        fun buildIncomingOrderIntent(context: Context, payload: OrderAlarmPayload): Intent {
            return Intent(context, IncomingOrderActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                payload.writeToIntent(this)
            }
        }

        private fun postFallbackNotification(context: Context, payload: OrderAlarmPayload) {
            try {
                createAlarmNotificationChannel(context)
                val manager = context.getSystemService(NotificationManager::class.java) ?: return
                val notification = buildAlarmNotification(context, payload)
                manager.notify(NOTIFICATION_ID, notification)
            } catch (se: SecurityException) {
                Log.w(TAG, "Thiếu quyền POST_NOTIFICATIONS để hiện thông báo dự phòng", se)
            } catch (e: Exception) {
                Log.w(TAG, "Lỗi gửi thông báo dự phòng", e)
            }
        }

        fun createAlarmNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(NotificationManager::class.java) ?: return
                val alarmAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val soundUri = AlarmAudioController.defaultAlarmUri(context)

                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.alarm_channel_name),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = context.getString(R.string.alarm_channel_desc)
                    enableLights(true)
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 650L, 350L, 650L, 350L)
                    setBypassDnd(true)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    if (soundUri != null) {
                        setSound(soundUri, alarmAttrs)
                    }
                }
                manager.createNotificationChannel(channel)
            }
        }

        fun buildAlarmNotification(context: Context, payload: OrderAlarmPayload): Notification {
            val fullScreenIntent = buildIncomingOrderIntent(context, payload)
            val fullScreenPendingIntent = PendingIntent.getActivity(
                context,
                REQUEST_FULL_SCREEN,
                fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val acceptIntent = Intent(context, OrderAlarmActionReceiver::class.java).apply {
                action = OrderAlarmActionReceiver.ACTION_ACCEPT_ORDER
                payload.writeToIntent(this)
            }
            val acceptPendingIntent = PendingIntent.getBroadcast(
                context,
                REQUEST_ACCEPT,
                acceptIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val rejectIntent = Intent(context, OrderAlarmActionReceiver::class.java).apply {
                action = OrderAlarmActionReceiver.ACTION_REJECT_ORDER
                payload.writeToIntent(this)
            }
            val rejectPendingIntent = PendingIntent.getBroadcast(
                context,
                REQUEST_REJECT,
                rejectIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val codText = if (payload.codAmount > 0L) " • COD: ${formatVnd(payload.codAmount)}" else ""
            val contentText = "${payload.orderType}$codText\n${payload.address}"

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("ĐƠN MỚI: ${payload.clinicName}")
                .setContentText("${payload.orderType}$codText • ${payload.address}")
                .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(fullScreenPendingIntent)
                .setFullScreenIntent(fullScreenPendingIntent, true)
                .addAction(0, context.getString(R.string.order_accept), acceptPendingIntent)
                .addAction(0, context.getString(R.string.order_reject), rejectPendingIntent)

            return builder.build()
        }
    }
}
