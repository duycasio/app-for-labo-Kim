package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName
import com.google.firebase.firestore.ServerTimestamp
import java.text.NumberFormat
import java.util.Locale

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

object ShipperStatus {
    const val ACTIVE = "Hoạt động"
    const val LOCKED = "Khóa"
}

object OrderStatus {
    const val PENDING = "Chờ nhận"
    const val ACCEPTED = "Đang đi"
    const val PICKED_UP = "Đã lấy hàng"
    const val DELIVERED = "Đã giao hàng"
    const val COMPLETED = "Hoàn thành"
    const val REJECTED = "Từ chối"
}

object OrderType {
    const val PICKUP_SAMPLE = "Lấy mẫu"
    const val DELIVERY = "Giao hàng"
    const val BUS_STATION = "Gửi nhà xe"
}

@Keep
@IgnoreExtraProperties
data class Labo(
    @DocumentId val id: String = "",
    val name: String = "",
    val address: String = "",
    val phone: String? = null,
    val lat: Double? = null,
    val lng: Double? = null,
    val isFallbackDefault: Boolean = false,
) {
    val displayName: String
        get() = name.ifBlank { "Labo $id" }

    companion object {
        const val DEFAULT_ID = "default_labo"
        const val DEFAULT_NAME = "Văn phòng Labo (Mặc định)"
        const val DEFAULT_ADDRESS = "Văn phòng Labo Nha Khoa"
        const val DEFAULT_LAT = 10.776889
        const val DEFAULT_LNG = 106.700806

        fun fallbackDefault(): Labo = Labo(
            id = DEFAULT_ID,
            name = DEFAULT_NAME,
            address = DEFAULT_ADDRESS,
            lat = DEFAULT_LAT,
            lng = DEFAULT_LNG,
            isFallbackDefault = true,
        )
    }
}

@Keep
@IgnoreExtraProperties
data class Shipper(
    @DocumentId val id: String = "",
    val uid: String = "",
    val name: String = "",
    val phone: String? = null,
    val email: String? = null,
    val role: String? = null,
    val laboId: String = "",
    val status: String? = null,
    val accountStatus: String? = null,
    val activeOrderCount: Long = 0L,
    val fcmToken: String? = null,
    val lat: Double? = null,
    val lng: Double? = null,
    @get:PropertyName("isOnline")
    @PropertyName("isOnline")
    val online: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val displayName: String
        get() = name.ifBlank { email?.substringBefore("@")?.takeIf { it.isNotBlank() } ?: "Shipper Labo" }

    val isAdmin: Boolean
        get() = role?.trim()?.lowercase() == "admin"

    val isLocked: Boolean
        get() {
            val acct = accountStatus?.trim()?.lowercase()
            val st = status?.trim()?.lowercase()
            return acct == "khóa" || acct == "khoa" || acct == "locked" || acct == "blocked" || acct == "disabled" ||
                st == "khóa" || st == "khoa" || st == "locked" || st == "blocked" || st == "disabled"
        }
}

@Keep
@IgnoreExtraProperties
data class Order(
    @DocumentId val id: String = "",
    val orderCode: String = "",
    val laboId: String = "",
    val shipperId: String = "",
    val clinicName: String = "",
    val address: String = "",
    val phone: String = "",
    val orderType: String = OrderType.PICKUP_SAMPLE,
    val status: String = OrderStatus.PENDING,
    val shippingFee: Long = 0L,
    val codAmount: Long = 0L,
    val note: String? = null,
    val rejectReason: String? = null,
    val lat: Double? = null,
    val lng: Double? = null,
    @ServerTimestamp val completedAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

data class OrdersFeedData(
    val orders: List<Order> = emptyList(),
    val totalDocsInOrders: Int = 0,
    val matchedShipperDocs: Int = 0,
    val firestoreError: String? = null,
)

fun formatVnd(amount: Long): String {
    val formatter = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"))
    return "${formatter.format(amount)} đ"
}
