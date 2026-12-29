package com.wrick.DacVolumeFix.ui

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.wrick.DacVolumeFix.service.UsbUnlockService
import com.wrick.DacVolumeFix.util.AppLogger

class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "MainActivity"
        const val ACTION_USB_PERMISSION = "com.wrick.DacVolumeFix.USB_PERMISSION"
        private const val KEY_SHOW_AUDIO_RATIONALE = "key_show_audio_rationale"
        private const val REQ_CODE_USB_PERMISSION = 200
    }

    private val viewModel: MainViewModel by viewModels()
    private lateinit var usbManager: UsbManager
    private var hasNotificationPermission by mutableStateOf(true)
    private var hasAudioPermission by mutableStateOf(true)
    private var showAudioRationaleDialog by mutableStateOf(false)
    private var navigateToDiagnosticsTrigger by mutableIntStateOf(0)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasNotificationPermission = isGranted
        AppLogger.i(TAG, "Notification permission result: $isGranted")
    }

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasAudioPermission = isGranted
        AppLogger.i(TAG, "Audio permission result: $isGranted")
    }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            AppLogger.i(TAG, "usbReceiver onReceive action: ${intent?.action}")
            when (intent?.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED,
                UsbUnlockService.ACTION_UNLOCK_COMPLETED -> {
                    viewModel.refreshDeviceState()
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val detachedDevice: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                    }
                    if (detachedDevice == null || UsbTrampolineActivity.isAudioDevice(detachedDevice)) {
                        viewModel.onDeviceDetached(detachedDevice)
                        if (detachedDevice == null || !UsbUnlockService.isWithinSelfResetCooldown(detachedDevice.vendorId, detachedDevice.productId)) {
                            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                            nm.cancel(UsbUnlockService.NOTIFICATION_ID)
                            nm.cancel(UsbUnlockService.RESULT_NOTIFICATION_ID)
                        }
                    }
                }
                ACTION_USB_PERMISSION -> {
                    val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                    }
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    AppLogger.i(TAG, "USB permission callback for ${device?.productName}: granted=$granted")
                    if (granted && device != null) {
                        viewModel.onPermissionGranted(device)
                    } else {
                        viewModel.onPermissionDenied(device)
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager

        // System UI Integration: Edge to edge behind status and navigation bars
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.attributes.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
                window.isStatusBarContrastEnforced = false
            }
        }

        checkNotificationPermission()
        checkAudioPermission()

        showAudioRationaleDialog = savedInstanceState?.getBoolean(KEY_SHOW_AUDIO_RATIONALE)
            ?: !hasAudioPermission

        handlePermissionRequestIntent(intent)
        if (intent?.getStringExtra("extra_navigate_to") == "diagnostics") {
            intent?.removeExtra("extra_navigate_to")
            navigateToDiagnosticsTrigger++
        }

        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(UsbUnlockService.ACTION_UNLOCK_COMPLETED)
            addAction(ACTION_USB_PERMISSION)
        }
        ContextCompat.registerReceiver(
            this,
            usbReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        setContent {
            DacVolumeFixTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val navController = rememberNavController()
                    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                    val isAutoApplyEnabled by viewModel.isAutoApplyEnabled.collectAsStateWithLifecycle()
                    val isDriftGuardEnabled by viewModel.isDriftGuardEnabled.collectAsStateWithLifecycle()
                    val liveVolumeDb by viewModel.liveVolumeDb.collectAsStateWithLifecycle()

                    LaunchedEffect(navigateToDiagnosticsTrigger) {
                        if (navigateToDiagnosticsTrigger > 0) {
                            navController.navigate("diagnostics") {
                                launchSingleTop = true
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = "main"
                    ) {
                        composable(
                            route = "main",
                            enterTransition = {
                                slideIntoContainer(
                                    AnimatedContentTransitionScope.SlideDirection.Right,
                                    animationSpec = tween(
                                        durationMillis = 300,
                                        easing = FastOutSlowInEasing
                                    )
                                )
                            },
                            exitTransition = {
                                slideOutOfContainer(
                                    AnimatedContentTransitionScope.SlideDirection.Left,
                                    animationSpec = tween(
                                        durationMillis = 300,
                                        easing = FastOutSlowInEasing
                                    )
                                )
                            }
                        ) {
                            val onRequestNotificationPermission = remember { { requestNotificationPermission() } }
                            val onRequestAudioPermission = remember { { requestAudioPermission() } }
                            val onDismissAudioRationale = remember { { showAudioRationaleDialog = false } }
                            val onConfirmAudioRationale = remember {
                                {
                                    showAudioRationaleDialog = false
                                    requestAudioPermission()
                                }
                            }
                            val onAutoApplyChanged = remember { { enabled: Boolean -> viewModel.setAutoApply(enabled) } }
                            val onDriftGuardChanged = remember { { enabled: Boolean -> viewModel.setDriftGuard(enabled) } }
                            val onLiveVolumeChanged = remember { { volDb: Int -> viewModel.setLiveVolume(volDb) } }
                            val onLiveVolumeCommitted = remember { { volDb: Int -> viewModel.commitLiveVolume(volDb) } }
                            val onApplyLiveVolume = remember {
                                {
                                    viewModel.applyLiveVolume { dev -> requestUsbPermission(dev) }
                                }
                            }
                            val onManualApply = remember {
                                {
                                    viewModel.triggerManualApply { dev -> requestUsbPermission(dev) }
                                }
                            }
                            val onOpenDiagnostics = remember {
                                {
                                    navController.navigate("diagnostics") { launchSingleTop = true }
                                }
                            }
                            val onOpenInfo = remember {
                                {
                                    navController.navigate("info") { launchSingleTop = true }
                                }
                            }

                            MainScreen(
                                uiState = uiState,
                                isAutoApplyEnabled = isAutoApplyEnabled,
                                isDriftGuardEnabled = isDriftGuardEnabled,
                                liveVolumeDb = liveVolumeDb,
                                hasNotificationPermission = hasNotificationPermission,
                                hasAudioPermission = hasAudioPermission,
                                showAudioRationaleDialog = showAudioRationaleDialog,
                                onRequestNotificationPermission = onRequestNotificationPermission,
                                onRequestAudioPermission = onRequestAudioPermission,
                                onDismissAudioRationale = onDismissAudioRationale,
                                onConfirmAudioRationale = onConfirmAudioRationale,
                                onAutoApplyChanged = onAutoApplyChanged,
                                onDriftGuardChanged = onDriftGuardChanged,
                                onLiveVolumeChanged = onLiveVolumeChanged,
                                onLiveVolumeCommitted = onLiveVolumeCommitted,
                                onApplyLiveVolume = onApplyLiveVolume,
                                onManualApply = onManualApply,
                                onOpenDiagnostics = onOpenDiagnostics,
                                onOpenInfo = onOpenInfo
                            )
                        }

                        composable(
                            route = "info",
                            enterTransition = {
                                slideIntoContainer(
                                    AnimatedContentTransitionScope.SlideDirection.Left,
                                    animationSpec = tween(
                                        durationMillis = 300,
                                        easing = FastOutSlowInEasing
                                    )
                                )
                            },
                            exitTransition = {
                                slideOutOfContainer(
                                    AnimatedContentTransitionScope.SlideDirection.Right,
                                    animationSpec = tween(
                                        durationMillis = 300,
                                        easing = FastOutSlowInEasing
                                    )
                                )
                            }
                        ) {
                            val onNavigateBack = remember {
                                {
                                    if (navController.currentBackStackEntry?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true &&
                                        navController.previousBackStackEntry != null
                                    ) {
                                        navController.popBackStack()
                                    }
                                    Unit
                                }
                            }
                            InfoScreen(
                                onNavigateBack = onNavigateBack,
                                onOpenDiagnostics = { navController.navigate("diagnostics") { launchSingleTop = true } }
                            )
                        }

                        composable(
                            route = "diagnostics",
                            enterTransition = {
                                slideIntoContainer(
                                    AnimatedContentTransitionScope.SlideDirection.Left,
                                    animationSpec = tween(
                                        durationMillis = 300,
                                        easing = FastOutSlowInEasing
                                    )
                                )
                            },
                            exitTransition = {
                                slideOutOfContainer(
                                    AnimatedContentTransitionScope.SlideDirection.Right,
                                    animationSpec = tween(
                                        durationMillis = 300,
                                        easing = FastOutSlowInEasing
                                    )
                                )
                            }
                        ) {
                            DiagnosticsScreen(
                                onNavigateBack = {
                                    if (navController.currentBackStackEntry?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true &&
                                        navController.previousBackStackEntry != null
                                    ) {
                                        navController.popBackStack()
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    private fun requestUsbPermission(device: UsbDevice) {
        val intent = Intent(ACTION_USB_PERMISSION).apply {
            setPackage(packageName)
            putExtra(UsbManager.EXTRA_DEVICE, device)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val permissionIntent = PendingIntent.getBroadcast(applicationContext, REQ_CODE_USB_PERMISSION, intent, flags)
        usbManager.requestPermission(device, permissionIntent)
    }

    private fun checkNotificationPermission() {
        hasNotificationPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun checkAudioPermission() {
        hasAudioPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestAudioPermission() {
        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_SHOW_AUDIO_RATIONALE, showAudioRationaleDialog)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePermissionRequestIntent(intent)
        if (intent.getStringExtra("extra_navigate_to") == "diagnostics") {
            intent.removeExtra("extra_navigate_to")
            navigateToDiagnosticsTrigger++
        }
    }

    private fun handlePermissionRequestIntent(intent: Intent?) {
        val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(UsbTrampolineActivity.EXTRA_REQUEST_PERMISSION_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra<UsbDevice>(UsbTrampolineActivity.EXTRA_REQUEST_PERMISSION_DEVICE)
        }
        if (device != null) {
            intent?.removeExtra(UsbTrampolineActivity.EXTRA_REQUEST_PERMISSION_DEVICE)
            if (!usbManager.hasPermission(device)) {
                AppLogger.i(TAG, "Prompting USB permission for ${device.productName}")
                requestUsbPermission(device)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        checkNotificationPermission()
        checkAudioPermission()
        viewModel.refreshDeviceState()
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            unregisterReceiver(usbReceiver)
        } catch (e: Exception) {
            // Receiver not registered
        }
    }
}
