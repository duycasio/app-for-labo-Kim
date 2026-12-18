package com.example.ui

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.alarm.IncomingOrderCoordinator
import com.example.alarm.OrderAlarmPayload
import com.example.data.Labo
import com.example.data.OrdersFeedData
import com.example.data.Shipper
import com.example.data.ShipperRepository
import com.example.data.UiState
import com.example.data.buildShipperIdentifiers
import com.example.location.LocationTrackingService
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class ShipperViewModel(
    private val repository: ShipperRepository,
    val currentUserId: String,
    private val userDisplayName: String?,
    private val userEmail: String?,
    private val appContext: Context? = null,
) : ViewModel() {

    private var fcmSyncedForSession = false
    private var resolvedShipperDocId: String? = null
    private var loadedLaboId: String? = null

    val incomingPopupOrder: StateFlow<OrderAlarmPayload?> = IncomingOrderCoordinator.activePopupOrder

    private val _currentLabo = MutableStateFlow(Labo.fallbackDefault())
    val currentLabo: StateFlow<Labo> = _currentLabo.asStateFlow()

    private val _actionError = MutableStateFlow<String?>(null)
    val actionError: StateFlow<String?> = _actionError.asStateFlow()

    val shipperState: StateFlow<UiState<Shipper?>> = repository.observeShipper(currentUserId, userEmail)
        .map<Shipper?, UiState<Shipper?>> { shipper ->
            if (shipper != null) {
                resolvedShipperDocId = shipper.id.ifBlank { currentUserId }
            }
            if (shipper != null && !shipper.isAdmin && !shipper.isLocked) {
                val targetLaboId = shipper.laboId.trim()
                if (targetLaboId.isNotBlank() && loadedLaboId != targetLaboId) {
                    loadedLaboId = targetLaboId
                    repository.saveSelectedLaboId(targetLaboId)
                    loadLaboDetails(targetLaboId)
                }
                if (shipper.online && appContext != null) {
                    try {
                        LocationTrackingService.start(appContext)
                    } catch (e: Exception) {
                        Log.w(TAG, "Không thể tự khởi chạy ForegroundService: ${e.message}")
                    }
                }
                if (!fcmSyncedForSession) {
                    fcmSyncedForSession = true
                    syncLatestFcmToken()
                }
            }
            UiState.Success(shipper)
        }
        .catch { error ->
            val permDenied = generateSequence(error) { it.cause }
                .filterIsInstance<com.example.data.ShipperPermissionDeniedException>()
                .firstOrNull()
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (permDenied == null && firestoreError == null && error is CancellationException) throw error
            val rootError = permDenied ?: firestoreError ?: error
            Log.w(TAG, "Lỗi tải hồ sơ shipper", rootError)
            val message = when {
                permDenied != null -> permDenied.message ?: "Bị chặn bởi Firestore Security Rules (PERMISSION_DENIED)"
                firestoreError?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                    "Lỗi phân quyền Firestore (PERMISSION_DENIED): ${firestoreError.message ?: "Bị chặn bởi Security Rules"}"
                else -> rootError.localizedMessage ?: "Không thể tải hồ sơ shipper"
            }
            emit(UiState.Error(message))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = UiState.Loading,
        )

    private data class OrdersQueryKey(
        val identifiers: Set<String>,
        val expectedLaboId: String,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    val ordersState: StateFlow<UiState<OrdersFeedData>> = shipperState
        .mapNotNull { state ->
            val shipper = (state as? UiState.Success)?.data
            if (shipper != null && !shipper.isAdmin && !shipper.isLocked) {
                val expectedLabo = shipper.laboId.trim()
                OrdersQueryKey(
                    identifiers = buildShipperIdentifiers(
                        currentUserId = currentUserId,
                        userEmail = userEmail,
                        userDisplayName = userDisplayName,
                        shipper = shipper,
                    ),
                    expectedLaboId = expectedLabo,
                )
            } else {
                null
            }
        }
        .distinctUntilChanged()
        .flatMapLatest { key ->
            repository.observeOrders(key.identifiers, expectedLaboId = key.expectedLaboId)
        }
        .onEach { feed ->
            if (feed.firestoreError == null && appContext != null) {
                IncomingOrderCoordinator.processOrdersSnapshot(appContext, feed.orders)
            }
        }
        .map<OrdersFeedData, UiState<OrdersFeedData>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Lỗi tải đơn hàng", rootError)
            emit(UiState.Error(rootError.localizedMessage ?: "Không thể tải danh sách đơn hàng"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = UiState.Loading,
        )

    private val _busyOrderId = MutableStateFlow<String?>(null)
    val busyOrderId: StateFlow<String?> = _busyOrderId.asStateFlow()

    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    fun clearFeedback() {
        _feedbackMessage.value = null
    }

    fun clearActionError() {
        _actionError.value = null
    }

    private fun loadLaboDetails(laboId: String) {
        viewModelScope.launch {
            val fetched = repository.fetchLaboById(laboId)
            if (fetched != null) {
                _currentLabo.value = fetched
            }
        }
    }

    fun scheduleTestAlarmPopup(context: Context) {
        IncomingOrderCoordinator.scheduleTestCallAfterDelay(context.applicationContext, 3000L)
    }

    fun acceptIncomingPopup(context: Context, payload: OrderAlarmPayload) {
        IncomingOrderCoordinator.dismissPopupAndStopAlarm(context)
        if (!payload.isTest && payload.orderId.isNotBlank()) {
            acceptOrder(payload.orderId)
        }
    }

    fun rejectIncomingPopup(context: Context, payload: OrderAlarmPayload, reason: String) {
        IncomingOrderCoordinator.dismissPopupAndStopAlarm(context)
        if (!payload.isTest && payload.orderId.isNotBlank()) {
            rejectOrder(payload.orderId, reason)
        }
    }

    private fun syncLatestFcmToken() {
        viewModelScope.launch {
            try {
                val token = FirebaseMessaging.getInstance().token.await()
                if (!token.isNullOrBlank()) {
                    repository.updateFcmToken(currentUserId, token, docIdOverride = resolvedShipperDocId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Không thể lấy FCM token: ${e.message}")
            }
        }
    }

    fun toggleShiftOnline(context: Context, goOnline: Boolean) {
        viewModelScope.launch {
            _actionError.value = null
            val result = repository.updateShiftStatus(
                uid = currentUserId,
                online = goOnline,
                docIdOverride = resolvedShipperDocId,
            )
            result.onSuccess {
                if (goOnline) {
                    LocationTrackingService.start(context.applicationContext)
                    _feedbackMessage.value = "Đã bật Trực tuyến & chia sẻ GPS"
                } else {
                    LocationTrackingService.stop(context.applicationContext)
                    _feedbackMessage.value = "Đã chuyển sang Nghỉ ca"
                }
            }.onFailure { err ->
                _actionError.value = "Không thể cập nhật trạng thái trực tuyến: ${err.localizedMessage ?: "Lỗi Firestore"}"
            }
        }
    }

    fun acceptOrder(orderId: String) {
        runOrderAction(orderId, "Đã nhận đơn • Đang đi") { repository.acceptOrder(orderId) }
    }

    fun markPickedUp(orderId: String) {
        runOrderAction(orderId, "Đã cập nhật: Đã lấy hàng") { repository.markPickedUp(orderId) }
    }

    fun markDelivered(orderId: String) {
        runOrderAction(orderId, "Đã cập nhật: Đã giao hàng") { repository.markDelivered(orderId) }
    }

    fun completeOrder(orderId: String) {
        runOrderAction(orderId, "Đã hoàn thành (Đã về VP)!") { repository.completeOrder(orderId) }
    }

    fun rejectOrder(orderId: String, reason: String) {
        runOrderAction(orderId, "Đã báo từ chối đơn về văn phòng") {
            repository.rejectOrder(orderId, reason)
        }
    }

    private fun runOrderAction(
        orderId: String,
        successMsg: String,
        block: suspend () -> Result<Unit>,
    ) {
        viewModelScope.launch {
            _actionError.value = null
            _busyOrderId.value = orderId
            val result = block()
            _busyOrderId.value = null
            result.onSuccess {
                _feedbackMessage.value = successMsg
            }.onFailure { err ->
                val fsErr = generateSequence(err) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                val codeSuffix = fsErr?.code?.name?.let { " ($it)" }.orEmpty()
                _actionError.value = "Lỗi cập nhật đơn $orderId$codeSuffix: ${err.localizedMessage ?: "Không thể ghi lên Firestore"}"
            }
        }
    }

    private companion object {
        const val TAG = "ShipperViewModel"
    }
}
