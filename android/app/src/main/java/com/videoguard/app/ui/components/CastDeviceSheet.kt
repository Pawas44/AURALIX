package com.videoguard.app.ui.components

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter
import android.os.Build
import android.provider.Settings
import androidx.appcompat.view.ContextThemeWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SettingsInputHdmi
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.mediarouter.app.MediaRouteButton
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastState
import com.videoguard.app.cast.CastManager
import com.videoguard.app.service.PlaybackController

private data class OutputDeviceEntry(
    val id: String,
    val name: String,
    val subtitle: String,
    val icon: ImageVector,
    val isActive: Boolean,
    val routeInfo: MediaRouter.RouteInfo? = null
)

/**
 * Integrates the official Google Cast SDK (MediaRouteButton + CastContext) together
 * with Android MediaRouter & AudioManager device discovery and system fallback.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastDeviceBottomSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var refreshTrigger by remember { mutableIntStateOf(0) }

    val isCastSdkAvailable by CastManager.isSdkAvailable.collectAsState()
    val castState by CastManager.castState.collectAsState()
    val isCastConnected by CastManager.isConnected.collectAsState()
    val connectedCastDevice by CastManager.connectedDeviceName.collectAsState()
    val castStatusMessage by CastManager.statusMessage.collectAsState()
    val currentTrack by PlaybackController.currentTrack.collectAsState()

    val (activeRouteName, externalDevices) = remember(refreshTrigger) {
        discoverRealPlaybackDevices(context)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xF8101219),
        dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.28f)) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF22D3EE).copy(alpha = 0.25f), Color(0xFF38BDF8).copy(alpha = 0.12f))
                                )
                            )
                            .border(1.dp, Color(0xFF22D3EE).copy(alpha = 0.35f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isCastConnected) Icons.Default.CastConnected else Icons.Default.Cast,
                            contentDescription = null,
                            tint = Color(0xFF22D3EE),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Connect to a device",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isCastConnected) "Casting to ${connectedCastDevice ?: "Chromecast"}" else "Cast, Bluetooth & local outputs",
                            color = Color(0xFF9EA4B8),
                            fontSize = 12.sp
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = { refreshTrigger++ },
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Scan devices",
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = Color.White,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Active Playback Target Hero Card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (isCastConnected) Color(0xFF102430) else Color(0xFF171A24),
                border = BorderStroke(
                    1.dp,
                    if (isCastConnected) Color(0xFF22D3EE).copy(alpha = 0.65f) else Color.White.copy(alpha = 0.12f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF22D3EE).copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isCastConnected) Icons.Default.CastConnected else Icons.Default.Smartphone,
                            contentDescription = null,
                            tint = Color(0xFF22D3EE),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isCastConnected) (connectedCastDevice ?: "Chromecast Device") else activeRouteName.ifBlank { "This Device" },
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (isCastConnected) "Active Google Cast output" else "Listening on this output",
                            color = Color(0xFF22D3EE),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color(0xFF22D3EE).copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "ACTIVE",
                            color = Color(0xFF22D3EE),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Google Cast SDK Native MediaRouteButton Picker Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White.copy(alpha = 0.05f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.08f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cast,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    isCastConnected -> "Switch Cast Receiver"
                                    castState == CastState.CONNECTING -> "Connecting to Cast..."
                                    else -> "Google Cast Devices"
                                },
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    !castStatusMessage.isNullOrBlank() -> castStatusMessage!!
                                    !isCastSdkAvailable -> "Google Play Services Cast unavailable"
                                    castState == CastState.NO_DEVICES_AVAILABLE -> "No Chromecast found on Wi-Fi"
                                    else -> "Tap the Cast icon to pick a TV or speaker"
                                },
                                color = Color(0xFF9EA4B8),
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (isCastSdkAvailable) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .padding(2.dp)
                            ) {
                                AndroidView(
                                    factory = { ctx ->
                                        val themedCtx = ContextThemeWrapper(ctx, androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
                                        MediaRouteButton(themedCtx).apply {
                                            try {
                                                CastButtonFactory.setUpMediaRouteButton(ctx.applicationContext, this)
                                            } catch (_: Exception) {}
                                        }
                                    },
                                    modifier = Modifier.size(40.dp)
                                )
                            }
                        }
                    }

                    if (isCastConnected) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (currentTrack != null) {
                                Button(
                                    onClick = {
                                        CastManager.castTrack(currentTrack!!, PlaybackController.currentTimeSeconds.value)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF22D3EE),
                                        contentColor = Color.Black
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Cast Now Playing", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            OutlinedButton(
                                onClick = { CastManager.disconnect() },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color(0xFFFF5252).copy(alpha = 0.55f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF8A80)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Disconnect", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "NEARBY WIRELESS & AUDIO ROUTES",
                color = Color(0xFF8F96AB),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Spacer(modifier = Modifier.height(8.dp))

            if (externalDevices.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White.copy(alpha = 0.04f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.07f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Speaker,
                                contentDescription = null,
                                tint = Color(0xFF9EA4B8),
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "No external speakers connected",
                                color = Color.White,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Pair Bluetooth headphones or pick Chromecast above.",
                                color = Color(0xFF8F96AB),
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 190.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(externalDevices, key = { it.id }) { dev ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (dev.isActive) Color(0xFF102430) else Color.White.copy(alpha = 0.05f),
                            border = BorderStroke(
                                1.dp,
                                if (dev.isActive) Color(0xFF22D3EE).copy(alpha = 0.55f)
                                else Color.White.copy(alpha = 0.08f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val route = dev.routeInfo
                                    if (route != null) {
                                        try {
                                            val router = context.getSystemService(Context.MEDIA_ROUTER_SERVICE) as? MediaRouter
                                            val routeTypes = MediaRouter.ROUTE_TYPE_LIVE_AUDIO or MediaRouter.ROUTE_TYPE_LIVE_VIDEO
                                            router?.selectRoute(routeTypes, route)
                                            refreshTrigger++
                                        } catch (_: Exception) {
                                            openSystemOutputSettings(context)
                                        }
                                    } else {
                                        openSystemOutputSettings(context)
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(if (dev.isActive) Color(0xFF22D3EE).copy(alpha = 0.16f) else Color.White.copy(alpha = 0.08f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = dev.icon,
                                        contentDescription = null,
                                        tint = if (dev.isActive) Color(0xFF22D3EE) else Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = dev.name,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = dev.subtitle,
                                        color = Color(0xFF9EA4B8),
                                        fontSize = 11.5.sp
                                    )
                                }
                                if (dev.isActive) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Connected",
                                        tint = Color(0xFF22D3EE),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { openCastSettings(context) },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cast Settings", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }

                Button(
                    onClick = { openSystemOutputSettings(context) },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF22D3EE),
                        contentColor = Color.Black
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Bluetooth & Audio", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

private fun discoverRealPlaybackDevices(context: Context): Pair<String, List<OutputDeviceEntry>> {
    val entries = mutableListOf<OutputDeviceEntry>()
    val seenNames = mutableSetOf<String>()
    var activeName = "This Device Speaker"

    try {
        val router = context.getSystemService(Context.MEDIA_ROUTER_SERVICE) as? MediaRouter
        if (router != null) {
            val types = MediaRouter.ROUTE_TYPE_LIVE_AUDIO or MediaRouter.ROUTE_TYPE_LIVE_VIDEO
            val selectedRoute = router.getSelectedRoute(types)
            val defaultRoute = router.defaultRoute
            activeName = selectedRoute?.getName(context)?.toString()?.takeIf { it.isNotBlank() } ?: activeName

            val count = router.routeCount
            for (i in 0 until count) {
                val route = router.getRouteAt(i)
                val name = route.getName(context)?.toString()?.trim().orEmpty()
                if (name.isBlank() || route == defaultRoute) continue
                val isSelected = route == selectedRoute
                seenNames.add(name.lowercase())
                entries.add(
                    OutputDeviceEntry(
                        id = "route_${i}_$name",
                        name = name,
                        subtitle = route.description?.toString()?.takeIf { it.isNotBlank() }
                            ?: if (isSelected) "Connected media route" else "Available media route",
                        icon = if (route.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH) {
                            Icons.Default.BluetoothAudio
                        } else {
                            Icons.Default.Cast
                        },
                        isActive = isSelected,
                        routeInfo = route
                    )
                )
            }
        }
    } catch (_: Exception) {}

    try {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val outputs = audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
        for (dev in outputs) {
            val (label, icon) = when (dev.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth Audio" to Icons.Default.BluetoothAudio
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLE_SPEAKER,
                AudioDeviceInfo.TYPE_BLE_BROADCAST -> "Bluetooth LE Audio" to Icons.Default.BluetoothAudio
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired Headphones" to Icons.Default.Headphones
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_USB_HEADSET -> "USB Audio Device" to Icons.Default.Usb
                AudioDeviceInfo.TYPE_HDMI,
                AudioDeviceInfo.TYPE_HDMI_ARC -> "HDMI Display Audio" to Icons.Default.SettingsInputHdmi
                else -> continue
            }
            val product = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                dev.productName?.toString()?.trim().orEmpty()
            } else {
                ""
            }
            val displayName = if (product.isNotBlank() && !product.equals(Build.MODEL, ignoreCase = true)) {
                product
            } else {
                label
            }
            if (seenNames.add(displayName.lowercase())) {
                entries.add(
                    OutputDeviceEntry(
                        id = "audio_${dev.id}_$displayName",
                        name = displayName,
                        subtitle = label,
                        icon = icon,
                        isActive = true,
                        routeInfo = null
                    )
                )
            }
        }
    } catch (_: Exception) {}

    return activeName to entries
}

private fun openCastSettings(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        openSystemOutputSettings(context)
    }
}

private fun openSystemOutputSettings(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {}
    }
}
