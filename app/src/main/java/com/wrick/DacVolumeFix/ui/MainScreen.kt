package com.wrick.DacVolumeFix.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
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
fun MiuixSectionHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 2.dp)
    )
}

@Composable
fun MiuixCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing)
            ),
        shape = RoundedCornerShape(22.dp),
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
fun MiuixSwitchRow(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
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
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}

@Composable
fun MiuixNavigationRow(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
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

        if (onClick != null) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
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
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            icon = {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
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
                    text = "Many USB DACs include a headset microphone endpoint. Granting Microphone permission stops Android from showing a system warning popup every time you plug in your DAC. DacVolumeFix never records or stores audio.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = onConfirmAudioRationale,
                    shape = RoundedCornerShape(50)
                ) {
                    Text("Allow")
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
                        color = MaterialTheme.colorScheme.onBackground
                    )
                },
                actions = {
                    IconButton(onClick = onOpenDiagnostics) {
                        Icon(
                            imageVector = Icons.Rounded.BugReport,
                            contentDescription = "Diagnostics",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    IconButton(onClick = onOpenInfo) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "About",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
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
                .padding(top = paddingValues.calculateTopPadding()),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // ==========================================
                // PERMISSION REPAIR BANNERS (Non-intrusive MIUIX style)
                // ==========================================
                if (!hasAudioPermission || !hasNotificationPermission) {
                    MiuixSectionHeader(title = "PERMISSIONS")
                    if (!hasAudioPermission) {
                        PermissionRepairCard(
                            icon = Icons.Rounded.Mic,
                            title = "Microphone Permission Missing",
                            description = "Grant to suppress Android's USB capture popup on DAC attach.",
                            actionLabel = "Grant",
                            onAction = onRequestAudioPermission
                        )
                    }
                    if (!hasNotificationPermission) {
                        PermissionRepairCard(
                            icon = Icons.Rounded.NotificationsActive,
                            title = "Notifications Disabled",
                            description = "Enable notifications to view background unlock status and alerts.",
                            actionLabel = "Enable",
                            onAction = onRequestNotificationPermission
                        )
                    }
                }

                // ==========================================
                // SECTION 1: DAC STATUS HERO CARD
                // ==========================================
                MiuixSectionHeader(title = "USB DAC")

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

                MiuixCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(15.dp))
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
                                    modifier = Modifier.size(26.dp)
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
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
                                    is DacUiState.Idle -> "Connect an Apple adapter or UAC1/UAC2 DAC"
                                    is DacUiState.DacConnected -> uiState.idsFormatted
                                    is DacUiState.Applying -> "Sending UAC volume control..."
                                    is DacUiState.UnlockSuccess -> uiState.idsFormatted.ifEmpty { "Hardware register verified" }
                                    is DacUiState.UnlockFailed -> uiState.idsFormatted.ifEmpty { "Action needed" }
                                }
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = if (uiState is DacUiState.DacConnected || uiState is DacUiState.UnlockSuccess) {
                                        FontFamily.Monospace
                                    } else {
                                        FontFamily.SansSerif
                                    },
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

                        // Status details & CTA
                        when (uiState) {
                            is DacUiState.Idle -> Unit
                            is DacUiState.DacConnected -> {
                                Button(
                                    onClick = onManualApply,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp),
                                    shape = RoundedCornerShape(50),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Unlock Volume (${uiState.targetVolumeFormatted})", style = MaterialTheme.typography.titleSmall)
                                }
                            }
                            is DacUiState.Applying -> {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Applying ${uiState.targetVolumeFormatted} and verifying hardware read-back...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    )
                                }
                            }
                            is DacUiState.UnlockSuccess -> {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.GraphicEq,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = uiState.statusMessage,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }

                                OutlinedButton(
                                    onClick = onManualApply,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp),
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Re-Apply Unlock", style = MaterialTheme.typography.titleSmall)
                                }
                            }
                            is DacUiState.UnlockFailed -> {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = uiState.reason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    )
                                }

                                if (uiState.isUnsupported) {
                                    OutlinedButton(
                                        onClick = onOpenDiagnostics,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(44.dp),
                                        shape = RoundedCornerShape(50),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        Text("Inspect Descriptors in Diagnostics", style = MaterialTheme.typography.titleSmall)
                                    }
                                } else {
                                    Button(
                                        onClick = onManualApply,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(46.dp),
                                        shape = RoundedCornerShape(50),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = Color.White
                                        )
                                    ) {
                                        Text(
                                            text = if (uiState.needsPermission) "Grant USB Permission" else "Retry Unlock",
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // ==========================================
                // SECTION 2: HARDWARE ATTENUATION SLIDER
                // ==========================================
                val isDacConnected = uiState !is DacUiState.Idle
                val isUnsupported = uiState is DacUiState.UnlockFailed && uiState.isUnsupported
                val canAdjustVolume = isDacConnected && !isUnsupported

                MiuixSectionHeader(title = "HARDWARE GAIN")

                MiuixCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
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
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Tune,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Target Hardware Level",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "0 dB = unity gain (full power)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            StatusPill(
                                text = if (canAdjustVolume) "$liveVolumeDb dB" else "-- dB",
                                containerColor = if (canAdjustVolume) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                contentColor = if (canAdjustVolume) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }

                        var sliderDb by remember(liveVolumeDb) {
                            mutableFloatStateOf(liveVolumeDb.toFloat())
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
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "-80 dB (Min)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "0 dB (Max)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Quick dB preset pills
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
                                        .clip(RoundedCornerShape(50))
                                        .clickable(enabled = canAdjustVolume) {
                                            sliderDb = preset.toFloat()
                                            onLiveVolumeCommitted(preset)
                                        },
                                    shape = RoundedCornerShape(50),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    }
                                ) {
                                    Text(
                                        text = if (preset == 0) "0 dB (Max)" else "$preset dB",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) {
                                            Color.White
                                        } else if (canAdjustVolume) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                        },
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }

                        if (canAdjustVolume) {
                            Button(
                                onClick = onApplyLiveVolume,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp),
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = Color.White
                                )
                            ) {
                                Text(
                                    text = "Apply Target ($liveVolumeDb dB)",
                                    style = MaterialTheme.typography.titleSmall
                                )
                            }
                        }
                    }
                }

                // ==========================================
                // SECTION 3: AUTOMATION & PREFERENCES (MIUIX Grouped Card)
                // ==========================================
                MiuixSectionHeader(title = "AUTOMATION & TOOLS")

                MiuixCard {
                    MiuixSwitchRow(
                        icon = Icons.Rounded.Bolt,
                        iconTint = MaterialTheme.colorScheme.primary,
                        iconBg = MaterialTheme.colorScheme.primaryContainer,
                        title = "Auto-apply on connect",
                        subtitle = "Unlock hardware volume automatically when a DAC is plugged in",
                        checked = isAutoApplyEnabled,
                        onCheckedChange = onAutoApplyChanged
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(start = 70.dp, end = 18.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )

                    MiuixSwitchRow(
                        icon = Icons.Rounded.GraphicEq,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        iconBg = MaterialTheme.colorScheme.secondaryContainer,
                        title = "Playback drift guard",
                        subtitle = "Watch playback start and quietly restore volume if Android resets it",
                        checked = isDriftGuardEnabled,
                        onCheckedChange = onDriftGuardChanged
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(start = 70.dp, end = 18.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )

                    MiuixNavigationRow(
                        icon = Icons.Rounded.Usb,
                        iconTint = MaterialTheme.colorScheme.tertiary,
                        iconBg = MaterialTheme.colorScheme.tertiaryContainer,
                        title = "Quick Settings Tile",
                        subtitle = "Add \"Apply DAC Volume\" to Control Center for OEM-proof one-tap apply"
                    )
                }

                // ==========================================
                // SECTION 4: SYSTEM & SUPPORT
                // ==========================================
                MiuixSectionHeader(title = "SYSTEM")

                MiuixCard {
                    MiuixNavigationRow(
                        icon = Icons.Rounded.BugReport,
                        iconTint = MaterialTheme.colorScheme.primary,
                        iconBg = MaterialTheme.colorScheme.primaryContainer,
                        title = "Diagnostics & Hardware Probe",
                        subtitle = "Inspect USB descriptors, device status, self-test, and logs",
                        onClick = onOpenDiagnostics
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(start = 70.dp, end = 18.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )

                    MiuixNavigationRow(
                        icon = Icons.Rounded.Info,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        iconBg = MaterialTheme.colorScheme.surfaceVariant,
                        title = "About DacVolumeFix",
                        subtitle = "Architecture, privacy policy, and open-source licenses",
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
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = Color.White
                )
            ) {
                Text(actionLabel, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
