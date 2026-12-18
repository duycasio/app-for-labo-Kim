package com.example.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.alarm.IncomingOrderAlertContent
import com.example.data.Labo
import com.example.data.Order
import com.example.data.OrderStatus
import com.example.data.OrderType
import com.example.data.Shipper
import com.example.data.UiState
import com.example.data.formatVnd
import com.example.ui.theme.AlarmRed
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.MedicalTeal
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class ShipperTab(val labelRes: Int, val icon: ImageVector) {
    NEW_ORDERS(R.string.tab_new_orders, Icons.Default.NotificationsActive),
    ACTIVE_ORDERS(R.string.tab_active_orders, Icons.Default.LocalShipping),
    HISTORY(R.string.tab_history, Icons.Default.History),
    SETTINGS(R.string.tab_settings, Icons.Default.Settings),
}

@Composable
fun ShipperDashboardScreen(
    viewModel: ShipperViewModel,
    shipper: Shipper,
    onSignOut: () -> Unit,
) {
    val context = LocalContext.current
    val ordersUiState by viewModel.ordersState.collectAsStateWithLifecycle()
    val busyOrderId by viewModel.busyOrderId.collectAsStateWithLifecycle()
    val feedback by viewModel.feedbackMessage.collectAsStateWithLifecycle()
    val actionError by viewModel.actionError.collectAsStateWithLifecycle()
    val incomingPopupOrder by viewModel.incomingPopupOrder.collectAsStateWithLifecycle()
    val currentLabo by viewModel.currentLabo.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTab by rememberSaveable { mutableStateOf(ShipperTab.NEW_ORDERS) }
    val (permStatus, refreshPerms) = rememberPermissionsStatus()

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshPerms()
        if (granted) {
            viewModel.toggleShiftOnline(context, true)
        }
    }

    LaunchedEffect(feedback) {
        feedback?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearFeedback()
        }
    }

    // Back handler returns to New Orders tab from secondary tabs
    BackHandler(enabled = selectedTab != ShipperTab.NEW_ORDERS) {
        selectedTab = ShipperTab.NEW_ORDERS
    }

    val ordersFeed = (ordersUiState as? UiState.Success)?.data
    val allOrders = ordersFeed?.orders.orEmpty()
    val pendingOrders = remember(allOrders) {
        allOrders.filter { it.status == OrderStatus.PENDING }
    }
    val activeOrders = remember(allOrders) {
        allOrders.filter {
            it.status == OrderStatus.ACCEPTED ||
                it.status == OrderStatus.PICKED_UP ||
                it.status == OrderStatus.DELIVERED
        }
    }
    val todayCompletedOrders = remember(allOrders) {
        allOrders.filter { it.status == OrderStatus.COMPLETED && isToday(it.completedAt?.toDate() ?: it.updatedAt?.toDate()) }
    }
    val todayCodTotal = remember(todayCompletedOrders) {
        todayCompletedOrders.sumOf { it.codAmount }
    }

    var rejectTargetOrder by remember { mutableStateOf<Order?>(null) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar {
                        ShipperTab.entries.forEach { tab ->
                            val badgeCount = when (tab) {
                                ShipperTab.NEW_ORDERS -> pendingOrders.size
                                ShipperTab.ACTIVE_ORDERS -> activeOrders.size
                                else -> 0
                            }
                            NavigationBarItem(
                                selected = selectedTab == tab,
                                onClick = { selectedTab = tab },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (badgeCount > 0) {
                                                Badge { Text(badgeCount.toString()) }
                                            }
                                        }
                                    ) {
                                        Icon(tab.icon, contentDescription = stringResource(tab.labelRes))
                                    }
                                },
                                label = {
                                    Text(
                                        text = stringResource(tab.labelRes),
                                        maxLines = 1,
                                    )
                                },
                                modifier = Modifier.testTag("tab_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        Spacer(Modifier.height(12.dp))
                        ShipperTab.entries.forEach { tab ->
                            val badgeCount = when (tab) {
                                ShipperTab.NEW_ORDERS -> pendingOrders.size
                                ShipperTab.ACTIVE_ORDERS -> activeOrders.size
                                else -> 0
                            }
                            NavigationRailItem(
                                selected = selectedTab == tab,
                                onClick = { selectedTab = tab },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (badgeCount > 0) Badge { Text(badgeCount.toString()) }
                                        }
                                    ) {
                                        Icon(tab.icon, contentDescription = stringResource(tab.labelRes))
                                    }
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag("tab_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .widthIn(max = 700.dp)
                            .fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        // Online/Offline Shift Toggle Header
                        item(key = "shift_header") {
                            ShiftStatusCard(
                                shipper = shipper,
                                labo = currentLabo,
                                onToggleOnline = { wantOnline ->
                                    if (wantOnline) {
                                        val hasLoc = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (hasLoc) {
                                            viewModel.toggleShiftOnline(context, true)
                                        } else {
                                            locationPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                                        }
                                    } else {
                                        viewModel.toggleShiftOnline(context, false)
                                    }
                                },
                            )
                        }

                        if (!actionError.isNullOrBlank()) {
                            item(key = "action_error_banner") {
                                ActionErrorBanner(
                                    message = actionError.orEmpty(),
                                    onDismiss = { viewModel.clearActionError() },
                                )
                            }
                        }

                        if (!permStatus.allCriticalGranted && selectedTab != ShipperTab.SETTINGS) {
                            item(key = "perm_banner") {
                                MissingPermissionsBanner(
                                    status = permStatus,
                                    onOpenPermissionsTab = { selectedTab = ShipperTab.SETTINGS },
                                )
                            }
                        }

                        when (selectedTab) {
                            ShipperTab.NEW_ORDERS -> {
                                when (ordersUiState) {
                                    is UiState.Loading -> item { LoadingOrdersCard() }
                                    is UiState.Error -> item {
                                        ErrorOrdersCard(
                                            message = (ordersUiState as UiState.Error).message,
                                            totalDocsInOrders = 0,
                                        )
                                    }
                                    is UiState.Success -> {
                                        val feed = ordersFeed
                                        val feedError = feed?.firestoreError
                                        val totalDocs = feed?.totalDocsInOrders ?: 0
                                        val matchedDocs = feed?.matchedShipperDocs ?: 0
                                        if (feedError != null) {
                                            item {
                                                ErrorOrdersCard(
                                                    message = feedError,
                                                    totalDocsInOrders = totalDocs,
                                                )
                                            }
                                        }
                                        if (pendingOrders.isEmpty() && feedError == null) {
                                            item {
                                                EmptyTabCard(
                                                    icon = Icons.Default.NotificationsActive,
                                                    title = "Chưa có đơn mới chờ nhận",
                                                    subtitle = "Khi văn phòng gán đơn mới, app sẽ đổ chuông lớn và hiện ở đây.",
                                                    diagnosticNote = "orders: đọc $totalDocs document • khớp shipper (${shipper.displayName}): $matchedDocs • lỗi: không có",
                                                )
                                            }
                                        } else if (pendingOrders.isNotEmpty()) {
                                            items(pendingOrders, key = { it.id }) { order ->
                                                OrderCard(
                                                    order = order,
                                                    isBusy = busyOrderId == order.id,
                                                    onCall = { dialPhone(context, order.phone) },
                                                    onDirections = { openMaps(context, order) },
                                                    onDirectionsBackToLabo = { openMapsToLabo(context, currentLabo) },
                                                    hasLaboAddress = hasValidAddress(currentLabo.address),
                                                    onAccept = { viewModel.acceptOrder(order.id) },
                                                    onReject = { rejectTargetOrder = order },
                                                    onMarkPickedUp = {},
                                                    onMarkDelivered = {},
                                                    onComplete = {},
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            ShipperTab.ACTIVE_ORDERS -> {
                                when (ordersUiState) {
                                    is UiState.Loading -> item { LoadingOrdersCard() }
                                    is UiState.Error -> item {
                                        ErrorOrdersCard(
                                            message = (ordersUiState as UiState.Error).message,
                                            totalDocsInOrders = 0,
                                        )
                                    }
                                    is UiState.Success -> {
                                        val feed = ordersFeed
                                        val feedError = feed?.firestoreError
                                        if (feedError != null) {
                                            item {
                                                ErrorOrdersCard(
                                                    message = feedError,
                                                    totalDocsInOrders = feed.totalDocsInOrders,
                                                )
                                            }
                                        } else if (activeOrders.isEmpty()) {
                                            item {
                                                EmptyTabCard(
                                                    icon = Icons.Default.LocalShipping,
                                                    title = "Không có đơn đang đi",
                                                    subtitle = "Nhận đơn ở tab Đơn mới để bắt đầu lộ trình giao nhận.",
                                                )
                                            }
                                        } else {
                                            items(activeOrders, key = { it.id }) { order ->
                                                OrderCard(
                                                    order = order,
                                                    isBusy = busyOrderId == order.id,
                                                    onCall = { dialPhone(context, order.phone) },
                                                    onDirections = { openMaps(context, order) },
                                                    onDirectionsBackToLabo = { openMapsToLabo(context, currentLabo) },
                                                    hasLaboAddress = hasValidAddress(currentLabo.address),
                                                    onAccept = {},
                                                    onReject = { rejectTargetOrder = order },
                                                    onMarkPickedUp = { viewModel.markPickedUp(order.id) },
                                                    onMarkDelivered = { viewModel.markDelivered(order.id) },
                                                    onComplete = { viewModel.completeOrder(order.id) },
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            ShipperTab.HISTORY -> {
                                item(key = "cod_summary") {
                                    DailyCodSummaryCard(
                                        completedCount = todayCompletedOrders.size,
                                        totalCodAmount = todayCodTotal,
                                        totalShippingFee = todayCompletedOrders.sumOf { it.shippingFee },
                                    )
                                }
                                if (todayCompletedOrders.isEmpty()) {
                                    item {
                                        EmptyTabCard(
                                            icon = Icons.Default.History,
                                            title = "Chưa có đơn hoàn thành hôm nay",
                                            subtitle = "Các đơn hoàn thành trong ngày và tiền COD đã thu sẽ tự động tổng hợp tại đây.",
                                        )
                                    }
                                } else {
                                    items(todayCompletedOrders, key = { it.id }) { order ->
                                        OrderCard(
                                            order = order,
                                            isBusy = false,
                                            onCall = { dialPhone(context, order.phone) },
                                            onDirections = { openMaps(context, order) },
                                            onDirectionsBackToLabo = { openMapsToLabo(context, currentLabo) },
                                            hasLaboAddress = hasValidAddress(currentLabo.address),
                                            onAccept = {},
                                            onReject = {},
                                            onMarkPickedUp = {},
                                            onMarkDelivered = {},
                                            onComplete = {},
                                        )
                                    }
                                }
                            }

                            ShipperTab.SETTINGS -> {
                                item(key = "settings_content") {
                                    PermissionsAndAlarmSection(
                                        shipperName = shipper.displayName,
                                        shipperEmail = shipper.email,
                                        labo = currentLabo,
                                        onTestAlarmAndPopup = { viewModel.scheduleTestAlarmPopup(context) },
                                        onSignOut = onSignOut,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    incomingPopupOrder?.let { popupPayload ->
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            IncomingOrderAlertContent(
                payload = popupPayload,
                onAccept = { onDone ->
                    viewModel.acceptIncomingPopup(context, popupPayload)
                    onDone()
                },
                onReject = { reason, onDone ->
                    viewModel.rejectIncomingPopup(context, popupPayload, reason)
                    onDone()
                },
            )
        }
    }

    rejectTargetOrder?.let { order ->
        RejectOrderDialog(
            orderCode = order.orderCode,
            onDismiss = { rejectTargetOrder = null },
            onConfirm = { reason ->
                rejectTargetOrder = null
                viewModel.rejectOrder(order.id, reason)
            },
        )
    }
}

@Composable
private fun ActionErrorBanner(
    message: String,
    onDismiss: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.error),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("action_error_banner"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(26.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Đóng thông báo lỗi",
                    tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun ShiftStatusCard(
    shipper: Shipper,
    labo: Labo,
    onToggleOnline: (Boolean) -> Unit,
) {
    val isOnline = shipper.online
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isOnline) MedicalTeal else MaterialTheme.colorScheme.surface,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("shift_status_card"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(if (isOnline) Color(0xFFA7F3D0) else Color(0xFF94A3B8))
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isOnline) stringResource(R.string.shift_online) else stringResource(R.string.shift_offline),
                        style = MaterialTheme.typography.headlineSmall,
                        color = if (isOnline) Color.White else MaterialTheme.colorScheme.onSurface,
                    )
                }
                Spacer(Modifier.height(4.dp))
                val laboSuffix = if (!labo.isFallbackDefault) " • ${labo.displayName}" else ""
                Text(
                    text = "${shipper.displayName}$laboSuffix • " + if (isOnline) {
                        stringResource(R.string.shift_online_desc)
                    } else {
                        stringResource(R.string.shift_offline_desc)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isOnline) Color.White.copy(alpha = 0.9f) else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = isOnline,
                onCheckedChange = onToggleOnline,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MedicalTeal,
                    checkedTrackColor = Color.White,
                ),
                modifier = Modifier.testTag("online_shift_switch"),
            )
        }
    }
}

@Composable
private fun DailyCodSummaryCard(
    completedCount: Int,
    totalCodAmount: Long,
    totalShippingFee: Long,
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("daily_cod_summary_card"),
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Payments,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Tổng tiền COD đang cầm hôm nay",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.92f),
                )
            }
            Text(
                text = formatVnd(totalCodAmount),
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 32.sp,
                color = Color.White,
            )
            Text(
                text = "$completedCount đơn hoàn thành • Phí ship/cước: ${formatVnd(totalShippingFee)}",
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White.copy(alpha = 0.9f),
            )
        }
    }
}

@Composable
private fun OrderCard(
    order: Order,
    isBusy: Boolean,
    onCall: () -> Unit,
    onDirections: () -> Unit,
    onDirectionsBackToLabo: () -> Unit,
    hasLaboAddress: Boolean,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onMarkPickedUp: () -> Unit,
    onMarkDelivered: () -> Unit,
    onComplete: () -> Unit,
) {
    val typeColor = when (order.orderType) {
        OrderType.PICKUP_SAMPLE -> MedicalTeal
        OrderType.BUS_STATION -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("order_card_${order.id}"),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Order code + Type + Status
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = typeColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = "#${order.orderCode} • ${order.orderType}",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = typeColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = order.status,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            // Clinic / Bus Station name
            Text(
                text = order.clinicName,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )

            // Address
            val hasOrderAddress = hasValidAddress(order.address)
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = null,
                    tint = if (hasOrderAddress) AlarmRed else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (hasOrderAddress) order.address.trim() else "Chưa có địa chỉ",
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (hasOrderAddress) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            // Call & Google Maps Navigation Buttons
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onCall,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("call_button_${order.id}"),
                ) {
                    Icon(Icons.Default.Call, contentDescription = null, tint = MedicalTeal)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = order.phone.ifBlank { stringResource(R.string.order_call) },
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                    )
                }

                if (hasOrderAddress) {
                    Button(
                        onClick = onDirections,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("directions_button_${order.id}"),
                    ) {
                        Icon(Icons.Default.Directions, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.order_directions),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                if (hasLaboAddress && (
                    order.status == OrderStatus.ACCEPTED ||
                        order.status == OrderStatus.PICKED_UP ||
                        order.status == OrderStatus.DELIVERED
                    )
                ) {
                    OutlinedButton(
                        onClick = onDirectionsBackToLabo,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("directions_back_to_labo_button_${order.id}"),
                    ) {
                        Icon(Icons.Default.Business, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.order_directions_back_to_labo),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // Money Strip: COD + Shipping fee
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (order.codAmount > 0L) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = stringResource(R.string.order_cod_label),
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Text(
                            text = formatVnd(order.codAmount),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 22.sp,
                            color = if (order.codAmount > 0L) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = stringResource(R.string.order_shipping_fee_label),
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Text(
                            text = formatVnd(order.shippingFee),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                        )
                    }
                }
            }

            if (!order.note.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Ghi chú: ${order.note}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            // Primary Order Lifecycle Action Buttons
            when (order.status) {
                OrderStatus.PENDING -> {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onReject,
                            enabled = !isBusy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AlarmRed),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                                .testTag("reject_order_button_${order.id}"),
                        ) {
                            Icon(Icons.Default.Close, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.order_reject), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = onAccept,
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = MedicalTeal),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1.4f)
                                .height(58.dp)
                                .testTag("accept_order_button_${order.id}"),
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(Modifier.size(24.dp), color = Color.White)
                            } else {
                                Icon(Icons.Default.CheckCircle, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.order_accept), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                OrderStatus.ACCEPTED -> {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onReject,
                            enabled = !isBusy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AlarmRed),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(0.8f)
                                .height(58.dp),
                        ) {
                            Text(stringResource(R.string.order_reject), fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = onMarkPickedUp,
                            enabled = !isBusy,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1.6f)
                                .height(58.dp)
                                .testTag("pickup_order_button_${order.id}"),
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(Modifier.size(24.dp), color = Color.White)
                            } else {
                                Icon(Icons.Default.Inventory2, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.order_picked_up), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                OrderStatus.PICKED_UP -> {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onReject,
                            enabled = !isBusy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AlarmRed),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(0.8f)
                                .height(58.dp),
                        ) {
                            Text(stringResource(R.string.order_reject), fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = onMarkDelivered,
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1.6f)
                                .height(58.dp)
                                .testTag("delivered_order_button_${order.id}"),
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(Modifier.size(24.dp), color = Color.White)
                            } else {
                                Icon(Icons.Default.LocalShipping, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.order_delivered),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                OrderStatus.DELIVERED -> {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onReject,
                            enabled = !isBusy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AlarmRed),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(0.7f)
                                .height(58.dp),
                        ) {
                            Text(stringResource(R.string.order_reject), fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = onComplete,
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = MedicalTeal),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1.7f)
                                .height(58.dp)
                                .testTag("complete_order_button_${order.id}"),
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(Modifier.size(24.dp), color = Color.White)
                            } else {
                                Icon(Icons.Default.CheckCircle, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.order_complete),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                OrderStatus.COMPLETED -> {
                    val doneTime = (order.completedAt ?: order.updatedAt)?.toDate()
                    if (doneTime != null) {
                        val fmt = SimpleDateFormat("HH:mm dd/MM", Locale.forLanguageTag("vi-VN"))
                        Text(
                            text = "Hoàn thành lúc ${fmt.format(doneTime)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MedicalTeal,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RejectOrderDialog(
    orderCode: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val quickReasons = listOf("Đang kẹt đơn khác", "Quá xa tuyến", "Nha khoa đóng cửa", "Xe gặp sự cố")
    var reason by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Từ chối đơn #$orderCode") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                quickReasons.forEach { preset ->
                    FilterChip(
                        selected = reason == preset,
                        onClick = { reason = preset },
                        label = { Text(preset, style = MaterialTheme.typography.bodyLarge) },
                    )
                }
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    placeholder = { Text(stringResource(R.string.order_reject_reason_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(reason.ifBlank { "Shipper từ chối đơn" }) },
                colors = ButtonDefaults.buttonColors(containerColor = AlarmRed),
            ) {
                Text("Gửi văn phòng")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Hủy")
            }
        },
    )
}

@Composable
private fun EmptyTabCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    diagnosticNote: String? = null,
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                modifier = Modifier.size(56.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (!diagnosticNote.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.testTag("orders_diagnostic_note"),
                ) {
                    Text(
                        text = diagnosticNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LoadingOrdersCard() {
    Card(
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CircularProgressIndicator()
            Text("Đang đồng bộ đơn hàng realtime…", style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun ErrorOrdersCard(
    message: String,
    totalDocsInOrders: Int = 0,
) {
    val context = LocalContext.current
    val diag = remember { com.example.data.buildFirestoreDiagnostics(context) }
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("orders_error_card"),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Lỗi tải đơn hàng: $message",
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = "Số document đọc được từ orders: $totalDocsInOrders",
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = diag,
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

private fun dialPhone(context: Context, phone: String) {
    val clean = phone.trim()
    if (clean.isEmpty()) return
    val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$clean")).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }
    context.startActivity(intent)
}

private fun hasValidAddress(address: String): Boolean {
    val trimmed = address.trim()
    return trimmed.isNotEmpty() && !trimmed.equals("Chưa có địa chỉ", ignoreCase = true)
}

private fun openMaps(context: Context, order: Order) {
    openGoogleMapsByAddress(context, order.address)
}

private fun openMapsToLabo(context: Context, labo: Labo) {
    openGoogleMapsByAddress(context, labo.address)
}

private fun openGoogleMapsByAddress(context: Context, address: String) {
    val cleanAddress = address.trim()
    if (!hasValidAddress(cleanAddress)) return
    val searchUri = Uri.parse("https://www.google.com/maps/search/?api=1&query=${Uri.encode(cleanAddress)}")
    val mapsIntent = Intent(Intent.ACTION_VIEW, searchUri).apply {
        setPackage("com.google.android.apps.maps")
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }
    try {
        context.startActivity(mapsIntent)
        return
    } catch (_: Exception) {
    }
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, searchUri).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
        )
    } catch (_: Exception) {
    }
}

private fun isToday(date: Date?): Boolean {
    if (date == null) return true
    val target = Calendar.getInstance().apply { time = date }
    val now = Calendar.getInstance()
    return target.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
        target.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
}
