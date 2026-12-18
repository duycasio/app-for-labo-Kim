package com.example.fcm

import android.util.Log
import com.example.alarm.IncomingOrderCoordinator
import com.example.alarm.OrderAlarmPayload
import com.example.data.ShipperRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ShipperFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "FCM token refreshed")
        val uid = Firebase.auth.currentUser?.uid ?: return
        CoroutineScope(Dispatchers.IO).launch {
            ShipperRepository(applicationContext).updateFcmToken(uid, token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        if (data.isEmpty()) return

        val type = data["type"].orEmpty()
        if (type == "NEW_ORDER") {
            val payload = OrderAlarmPayload(
                orderId = data["orderId"].orEmpty(),
                orderCode = data["orderCode"] ?: "ORD-MOI",
                clinicName = data["clinicName"] ?: data["title"] ?: "Nha khoa / Nhà xe",
                address = data["address"] ?: "Vui lòng mở app xem địa chỉ",
                phone = data["phone"].orEmpty(),
                orderType = data["orderType"] ?: "Lấy mẫu",
                codAmount = data["codAmount"]?.toLongOrNull() ?: 0L,
                shippingFee = data["shippingFee"]?.toLongOrNull() ?: 0L,
                note = (data["note"] ?: data["ghiChu"])?.takeIf { it.isNotBlank() },
                isTest = false,
            )
            IncomingOrderCoordinator.onFcmNewOrder(applicationContext, payload)
        }
    }

    companion object {
        private const val TAG = "ShipperFcmService"
    }
}
