package com.wrick.DacVolumeFix.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    dotColor: Color? = null
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = containerColor,
        contentColor = contentColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (dotColor != null) {
                Canvas(modifier = Modifier.size(6.dp)) {
                    drawCircle(color = dotColor)
                }
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun HigSectionHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 2.dp)
    )
}

@Composable
fun HigInsetGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
            ),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            content = content
        )
    }
}

@Composable
fun HigSwitchRow(
    icon: ImageVector,
    iconBg: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = MaterialTheme.colorScheme.secondary,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}

@Composable
fun HigNavigationRow(
    icon: ImageVector,
    iconBg: Color,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (onClick != null) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    uiState: DacUiState,
    isAutoApplyEnabled: Boolean,
    isDriftGuardEnabled: Boolean,
    liveVolumeDb: Int,
    hasNotificationPermission: Boolean,
    hasAudioPermission: Boolean,
    showAudioRationaleDialog: Boolean = false,
    onRequestNotificationPermission: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    onDismissAudioRationale: () -> Unit = {},
    onConfirmAudioRationale: () -> Unit = {},
    onAutoApplyChanged: (Boolean) -> Unit,
    onDriftGuardChanged: (Boolean) -> Unit,
    onLiveVolumeChanged: (Int) -> Unit,
    onLiveVolumeCommitted: (Int) -> Unit,
    onApplyLiveVolume: () -> Unit,
    onManualApply: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenInfo: () -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    if (showAudioRationaleDialog) {
        AlertDialog(
            onDismissRequest = onDismissAudioRationale,
            shape = RoundedCornerShape(18.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            icon = {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            },
            title = {
                Text(
                    text = "Suppress USB Audio Popup",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Text(
                    text = "Many USB DACs expose a microphone endpoint. Allowing Microphone access prevents Android's repeated capture warning on connect. DacVolumeFix never records or stores audio.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirmAudioRationale) {
                    Text("Allow", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissAudioRationale) {
                    Text("Not Now")
                }
            }
        )
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "DacVolumeFix",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = paddingValues.calculateTopPadding())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // ==========================================
                // PERMISSION REPAIR BANNERS
                // ==========================================
                if (!hasAudioPermission || !hasNotificationPermission) {
                    HigSectionHeader(title = "PERMISSIONS")
                    if (!hasAudioPermission) {
                        PermissionRepairCard(
                            icon = Icons.Rounded.Mic,
                            title = "Microphone Access Needed",
                            description = "Suppresses Android's USB capture popup on attach.",
                            actionLabel = "Allow",
                            onAction = onRequestAudioPermission
                        )
                    }
                    if (!hasNotificationPermission) {
                        PermissionRepairCard(
                            icon = Icons.Rounded.NotificationsActive,
                            title = "Notifications Off",
                            description = "Enable to see background status and alerts.",
                            actionLabel = "Enable",
                            onAction = onRequestNotificationPermission
                        )
                    }
                }

                // ==========================================
                // SECTION 1: USB DAC STATUS
                // ==========================================
                HigSectionHeader(title = "USB DAC")

                val heroIconTint by animateColorAsState(
                    targetValue = when (uiState) {
                        is DacUiState.UnlockSuccess -> MaterialTheme.colorScheme.secondary
                        is DacUiState.UnlockFailed -> MaterialTheme.colorScheme.error
                        is DacUiState.Applying -> MaterialTheme.colorScheme.tertiary
                        is DacUiState.DacConnected -> MaterialTheme.colorScheme.primary
                        is DacUiState.Idle -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    label = "heroTint"
                )
                val heroIconBg by animateColorAsState(
                    targetValue = when (uiState) {
                        is DacUiState.UnlockSuccess -> MaterialTheme.colorScheme.secondaryContainer
                        is DacUiState.UnlockFailed -> MaterialTheme.colorScheme.errorContainer
                        is DacUiState.Applying -> MaterialTheme.colorScheme.tertiaryContainer
                        is DacUiState.DacConnected -> MaterialTheme.colorScheme.primaryContainer
                        is DacUiState.Idle -> MaterialTheme.colorScheme.surfaceVariant
                    },
                    label = "heroBg"
                )

                HigInsetGroup {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(heroIconBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = when (uiState) {
                                        is DacUiState.UnlockSuccess -> Icons.Rounded.CheckCircle
                                        is DacUiState.UnlockFailed -> Icons.Rounded.Warning
                                        else -> Icons.Rounded.Headphones
                                    },
                                    contentDescription = null,
                                    tint = heroIconTint,
                                    modifier = Modifier.size(24.dp)
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                val title = when (uiState) {
                                    is DacUiState.Idle -> "No USB DAC Connected"
                                    is DacUiState.DacConnected -> uiState.deviceName
                                    is DacUiState.Applying -> uiState.deviceName
                                    is DacUiState.UnlockSuccess -> uiState.deviceName
                                    is DacUiState.UnlockFailed -> uiState.deviceName
                                }
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )

                                val sub = when (uiState) {
                                    is DacUiState.Idle -> "Plug in a USB-C DAC or headphone adapter"
                                    is DacUiState.DacConnected -> uiState.idsFormatted
                                    is DacUiState.Applying -> "Applying ${uiState.targetVolumeFormatted}..."
                                    is DacUiState.UnlockSuccess -> "${uiState.idsFormatted} · ${uiState.statusMessage}".trimStart(' ', '·')
                                    is DacUiState.UnlockFailed -> uiState.idsFormatted.ifEmpty { "Action needed" }
                                }
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = if (uiState is DacUiState.DacConnected) FontFamily.Monospace else FontFamily.SansSerif,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            when (uiState) {
                                is DacUiState.Idle -> StatusPill(
                                    text = "Standby",
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    dotColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                is DacUiState.DacConnected -> StatusPill(
                                    text = "Ready",
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.primary,
                                    dotColor = MaterialTheme.colorScheme.primary
                                )
                                is DacUiState.Applying -> StatusPill(
                                    text = "Applying",
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                    contentColor = MaterialTheme.colorScheme.tertiary,
                                    dotColor = MaterialTheme.colorScheme.tertiary
                                )
                                is DacUiState.UnlockSuccess -> StatusPill(
                                    text = "Unlocked",
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.secondary,
                                    dotColor = MaterialTheme.colorScheme.secondary
                                )
                                is DacUiState.UnlockFailed -> StatusPill(
                                    text = when {
                                        uiState.isUnsupported -> "Unsupported"
                                        uiState.needsPermission -> "No Access"
                                        else -> "Blocked"
                                    },
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.error,
                                    dotColor = MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        when (uiState) {
                            is DacUiState.Idle, is DacUiState.Applying -> Unit
                            is DacUiState.DacConnected -> {
                                Button(
                                    onClick = onManualApply,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Text("Unlock Volume (${uiState.targetVolumeFormatted})", style = MaterialTheme.typography.titleSmall)
                                }
                            }
                            is DacUiState.UnlockSuccess -> {
                                // Subtle secondary Re-Apply action in HIG style (not competing with primary actions)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(role = Role.Button, onClick = onManualApply)
                                        .padding(vertical = 8.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Re-Apply",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            is DacUiState.UnlockFailed -> {
                                Text(
                                    text = uiState.reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Button(
                                    onClick = if (uiState.isUnsupported) onOpenDiagnostics else onManualApply,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Text(
                                        text = when {
                                            uiState.isUnsupported -> "Inspect in Diagnostics"
                                            uiState.needsPermission -> "Grant USB Permission"
                                            else -> "Retry"
                                        },
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                }
                            }
                        }
                    }
                }

                // ==========================================
                // SECTION 2: HARDWARE GAIN
                // ==========================================
                val isDacConnected = uiState !is DacUiState.Idle
                val isUnsupported = uiState is DacUiState.UnlockFailed && uiState.isUnsupported
                val canAdjustVolume = isDacConnected && !isUnsupported
                val isAlreadyAtTarget = uiState is DacUiState.UnlockSuccess && uiState.volumeDb == liveVolumeDb

                HigSectionHeader(title = "HARDWARE GAIN")

                HigInsetGroup {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.primary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Tune,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    text = "Target Level",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))

                            Text(
                                text = if (canAdjustVolume) "$liveVolumeDb dB" else "-- dB",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (canAdjustVolume) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        var sliderDb by remember {
                            mutableFloatStateOf(liveVolumeDb.toFloat())
                        }
                        LaunchedEffect(liveVolumeDb) {
                            sliderDb = liveVolumeDb.toFloat()
                        }

                        Slider(
                            value = sliderDb,
                            onValueChange = { raw ->
                                val rounded = raw.roundToInt()
                                sliderDb = rounded.toFloat()
                                onLiveVolumeChanged(rounded)
                            },
                            onValueChangeFinished = {
                                onLiveVolumeCommitted(sliderDb.roundToInt())
                            },
                            enabled = canAdjustVolume,
                            valueRange = -80f..0f,
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("-80 dB", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("0 dB (Unity)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        val presets = listOf(0, -6, -12, -20, -40)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            presets.forEach { preset ->
                                val selected = canAdjustVolume && liveVolumeDb == preset
                                Surface(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(enabled = canAdjustVolume) {
                                            sliderDb = preset.toFloat()
                                            onLiveVolumeCommitted(preset)
                                        },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    }
                                ) {
                                    Text(
                                        text = if (preset == 0) "0 dB" else "$preset dB",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) {
                                            Color.White
                                        } else if (canAdjustVolume) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                        },
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        // Show Apply button only when target differs from applied state (avoids redundant button when already at 0 dB)
                        if (canAdjustVolume && !isAlreadyAtTarget) {
                            Button(
                                onClick = onApplyLiveVolume,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = Color.White
                                )
                            ) {
                                Text("Apply $liveVolumeDb dB", style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                }

                // ==========================================
                // SECTION 3: AUTOMATION
                // ==========================================
                HigSectionHeader(title = "AUTOMATION")

                HigInsetGroup {
                    HigSwitchRow(
                        icon = Icons.Rounded.Bolt,
                        iconBg = MaterialTheme.colorScheme.primary,
                        title = "Auto-Apply on Connect",
                        subtitle = "Unlock volume automatically when DAC is attached",
                        checked = isAutoApplyEnabled,
                        onCheckedChange = onAutoApplyChanged
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(start = 58.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )

                    HigSwitchRow(
                        icon = Icons.Rounded.GraphicEq,
                        iconBg = MaterialTheme.colorScheme.secondary,
                        title = "Playback Drift Guard",
                        subtitle = "Optional background monitor while DAC is attached",
                        checked = isDriftGuardEnabled,
                        onCheckedChange = onDriftGuardChanged
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(start = 58.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )

                    HigNavigationRow(
                        icon = Icons.Rounded.Usb,
                        iconBg = MaterialTheme.colorScheme.tertiary,
                        title = "Quick Settings Tile",
                        subtitle = "Add \"Apply DAC Volume\" to Quick Settings"
                    )
                }

                // ==========================================
                // SECTION 4: SYSTEM (Single clean entry point)
                // ==========================================
                HigSectionHeader(title = "SYSTEM")

                HigInsetGroup {
                    HigNavigationRow(
                        icon = Icons.Rounded.BugReport,
                        iconBg = MaterialTheme.colorScheme.primary,
                        title = "Diagnostics & Logs",
                        onClick = onOpenDiagnostics
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(start = 58.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )

                    HigNavigationRow(
                        icon = Icons.Rounded.Info,
                        iconBg = MaterialTheme.colorScheme.onSurfaceVariant,
                        title = "About",
                        onClick = onOpenInfo
                    )
                }

                Spacer(modifier = Modifier.navigationBarsPadding())
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun PermissionRepairCard(
    icon: ImageVector,
    title: String,
    description: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                )
            }
            TextButton(
                onClick = onAction,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(actionLabel, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
