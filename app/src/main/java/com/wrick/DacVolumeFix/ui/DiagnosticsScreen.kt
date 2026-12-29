package com.wrick.DacVolumeFix.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.wrick.DacVolumeFix.BuildConfig
import com.wrick.DacVolumeFix.data.DacRepository
import com.wrick.DacVolumeFix.data.DeviceStatus
import com.wrick.DacVolumeFix.usb.DacSelfTest
import com.wrick.DacVolumeFix.usb.NativeBridge
import com.wrick.DacVolumeFix.usb.ParsedFeatureUnit
import com.wrick.DacVolumeFix.usb.SelfTestReport
import com.wrick.DacVolumeFix.usb.UsbDescriptorParser
import com.wrick.DacVolumeFix.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ProbedUsbDeviceInfo(
    val device: UsbDevice,
    val hasPermission: Boolean,
    val status: DeviceStatus,
    val lastDecision: Pair<String, String>?,
    val hasPlayback: Boolean,
    val featureUnits: List<ParsedFeatureUnit>,
    val rawDescriptorHex: String?
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val usbManager = remember { context.getSystemService(Context.USB_SERVICE) as UsbManager }
    val repository = remember { DacRepository(context) }

    var refreshTrigger by remember { mutableIntStateOf(0) }
    val logs = remember(refreshTrigger) { AppLogger.getLog() }
    var probedDevices by remember { mutableStateOf<List<ProbedUsbDeviceInfo>>(emptyList()) }

    var hasRecordAudio by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }

    var hasPostNotifications by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasRecordAudio = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        hasPostNotifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        refreshTrigger++
    }

    LaunchedEffect(refreshTrigger) {
        probedDevices = withContext(Dispatchers.IO) {
            usbManager.deviceList.values.map { dev ->
                val hasPerm = usbManager.hasPermission(dev)
                val status = repository.getDeviceStatus(dev.vendorId, dev.productId)
                val lastDecision = repository.getLastDecision(dev.vendorId, dev.productId)

                var rawBytes: ByteArray? = null
                if (hasPerm) {
                    try {
                        val conn = usbManager.openDevice(dev)
                        rawBytes = conn?.rawDescriptors
                        try { conn?.close() } catch (_: Exception) {}
                    } catch (_: Exception) {}
                }

                val featureUnits = if (rawBytes != null) {
                    UsbDescriptorParser.findAudioFeatureUnits(rawBytes)
                } else {
                    emptyList()
                }
                val rawHex = rawBytes?.joinToString("") { "%02X".format(it) }?.take(4096)
                val hasPlayback = (0 until dev.interfaceCount).any { i ->
                    val intf = dev.getInterface(i)
                    intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO && intf.interfaceSubclass == 0x02
                }

                ProbedUsbDeviceInfo(
                    device = dev,
                    hasPermission = hasPerm,
                    status = status,
                    lastDecision = lastDecision,
                    hasPlayback = hasPlayback,
                    featureUnits = featureUnits,
                    rawDescriptorHex = rawHex
                )
            }
        }
    }

    Scaffold(
        topBar = {
            var showLogMenu by remember { mutableStateOf(false) }
            TopAppBar(
                title = {
                    Text(
                        text = "Diagnostics",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { refreshTrigger++ }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(onClick = { AppLogger.shareLog(context) }) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share log")
                    }
                    Box {
                        IconButton(onClick = { showLogMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "More actions")
                        }
                        DropdownMenu(
                            expanded = showLogMenu,
                            onDismissRequest = { showLogMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Copy log") },
                                leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                                onClick = {
                                    showLogMenu = false
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("DAC Log", logs))
                                    Toast.makeText(context, "Log copied", Toast.LENGTH_SHORT).show()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Clear log") },
                                leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                                onClick = {
                                    showLogMenu = false
                                    AppLogger.clearLog()
                                    refreshTrigger++
                                    Toast.makeText(context, "Log cleared", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    HigSectionHeader(title = "ENVIRONMENT")
                    Spacer(modifier = Modifier.height(4.dp))
                    HigInsetGroup {
                        DiagRow("Version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${BuildConfig.BUILD_TYPE}")
                        DiagDivider()
                        DiagRow("Device", "${Build.MANUFACTURER} ${Build.MODEL} (API ${Build.VERSION.SDK_INT})")
                        DiagDivider()
                        DiagRow(
                            "Native Shim",
                            if (NativeBridge.isAvailable) "Loaded" else "Unavailable",
                            if (NativeBridge.isAvailable) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                        )
                        DiagDivider()
                        DiagRow(
                            "Permissions",
                            "Audio: ${if (hasRecordAudio) "OK" else "Denied"} · Notify: ${if (hasPostNotifications) "OK" else "Denied"}",
                            if (hasRecordAudio && hasPostNotifications) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                        )
                    }
                }

                item {
                    HigSectionHeader(title = "USB DEVICES (${probedDevices.size})")
                    Spacer(modifier = Modifier.height(4.dp))
                    HigInsetGroup {
                        if (probedDevices.isEmpty()) {
                            Text(
                                text = "No USB devices detected.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        } else {
                            probedDevices.forEachIndexed { idx, info ->
                                val dev = info.device
                                val vidPid = "0x%04X:0x%04X".format(dev.vendorId, dev.productId)
                                var showRaw by remember(dev.deviceId) { mutableStateOf(false) }

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = dev.productName ?: "USB Device",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = info.status.name,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Text(
                                        text = "$vidPid · USB Perm: ${if (info.hasPermission) "Yes" else "No"} · Playback: ${if (info.hasPlayback) "Yes" else "No"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (info.featureUnits.isNotEmpty()) {
                                        Text(
                                            text = "FU: " + info.featureUnits.joinToString { "#${it.unitId} ch=${it.volumeChannels}" },
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    info.lastDecision?.let { ld ->
                                        Text(
                                            text = "${ld.first}: ${ld.second}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (!info.rawDescriptorHex.isNullOrEmpty()) {
                                        Text(
                                            text = if (showRaw) "Hide Descriptors" else "Show Raw Descriptors (${info.rawDescriptorHex.length / 2} B)",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .clickable { showRaw = !showRaw }
                                                .padding(vertical = 10.dp)
                                        )
                                        if (showRaw) {
                                            Text(
                                                text = info.rawDescriptorHex,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                if (idx < probedDevices.lastIndex) {
                                    DiagDivider()
                                }
                            }
                        }
                    }
                }

                if (BuildConfig.DEBUG) {
                    item {
                        var testRunning by remember { mutableStateOf(false) }
                        var testReport by remember { mutableStateOf<SelfTestReport?>(null) }
                        val scope = rememberCoroutineScope()

                        HigSectionHeader(title = "SELF-TEST (DEBUG)")
                        Spacer(modifier = Modifier.height(4.dp))
                        HigInsetGroup {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val audioDev = probedDevices.firstOrNull { info ->
                                    (0 until info.device.interfaceCount).any { i ->
                                        info.device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_AUDIO
                                    }
                                }?.device

                                Button(
                                    onClick = {
                                        if (audioDev != null) {
                                            testRunning = true
                                            scope.launch {
                                                try {
                                                    testReport = DacSelfTest.runSelfTest(usbManager, audioDev)
                                                    refreshTrigger++
                                                } finally {
                                                    testRunning = false
                                                }
                                            }
                                        }
                                    },
                                    enabled = !testRunning && audioDev != null,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(if (testRunning) "Running..." else "Run Hardware Self-Test")
                                }

                                testReport?.let { report ->
                                    Text(
                                        text = if (report.passed) "PASSED (Restored)" else "FAILED",
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (report.passed) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                                    )
                                    report.steps.forEach { step ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = step.stepName,
                                                style = MaterialTheme.typography.bodySmall,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                if (step.passed) "PASS" else "FAIL",
                                                color = if (step.passed) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    HigSectionHeader(title = "LOGS")
                    Spacer(modifier = Modifier.height(4.dp))
                    HigInsetGroup {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp)
                                .heightIn(max = 260.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = logs.ifBlank { "No logs recorded yet." },
                                modifier = Modifier
                                    .padding(10.dp)
                                    .verticalScroll(rememberScrollState())
                                    .horizontalScroll(rememberScrollState()),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.navigationBarsPadding())
                    Spacer(modifier = Modifier.height(14.dp))
                }
            }
        }
    }
}

@Composable
private fun DiagRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = valueColor,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun DiagDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 16.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant
    )
}
