package com.example.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.example.data.ShipperRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class OrderAlarmActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val payload = OrderAlarmPayload.fromIntent(intent)
        OrderAlarmService.stop(context)

        if (payload.isTest || payload.orderId.isBlank() || Firebase.auth.currentUser == null) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = ShipperRepository(appContext)
                val result = when (intent.action) {
                    ACTION_ACCEPT_ORDER -> repo.acceptOrder(payload.orderId)
                    ACTION_REJECT_ORDER -> repo.rejectOrder(
                        payload.orderId,
                        "Shipper từ chối nhanh từ thông báo",
                    )
                    else -> Result.success(Unit)
                }
                result.onFailure { err ->
                    Handler(Looper.getMainLooper()).post {
                        Toast.makeText(
                            appContext,
                            "Lỗi cập nhật đơn ${payload.orderCode}: ${err.localizedMessage ?: "Không thể cập nhật Firestore"}",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_ACCEPT_ORDER = "com.example.alarm.ACTION_ACCEPT_ORDER"
        const val ACTION_REJECT_ORDER = "com.example.alarm.ACTION_REJECT_ORDER"
    }
}
