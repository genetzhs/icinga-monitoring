package io.github.genetzhs.icingamonitor

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.genetzhs.icingamonitor.ui.EventsScreen
import io.github.genetzhs.icingamonitor.ui.MonitorScreen
import io.github.genetzhs.icingamonitor.ui.MonitorViewModel
import io.github.genetzhs.icingamonitor.ui.SettingsScreen
import io.github.genetzhs.icingamonitor.ui.theme.AuroraBackground
import io.github.genetzhs.icingamonitor.ui.theme.CinematicColors
import io.github.genetzhs.icingamonitor.ui.theme.PulseTheme
import io.github.genetzhs.icingamonitor.ui.theme.tactileClickable

class MainActivity : FragmentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (debuggable && intent.getBooleanExtra("demo", false)) {
            val repo = (application as PulseApp).repository
            lifecycleScope.launch { repo.enableDemoMode() }
        }
        setContent {
            PulseTheme {
                PulseRoot(activity = this)
            }
        }
        handleProblemIntent(intent)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleProblemIntent(intent)
    }

    private fun handleProblemIntent(intent: android.content.Intent?) {
        val key = intent?.getStringExtra(io.github.genetzhs.icingamonitor.service.AlertNotifier.EXTRA_PROBLEM_KEY) ?: return
        intent.removeExtra(io.github.genetzhs.icingamonitor.service.AlertNotifier.EXTRA_PROBLEM_KEY)
        androidx.lifecycle.ViewModelProvider(this)[MonitorViewModel::class.java].openProblemFromNotification(key)
    }
}

@Composable
private fun PulseRoot(
    activity: FragmentActivity,
    vm: MonitorViewModel = viewModel()
) {
    val context = LocalContext.current
    val state by vm.uiState.collectAsStateWithLifecycle()
    val countdownSeconds by vm.countdownSeconds.collectAsStateWithLifecycle()
    val testResults by vm.testResult.collectAsStateWithLifecycle()
    val actionMsg by vm.actionMessage.collectAsStateWithLifecycle()
    val requestedProblem by vm.requestedProblem.collectAsStateWithLifecycle()
    var activeTab by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    val lockEnabledNow = (context.applicationContext as PulseApp).settingsStore.settings.value.biometricLockEnabled
    var unlocked by remember { mutableStateOf(!lockEnabledNow) }
    var promptShowing by remember { mutableStateOf(false) }
    var lockUnavailable by remember { mutableStateOf(false) }

    /** [enabling]: the user just switched the lock on, so an unusable lock is refused instead of locking them out. */
    fun triggerBiometric(enabling: Boolean = false) {
        if (promptShowing) return
        val bm = BiometricManager.from(activity)
        val authenticators = if (Build.VERSION.SDK_INT >= 30) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        }
        val can = bm.canAuthenticate(authenticators)
        if (can != BiometricManager.BIOMETRIC_SUCCESS) {
            if (enabling) {
                // Never lock the user out: refuse to turn the lock on.
                vm.updateAlertSettings(state.alertSettings.copy(biometricLockEnabled = false))
                vm.showMessage(activity.getString(R.string.main_lock_setup_first))
                unlocked = true
            } else {
                // Fail closed: stay locked until the device has a usable screen lock again.
                lockUnavailable = true
            }
            return
        }
        lockUnavailable = false
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    promptShowing = false
                    unlocked = true
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    promptShowing = false
                }
            }
        )
        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(activity.getString(R.string.main_biometric_title))
            .setSubtitle(activity.getString(R.string.main_biometric_subtitle))
            .setAllowedAuthenticators(authenticators)
        if (Build.VERSION.SDK_INT < 30) builder.setNegativeButtonText(activity.getString(R.string.main_cancel))
        promptShowing = true
        prompt.authenticate(builder.build())
    }

    // Re-lock only after the app has been in background for a while, so short trips
    // (file picker for import/export, biometric dialog, share sheet) don't tear down the UI.
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    var stoppedAt by remember { mutableStateOf(0L) }
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            val enabled = (context.applicationContext as PulseApp).settingsStore.settings.value.biometricLockEnabled
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> if (!promptShowing) stoppedAt = System.currentTimeMillis()
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    val away = if (stoppedAt > 0) System.currentTimeMillis() - stoppedAt else 0L
                    stoppedAt = 0L
                    if (enabled && away > 60_000L) unlocked = false
                    if (enabled && !unlocked) triggerBiometric()
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Test the prompt immediately when the user turns the lock on
    var lastLockSetting by remember { mutableStateOf(lockEnabledNow) }
    LaunchedEffect(state.alertSettings.biometricLockEnabled) {
        val enabled = state.alertSettings.biometricLockEnabled
        if (enabled && !lastLockSetting) {
            unlocked = false
            triggerBiometric(enabling = true)
        }
        if (!enabled) unlocked = true
        lastLockSetting = enabled
    }

    // Apply a language change from Settings: recreate so every screen reloads its strings.
    // Compare with the language actually applied (not the placeholder initial UI state) to avoid a loop.
    val appliedLanguage = remember { LocaleHelper.language(context) }
    LaunchedEffect(state.alertSettings.language, state.masters) {
        if (state.masters.isNotEmpty() && state.alertSettings.language != appliedLanguage) activity.recreate()
    }

    LaunchedEffect(requestedProblem) {
        if (requestedProblem != null) activeTab = 0
    }

    LaunchedEffect(actionMsg) {
        actionMsg?.let {
            snackbarHostState.showSnackbar(it)
            vm.clearActionMessage()
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AuroraBackground()

        if (!unlocked) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = CinematicColors.VioletHi,
                    modifier = Modifier.size(48.dp)
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.main_locked_title),
                    color = CinematicColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(14.dp))
                if (lockUnavailable) {
                    Text(
                        text = stringResource(R.string.main_lock_unavailable),
                        color = CinematicColors.TextMuted,
                        fontSize = 13.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS))
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CinematicColors.Violet)
                    ) {
                        Text(stringResource(R.string.main_security_settings))
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Button(
                    onClick = { triggerBiometric() },
                    colors = ButtonDefaults.buttonColors(containerColor = CinematicColors.Violet)
                ) {
                    Text(stringResource(R.string.main_unlock))
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
            ) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (activeTab) {
                        0 -> MonitorScreen(
                            state = state,
                            countdownSeconds = countdownSeconds,
                            onRefresh = vm::refreshNow,
                            onToggleMaster = vm::toggleMasterFilter,
                            onToggleSeverity = vm::toggleSeverityFilter,
                            onSearchChange = vm::setSearch,
                            onCycleAckFilter = vm::cycleAckFilter,
                            onToggleHardOnly = vm::toggleHardOnly,
                            onToggleHideMuted = vm::toggleHideMuted,
                            onToggleGroupByHost = vm::toggleGroupByHost,
                            onResetFilters = vm::resetFilters,
                            onMuteProblem = vm::muteProblem,
                            onUnmuteProblem = vm::unmuteProblem,
                            onAckProblem = vm::ackProblem,
                            onDowntimeProblem = vm::downtimeProblem,
                            onRecheckProblem = vm::recheckProblem,
                            onGoToSettings = { activeTab = 2 },
                            requestedProblem = requestedProblem,
                            onRequestedProblemShown = vm::requestedProblemShown
                        )
                        1 -> EventsScreen(
                            events = state.events,
                            onClearEvents = vm::clearEvents
                        )
                        else -> SettingsScreen(
                            state = state,
                            testResults = testResults,
                            getCredentials = vm::getCredentials,
                            onSaveMaster = vm::saveMasterAndCredentials,
                            onTestMaster = vm::testMasterConnection,
                            onFetchFingerprint = vm::fetchFingerprint,
                            onUpdateSettings = vm::updateAlertSettings,
                            onTestNotification = vm::sendTestNotification,
                            onExportBackup = vm::exportBackupJson,
                            backupNeedsPassword = vm::backupNeedsPassword,
                            onImportBackup = vm::importBackupJson
                        )
                    }

                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
                    )
                }

                // Docked Bottom Bar (fixed flush at bottom)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xF00D0E17))
                        .border(BorderStroke(1.dp, CinematicColors.Edge), RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                        .navigationBarsPadding()
                        .height(60.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DockTab(
                            label = stringResource(R.string.main_tab_monitor),
                            icon = Icons.Rounded.MonitorHeart,
                            selected = activeTab == 0,
                            onClick = { activeTab = 0 }
                        )
                        DockTab(
                            label = stringResource(R.string.main_tab_events),
                            icon = Icons.Rounded.History,
                            selected = activeTab == 1,
                            onClick = { activeTab = 1 }
                        )
                        DockTab(
                            label = stringResource(R.string.main_tab_settings),
                            icon = Icons.Rounded.Settings,
                            selected = activeTab == 2,
                            onClick = { activeTab = 2 }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DockTab(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .tactileClickable(pressedScale = 0.95f) { onClick() }
            .padding(horizontal = 24.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) Color.White else CinematicColors.TextFaint,
            modifier = Modifier.size(21.dp)
        )
        Text(
            text = label,
            color = if (selected) Color.White else CinematicColors.TextFaint,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
        if (selected) {
            Box(
                modifier = Modifier
                    .width(20.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(CinematicColors.VioletHi)
            )
        }
    }
}
