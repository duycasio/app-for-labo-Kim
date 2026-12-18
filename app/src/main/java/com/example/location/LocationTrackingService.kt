package com.example.location

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.alarm.IncomingOrderCoordinator
import com.example.data.FirestoreListenerRegistry
import com.example.data.ShipperRepository
import com.example.data.buildShipperIdentifiers
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class LocationTrackingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var fusedClient: FusedLocationProviderClient
    private lateinit var repository: ShipperRepository
    private var lastUploadedLocation: Location? = null
    private var lastUploadEpochMs: Long = 0L
    private var ordersMonitorJob: Job? = null
    private val authStateListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        if (firebaseAuth.currentUser == null) {
            Log.d(TAG, "Phát hiện đăng xuất, hủy listener orders & dừng LocationTrackingService")
            FirestoreListenerRegistry.removeAll()
            stopTrackingAndSelf()
        }
    }

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val location = result.lastLocation ?: return
            val now = System.currentTimeMillis()
            val prev = lastUploadedLocation
            val elapsed = now - lastUploadEpochMs
            val distance = prev?.distanceTo(location) ?: Float.MAX_VALUE

            // Upload every 15-20s or when moved >= 50 meters
            if (prev == null || elapsed >= 15_000L || distance >= 50f) {
                lastUploadedLocation = location
                lastUploadEpochMs = now
                val uid = Firebase.auth.currentUser?.uid ?: return
                serviceScope.launch {
                    repository.updateLocation(uid, location.latitude, location.longitude)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        repository = ShipperRepository(applicationContext)
        Firebase.auth.addAuthStateListener(authStateListener)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTrackingAndSelf()
            return START_NOT_STICKY
        }

        val hasFine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val hasLocation = hasFine || hasCoarse

        createNotificationChannel()
        val notification = buildTrackingNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val fgsType = if (hasLocation) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        if (hasLocation) {
            startLocationUpdates()
        } else {
            Log.w(TAG, "Chưa có quyền GPS, chỉ chạy lắng nghe đơn hàng realtime ngầm")
        }
        startOrdersMonitoring()
        return START_STICKY
    }

    private fun startOrdersMonitoring() {
        if (ordersMonitorJob?.isActive == true) return
        val user = Firebase.auth.currentUser ?: return
        val sessionUid = user.uid
        ordersMonitorJob = serviceScope.launch {
            try {
                FirestoreListenerRegistry.ensureFreshIdToken(user)
                if (Firebase.auth.currentUser?.uid != sessionUid) return@launch
                val shipper = repository.findShipperDocument(sessionUid, user.email)
                if (shipper == null || shipper.isAdmin || shipper.isLocked) return@launch
                if (Firebase.auth.currentUser?.uid != sessionUid) return@launch
                val expectedLaboId = shipper.laboId.trim()
                val identifiers = buildShipperIdentifiers(
                    currentUserId = sessionUid,
                    userEmail = user.email,
                    userDisplayName = user.displayName,
                    shipper = shipper,
                )
                repository.observeOrders(identifiers, expectedLaboId = expectedLaboId)
                    .collectLatest { feed ->
                        if (Firebase.auth.currentUser?.uid == sessionUid && feed.firestoreError == null) {
                            IncomingOrderCoordinator.processOrdersSnapshot(applicationContext, feed.orders)
                        }
                    }
            } catch (e: Exception) {
                Log.w(TAG, "Dừng theo dõi đơn hàng trong LocationTrackingService: ${e.message}")
            }
        }
    }

    private fun startLocationUpdates() {
        val hasFine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasFine && !hasCoarse) {
            return
        }

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 15_000L)
            .setMinUpdateIntervalMillis(15_000L)
            .setMaxUpdateDelayMillis(20_000L)
            .setMinUpdateDistanceMeters(0f)
            .build()

        try {
            fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException khi bật GPS", e)
        }
    }

    private fun stopTrackingAndSelf() {
        ordersMonitorJob?.cancel()
        ordersMonitorJob = null
        try {
            fusedClient.removeLocationUpdates(locationCallback)
        } catch (_: Exception) {
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.location_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.location_channel_desc)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildTrackingNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            201,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Labo Shipper • Đang trực tuyến")
            .setContentText("Đang chia sẻ vị trí GPS trực tiếp cho văn phòng")
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    override fun onDestroy() {
        Firebase.auth.removeAuthStateListener(authStateListener)
        ordersMonitorJob?.cancel()
        ordersMonitorJob = null
        try {
            fusedClient.removeLocationUpdates(locationCallback)
        } catch (_: Exception) {
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "LocationTrackingService"
        const val CHANNEL_ID = "labo_shipper_location_v1"
        const val NOTIFICATION_ID = 9002
        const val ACTION_START = "com.example.location.START"
        const val ACTION_STOP = "com.example.location.STOP"

        fun start(context: Context) {
            val intent = Intent(context, LocationTrackingService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            try {
                val intent = Intent(context, LocationTrackingService::class.java).apply {
                    action = ACTION_STOP
                }
                context.startService(intent)
            } catch (e: Exception) {
                Log.d(TAG, "Không thể gửi ACTION_STOP (service có thể chưa chạy): ${e.message}")
            }
        }
    }
}
