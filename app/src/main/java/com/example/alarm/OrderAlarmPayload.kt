package com.example.alarm

import android.content.Intent
import com.example.data.Order

data class OrderAlarmPayload(
    val orderId: String,
    val orderCode: String,
    val clinicName: String,
    val address: String,
    val phone: String,
    val orderType: String,
    val codAmount: Long,
    val shippingFee: Long,
    val note: String? = null,
    val isTest: Boolean = false,
    val showFullScreenNotification: Boolean = true,
) {
    fun writeToIntent(intent: Intent): Intent = intent.apply {
        putExtra(EXTRA_ORDER_ID, orderId)
        putExtra(EXTRA_ORDER_CODE, orderCode)
        putExtra(EXTRA_CLINIC_NAME, clinicName)
        putExtra(EXTRA_ADDRESS, address)
        putExtra(EXTRA_PHONE, phone)
        putExtra(EXTRA_ORDER_TYPE, orderType)
        putExtra(EXTRA_COD_AMOUNT, codAmount)
        putExtra(EXTRA_SHIPPING_FEE, shippingFee)
        putExtra(EXTRA_NOTE, note)
        putExtra(EXTRA_IS_TEST, isTest)
        putExtra(EXTRA_SHOW_FULLSCREEN_NOTIF, showFullScreenNotification)
    }

    companion object {
        const val EXTRA_ORDER_ID = "extra_order_id"
        const val EXTRA_ORDER_CODE = "extra_order_code"
        const val EXTRA_CLINIC_NAME = "extra_clinic_name"
        const val EXTRA_ADDRESS = "extra_address"
        const val EXTRA_PHONE = "extra_phone"
        const val EXTRA_ORDER_TYPE = "extra_order_type"
        const val EXTRA_COD_AMOUNT = "extra_cod_amount"
        const val EXTRA_SHIPPING_FEE = "extra_shipping_fee"
        const val EXTRA_NOTE = "extra_note"
        const val EXTRA_IS_TEST = "extra_is_test"
        const val EXTRA_SHOW_FULLSCREEN_NOTIF = "extra_show_fullscreen_notif"

        fun fromIntent(intent: Intent?): OrderAlarmPayload {
            if (intent == null) return testSample()
            return OrderAlarmPayload(
                orderId = intent.getStringExtra(EXTRA_ORDER_ID).orEmpty(),
                orderCode = intent.getStringExtra(EXTRA_ORDER_CODE) ?: "ORD-MOI",
                clinicName = intent.getStringExtra(EXTRA_CLINIC_NAME) ?: "Nha khoa / Nhà xe",
                address = intent.getStringExtra(EXTRA_ADDRESS) ?: "Đang cập nhật địa chỉ",
                phone = intent.getStringExtra(EXTRA_PHONE).orEmpty(),
                orderType = intent.getStringExtra(EXTRA_ORDER_TYPE) ?: "Lấy mẫu",
                codAmount = intent.getLongExtra(EXTRA_COD_AMOUNT, 0L),
                shippingFee = intent.getLongExtra(EXTRA_SHIPPING_FEE, 0L),
                note = intent.getStringExtra(EXTRA_NOTE)?.takeIf { it.isNotBlank() },
                isTest = intent.getBooleanExtra(EXTRA_IS_TEST, false),
                showFullScreenNotification = intent.getBooleanExtra(EXTRA_SHOW_FULLSCREEN_NOTIF, true),
            )
        }

        fun fromOrder(order: Order, showFullScreenNotification: Boolean): OrderAlarmPayload = OrderAlarmPayload(
            orderId = order.id,
            orderCode = order.orderCode.ifBlank { order.id },
            clinicName = order.clinicName,
            address = order.address,
            phone = order.phone,
            orderType = order.orderType,
            codAmount = order.codAmount,
            shippingFee = order.shippingFee,
            note = order.note?.takeIf { it.isNotBlank() },
            isTest = false,
            showFullScreenNotification = showFullScreenNotification,
        )

        fun testSample(showFullScreenNotification: Boolean = true): OrderAlarmPayload = OrderAlarmPayload(
            orderId = "test_order_preview",
            orderCode = "TEST-KENG",
            clinicName = "Nha Khoa Tâm Đức (Thử cuộc gọi)",
            address = "123 Nguyễn Trãi, Phường Bến Thành, Quận 1, TP.HCM",
            phone = "0909123456",
            orderType = "Lấy mẫu",
            codAmount = 850_000L,
            shippingFee = 35_000L,
            note = "Gọi trước khi tới 5 phút • Chuông keng sẽ kêu liên tục tới khi bấm Nhận hoặc Từ chối",
            isTest = true,
            showFullScreenNotification = showFullScreenNotification,
        )
    }
}
