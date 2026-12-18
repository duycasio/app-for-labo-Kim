package com.example.alarm

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.example.data.Order
import com.example.data.OrderStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Coordinates new incoming order alerts across foreground UI, background GPS Foreground Service,
 * and FCM messaging so pre-existing orders are ignored on startup and new orders never double-ring.
 */
object IncomingOrderCoordinator {

    private val notifiedOrderIds = mutableSetOf<String>()
    private var baselineCaptured = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingTestRunnable: Runnable? = null

    private val _activePopupOrder = MutableStateFlow<OrderAlarmPayload?>(null)
    val activePopupOrder: StateFlow<OrderAlarmPayload?> = _activePopupOrder.asStateFlow()

    @Synchronized
    fun reset(context: Context? = null) {
        notifiedOrderIds.clear()
        baselineCaptured = false
        _activePopupOrder.value = null
        pendingTestRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingTestRunnable = null
        context?.let { OrderAlarmService.stop(it.applicationContext) }
    }

    @Synchronized
    fun processOrdersSnapshot(context: Context, orders: List<Order>) {
        val appCtx = context.applicationContext

        if (!baselineCaptured) {
            baselineCaptured = true
            orders.forEach { notifiedOrderIds.add(it.id) }
            return
        }

        val currentPopupId = _activePopupOrder.value?.takeIf { !it.isTest }?.orderId
        if (currentPopupId != null) {
            val updated = orders.firstOrNull { it.id == currentPopupId }
            if (updated == null || updated.status != OrderStatus.PENDING) {
                _activePopupOrder.value = null
                OrderAlarmService.stop(appCtx)
            }
        }

        val newlyArrivedPending = orders.filter { order ->
            order.status == OrderStatus.PENDING && order.id !in notifiedOrderIds
        }
        if (newlyArrivedPending.isEmpty()) return

        newlyArrivedPending.forEach { notifiedOrderIds.add(it.id) }
        val latest = newlyArrivedPending.first()

        val payload = OrderAlarmPayload.fromOrder(
            order = latest,
            showFullScreenNotification = true,
        )
        OrderAlarmService.start(appCtx, payload)
    }

    @Synchronized
    fun onFcmNewOrder(context: Context, payload: OrderAlarmPayload) {
        val appCtx = context.applicationContext
        if (payload.orderId.isNotBlank() && !notifiedOrderIds.add(payload.orderId)) {
            return
        }
        val adjusted = payload.copy(showFullScreenNotification = true)
        OrderAlarmService.start(appCtx, adjusted)
    }

    @Synchronized
    fun triggerTestPopup(context: Context) {
        val appCtx = context.applicationContext
        val sample = OrderAlarmPayload.testSample(showFullScreenNotification = true)
        OrderAlarmService.start(appCtx, sample)
    }

    @Synchronized
    fun scheduleTestCallAfterDelay(context: Context, delayMs: Long = 3000L) {
        val appCtx = context.applicationContext
        pendingTestRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable {
            pendingTestRunnable = null
            triggerTestPopup(appCtx)
        }
        pendingTestRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    @Synchronized
    fun dismissPopupAndStopAlarm(context: Context) {
        OrderAlarmService.stop(context.applicationContext)
        _activePopupOrder.value = null
    }
}
