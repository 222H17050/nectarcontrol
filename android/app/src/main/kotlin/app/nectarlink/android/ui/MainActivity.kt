// SPDX-License-Identifier: GPL-3.0-or-later
package app.nectarlink.android.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.nectarlink.android.NectarlinkApplication
import app.nectarlink.android.R
import app.nectarlink.android.core.Core
import app.nectarlink.android.core.CoreState
import app.nectarlink.android.core.CoreStatus
import app.nectarlink.android.core.LocalNetwork
import app.nectarlink.android.core.PairingState
import app.nectarlink.android.service.ConnectionService
import app.nectarlink.android.ui.home.HomeScreen
import app.nectarlink.android.ui.pairing.PairingActions
import app.nectarlink.android.ui.pairing.PairingScreen
import app.nectarlink.android.ui.remote.RemoteMode
import app.nectarlink.android.ui.remote.RemoteScreen
import app.nectarlink.android.ui.settings.SettingsScreen
import app.nectarlink.android.ui.theme.Appearance
import app.nectarlink.android.ui.theme.NectarlinkTheme
import app.nectarlink.android.ui.walkthrough.WalkthroughScreen
import app.nectarlink.android.ui.walkthrough.WalkthroughStep
import app.nectarlink.android.ui.walkthrough.resolveStartupWalkthrough
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    @Volatile private var activeRemotePcId: String? = null
    private var requestedRemotePc by mutableStateOf<String?>(null)
    private var requestedRemoteMode by mutableStateOf(RemoteMode.Touchpad)
    private var pendingPairingLink by mutableStateOf<String?>(null)

    private val permissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            reconnect()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val core = (application as NectarlinkApplication).core
        val preferences = Preferences(this)
        window.decorView.post {
            val wanted = buildList {
                add(Manifest.permission.CAMERA)
                add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
                if (LocalNetwork.needed()) add(LocalNetwork.PERMISSION)
            }.filter { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
            if (wanted.isNotEmpty()) permissions.launch(wanted.toTypedArray())
        }
        if (savedInstanceState != null) {
            pendingPairingLink = savedInstanceState.getString(STATE_PENDING_PAIRING_LINK)
        } else {
            handlePairingLink(intent)
            handleRemoteIntent(intent)
        }
        setContent {
            val appearance by preferences.appearance.collectAsStateWithLifecycle()
            val state by core.state.collectAsStateWithLifecycle()
            val lifecycleOwner = LocalLifecycleOwner.current
            LaunchedEffect(lifecycleOwner, state.devices.isNotEmpty(), state.status is CoreStatus.Ready) {
                if (state.devices.isNotEmpty()) {
                    lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                            ConnectionService.start(this@MainActivity, fromForeground = true)
                        }
                    }
                } else if (state.status is CoreStatus.Ready) {
                    ConnectionService.stop(this@MainActivity)
                }
            }
            NectarlinkTheme(
                appearance = appearance,
                mediaSeedColor = state.activeMediaColor,
                backdrop = true,
            ) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    App(
                        core = core,
                        state = state,
                        appearance = appearance,
                        preferences = preferences,
                        requestedRemotePc = requestedRemotePc,
                        requestedRemoteMode = requestedRemoteMode,
                        onRemoteConsumed = { requestedRemotePc = null },
                        onActiveRemoteChanged = { activeRemotePcId = it },
                    )
                    pendingPairingLink?.let { link ->
                        val pcName = remember(link) {
                            android.net.Uri.parse(link).getQueryParameter("n")?.trim()?.takeIf { it.isNotEmpty() }
                        } ?: stringResource(R.string.pair_link_unknown_pc)
                        val clearPending = {
                            pendingPairingLink = null
                            if (intent?.action == Intent.ACTION_VIEW) {
                                setIntent(Intent(this@MainActivity, MainActivity::class.java))
                            }
                        }
                        AlertDialog(
                            onDismissRequest = clearPending,
                            title = { Text(stringResource(R.string.pair_link_title, pcName)) },
                            text = { Text(stringResource(R.string.pair_link_body)) },
                            confirmButton = {
                                TextButton(onClick = {
                                    clearPending()
                                    if (PairingLinks(this@MainActivity).consume(link)) core.joinWhenReady(link)
                                }) { Text(stringResource(R.string.pair_link_confirm)) }
                            },
                            dismissButton = {
                                TextButton(onClick = clearPending) { Text(stringResource(R.string.pair_link_cancel)) }
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Preferences.applyHideFromRecents(this, Preferences.isHideFromRecents(this))
        reconnect()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PENDING_PAIRING_LINK, pendingPairingLink)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePairingLink(intent)
        handleRemoteIntent(intent)
    }

    private fun reconnect() {
        val app = application as NectarlinkApplication
        if (app.core.state.value.status is CoreStatus.Ready) app.core.reconnectIfOffline()
        app.core.retryReconnecting()
    }

    /** Volume buttons turn presentation slides while a Control PC session is open. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val pcId = activeRemotePcId
        if (pcId != null && event?.repeatCount == 0) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    (application as NectarlinkApplication).core.remoteSlide(pcId, "next")
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    (application as NectarlinkApplication).core.remoteSlide(pcId, "previous")
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (activeRemotePcId != null &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP)
        ) return true
        return super.onKeyUp(keyCode, event)
    }

    private fun handleRemoteIntent(intent: Intent?) {
        val pc = intent?.getStringExtra("remote_pc") ?: return
        val mode = intent.getStringExtra("remote_mode")
        requestedRemoteMode = when {
            mode.equals("presentation", ignoreCase = true) -> RemoteMode.Presentation
            mode.equals("air", ignoreCase = true) ||
                mode.equals("air_mouse", ignoreCase = true) ||
                mode.equals("airmouse", ignoreCase = true) -> RemoteMode.AirMouse
            else -> RemoteMode.Touchpad
        }
        requestedRemotePc = pc
    }

    /**
     * A PC's pairing QR code opened from another app. The link holds a one-time
     * secret, so it is used only once even if Android redelivers the intent.
     */
    private fun handlePairingLink(intent: Intent?) {
        val link = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString ?: return
        if (!link.startsWith("nectarcontrol://pair?")) return
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (PairingLinks(this).isUsed(link)) return
        pendingPairingLink = link
    }

    private companion object {
        const val STATE_PENDING_PAIRING_LINK = "pending_pairing_link"
    }
}

private enum class Tab { Home, Settings }

private sealed interface ScreenRoute {
    data object Starting : ScreenRoute
    data class Failed(val message: String) : ScreenRoute
    data object Walkthrough : ScreenRoute
    data object Pairing : ScreenRoute
    data class Remote(val pcId: String) : ScreenRoute
    data object Main : ScreenRoute
}

@Composable
private fun App(
    core: Core,
    state: CoreState,
    appearance: Appearance,
    preferences: Preferences,
    requestedRemotePc: String?,
    requestedRemoteMode: RemoteMode,
    onRemoteConsumed: () -> Unit,
    onActiveRemoteChanged: (String?) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    var pairing by rememberSaveable { mutableStateOf(false) }
    var manualWalkthroughOpen by rememberSaveable { mutableStateOf(false) }
    var activeFirstRunWalkthrough by rememberSaveable { mutableStateOf(false) }
    var remotePcId by rememberSaveable { mutableStateOf<String?>(null) }
    var remoteInitialMode by rememberSaveable { mutableStateOf(RemoteMode.Touchpad) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { core.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(requestedRemotePc, state.devices) {
        val req = requestedRemotePc ?: return@LaunchedEffect
        val target = if (req == "first") state.devices.firstOrNull()?.id else state.device(req)?.id
        if (target != null) {
            remoteInitialMode = requestedRemoteMode
            remotePcId = target
            onRemoteConsumed()
        }
    }

    val walkthroughPersistence by preferences.walkthrough.collectAsStateWithLifecycle()
    val touchpadSensitivity by preferences.touchpadSensitivity.collectAsStateWithLifecycle()
    val backgroundServiceEnabled by preferences.backgroundServiceEnabled.collectAsStateWithLifecycle()
    val volumeKeysControlPc by preferences.volumeKeysControlPc.collectAsStateWithLifecycle()
    val hideFromRecents by preferences.hideFromRecents.collectAsStateWithLifecycle()
    val startupWalkthrough = remember(walkthroughPersistence, state.devices.isNotEmpty(), activeFirstRunWalkthrough) {
        resolveStartupWalkthrough(
            persistence = walkthroughPersistence,
            hasPairedDevices = state.devices.isNotEmpty(),
            walkthroughAlreadyActive = activeFirstRunWalkthrough,
        )
    }
    LaunchedEffect(state.status, startupWalkthrough.showWalkthrough, walkthroughPersistence.completed) {
        if (walkthroughPersistence.completed) {
            activeFirstRunWalkthrough = false
        } else if (state.status is CoreStatus.Ready && startupWalkthrough.showWalkthrough) {
            activeFirstRunWalkthrough = true
        }
    }

    val actions = remember(core) {
        object : PairingActions {
            override fun visible(open: Boolean) = core.setPairingScreenOpen(open)
            override fun join(link: String) = core.joinWithLink(link)
            override fun pairNearby(id: String) = core.pairNearby(id)
            override fun confirm(matches: Boolean) = core.confirmCode(matches)
            override fun reset() = core.resetPairing()
            override suspend fun showCode(): String? = core.pairingLink()
        }
    }

    val showWalkthrough = manualWalkthroughOpen ||
        (state.status is CoreStatus.Ready && startupWalkthrough.showWalkthrough)
    val route: ScreenRoute = when {
        state.status is CoreStatus.Starting -> ScreenRoute.Starting
        state.status is CoreStatus.Failed -> ScreenRoute.Failed(state.status.message)
        showWalkthrough -> ScreenRoute.Walkthrough
        pairing || state.pairing != PairingState.Idle -> ScreenRoute.Pairing
        remotePcId?.let { state.device(it) } != null -> ScreenRoute.Remote(remotePcId!!)
        else -> ScreenRoute.Main
    }

    val remoteDevice = remotePcId?.let { state.device(it) }
    LaunchedEffect(remoteDevice?.id) { onActiveRemoteChanged(remoteDevice?.id) }

    when (route) {
        ScreenRoute.Starting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        is ScreenRoute.Failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.core_failed, (route as ScreenRoute.Failed).message))
        }
        ScreenRoute.Walkthrough -> {
            BackHandler(enabled = manualWalkthroughOpen && walkthroughPersistence.currentStep.previous == null) {
                manualWalkthroughOpen = false
            }
            Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
                WalkthroughScreen(
                    state = state,
                    step = walkthroughPersistence.currentStep,
                    pairingActions = actions,
                    onStepChange = { next -> preferences.updateWalkthrough { it.goToStep(next) } },
                    onSkip = {
                        core.resetPairing()
                        pairing = false
                        manualWalkthroughOpen = false
                        activeFirstRunWalkthrough = false
                        preferences.updateWalkthrough { it.copy(completed = true) }
                    },
                    onFinishToHome = {
                        core.resetPairing()
                        pairing = false
                        manualWalkthroughOpen = false
                        activeFirstRunWalkthrough = false
                        tab = Tab.Home
                        preferences.updateWalkthrough {
                            it.copy(completed = true, currentStepIndex = WalkthroughStep.Done.index)
                        }
                    },
                    onAccessChanged = { core.reconnectIfOffline() },
                    modifier = Modifier.fillMaxSize().padding(padding),
                )
            }
        }
        ScreenRoute.Pairing -> {
            BackHandler(enabled = pairing || state.devices.isNotEmpty()) { core.resetPairing(); pairing = false }
            PairingScreen(state, actions, cancellable = pairing || state.devices.isNotEmpty()) { pairing = false }
        }
        is ScreenRoute.Remote -> {
            val device = state.device(route.pcId) ?: return
            BackHandler { remotePcId = null }
            Scaffold(
                contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
                snackbarHost = { SnackbarHost(snackbar) },
            ) { padding ->
                RemoteScreen(
                    device = device,
                    core = core,
                    sensitivity = touchpadSensitivity,
                    initialMode = remoteInitialMode,
                    onBack = { remotePcId = null },
                    modifier = Modifier.fillMaxSize().padding(padding),
                )
            }
        }
        ScreenRoute.Main -> Box(Modifier.fillMaxSize()) {
            val context = androidx.compose.ui.platform.LocalContext.current
            Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
                when (tab) {
                    Tab.Home -> HomeScreen(
                        state = state,
                        onRing = core::ring,
                        onStopRinging = core::stopRinging,
                        onPairNew = { pairing = true },
                        onRefresh = core::refresh,
                        onPower = core::pcPower,
                        onUnlock = core::unlockPc,
                        onWake = core::wake,
                        onSetReconnect = core::setReconnect,
                        onRemote = { id ->
                            remoteInitialMode = RemoteMode.Touchpad
                            remotePcId = id
                        },
                        modifier = Modifier.fillMaxSize().padding(padding),
                    )
                    Tab.Settings -> SettingsScreen(
                        state = state,
                        appearance = appearance,
                        onAppearance = preferences::update,
                        touchpadSensitivity = touchpadSensitivity,
                        onTouchpadSensitivity = preferences::updateTouchpadSensitivity,
                        onUnpair = core::unpair,
                        onPairNew = { pairing = true },
                        onSetUnlockEnabled = core::setUnlockEnabled,
                        backgroundServiceEnabled = backgroundServiceEnabled,
                        onToggleBackgroundService = { enabled ->
                            preferences.updateBackgroundServiceEnabled(enabled)
                            if (enabled) {
                                core.start()
                                ConnectionService.start(context, fromForeground = true)
                            } else {
                                ConnectionService.stop(context)
                            }
                        },
                        volumeKeysControlPc = volumeKeysControlPc,
                        onSetVolumeKeysControlPc = preferences::updateVolumeKeysControlPc,
                        hideFromRecents = hideFromRecents,
                        onSetHideFromRecents = preferences::updateHideFromRecents,
                        onOpenWalkthrough = {
                            preferences.updateWalkthrough { it.goToStep(WalkthroughStep.Welcome) }
                            manualWalkthroughOpen = true
                        },
                        modifier = Modifier.fillMaxSize().padding(padding),
                    )
                }
            }
        }
    }
}
