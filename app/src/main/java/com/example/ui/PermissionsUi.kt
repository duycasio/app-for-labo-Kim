package com.example.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.Labo
import com.example.ui.theme.AlarmRed
import com.example.ui.theme.MedicalTeal
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class ShipperPermissionsStatus(
    val notificationsGranted: Boolean,
    val overlayGranted: Boolean,
    val fullScreenIntentGranted: Boolean,
    val foregroundLocationGranted: Boolean,
    val backgroundLocationGranted: Boolean,
    val batteryOptimizationIgnored: Boolean,
) {
    val allCriticalGranted: Boolean
        get() = notificationsGranted &&
            overlayGranted &&
            fullScreenIntentGranted &&
            foregroundLocationGranted &&
            backgroundLocationGranted &&
            batteryOptimizationIgnored
}

fun readPermissionsStatus(context: Context): ShipperPermissionsStatus {
    val notificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    val overlayGranted = Settings.canDrawOverlays(context)

    val fullScreenIntentGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() ?: true
    } else {
        true
    }

    val fgLocationGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED

    val bgLocationGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    val powerManager = context.getSystemService(PowerManager::class.java)
    val batteryIgnored = powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: true

    return ShipperPermissionsStatus(
        notificationsGranted = notificationsGranted,
        overlayGranted = overlayGranted,
        fullScreenIntentGranted = fullScreenIntentGranted,
        foregroundLocationGranted = fgLocationGranted,
        backgroundLocationGranted = bgLocationGranted,
        batteryOptimizationIgnored = batteryIgnored,
    )
}

@Composable
fun rememberPermissionsStatus(): Pair<ShipperPermissionsStatus, () -> Unit> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var status by remember { mutableStateOf(readPermissionsStatus(context)) }
    val refresh = remember(context) { { status = readPermissionsStatus(context) } }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return status to refresh
}

fun openOverlayPermissionSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:${context.packageName}"),
    ).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        openAppDetailsSettings(context)
    }
}

fun openFullScreenIntentSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        val intent = Intent(
            Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
            Uri.parse("package:${context.packageName}"),
        ).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
        try {
            context.startActivity(intent)
            return
        } catch (_: Exception) {
        }
    }
    val notifIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }
    try {
        context.startActivity(notifIntent)
    } catch (_: Exception) {
        openAppDetailsSettings(context)
    }
}

fun openBatteryOptimizationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        openAppDetailsSettings(context)
    }
}

private fun openAppDetailsSettings(context: Context) {
    val fallback = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    ).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
    context.startActivity(fallback)
}

@Composable
fun MissingPermissionsBanner(
    status: ShipperPermissionsStatus,
    onOpenPermissionsTab: () -> Unit,
) {
    if (status.allCriticalGranted) return

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("missing_permissions_banner"),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(32.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Chưa bật đủ quyền chạy ngầm",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                    text = "Bật Thông báo, GPS nền & tắt tối ưu pin để không lỡ đơn.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Button(
                onClick = onOpenPermissionsTab,
                modifier = Modifier.height(48.dp),
            ) {
                Text("Bật ngay")
            }
        }
    }
}

@Composable
fun PermissionsAndAlarmSection(
    shipperName: String,
    shipperEmail: String?,
    labo: Labo,
    onTestAlarmAndPopup: () -> Unit,
    onSignOut: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (permStatus, refreshPerms) = rememberPermissionsStatus()
    var testCountdownSec by remember { mutableIntStateOf(0) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshPerms() }

    val fgLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshPerms() }

    val bgLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshPerms() }

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        // Alarm test card
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        tint = AlarmRed,
                        modifier = Modifier.size(30.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Kiểm tra chuông keng & cuộc gọi",
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                Text(
                    text = "Sau khi bấm sẽ đếm ngược 3 giây rồi mở màn hình cuộc gọi đơn mới và phát chuông \"KENG!\" lặp lại liên tục. Bạn có thể bấm xong rồi khóa màn hình hoặc về Home để thử thực tế.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = {
                        if (testCountdownSec == 0) {
                            onTestAlarmAndPopup()
                            scope.launch {
                                for (sec in 3 downTo 1) {
                                    testCountdownSec = sec
                                    delay(1000L)
                                }
                                testCountdownSec = 0
                            }
                        }
                    },
                    enabled = testCountdownSec == 0,
                    colors = ButtonDefaults.buttonColors(containerColor = AlarmRed),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .testTag("test_alarm_button"),
                ) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (testCountdownSec > 0) {
                            "Đang mở cuộc gọi sau ${testCountdownSec}s…"
                        } else {
                            stringResource(R.string.test_alarm_cta)
                        },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Permissions checklist card
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = stringResource(R.string.perm_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = stringResource(R.string.perm_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                PermissionRowItem(
                    icon = Icons.Default.NotificationsActive,
                    title = stringResource(R.string.perm_notif_title),
                    subtitle = stringResource(R.string.perm_notif_desc),
                    granted = permStatus.notificationsGranted,
                    ctaText = stringResource(R.string.perm_grant_cta),
                    testTag = "grant_notif_permission_button",
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                )

                PermissionRowItem(
                    icon = Icons.Default.Layers,
                    title = stringResource(R.string.perm_overlay_title),
                    subtitle = stringResource(R.string.perm_overlay_desc),
                    granted = permStatus.overlayGranted,
                    ctaText = stringResource(R.string.perm_open_settings),
                    testTag = "grant_overlay_permission_button",
                    onClick = { openOverlayPermissionSettings(context) },
                )

                PermissionRowItem(
                    icon = Icons.Default.Fullscreen,
                    title = stringResource(R.string.perm_fullscreen_title),
                    subtitle = stringResource(R.string.perm_fullscreen_desc),
                    granted = permStatus.fullScreenIntentGranted,
                    ctaText = stringResource(R.string.perm_open_settings),
                    testTag = "grant_fullscreen_intent_button",
                    onClick = { openFullScreenIntentSettings(context) },
                )

                PermissionRowItem(
                    icon = Icons.Default.LocationOn,
                    title = stringResource(R.string.perm_loc_fg_title),
                    subtitle = stringResource(R.string.perm_loc_fg_desc),
                    granted = permStatus.foregroundLocationGranted,
                    ctaText = stringResource(R.string.perm_grant_cta),
                    testTag = "grant_fg_location_button",
                    onClick = {
                        fgLocationLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                    },
                )

                PermissionRowItem(
                    icon = Icons.Default.MyLocation,
                    title = stringResource(R.string.perm_loc_bg_title),
                    subtitle = if (permStatus.foregroundLocationGranted) {
                        stringResource(R.string.perm_loc_bg_desc)
                    } else {
                        "Vui lòng bật quyền Vị trí chính xác (mục 4) trước khi bật vị trí nền."
                    },
                    granted = permStatus.backgroundLocationGranted,
                    enabled = permStatus.foregroundLocationGranted,
                    ctaText = stringResource(R.string.perm_grant_cta),
                    testTag = "grant_bg_location_button",
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        }
                    },
                )

                PermissionRowItem(
                    icon = Icons.Default.BatteryChargingFull,
                    title = stringResource(R.string.perm_battery_title),
                    subtitle = stringResource(R.string.perm_battery_desc),
                    granted = permStatus.batteryOptimizationIgnored,
                    ctaText = stringResource(R.string.perm_open_settings),
                    testTag = "open_battery_settings_button",
                    onClick = { openBatteryOptimizationSettings(context) },
                )
            }
        }

        // Account card
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Tài khoản Shipper: $shipperName",
                    style = MaterialTheme.typography.titleLarge,
                )
                if (!shipperEmail.isNullOrBlank()) {
                    Text(
                        text = shipperEmail,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!labo.isFallbackDefault) {
                    Text(
                        text = "Labo: ${labo.displayName}" +
                            if (labo.address.isNotBlank()) "\n${labo.address}" else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = onSignOut,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("sign_out_button"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.login_sign_out), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun PermissionRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    ctaText: String,
    testTag: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (granted) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = if (granted) Icons.Default.CheckCircle else icon,
                contentDescription = null,
                tint = if (granted) MedicalTeal else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (granted) {
                Text(
                    text = stringResource(R.string.perm_granted),
                    style = MaterialTheme.typography.labelLarge,
                    color = MedicalTeal,
                )
            } else {
                Button(
                    onClick = onClick,
                    enabled = enabled,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag(testTag),
                ) {
                    Text(ctaText)
                }
            }
        }
    }
}
