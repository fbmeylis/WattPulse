package com.wattpulse.widget

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.wattpulse.widget.data.ChargingSnapshot
import com.wattpulse.widget.data.ChargingSpeedReader
import com.wattpulse.widget.data.CurrentUnitMode
import com.wattpulse.widget.data.ExtremeChargingController
import com.wattpulse.widget.data.WidgetPreferences
import com.wattpulse.widget.service.ChargingMonitorService
import com.wattpulse.widget.service.ChargingTriggerJobService
import com.wattpulse.widget.widget.ChargingWidget1x1Provider
import com.wattpulse.widget.widget.ChargingWidgetProvider
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ChargingTriggerJobService.schedule(this)

        val configureWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (configureWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            val resultValue = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, configureWidgetId)
            setResult(Activity.RESULT_OK, resultValue)
        }

        setContent {
            WattPulseTheme {
                WattPulseScreen()
            }
        }
    }
}

@Composable
private fun WattPulseTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WattPulseScreen() {
    val context = LocalContext.current
    val prefs = remember { WidgetPreferences(context) }

    var snapshot by remember { mutableStateOf(ChargingSpeedReader.read(context)) }
    var maxScale by remember { mutableFloatStateOf(prefs.maxWattScale) }
    var liveMonitor by remember { mutableStateOf(prefs.liveMonitorEnabled) }
    var richNotifDesign by remember { mutableStateOf(prefs.richNotificationDesign) }
    var extremeMode by remember { mutableStateOf(prefs.extremeChargeEnabled) }
    var extremeScreenSaver by remember { mutableStateOf(prefs.extremeReduceScreenDrain) }
    var dualCell by remember { mutableStateOf(prefs.dualCellBattery) }
    var unitMode by remember { mutableStateOf(prefs.currentUnitMode) }
    var autoStartReady by remember { mutableStateOf(ExtremeChargingController.isUnrestrictedBattery(context)) }
    var pendingPreviewAfterGrant by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (pendingPreviewAfterGrant) {
                pendingPreviewAfterGrant = false
                ChargingMonitorService.postPreviewNotification(context)
            } else if (snapshot.isPlugged && prefs.liveMonitorEnabled) {
                ChargingMonitorService.startIfAllowed(context)
            }
        } else {
            pendingPreviewAfterGrant = false
        }
    }

    fun ensureNotificationPermissionIfNeeded(forPreview: Boolean = false): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            pendingPreviewAfterGrant = forPreview
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        return granted
    }

    LaunchedEffect(Unit) {
        if (liveMonitor) {
            ensureNotificationPermissionIfNeeded(forPreview = false)
        }
    }

    // Live 1-second refresh & sync with home screen widget or notification quick-action taps
    LaunchedEffect(maxScale, dualCell, unitMode) {
        while (true) {
            val latest = ChargingSpeedReader.read(context)
            snapshot = latest
            extremeMode = latest.extremeChargeEnabled
            liveMonitor = prefs.liveMonitorEnabled
            richNotifDesign = prefs.richNotificationDesign
            autoStartReady = ExtremeChargingController.isUnrestrictedBattery(context)

            ChargingWidgetProvider.updateAllWidgets(context, latest)
            if (latest.isPlugged && prefs.liveMonitorEnabled) {
                ChargingMonitorService.startIfAllowed(context, fromChargerEvent = true)
            }
            delay(1000L)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(
                            id = if (extremeMode) R.drawable.ic_bolt_extreme else R.drawable.ic_bolt_active
                        ),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column {
                    Text(
                        text = "WattPulse",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Dynamic Charging Speed & Live Status",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Live Dynamic Widget Mirror Card with Extreme Button
            LiveWidgetPreviewCard(
                snapshot = snapshot,
                onToggleExtreme = {
                    val next = ExtremeChargingController.toggle(context, snapshot.isPlugged)
                    extremeMode = next
                    val updated = ChargingSpeedReader.read(context)
                    snapshot = updated
                    ChargingWidgetProvider.updateAllWidgets(context, updated)
                    ChargingMonitorService.refreshNotificationIfRunning(context)
                }
            )

            // One-tap Pin Widget CTAs (1x1 Circle Dial + 3x1 Wide Bar)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = { requestPinChargingWidget(context, is1x1 = true) },
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                    shape = CircleShape
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_bolt_active),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Pin 1×1 Circle",
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Button(
                    onClick = { requestPinChargingWidget(context, is1x1 = false) },
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                    shape = CircleShape
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_bolt_active),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Pin 3×1 Bar",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Auto-Start on Charger Reliability Card (fixes Android 12–15 background FGS blocks)
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (autoStartReady) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (autoStartReady) {
                                    "✓ Auto-Start on Charger Ready"
                                } else {
                                    "Enable Auto-Start on Charger"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (autoStartReady) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                }
                            )
                            Text(
                                text = if (autoStartReady) {
                                    "Widgets & live status wake automatically when you plug in a cable or wireless pad."
                                } else {
                                    "Android blocks apps from starting automatically on plug-in unless set to Unrestricted battery."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (autoStartReady) {
                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f)
                                }
                            )
                        }
                    }

                    if (!autoStartReady) {
                        Button(
                            onClick = { ExtremeChargingController.requestUnrestrictedBattery(context) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = CircleShape
                        ) {
                            Text(
                                text = "Allow Unrestricted Auto-Start",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (ExtremeChargingController.hasOemAutostartManager()) {
                        OutlinedButton(
                            onClick = { ExtremeChargingController.openOemAutostartSettings(context) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                text = "Open Phone Autostart Settings",
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // Dedicated Live Charging Status & Notification Studio Card
            LiveStatusNotificationStudioCard(
                snapshot = snapshot,
                enabled = liveMonitor,
                richDesign = richNotifDesign,
                onToggleEnabled = { nextEnabled ->
                    liveMonitor = nextEnabled
                    prefs.liveMonitorEnabled = nextEnabled
                    if (nextEnabled) {
                        val hasPerm = ensureNotificationPermissionIfNeeded(forPreview = false)
                        if (hasPerm && snapshot.isPlugged) {
                            ChargingMonitorService.startIfAllowed(context)
                        }
                    } else {
                        ChargingMonitorService.stop(context)
                    }
                },
                onSelectDesign = { useRich ->
                    richNotifDesign = useRich
                    prefs.richNotificationDesign = useRich
                    ChargingMonitorService.refreshNotificationIfRunning(context)
                },
                onTestInShade = {
                    if (ensureNotificationPermissionIfNeeded(forPreview = true)) {
                        ChargingMonitorService.postPreviewNotification(context)
                    }
                }
            )

            // Extreme Charging Card
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (extremeMode) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SettingToggleRow(
                        title = "⚡ Extreme Charge Mode",
                        subtitle = "Activates 1-second turbo telemetry (when Live Status is enabled), lights up the circular turbo ring on your 1×1 widget, and reduces parasitic drain while plugged in.",
                        checked = extremeMode,
                        onCheckedChange = { enabled ->
                            ExtremeChargingController.setEnabled(context, enabled, snapshot.isPlugged)
                            extremeMode = enabled
                            val updated = ChargingSpeedReader.read(context)
                            snapshot = updated
                            ChargingWidgetProvider.updateAllWidgets(context, updated)
                            ChargingMonitorService.refreshNotificationIfRunning(context)
                        }
                    )

                    SettingToggleRow(
                        title = "Auto-dim screen heat while Extreme Charging",
                        subtitle = "Temporarily dims brightness & sets a 15s timeout while plugged in so 2.5–4.5 W of display heat goes into faster battery charging instead of thermal throttling. Restores automatically on unplug.",
                        checked = extremeScreenSaver,
                        onCheckedChange = { enabled ->
                            if (enabled && !ExtremeChargingController.canWriteSystemSettings(context)) {
                                context.startActivity(ExtremeChargingController.requestWriteSettingsIntent(context))
                            }
                            extremeScreenSaver = enabled
                            prefs.extremeReduceScreenDrain = enabled
                            if (enabled && extremeMode && snapshot.isPlugged) {
                                ExtremeChargingController.applyDisplayDrainReduction(context, prefs)
                            } else if (!enabled) {
                                ExtremeChargingController.restoreDisplaySettingsIfNeeded(context, prefs)
                            }
                        }
                    )

                    OutlinedButton(
                        onClick = { ExtremeChargingController.openOemHardwareBoostSettings(context) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            text = ExtremeChargingController.getOemBoostButtonLabel(),
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Gauge Scale Settings Card
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Speed Dial Ceiling",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Match the circular 12-segment dial and 10-segment bar to your phone's max charger wattage.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val scales = listOf(15f, 30f, 45f, 65f, 100f, 120f)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        scales.forEach { option ->
                            FilterChip(
                                selected = maxScale == option,
                                onClick = {
                                    maxScale = option
                                    prefs.maxWattScale = option
                                    snapshot = ChargingSpeedReader.read(context)
                                    ChargingWidgetProvider.updateAllWidgets(context, snapshot)
                                    ChargingMonitorService.refreshNotificationIfRunning(context)
                                },
                                label = { Text("${option.toInt()} W") }
                            )
                        }
                    }
                }
            }

            // Sensor Calibration Card
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    SettingToggleRow(
                        title = "Dual-cell battery pack (2×)",
                        subtitle = "Enable on dual-series fast-charge phones (e.g. SuperVOOC / HyperCharge) if wattage reads at half speed.",
                        checked = dualCell,
                        onCheckedChange = { enabled ->
                            dualCell = enabled
                            prefs.dualCellBattery = enabled
                            prefs.resetSessionPeak()
                            snapshot = ChargingSpeedReader.read(context)
                            ChargingWidgetProvider.updateAllWidgets(context, snapshot)
                            ChargingMonitorService.refreshNotificationIfRunning(context)
                        }
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Current Sensor Scale",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Standard Android reports microamperes (µA). Switch to Legacy (mA) only if your phone reads 0.0 W while charging.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = unitMode == CurrentUnitMode.MICROAMPS,
                                onClick = {
                                    unitMode = CurrentUnitMode.MICROAMPS
                                    prefs.currentUnitMode = CurrentUnitMode.MICROAMPS
                                    prefs.resetSessionPeak()
                                    snapshot = ChargingSpeedReader.read(context)
                                    ChargingWidgetProvider.updateAllWidgets(context, snapshot)
                                },
                                label = { Text("Standard (µA)") }
                            )
                            FilterChip(
                                selected = unitMode == CurrentUnitMode.MILLIAMPS,
                                onClick = {
                                    unitMode = CurrentUnitMode.MILLIAMPS
                                    prefs.currentUnitMode = CurrentUnitMode.MILLIAMPS
                                    prefs.resetSessionPeak()
                                    snapshot = ChargingSpeedReader.read(context)
                                    ChargingWidgetProvider.updateAllWidgets(context, snapshot)
                                },
                                label = { Text("Legacy OEM (mA)") }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveStatusNotificationStudioCard(
    snapshot: ChargingSnapshot,
    enabled: Boolean,
    richDesign: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectDesign: (Boolean) -> Unit,
    onTestInShade: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "live_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.45f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )
    val cardContainerColor by animateColorAsState(
        targetValue = if (enabled) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        label = "card_bg"
    )
    val previewAlpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.45f,
        label = "preview_alpha"
    )

    val demoWatts = if (snapshot.isPlugged) snapshot.formattedWattsNumber else "34.2"
    val demoElec = if (snapshot.isPlugged) {
        "${snapshot.plugType.label} · ${snapshot.batteryPercent}%"
    } else {
        "Cable (AC) · 7,630 mA · 4.48 V"
    }
    val demoEta = if (snapshot.isPlugged) snapshot.formattedEtaBadge else "Full in 24m"
    val demoTier = when {
        snapshot.isPlugged && snapshot.extremeChargeEnabled -> "${snapshot.sourceBadgeLabel} · ⚡"
        snapshot.isPlugged -> snapshot.formattedSourceAndTier
        snapshot.extremeChargeEnabled -> "Cable · ⚡"
        else -> "Cable · Super Fast"
    }
    val demoSegments = if (snapshot.isPlugged) snapshot.filledSegments else 7
    val demoIcon = if (snapshot.isPlugged) {
        ChargingWidgetProvider.resolveSourceIcon(snapshot)
    } else {
        R.drawable.ic_source_cable
    }

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = cardContainerColor,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (enabled) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                },
                shape = RoundedCornerShape(26.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top Studio Header: Pulsing Beacon + Title + Quick Status Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier.size(34.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (enabled) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .scale(pulseScale)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(
                                    if (enabled) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    }
                                )
                        )
                    }

                    Column {
                        Text(
                            text = "Live Status & Notification",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = when {
                                !enabled -> "Disabled · No status notification or background stream"
                                snapshot.isPlugged -> "Streaming live wattage to widgets & shade"
                                else -> "Armed · Starts automatically when plugged in"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (enabled) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            }
                        )
                        .clickable { onToggleEnabled(!enabled) }
                        .padding(horizontal = 11.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (enabled) "LIVE" else "OFF",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (enabled) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            // Simulated Notification Shade Preview Banner
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(previewAlpha)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(20.dp)
                    )
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                painter = painterResource(id = demoIcon),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "WattPulse · $demoEta",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = if (enabled) "Shade Banner Preview" else "Notification Muted",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = demoWatts,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "W",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.secondaryContainer)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = demoEta,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = demoTier,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }

                    if (richDesign) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            for (i in 1..10) {
                                val barColor = when {
                                    i > demoSegments -> MaterialTheme.colorScheme.surfaceContainerHighest
                                    i >= 8 || snapshot.extremeChargeEnabled -> MaterialTheme.colorScheme.tertiary
                                    else -> MaterialTheme.colorScheme.primary
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxSize()
                                        .clip(CircleShape)
                                        .background(barColor)
                                )
                            }
                        }
                    } else {
                        LinearProgressIndicator(
                            progress = { (demoSegments / 10f).coerceIn(0.05f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(CircleShape)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = demoElec,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "⚡ Extreme  ·  Turn Off",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Style Switcher + Test in Shade Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = richDesign,
                    onClick = { onSelectDesign(true) },
                    label = { Text("10-Bar Gauge") }
                )
                FilterChip(
                    selected = !richDesign,
                    onClick = { onSelectDesign(false) },
                    label = { Text("Minimal Bar") }
                )
                Spacer(modifier = Modifier.weight(1f))
                OutlinedButton(
                    onClick = onTestInShade,
                    shape = CircleShape
                ) {
                    Text(
                        text = "Preview",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            // Prominent Enable / Disable Tactile Master Button
            Button(
                onClick = { onToggleEnabled(!enabled) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = CircleShape,
                colors = if (enabled) {
                    ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                } else {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                }
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_bolt_active),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (enabled) {
                        "Disable Live Status & Notification"
                    } else {
                        "Enable Live Status & Notification"
                    },
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun LiveWidgetPreviewCard(
    snapshot: ChargingSnapshot,
    onToggleExtreme: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (snapshot.extremeChargeEnabled) 1.5.dp else 1.dp,
                color = if (snapshot.extremeChargeEnabled) {
                    MaterialTheme.colorScheme.tertiary
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                },
                shape = RoundedCornerShape(28.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (snapshot.isPlugged || snapshot.extremeChargeEnabled) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(
                                id = ChargingWidgetProvider.resolveSourceIcon(snapshot)
                            ),
                            contentDescription = null,
                            tint = if (snapshot.isPlugged || snapshot.extremeChargeEnabled) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = if (snapshot.isPlugged) snapshot.plugType.label else "Standby",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (snapshot.isPlugged) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Text(
                            text = "${snapshot.batteryPercent}% battery",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (snapshot.extremeChargeEnabled) {
                                    MaterialTheme.colorScheme.tertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                }
                            )
                            .clickable { onToggleExtreme() }
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (snapshot.extremeChargeEnabled) "⚡ Extreme" else "⚡ Boost",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (snapshot.extremeChargeEnabled) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (snapshot.isPlugged) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                }
                            )
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = snapshot.speedTier.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (snapshot.isPlugged) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }

            // Hero Wattage Display + Live Time-to-Full Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = snapshot.formattedWattsNumber,
                        fontSize = 50.sp,
                        lineHeight = 52.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "W",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (snapshot.isPlugged) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (snapshot.isPlugged) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            }
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = snapshot.formattedEtaBadge,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (snapshot.isPlugged) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            // 10-segment dynamic Material You gauge bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (i in 1..10) {
                    val segColor = when {
                        !snapshot.isPlugged || i > snapshot.filledSegments ->
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        i >= 8 || snapshot.extremeChargeEnabled ->
                            MaterialTheme.colorScheme.tertiary
                        else ->
                            MaterialTheme.colorScheme.primary
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(segColor)
                    )
                }
            }

            // Electrical sub-row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = snapshot.formattedElectricalLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (snapshot.isPlugged && snapshot.peakWatts > 0.05) {
                    Text(
                        text = "Peak ${snapshot.formattedPeak}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

private fun requestPinChargingWidget(context: Context, is1x1: Boolean) {
    val appWidgetManager = AppWidgetManager.getInstance(context)
    val providerClass = if (is1x1) {
        ChargingWidget1x1Provider::class.java
    } else {
        ChargingWidgetProvider::class.java
    }
    val provider = ComponentName(context, providerClass)
    if (appWidgetManager.isRequestPinAppWidgetSupported) {
        appWidgetManager.requestPinAppWidget(provider, null, null)
    }
}
