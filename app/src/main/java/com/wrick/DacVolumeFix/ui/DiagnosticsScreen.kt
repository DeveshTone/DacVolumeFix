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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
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
import com.wrick.DacVolumeFix.util.AppLogger

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val usbManager = remember { context.getSystemService(Context.USB_SERVICE) as UsbManager }
    val repository = remember { DacRepository(context) }

    var refreshTrigger by remember { mutableStateOf(0) }
    val logs = remember(refreshTrigger) { AppLogger.getLog() }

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

    val connectedDevices: List<UsbDevice> = remember(refreshTrigger) {
        usbManager.deviceList.values.toList()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Diagnostics & Logs") },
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
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Spacer(modifier = Modifier.height(4.dp))
            }

            // System Environment Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "SYSTEM & BUILD INFO",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Text("Build Type: ${BuildConfig.BUILD_TYPE} (v${BuildConfig.VERSION_NAME} code ${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodyMedium)
                        Text("Android SDK: API ${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE})", style = MaterialTheme.typography.bodyMedium)
                        Text("Device: ${Build.MANUFACTURER} ${Build.MODEL}", style = MaterialTheme.typography.bodyMedium)
                        Text("Fingerprint: ${Build.FINGERPRINT}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // Permissions Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "PERMISSIONS STATE",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "RECORD_AUDIO: ${if (hasRecordAudio) "GRANTED" else "DENIED / MISSING"}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (hasRecordAudio) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = "POST_NOTIFICATIONS: ${if (hasPostNotifications) "GRANTED" else "DENIED / MISSING"}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (hasPostNotifications) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // Connected USB Devices Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "CONNECTED USB DEVICES (${connectedDevices.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(onClick = { refreshTrigger++ }) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Probe")
                            }
                        }

                        if (connectedDevices.isEmpty()) {
                            Text(
                                text = "No USB devices currently enumerated by UsbManager.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            connectedDevices.forEach { dev ->
                                val hasPerm = usbManager.hasPermission(dev)
                                val status = repository.getDeviceStatus(dev.vendorId, dev.productId)
                                val lastDecision = repository.getLastDecision(dev.vendorId, dev.productId)
                                val rawDescriptorHex = if (hasPerm) {
                                    try {
                                        val conn = usbManager.openDevice(dev)
                                        val raw = conn?.rawDescriptors
                                        try { conn?.close() } catch (_: Exception) {}
                                        raw?.joinToString("") { "%02X".format(it) }?.take(4096)
                                    } catch (_: Exception) { null }
                                } else {
                                    null
                                }
                                var hasPlayback = false
                                val interfaceDetails = mutableListOf<String>()

                                for (i in 0 until dev.interfaceCount) {
                                    val intf = dev.getInterface(i)
                                    val isAudio = intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO
                                    if (isAudio && intf.interfaceSubclass == 0x02) {
                                        hasPlayback = true
                                    }
                                    interfaceDetails.add("Intf #$i: class ${intf.interfaceClass}, sub ${intf.interfaceSubclass}, proto ${intf.interfaceProtocol}")
                                }

                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = dev.productName ?: "USB Device",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "VID: 0x${dev.vendorId.toString(16).padStart(4, '0').uppercase()}  PID: 0x${dev.productId.toString(16).padStart(4, '0').uppercase()}",
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Text(
                                            text = "Permission: ${if (hasPerm) "GRANTED" else "NOT GRANTED"}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (hasPerm) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                        )
                                        Text(
                                            text = "Playback Audio Interface: ${if (hasPlayback) "YES" else "NO"}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Text(
                                            text = "Persisted Status: ${status.name}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (lastDecision != null) {
                                            Text(
                                                text = "Last Decision: ${lastDecision.first} (${lastDecision.second})",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.tertiary
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = interfaceDetails.joinToString("\n"),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (!rawDescriptorHex.isNullOrEmpty()) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = "Raw Descriptors Hex (${rawDescriptorHex.length} chars):",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = rawDescriptorHex,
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

            // Hardware DAC Self-Test Card (Debug Only)
            if (BuildConfig.DEBUG) {
                item {
                    var testRunning by remember { mutableStateOf(false) }
                    var testReport by remember { mutableStateOf<com.wrick.DacVolumeFix.usb.SelfTestReport?>(null) }
                    val scope = rememberCoroutineScope()

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "HARDWARE SELF-TEST (DEBUG ONLY)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Executes full hardware verification: Enumerate -> Read initial volume -> Write -10 dB -> Verify read-back -> RESTORE original volume.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            val audioDev = connectedDevices.firstOrNull { dev ->
                                (0 until dev.interfaceCount).any { i -> dev.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_AUDIO }
                            }

                            Button(
                                onClick = {
                                    if (audioDev != null) {
                                        testRunning = true
                                        scope.launch {
                                            testReport = com.wrick.DacVolumeFix.usb.DacSelfTest.runSelfTest(usbManager, audioDev)
                                            testRunning = false
                                        }
                                    }
                                },
                                enabled = !testRunning && audioDev != null,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(if (testRunning) "Running Self-Test..." else "Run Hardware Self-Test")
                            }

                            if (audioDev == null) {
                                Text("Connect a USB DAC with granted permission to run self-test.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }

                            testReport?.let { report ->
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Results: ${if (report.passed) "PASSED (All steps verified & restored)" else "FAILED"}",
                                    fontWeight = FontWeight.Bold,
                                    color = if (report.passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                )
                                report.steps.forEach { step ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(step.stepName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                        Text(if (step.passed) "✓ PASS" else "✗ FAIL", color = if (step.passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Text(step.details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            // Ring Buffer Log Lines Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "RECENT IN-MEMORY LOGS (Last 200 lines)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )

                        val horizontalScroll = rememberScrollState()
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 300.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = logs.ifBlank { "No logs recorded yet." },
                                modifier = Modifier
                                    .padding(8.dp)
                                    .horizontalScroll(horizontalScroll),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.navigationBarsPadding())
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
