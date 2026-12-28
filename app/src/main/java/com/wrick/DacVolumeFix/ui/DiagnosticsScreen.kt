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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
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
    val interfaceDetails: List<String>,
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

    val hasRecordAudio = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    val hasPostNotifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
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

                var hasPlayback = false
                val intfDetails = mutableListOf<String>()
                for (i in 0 until dev.interfaceCount) {
                    val intf = dev.getInterface(i)
                    if (intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO && intf.interfaceSubclass == 0x02) {
                        hasPlayback = true
                    }
                    intfDetails.add("Intf #$i: class ${intf.interfaceClass}, sub ${intf.interfaceSubclass}, proto ${intf.interfaceProtocol}")
                }

                ProbedUsbDeviceInfo(
                    device = dev,
                    hasPermission = hasPerm,
                    status = status,
                    lastDecision = lastDecision,
                    hasPlayback = hasPlayback,
                    interfaceDetails = intfDetails,
                    featureUnits = featureUnits,
                    rawDescriptorHex = rawHex
                )
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Diagnostics",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("DAC Log", logs))
                        Toast.makeText(context, "Log copied to clipboard", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy log")
                    }
                    IconButton(onClick = { AppLogger.shareLog(context) }) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share log")
                    }
                    IconButton(onClick = {
                        AppLogger.clearLog()
                        refreshTrigger++
                        Toast.makeText(context, "Log cleared", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Clear log")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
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
                    MiuixSectionHeader(title = "SYSTEM & BUILD")
                    Spacer(modifier = Modifier.height(4.dp))
                    MiuixCard {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "Build: ${BuildConfig.BUILD_TYPE} · v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                "Device: ${Build.MANUFACTURER} ${Build.MODEL}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                "Native Reset Shim: ${if (NativeBridge.isAvailable) "LOADED (libdac_reset.so)" else "UNAVAILABLE"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (NativeBridge.isAvailable) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                            )
                            Text(
                                "Fingerprint: ${Build.FINGERPRINT}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                item {
                    MiuixSectionHeader(title = "PERMISSIONS")
                    Spacer(modifier = Modifier.height(4.dp))
                    MiuixCard {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "RECORD_AUDIO: ${if (hasRecordAudio) "GRANTED" else "DENIED"}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (hasRecordAudio) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = "POST_NOTIFICATIONS: ${if (hasPostNotifications) "GRANTED" else "DENIED"}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (hasPostNotifications) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                item {
                    MiuixSectionHeader(title = "USB DEVICES (${probedDevices.size})")
                    Spacer(modifier = Modifier.height(4.dp))
                    MiuixCard {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Connected Hardware Probe",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                IconButton(onClick = { refreshTrigger++ }) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Probe")
                                }
                            }

                            if (probedDevices.isEmpty()) {
                                Text(
                                    text = "No USB devices currently enumerated by UsbManager.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                probedDevices.forEach { info ->
                                    val dev = info.device
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = dev.productName ?: "USB Device",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "VID: 0x${dev.vendorId.toString(16).padStart(4, '0').uppercase()}  PID: 0x${dev.productId.toString(16).padStart(4, '0').uppercase()}",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = FontFamily.Monospace
                                            )
                                            Text(
                                                text = "USB Permission: ${if (info.hasPermission) "GRANTED" else "NOT GRANTED"}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (info.hasPermission) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                                            )
                                            Text(
                                                text = "Playback Audio Interface: ${if (info.hasPlayback) "YES" else "NO"}",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            Text(
                                                text = "Persisted Status: ${info.status.name}",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            info.lastDecision?.let { ld ->
                                                Text(
                                                    text = "Last Decision: ${ld.first} (${ld.second})",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            if (info.featureUnits.isNotEmpty()) {
                                                Text(
                                                    text = "Feature Units: " + info.featureUnits.joinToString { "ID ${it.unitId} (UAC2=${it.isUac2}, ch=${it.volumeChannels})" },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontFamily = FontFamily.Monospace
                                                )
                                            }
                                            Text(
                                                text = info.interfaceDetails.joinToString("\n"),
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (!info.rawDescriptorHex.isNullOrEmpty()) {
                                                Text(
                                                    text = "Raw Descriptors (${info.rawDescriptorHex.length} hex chars):",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold
                                                )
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

                        MiuixSectionHeader(title = "HARDWARE SELF-TEST (DEBUG)")
                        Spacer(modifier = Modifier.height(4.dp))
                        MiuixCard {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Enumerates descriptors, reads pre-test volume, writes -10 dB, verifies read-back, and restores original volume.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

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
                                                testReport = DacSelfTest.runSelfTest(usbManager, audioDev)
                                                refreshTrigger++
                                                testRunning = false
                                            }
                                        }
                                    },
                                    enabled = !testRunning && audioDev != null,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text(if (testRunning) "Running Self-Test..." else "Run Hardware Self-Test")
                                }

                                if (audioDev == null) {
                                    Text(
                                        "Connect a USB DAC with granted permission to run self-test.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }

                                testReport?.let { report ->
                                    Text(
                                        text = "Result: ${if (report.passed) "PASSED (Verified & Restored)" else "FAILED"}",
                                        fontWeight = FontWeight.Bold,
                                        color = if (report.passed) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                                    )
                                    report.steps.forEach { step ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(step.stepName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                if (step.passed) "PASS" else "FAIL",
                                                color = if (step.passed) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Text(step.details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    MiuixSectionHeader(title = "IN-MEMORY LOGS (LAST 200 LINES)")
                    Spacer(modifier = Modifier.height(4.dp))
                    MiuixCard {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp)
                                .heightIn(max = 300.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                text = logs.ifBlank { "No logs recorded yet." },
                                modifier = Modifier
                                    .padding(10.dp)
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
