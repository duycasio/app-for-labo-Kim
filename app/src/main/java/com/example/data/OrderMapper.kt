package com.example.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val SHIPPER_ASSIGNMENT_KEYS = arrayOf(
    "shipperId",
    "assignedShipperId",
    "shipperUid",
    "shipper_id",
    "shipperName",
    "assignedShipperUid",
    "assignedShipperName",
    "shipperEmail",
)

fun buildShipperIdentifiers(
    currentUserId: String,
    userEmail: String?,
    userDisplayName: String?,
    shipper: Shipper?,
): Set<String> = buildSet {
    fun addCandidate(raw: String?) {
        val cleaned = raw?.trim()?.takeIf { it.isNotBlank() } ?: return
        add(cleaned.lowercase())
    }
    addCandidate(currentUserId)
    addCandidate(userDisplayName)
    addCandidate(userEmail)
    addCandidate(userEmail?.substringBefore("@"))
    if (shipper != null) {
        addCandidate(shipper.id)
        addCandidate(shipper.uid)
        addCandidate(shipper.name)
        addCandidate(shipper.email)
        addCandidate(shipper.email?.substringBefore("@"))
    }
}

fun DocumentSnapshot.toLabo(): Labo? {
    val data = data ?: return null
    val name = data.firstString("name", "laboName", "title", "tenLabo") ?: "Labo $id"
    val address = data.firstString("address", "diaChi", "officeAddress").orEmpty()
    val phone = data.firstString("phone", "sdt", "hotline")
    val nestedLoc = data["location"] as? Map<*, *>
    val lat = data.firstDouble("lat", "latitude", "officeLat")
        ?: (nestedLoc?.get("lat") as? Number)?.toDouble()
    val lng = data.firstDouble("lng", "lon", "longitude", "officeLng")
        ?: (nestedLoc?.get("lng") as? Number)?.toDouble()
    return Labo(
        id = id,
        name = name,
        address = address,
        phone = phone,
        lat = lat,
        lng = lng,
        isFallbackDefault = false,
    )
}

fun DocumentSnapshot.toFlexibleOrderIfMatches(
    shipperIdentifiers: Set<String>,
    expectedLaboId: String? = null,
): Order? {
    val data = data ?: return null

    val orderLaboId = data.firstString("laboId", "labo_id").orEmpty()
    val cleanExpectedLabo = expectedLaboId?.trim().orEmpty()
    if (cleanExpectedLabo.isNotBlank() &&
        cleanExpectedLabo != Labo.DEFAULT_ID &&
        orderLaboId != cleanExpectedLabo
    ) {
        return null
    }

    val explicitShipperId = data.firstString("shipperId", "assignedShipperId", "shipperUid", "shipper_id")
    val docCandidates = if (!explicitShipperId.isNullOrBlank()) {
        listOf(explicitShipperId)
    } else {
        extractShipperCandidates(data)
    }
    val matches = docCandidates.any { candidate ->
        val lower = candidate.lowercase()
        lower in shipperIdentifiers ||
            (lower.contains("@") && lower.substringBefore("@") in shipperIdentifiers)
    }
    if (!matches) return null

    val orderCode = data.firstString(
        "orderCode",
        "code",
        "order_code",
        "maDon",
        "orderNumber",
        "orderNo",
    ) ?: id

    val resolvedShipperId = docCandidates.firstOrNull().orEmpty()

    val clinicName = data.firstString(
        "clinicName",
        "clinic_name",
        "customerName",
        "customer_name",
        "dentalName",
        "dentalClinic",
        "nhaKhoa",
        "tenNhaKhoa",
        "busName",
        "busStation",
        "nhaXe",
        "stationName",
        "receiverName",
        "recipientName",
        "partnerName",
        "placeName",
        "name",
        "title",
    ) ?: "Khách hàng / Nha khoa"

    val address = data.firstString(
        "address",
        "clinicAddress",
        "customerAddress",
        "deliveryAddress",
        "pickupAddress",
        "diaChi",
        "locationAddress",
        "destination",
    ).orEmpty()

    val phone = data.firstString(
        "phone",
        "clinicPhone",
        "customerPhone",
        "phoneNumber",
        "phone_number",
        "sdt",
        "soDienThoai",
        "contactPhone",
        "tel",
    ).orEmpty()

    val rawOrderType = data.firstString(
        "orderType",
        "order_type",
        "type",
        "serviceType",
        "service_type",
        "loaiDon",
        "nghiepVu",
        "category",
    )

    val rawStatus = data.firstString(
        "status",
        "orderStatus",
        "order_status",
        "trangThai",
        "state",
    )

    val shippingFee = data.firstMoney(
        "shippingFee",
        "shipping_fee",
        "shipFee",
        "fee",
        "phiShip",
        "cuocXe",
        "deliveryFee",
        "freightFee",
    )

    val codAmount = data.firstMoney(
        "codAmount",
        "cod_amount",
        "cod",
        "tienThuHo",
        "thuHo",
        "codMoney",
    )

    val note = data.firstString(
        "note",
        "notes",
        "ghiChu",
        "description",
        "remark",
        "comment",
    )

    val rejectReason = data.firstString(
        "rejectReason",
        "reject_reason",
        "reason",
    )

    val lat = data.firstDouble("lat", "latitude")
    val lng = data.firstDouble("lng", "lon", "longitude")

    val createdAt = data.firstTimestamp("createdAt", "created_at", "timestamp", "createdDate")
    val updatedAt = data.firstTimestamp("updatedAt", "updated_at", "modifiedAt")
    val completedAt = data.firstTimestamp("completedAt", "completed_at", "doneAt")

    return Order(
        id = id,
        orderCode = orderCode,
        laboId = orderLaboId,
        shipperId = resolvedShipperId,
        clinicName = clinicName,
        address = address,
        phone = phone,
        orderType = normalizeOrderType(rawOrderType),
        status = normalizeOrderStatus(rawStatus),
        shippingFee = shippingFee,
        codAmount = codAmount,
        note = note,
        rejectReason = rejectReason,
        lat = lat,
        lng = lng,
        completedAt = completedAt,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}

fun normalizeOrderStatus(rawStatus: String?): String {
    val trimmed = rawStatus?.trim().orEmpty()
    if (trimmed.isEmpty()) return OrderStatus.PENDING
    return when (trimmed.lowercase()) {
        "chờ nhận", "cho nhan", "cho_nhan", "pending", "new" -> OrderStatus.PENDING
        "đang đi", "dang di", "dang_di", "đã nhận", "da nhan", "da_nhan",
        "accepted", "confirmed", "in_progress" -> OrderStatus.ACCEPTED
        "đã lấy hàng", "da lay hang", "da_lay_hang",
        "đã lấy mẫu / đã lấy hàng", "đã lấy mẫu", "da lay mau", "da_lay_mau",
        "picked_up", "pickedup", "đang giao", "dang giao", "delivering" -> OrderStatus.PICKED_UP
        "đã giao hàng", "da giao hang", "da_giao_hang", "đã giao", "da giao",
        "delivered" -> OrderStatus.DELIVERED
        "hoàn thành", "hoan thanh", "hoan_thanh", "completed", "done", "finished" -> OrderStatus.COMPLETED
        "từ chối", "tu choi", "tu_choi", "rejected", "cancelled", "canceled" -> OrderStatus.REJECTED
        else -> trimmed
    }
}

fun normalizeOrderType(rawType: String?): String {
    val trimmed = rawType?.trim().orEmpty()
    if (trimmed.isEmpty()) return OrderType.PICKUP_SAMPLE
    return when (trimmed.lowercase()) {
        "lấy mẫu", "lay mau", "lay_mau", "pickup", "pickup_sample" -> OrderType.PICKUP_SAMPLE
        "giao hàng", "giao hang", "giao_hang", "delivery" -> OrderType.DELIVERY
        "gửi nhà xe", "gui nha xe", "gui_nha_xe", "nha_xe", "bus", "bus_station" -> OrderType.BUS_STATION
        else -> trimmed
    }
}

private fun extractShipperCandidates(data: Map<String, Any>): List<String> {
    val results = mutableListOf<String>()
    for (key in SHIPPER_ASSIGNMENT_KEYS) {
        val raw = data[key] ?: continue
        val text = when (raw) {
            is String -> raw.trim()
            is Number -> raw.toString().trim()
            else -> null
        }
        if (!text.isNullOrBlank()) {
            results.add(text)
        }
    }
    for (nestedKey in listOf("shipper", "assignedShipper")) {
        val nested = data[nestedKey] as? Map<*, *> ?: continue
        for (subKey in listOf("id", "uid", "shipperId", "name", "email")) {
            val raw = nested[subKey] as? String
            if (!raw.isNullOrBlank()) {
                results.add(raw.trim())
            }
        }
    }
    return results
}

private fun Map<String, Any>.firstString(vararg keys: String): String? {
    for (key in keys) {
        val value = this[key] ?: continue
        val text = when (value) {
            is String -> value.trim()
            is Number, is Boolean -> value.toString().trim()
            else -> null
        }
        if (!text.isNullOrBlank()) return text
    }
    return null
}

private fun Map<String, Any>.firstMoney(vararg keys: String): Long {
    for (key in keys) {
        val value = this[key] ?: continue
        when (value) {
            is Number -> return value.toLong()
            is String -> {
                val trimmed = value.trim()
                if (trimmed.matches(Regex("^-?\\d+\\.\\d{1,2}$"))) {
                    trimmed.toDoubleOrNull()?.toLong()?.let { return it }
                }
                val digits = trimmed.replace(Regex("[^0-9-]"), "")
                digits.toLongOrNull()?.let { return it }
            }
        }
    }
    return 0L
}

private fun Map<String, Any>.firstDouble(vararg keys: String): Double? {
    for (key in keys) {
        val value = this[key] ?: continue
        when (value) {
            is Number -> return value.toDouble()
            is String -> value.trim().toDoubleOrNull()?.let { return it }
        }
    }
    return null
}

private fun Map<String, Any>.firstTimestamp(vararg keys: String): Timestamp? {
    for (key in keys) {
        val value = this[key] ?: continue
        when (value) {
            is Timestamp -> return value
            is Date -> return Timestamp(value)
            is Number -> {
                val raw = value.toLong()
                val millis = if (raw > 1_000_000_000_000L) raw else raw * 1000L
                if (millis > 0L) return Timestamp(Date(millis))
            }
            is String -> {
                parseIsoDate(value.trim())?.let { return Timestamp(it) }
            }
        }
    }
    return null
}

private fun parseIsoDate(raw: String): Date? {
    if (raw.isBlank()) return null
    val patterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss.SSSX",
        "yyyy-MM-dd'T'HH:mm:ssX",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd HH:mm:ss",
    )
    for (pattern in patterns) {
        try {
            val fmt = SimpleDateFormat(pattern, Locale.US)
            if (pattern.endsWith("'Z'")) {
                fmt.timeZone = TimeZone.getTimeZone("UTC")
            }
            return fmt.parse(raw)
        } catch (_: Exception) {
        }
    }
    return null
}
