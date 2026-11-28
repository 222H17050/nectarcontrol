// SPDX-License-Identifier: GPL-3.0-or-later
package app.nectarlink.android.core

import android.content.Context
import android.util.Log
import android.net.wifi.WifiManager
import app.nectarlink.android.BuildConfig
import app.nectarlink.android.R
import app.nectarlink.android.companion.PcCompanion
import app.nectarlink.android.core.CoreState
import app.nectarlink.android.media.PcMedia
import app.nectarlink.android.service.ConnectionService
import app.nectarlink.core.Event
import app.nectarlink.core.EventListener
import app.nectarlink.core.Link
import app.nectarlink.core.NectarlinkException
import app.nectarlink.core.NectarlinkNode
import app.nectarlink.core.NodeOptions
import app.nectarlink.core.PairingFailure
import app.nectarlink.core.PowerLevel
import app.nectarlink.core.initLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Pairing, connection and PC control surface of the app. Owns the node,
 * folds its events into [state] and runs commands for the Control PC UI.
 */
@androidx.compose.runtime.Stable
class Core(context: Context, private val scope: CoroutineScope) : EventListener {

    private val context = context.applicationContext

    private val ringer = Ringer(this.context)

    private val platform = PhonePlatform(this.context, ringer) { pc -> _state.value.nameOf(pc).orEmpty() }

    private val bluetoothLink = app.nectarlink.android.bluetooth.BluetoothLink(this.context)

    /** What plays on the PCs, in Android's media controls. */
    val pcMedia = PcMedia(
        context = this.context,
        scope = scope,
        onSeedColorChanged = { syncActiveMediaColor() },
        setPcAudio = { pc, volume, muted -> setPcAudio(pc, volume, muted) },
    ) { pc, player, action, position ->
        command { it.mediaCommand(pc, player, action, position) }
    }.also { it.volumeKeys(app.nectarlink.android.ui.Preferences.isVolumeKeysControlPcEnabled(this.context)) }

    private val remoteOps = Channel<suspend (NectarlinkNode) -> Unit>(Channel.UNLIMITED)

    private val opsLock = Any()

    @Volatile private var isRunning = false

    private fun enqueueRemoteOp(op: suspend (NectarlinkNode) -> Unit) {
        synchronized(opsLock) {
            if (isRunning && node != null) {
                remoteOps.trySend(op)
            }
        }
    }

    private val _state = MutableStateFlow(CoreState())

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    @Volatile private var node: NectarlinkNode? = null

    @Volatile private var startJob: Job? = null

    @Volatile private var runJob: Job? = null

    @Volatile private var runScope: CoroutineScope? = null

    @Volatile private var networkChange: Job? = null

    private val lifecycleMutex = Mutex()

    private val startGuard = StartGuard()

    @Volatile private var activeStartSeq = 0

    private val wakeTimers = java.util.concurrent.ConcurrentHashMap<String, Job>()
    /** Per PC gone offline: takes down its running tasks if it stays away. */

    private val taskTimers = java.util.concurrent.ConcurrentHashMap<String, Job>()

    @Volatile private var lastBattery: app.nectarlink.core.Battery? = null

    @Volatile private var lastSignal: SignalSnapshot = SignalSnapshot()

    @Volatile private var lastReportedBattery: app.nectarlink.core.Battery? = null

    private fun pushBatteryAndSignal() {
        val base = lastBattery ?: return
        val sig = lastSignal
        val merged = base.copy(
            cellBars = sig.cellBars,
            cellType = sig.cellType,
            wifiBars = sig.wifiBars,
        )
        if (merged != lastReportedBattery) {
            lastReportedBattery = merged
            node?.let { scope.launch { it.updateBattery(merged) } }
        }
    }

    private val battery = BatteryMonitor(this.context) { battery ->
        lastBattery = battery
        pushBatteryAndSignal()
    }

    private val signal = SignalMonitor(this.context) { snapshot ->
        val hadWifi = lastSignal.wifiBars != null
        val hasWifi = snapshot.wifiBars != null
        lastSignal = snapshot
        pushBatteryAndSignal()
        if (hadWifi != hasWifi && (hasWifi || _state.value.awayMode)) {
            node?.let { scope.launch { runCatching { it.networkChanged() } } }
        }
    }

    private val accent = AccentMonitor(this.context) { seed ->
        node?.let { scope.launch { runCatching { it.updateAccent(seed) } } }
    }

    private val reconnect = ReconnectPolicy(this.context)

    private var lastNetwork: String? = null

    private var giveUpCheck: Job? = null

    private val network: NetworkMonitor = NetworkMonitor(this.context) {
        // Network callbacks come in bursts; tell the core once they settle.
        networkChange?.cancel()
        networkChange = scope.launch {
            delay(150)
            withContext(dialing) { applyDialing() }
            if (lastSignal.wifiBars != null || _state.value.awayMode) {
                node?.networkChanged()
            }
        }
    }

    // Android drops multicast (local discovery) unless a lock is held. The
    // connection service holds one while paired; this one covers pairing.

    private val pairingMulticast: WifiManager.MulticastLock? by lazy {
        this.context.getSystemService(WifiManager::class.java)
            ?.createMulticastLock("nectarcontrol-pairing")
            ?.apply { setReferenceCounted(false) }
    }


    val state: StateFlow<CoreState> = _state.asStateFlow()

    /** True while a user-facing stream or transfer is active. */

    /** Kept for callers that ask whether a user-facing stream is active. */
    val busy: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()

    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /** Undoable notices emitted when an outbound action is queued for an offline PC. */

    data class PcMirrorConfigState(
        val pcId: String,
        val codec: String,
        val width: Int,
        val height: Int,
    )

    data class PcMirrorPacket(
        val pcId: String,
        val keyframe: Boolean,
        val timeUs: Long,
        val data: ByteArray,
    )

    private val _pcMirrorConfig = MutableStateFlow<PcMirrorConfigState?>(null)

    val pcMirrorConfig: StateFlow<PcMirrorConfigState?> = _pcMirrorConfig.asStateFlow()

    private val _pcMirrorCaptureFailed = MutableStateFlow<String?>(null)

    val pcMirrorCaptureFailed: StateFlow<String?> = _pcMirrorCaptureFailed.asStateFlow()

    @Volatile private var lastPcMirrorKeyframe: PcMirrorPacket? = null

    fun latestPcMirrorKeyframe(pcId: String): PcMirrorPacket? =
        lastPcMirrorKeyframe?.takeIf { it.pcId == pcId }

    private val _pcMirrorPackets = MutableSharedFlow<PcMirrorPacket>(
        extraBufferCapacity = 32,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
    )

    val pcMirrorPackets: SharedFlow<PcMirrorPacket> = _pcMirrorPackets.asSharedFlow()

    /**
     * Starts the node (once). Safe to call repeatedly, from any thread: the
     * app calls it twice as it opens, and two calls at once used to start
     * two nodes with one identity, which kept taking the PC from each other.
     */
    fun start() {
        val token = startGuard.beginStart()
        scope.launch(Dispatchers.IO) {
            lifecycleMutex.withLock {
                if (startGuard.isCancelled(token) || node != null || startJob?.isActive == true) return@withLock
                activeStartSeq = token.startSeq
                val currentRun = Job()
                runJob = currentRun
                val currentRunScope = CoroutineScope(scope.coroutineContext + currentRun)
                runScope = currentRunScope
                val job = currentRunScope.launch(Dispatchers.IO) {
                    initLogging(
                        if (BuildConfig.DEBUG) "debug,iroh=info,swarm_discovery=error" else "info,iroh=warn,swarm_discovery=error",
                        app.nectarlink.android.diag.Crashes.dir(context).absolutePath,
                        context.dataDir.absolutePath,
                        BuildConfig.VERSION_NAME,
                    )
                    app.nectarlink.android.diag.Crashes.noteExits(context)
                    val initialAwayMode = app.nectarlink.android.ui.Preferences.isAwayModeEnabled(context)
                    val initialUsbOnly = app.nectarlink.android.ui.Preferences.isUsbOnlyEnabled(context)
                    val options = NodeOptions(
                        dataDir = context.noBackupFilesDir.resolve("core").absolutePath,
                        device = deviceInfo(context),
                        appVersion = BuildConfig.VERSION_NAME,
                        power = PowerLevel.BASIC,
                        awayMode = initialAwayMode,
                        usbOnly = initialUsbOnly,
                        downloadsDir = context.cacheDir.resolve("received").absolutePath,
                        usbPort = 53319u.toUShort(),
                    )
                    val started = try {
                        NectarlinkNode.start(options, GuardedPlatform(context, platform), KeystoreKeyProtector(), this@Core)
                    } catch (e: NectarlinkException) {
                        Log.e(TAG, "core failed to start", e)
                        _state.update { it.copy(status = CoreStatus.Failed(e.message ?: e.javaClass.simpleName)) }
                        return@launch
                    }
                    if (!currentRun.isActive || startGuard.isCancelled(token)) {
                        shutdownAndCloseNode(started)
                        return@launch
                    }
                    synchronized(opsLock) {
                        node = started
                        isRunning = true
                    }
                    withContext(dialing) { applyDialing() }
                    val devices = runCatching { started.pairedDevices() }.getOrDefault(emptyList())
                    val unlockAllowed = devices.mapNotNull { d ->
                        runCatching { started.deviceToggles(d.id) }
                            .getOrNull()
                            ?.takeIf { list -> list.any { it.name == UNLOCK_TOGGLE && it.enabled } }
                            ?.let { d.id }
                    }.toSet()
                    _state.update {
                        it.withDevices(devices, unlockAllowed = unlockAllowed).copy(
                            awayMode = initialAwayMode,
                            usbOnly = initialUsbOnly,
                            bluetoothLink = app.nectarlink.android.ui.Preferences.isBluetoothLinkEnabled(context),
                        )
                    }
                    if (devices.isNotEmpty()) ConnectionService.start(context)
                    onDialing { reviewDialing() }
                    val companionAssociated = PcCompanion.isAssociated(context)
                    if (companionAssociated && devices.isNotEmpty()) PcCompanion.startObservingPresence(context)
                    _state.update {
                        it.copy(status = CoreStatus.Ready(started.deviceId()), companionAssociated = companionAssociated)
                    }
                    startBluetoothLink(started)
                    started.updatePower(powerLevel(), capabilities(false))
                    currentRunScope.launch(Dispatchers.IO) {
                        callbackFlow {
                            val observer = object : android.database.ContentObserver(null) {
                                override fun onChange(selfChange: Boolean) { trySend(Unit) }
                            }
                            context.contentResolver.registerContentObserver(
                                android.provider.Settings.Global.getUriFor(android.provider.Settings.Global.DEVICE_NAME),
                                false,
                                observer,
                            )
                            awaitClose { context.contentResolver.unregisterContentObserver(observer) }
                        }.collect {
                            runCatching { started.updateDeviceInfo(deviceInfo(context, _state.value.activeMediaColor)) }
                                .onFailure { Log.w(TAG, "can't send the new device name", it) }
                        }
                    }
                    currentRunScope.launch(Dispatchers.Default) {
                        _state
                            .map { s ->
                                s.devices
                                    .filter { it.online && it.has("media.pc_audio") }
                                    .mapNotNull { d -> d.deckState?.let { d.id to PcMedia.PcLevel(it.volume.toInt(), it.muted) } }
                                    .toMap()
                            }
                            .distinctUntilChanged()
                            .collect { pcMedia.levels(it) }
                    }
                    currentRunScope.launch(Dispatchers.Main) {
                        delay(48L)
                        battery.start()
                        accent.start()
                        network.start()
                    }
                    currentRunScope.launch {
                        for (op in remoteOps) {
                            runCatching { op(started) }.onFailure { Log.w(TAG, "remote input failed", it) }
                        }
                    }
                }
                startJob = job
            }
        }
    }

    /** Shuts down the node and the per-run collectors. Safe to call from any thread. */
    fun stop() {
        val stopSeq = startGuard.recordStop()
        scope.launch(Dispatchers.IO) {
            lifecycleMutex.withLock {
                if (activeStartSeq > stopSeq) return@withLock
                val activeJob = startJob
                val activeRun = runJob
                if (activeJob == null && node == null && activeRun == null) return@withLock
                activeRun?.cancelAndJoin()
                activeJob?.cancelAndJoin()
                val activeNode = node
                synchronized(opsLock) {
                    isRunning = false
                    node = null
                    while (remoteOps.tryReceive().isSuccess) {}
                }
                startJob = null
                runJob = null
                runScope = null
                bluetoothLink.stop()
                activeNode?.let { shutdownAndCloseNode(it) }
                withContext(Dispatchers.Main) {
                    battery.stop()
                    accent.stop()
                    network.stop()
                    ringer.stopRinging()
                }
                lastReportedBattery = null
                pairingMulticast?.runCatching { if (isHeld) release() }
                wakeTimers.values.forEach { it.cancel() }
                wakeTimers.clear()
                _state.update { it.withDevicesOffline().copy(status = CoreStatus.Starting) }
            }
        }
    }

    private suspend fun shutdownAndCloseNode(node: NectarlinkNode) {
        try {
            node.shutdown()
        } finally {
            runCatching { node.close() }
        }
    }


    /**
     * The notification listener connected (with what's showing now) or lost
     * access. What this phone offers PCs follows.
     */
    override fun onEvent(event: Event) {
        try {
            handle(event)
        } catch (e: Exception) {
            app.nectarlink.android.diag.Crashes.caught(context, "Core.onEvent", e)
        }
    }

    private fun handle(event: Event) {
        if (event.affectsCoreState()) {
            _state.update { it.reduce(event) }
        }
        val previousLink = (event as? Event.LinkChanged)?.let { changed ->
            _state.value.devices.firstOrNull { it.id == changed.id }?.link
        }
        when (event) {
            is Event.MediaChanged -> {
                val peer = peerOf(event.id).first
                val pcName = _state.value.nameOf(event.id).orEmpty()
                pcMedia.update(event.id, pcName, if (peer) emptyList() else event.players)
            }
            is Event.PcMirrorConfig -> {
                _pcMirrorConfig.value = PcMirrorConfigState(
                    pcId = event.id,
                    codec = event.codec,
                    width = event.width.toInt(),
                    height = event.height.toInt(),
                )
            }
            is Event.PcMirrorFrame -> {
                val pkt = PcMirrorPacket(
                    pcId = event.id,
                    keyframe = event.keyframe,
                    timeUs = event.timeUs.toLong(),
                    data = event.data,
                )
                if (pkt.keyframe) lastPcMirrorKeyframe = pkt
                _pcMirrorPackets.tryEmit(pkt)
            }
            is Event.PcMirrorEnded -> {
                if (_pcMirrorConfig.value?.pcId == event.id) _pcMirrorConfig.value = null
                if (lastPcMirrorKeyframe?.pcId == event.id) lastPcMirrorKeyframe = null
            }
            is Event.PcMirrorCaptureFailed -> _pcMirrorCaptureFailed.value = event.id
            is Event.LinkChanged -> {
                if (event.link is Link.Offline) {
                    scope.launch(Dispatchers.Default) { pcMedia.update(event.id, "", emptyList()) }
                    taskTimers.remove(event.id)?.cancel()
                    if (_pcMirrorConfig.value?.pcId == event.id) _pcMirrorConfig.value = null
                    if (lastPcMirrorKeyframe?.pcId == event.id) lastPcMirrorKeyframe = null
                }
                val link = event.link
                if (sameConnection(previousLink, link)) return
                onDialing {
                    learnNetwork(link)
                    reviewDialing()
                }
                if (link is Link.Online) {
                    wakeTimers.remove(event.id)?.cancel()
                    taskTimers.remove(event.id)?.cancel()
                    scope.launch(Dispatchers.Default) { accent.syncNow() }
                }
            }
            is Event.DeviceAdded -> ConnectionService.start(context)
            is Event.Paired -> ConnectionService.start(context)
            is Event.DeviceRemoved -> {
                wakeTimers.remove(event.id)?.cancel()
                taskTimers.remove(event.id)?.cancel()
                val name = _state.value.nameOf(event.id)
                ConnectionService.stop(context)
            }
            is Event.PairingFailed -> if (event.failure == PairingFailure.Expired && pairingScreenOpen) {
                scope.launch(discoveryPace) { if (pairingScreenOpen) acceptPairing(true) }
            }
            else -> {}
        }
    }

    private fun sameConnection(before: Link?, now: Link): Boolean =
        before is Link.Online && now is Link.Online && before.relayed == now.relayed && before.usb == now.usb

    private fun peerOf(id: String): Pair<Boolean, String> {
        val device = _state.value.devices.firstOrNull { it.id == id }
        return (device?.isAndroid == true) to device?.name.orEmpty()
    }

    /** Dismisses a paired phone's or tablet's notification there (dismissed here). */

    suspend fun pcDisplays(pcId: String): List<app.nectarlink.core.PcDisplay> {
        startJob?.join()
        return runCatching { node?.pcDisplays(pcId) }.getOrNull().orEmpty()
    }

    /** Accepted screen codecs from the connected PC; unknown receivers use H.264. */

    private val dialing = Dispatchers.Default.limitedParallelism(1)

    private fun onDialing(block: () -> Unit) {
        scope.launch(dialing) { block() }
    }

    /**
     * Tells the core whether to dial PCs: only with Wi-Fi, Ethernet, USB or a
     * VPN, and then only as Known networks only and Stop looking after allow.
     * Runs on [dialing].
     */
    private fun applyDialing() {
        val local = network.hasLocalNetwork()
        val id = reconnect.currentNetwork()
        if (id != lastNetwork) {
            // Somewhere else now: worth trying again, with the wait from the start.
            lastNetwork = id
            reconnect.reset()
            cancelGiveUpCheck()
        }
        runCatching { node?.setLocalNetwork(local && reconnect.allows(id)) }
        val pause = when {
            !local || _state.value.usbOnly -> null
            reconnect.gaveUp -> DialingPause.GaveUp
            reconnect.unknownNetwork(id) -> DialingPause.UnknownNetwork
            else -> null
        }
        _state.update { it.copy(hasNetwork = local, dialingPause = pause) }
        reviewDialing()
    }

    /** Counts how long no PC has been reachable, and stops looking once it's been too long. Runs on [dialing]. */

    private fun reviewDialing() {
        val state = _state.value
        val anyOnline = state.devices.any { it.online }
        val trying = state.hasNetwork && state.dialingPause == null && !state.awayMode && !state.usbOnly &&
            state.devices.any { !it.isAndroid && it.reconnect }
        val now = android.os.SystemClock.elapsedRealtime()
        val gaveUpBefore = reconnect.gaveUp
        reconnect.note(anyOnline, trying, now)
        if (reconnect.gaveUp != gaveUpBefore) {
            // Gave up just now, or a PC came back after it had: tell the core.
            applyDialing()
            return
        }
        val left = reconnect.remainingMs(now)
        if (!trying || anyOnline || left == null) {
            cancelGiveUpCheck()
        } else if (giveUpCheck == null) {
            giveUpCheck = scope.launch(dialing) {
                delay(left + 1_000L)
                giveUpCheck = null
                reviewDialing()
            }
        }
    }

    private fun cancelGiveUpCheck() {
        giveUpCheck?.cancel()
        giveUpCheck = null
    }

    /** A PC came online directly: the network the phone is on now is one where PCs are found. */

    private fun learnNetwork(link: Link) {
        if (link is Link.Online && !link.relayed && !link.usb) {
            reconnect.learn(reconnect.currentNetwork())
        }
    }

    /** The app was opened: look for PCs again, even after giving up. */

    fun retryReconnecting() {
        onDialing {
            if (reconnect.gaveUp) {
                reconnect.reset()
                cancelGiveUpCheck()
                applyDialing()
            }
        }
    }

    val reconnectKnownOnly: Boolean get() = reconnect.knownOnly

    val reconnectGiveUpMinutes: Int get() = reconnect.giveUpMinutes

    val reconnectKnownNetworks: Int get() = reconnect.knownCount

    fun setReconnectKnownOnly(on: Boolean) {
        reconnect.knownOnly = on
        onDialing { applyDialing() }
    }

    fun setReconnectGiveUpMinutes(minutes: Int) {
        reconnect.giveUpMinutes = minutes
        onDialing {
            reconnect.reset()
            cancelGiveUpCheck()
            applyDialing()
        }
    }

    fun forgetReconnectNetworks() {
        reconnect.forgetNetworks()
        onDialing { applyDialing() }
    }


    fun setAwayMode(enabled: Boolean) {
        app.nectarlink.android.ui.Preferences.setAwayModeEnabled(context, enabled)
        _state.update { it.copy(awayMode = enabled) }
        scope.launch(Dispatchers.IO) {
            startJob?.join()
            runCatching { node?.setAwayMode(enabled) }
        }
        onDialing { reviewDialing() }
    }

    /** Reaches PCs only through a USB cable (the Quick Settings tile and Settings both switch this). */

    fun setUsbOnly(enabled: Boolean) {
        app.nectarlink.android.ui.Preferences.setUsbOnlyEnabled(context, enabled)
        _state.update { it.copy(usbOnly = enabled) }
        if (!enabled) {
            // Back to the usual: running, and in the foreground while a PC is paired.
            start()
            if (_state.value.devices.isNotEmpty()) ConnectionService.start(context)
        }
        scope.launch(Dispatchers.IO) {
            startJob?.join()
            runCatching { node?.setUsbOnly(enabled) }
        }
        onDialing { applyDialing() }
    }

    /**
     * Hands the core a nonce a PC sent through adb ([app.nectarlink.android.usb.UsbNonce]),
     * so the USB tunnel it opens next may pair. Nothing to do while the core isn't running:
     * the PC sends one only to a phone that answered it.
     */
    fun allowUsbNonce(nonce: String) {
        runCatching { node?.allowUsbNonce(nonce) }
            .onFailure { Log.w(TAG, "couldn't hand the core a USB nonce", it) }
    }

    /** Lets PCs reach this phone over Bluetooth when nothing else does, or stops it (#313). */

    fun setBluetoothLink(enabled: Boolean) {
        app.nectarlink.android.ui.Preferences.setBluetoothLinkEnabled(context, enabled)
        _state.update { it.copy(bluetoothLink = enabled) }
        scope.launch(Dispatchers.IO) {
            startJob?.join()
            val running = node
            if (enabled && running != null) startBluetoothLink(running) else bluetoothLink.stop()
        }
    }

    private fun startBluetoothLink(node: NectarlinkNode) {
        if (!app.nectarlink.android.ui.Preferences.isBluetoothLinkEnabled(context)) return
        if (!app.nectarlink.android.bluetooth.BluetoothLink.hasPermission(context)) return
        val port = runCatching { node.startBluetoothListener() }.getOrNull() ?: return
        bluetoothLink.start(port.toInt())
    }

    internal fun onScreenInteractiveChanged(@Suppress("UNUSED_PARAMETER") interactive: Boolean) = Unit

    fun reconnectIfOffline() {
        // Not only when a device shows offline: while the phone slept, its own
        // timers stood still, so a PC that already dropped it still shows online
        // here. networkChanged pings the live sessions (2 s) and redials the rest.
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastReconnectCheck < RECONNECT_CHECK_EVERY_MS) return
        lastReconnectCheck = now
        scope.launch { runCatching { node?.networkChanged() } }
    }

    private var lastReconnectCheck = Long.MIN_VALUE / 2

    /**
     * Triggers an immediate network/presence reconnect (e.g. when woken by
     * CompanionDeviceService on BLE proximity beacon appearance).
     */
    fun reconnectNow() {
        start()
        scope.launch { runCatching { node?.networkChanged() } }
    }

    private fun powerLevel(): PowerLevel = PowerLevel.BASIC

    // ---- Pairing ----

    /**
     * Pairs with a link that arrived before the core finished starting (the
     * app was launched by opening the link).
     */

    /** What this phone offers PCs: control, PC viewing and PC unlock. */
    private fun capabilities(@Suppress("UNUSED_PARAMETER") notificationAccess: Boolean): List<String> =
        listOf(
            "remote.input", "input.gamepad", "input.gestures", "media.control",
            "mirror.view", "mirror.capture", "mirror.decode.hevc",
        ) + if (app.nectarlink.android.unlock.UnlockKeys.supported(context)) {
            listOf("unlock.key", "unlock.linux.key")
        } else {
            emptyList()
        }

    fun joinWhenReady(link: String) {
        scope.launch {
            startJob?.join()
            joinWithLink(link)
        }
    }

    /** Pairs with the PC whose QR code was scanned. */

    fun joinWithLink(link: String) = command {
        _state.update { it.copy(pairing = PairingState.Joining) }
        try {
            it.pairingJoin(link)
        } catch (e: NectarlinkException) {
            val failure = when (e) {
                is NectarlinkException.InvalidPairingLink -> PairingFailure.Other("not a Nectar Control code")
                is NectarlinkException.Denied -> PairingFailure.Rejected
                else -> PairingFailure.Unreachable
            }
            _state.update { s -> s.copy(pairing = PairingState.Failed(failure)) }
        }
    }

    /**
     * A pairing link for another phone or tablet to scan (this device hosts the pairing,
     * as a PC does); null if the core can't make one now.
     */
    suspend fun pairingLink(): String? {
        startJob?.join()
        val node = node ?: return null
        return try {
            node.pairingStartQr()
        } catch (e: NectarlinkException) {
            _messages.tryEmit(describe(e))
            null
        }
    }

    /** Pairs with a nearby PC that shows its pairing screen. */

    fun pairNearby(peer: String) = command {
        _state.update { it.copy(pairing = PairingState.Connecting(peer)) }
        try {
            it.pairingStartNearby(peer)
        } catch (e: NectarlinkException) {
            _state.update { s ->
                if (s.pairing is PairingState.Connecting) s.copy(pairing = PairingState.Failed(PairingFailure.Unreachable)) else s
            }
        }
    }

    fun confirmCode(matches: Boolean) {
        val comparing = _state.value.pairing as? PairingState.Comparing ?: return
        _state.update {
            it.copy(
                pairing = if (matches) PairingState.Confirmed(comparing.peer, comparing.code)
                else PairingState.Failed(PairingFailure.Declined),
            )
        }
        scope.launch(Dispatchers.IO) {
            // The result comes as an event; with no answer sent there won't be one.
            val sent = runCatching { node?.pairingConfirm(matches) != null }.getOrDefault(false)
            if (matches && !sent) {
                val failed = PairingState.Failed(PairingFailure.Other("the answer didn't reach the core"))
                _state.update { s -> if (s.pairing is PairingState.Confirmed) s.copy(pairing = failed) else s }
            }
        }
    }

    /**
     * Keeps local discovery working while the pairing screen is open, and has
     * it ask the network who's there often only then: asking all the time
     * kept the phone awake.
     *
     * While it's open the phone also accepts pairing, as a PC's pairing
     * screen does, so pairing works from either side: picking the PC here,
     * or this phone in the PC's list of nearby devices. Before, the phone
     * refused the PC, which said it couldn't reach the phone.
     */
    fun setPairingScreenOpen(open: Boolean) {
        pairingScreenOpen = open
        pairingMulticast?.runCatching { if (open) acquire() else release() }
        scope.launch(discoveryPace) {
            runCatching { node?.setDiscoveryFast(open) }
            acceptPairing(open)
        }
    }

    @Volatile private var pairingScreenOpen = false

    /** Starts (or renews) accepting pairing while the pairing screen is open; stops when it closes. */

    private suspend fun acceptPairing(open: Boolean) {
        startJob?.join()
        val node = node ?: return
        if (open) {
            runCatching { node.pairingStartQr() }.onFailure { Log.w(TAG, "can't accept pairing", it) }
        } else if (_state.value.pairing !is PairingState.Comparing && _state.value.pairing !is PairingState.Confirmed) {
            // Left mid-comparison, the screen comes back to it; otherwise stop accepting.
            runCatching { node.pairingCancel() }
        }
    }

    /** One at a time, so a quick open and close can't land out of order. */

    private val discoveryPace = Dispatchers.IO.limitedParallelism(1)

    fun resetPairing() {
        _state.update { it.copy(pairing = PairingState.Idle) }
        scope.launch(Dispatchers.IO) { runCatching { node?.pairingCancel() } }
    }

    // ---- Devices ----

    fun ring(id: String, on: Boolean) = command { it.ring(id, on) }

    /** Tells paired PCs that `version` is out on `channel`, so they needn't wait for their next check. */

    fun unlockPc(id: String) {
        scope.launch {
            startJob?.join()
            val node = node ?: return@launch
            try {
                node.unlockFromPhone(id)
            } catch (e: NectarlinkException) {
                _messages.tryEmit(
                    if (e is NectarlinkException.Denied) context.getString(R.string.pc_unlock_unavailable)
                    else describe(e)
                )
            }
        }
    }

    /** Locks a PC, or puts it to sleep; says how it went. */

    fun pcPower(id: String, sleep: Boolean) {
        scope.launch {
            startJob?.join()
            val node = node ?: return@launch
            val name = _state.value.nameOf(id).orEmpty()
            val message = try {
                node.pcPower(id, sleep)
                context.getString(if (sleep) R.string.pc_sleeping else R.string.pc_locked, name)
            } catch (e: NectarlinkException) {
                if (e is NectarlinkException.Denied) context.getString(R.string.pc_actions_off, name) else describe(e)
            }
            _messages.tryEmit(message)
        }
    }

    /** Asks a PC to play this phone's sound (#398); says if it can't. */

    fun pcShutdown(id: String) {
        scope.launch {
            startJob?.join()
            val node = node ?: return@launch
            val name = _state.value.nameOf(id).orEmpty()
            val message = try {
                node.pcShutdown(id)
                context.getString(R.string.pc_shutting_down, name)
            } catch (e: NectarlinkException) {
                if (e is NectarlinkException.Denied) context.getString(R.string.pc_actions_off, name) else describe(e)
            }
            _messages.tryEmit(message)
        }
    }

    /** Asks a supported PC to restart. */

    fun pcRestart(id: String) {
        scope.launch {
            startJob?.join()
            val node = node ?: return@launch
            val name = _state.value.nameOf(id).orEmpty()
            val message = try {
                node.pcRestart(id)
                context.getString(R.string.pc_restart_requested, name)
            } catch (e: NectarlinkException) {
                if (e is NectarlinkException.Denied) context.getString(R.string.pc_actions_off, name) else describe(e)
            }
            _messages.tryEmit(message)
        }
    }

    /** Hibernates a PC that can (#355); says how it went. */

    fun pcHibernate(id: String) {
        scope.launch {
            startJob?.join()
            val node = node ?: return@launch
            val name = _state.value.nameOf(id).orEmpty()
            val message = try {
                node.pcHibernate(id)
                context.getString(R.string.pc_hibernating, name)
            } catch (e: NectarlinkException) {
                if (e is NectarlinkException.Denied) context.getString(R.string.pc_actions_off, name) else describe(e)
            }
            _messages.tryEmit(message)
        }
    }

    /**
     * Sends Wake-on-LAN magic packets to a sleeping or shut-down PC and waits
     * up to ~60 s for it to connect before showing troubleshooting tips.
     */
    fun wake(id: String) {
        wakeTimers.remove(id)?.cancel()
        _state.update { it.withWakeState(id, WakeState.Waking) }
        val timer = scope.launch(Dispatchers.IO) {
            startJob?.join()
            val node = node ?: return@launch
            repeat(15) {
                delay(4_000)
                val dev = _state.value.device(id)
                if (dev == null || dev.online || dev.wakeState != WakeState.Waking) return@launch
                runCatching { node.refresh() }
            }
            _state.update { s ->
                val dev = s.device(id)
                if (dev != null && !dev.online && dev.wakeState == WakeState.Waking) {
                    s.withWakeState(id, WakeState.TimedOut)
                } else {
                    s
                }
            }
        }
        wakeTimers[id] = timer
        scope.launch(Dispatchers.IO) {
            startJob?.join()
            val node = node ?: return@launch
            try {
                node.wake(id)
                node.refresh()
            } catch (e: NectarlinkException) {
                wakeTimers.remove(id)?.cancel()
                _state.update { it.withWakeState(id, WakeState.Idle) }
                val name = _state.value.nameOf(id).orEmpty()
                val msg = when (e) {
                    is NectarlinkException.Unsupported -> context.getString(R.string.wake_not_ready, name)
                    else -> describe(e)
                }
                _messages.tryEmit(msg)
            }
        }
    }

    /** Opens a link, video with timestamp, or map location on a PC; returns what to tell the user. */

    fun wakeViaRelay(relayPeerId: String, mac: String, broadcast: String? = null) {
        command { it.wakeViaRelay(relayPeerId, mac, broadcast) }
    }

    /** Reconnects to PCs that aren't connected and syncs connected ones. */

    fun refresh() {
        command { it.refresh() }
    }

    fun unpair(id: String) {
        command { it.unpair(id) }
    }

    /** Takes [deviceId]'s clipboard on this phone, or not (on by default, #453). */

    fun stopRinging() = command { it.stopRinging() }

    /** Records whether `pcId` is currently typing on this phone without mirroring. */

    enum class RemoteAccess { Allowed, Denied, Offline, Unsupported }

    suspend fun remoteCheck(id: String): RemoteAccess {
        startJob?.join()
        val node = node ?: return RemoteAccess.Offline
        return try {
            node.remoteCheck(id)
            RemoteAccess.Allowed
        } catch (e: NectarlinkException) {
            when (e) {
                is NectarlinkException.Denied -> RemoteAccess.Denied
                is NectarlinkException.Unsupported -> RemoteAccess.Unsupported
                else -> RemoteAccess.Offline
            }
        }
    }

    private val pendingMoveLock = Any()

    private var pendingMovePcId: String? = null

    private var pendingMoveDx: Float = 0f

    private var pendingMoveDy: Float = 0f

    private var pendingMoveQueued: Boolean = false

    /** Moves a PC's cursor by `(dx, dy)` logical pixels over QUIC datagrams, coalescing rapid 120Hz touch samples. */

    fun remoteMove(id: String, dx: Float, dy: Float) {
        val shouldQueue = synchronized(pendingMoveLock) {
            if (pendingMovePcId != null && pendingMovePcId != id) {
                pendingMoveDx = 0f
                pendingMoveDy = 0f
            }
            pendingMovePcId = id
            pendingMoveDx += dx
            pendingMoveDy += dy
            if (!pendingMoveQueued) {
                pendingMoveQueued = true
                true
            } else {
                false
            }
        }
        if (shouldQueue) {
            enqueueRemoteOp { node ->
                val (targetId, totalDx, totalDy) = synchronized(pendingMoveLock) {
                    val t = pendingMovePcId
                    val x = pendingMoveDx
                    val y = pendingMoveDy
                    pendingMoveDx = 0f
                    pendingMoveDy = 0f
                    pendingMoveQueued = false
                    Triple(t, x, y)
                }
                if (targetId != null && (totalDx != 0f || totalDy != 0f)) {
                    runCatching { node.remoteMove(targetId, totalDx, totalDy) }
                }
            }
        }
    }

    /** Scrolls on a PC (`dy` > 0 scrolls down, `dx` > 0 scrolls right, in wheel notches). */

    fun remoteScroll(id: String, dx: Float, dy: Float, fast: Boolean = true) {
        enqueueRemoteOp { runCatching { it.remoteScroll(id, dx, dy, fast) } }
    }

    /** Presses, releases or clicks a mouse button (`"left"`, `"right"` or `"middle"`). */

    fun remoteButton(id: String, button: String, action: String, onStatus: ((RemoteAccess) -> Unit)? = null) =
        remoteCommand(onStatus) { it.remoteButton(id, button, action) }

    /** Types Unicode text on a PC, splitting long strings into 256-byte chunks. */

    fun remoteText(id: String, text: String, onStatus: ((RemoteAccess) -> Unit)? = null) =
        remoteCommand(onStatus) { node ->
            for (chunk in app.nectarlink.android.ui.remote.UtteranceJoiner.chunkUtf8(text)) {
                node.remoteText(id, chunk)
            }
        }

    /** Presses a named key or shortcut with optional modifiers on a PC. */

    fun remoteKey(id: String, key: String, mods: List<String> = emptyList(), onStatus: ((RemoteAccess) -> Unit)? = null) =
        remoteCommand(onStatus) { it.remoteKey(id, key, mods) }

    /** Sends a touchpad gesture (`"task_view"`, `"switcher_next"`...) to a PC that offers `input.gestures`. */

    fun remoteGesture(id: String, gesture: String, onStatus: ((RemoteAccess) -> Unit)? = null) =
        remoteCommand(onStatus) { it.remoteGesture(id, gesture) }

    /** Sends a presentation slide command (`"next"`, `"previous"`, `"start"`, `"stop"`, `"black"`). */

    fun remoteSlide(id: String, action: String, onStatus: ((RemoteAccess) -> Unit)? = null) =
        remoteCommand(onStatus) { it.remoteSlide(id, action) }

    /** Moves or hides the laser pointer on a PC (`x`, `y` in `0..1`). */

    fun remoteLaser(id: String, on: Boolean, x: Float = 0.5f, y: Float = 0.5f) {
        enqueueRemoteOp { runCatching { it.remoteLaser(id, on, x, y) } }
    }

    /** What the PC said when the Gamepad plugged its controller in. */
    enum class PadAccess { Allowed, Denied, DriverMissing, Failed, Offline }

    /**
     * Plugs this phone's controller into a PC with [pad] (reliably) and says how it went:
     * [PadAccess.DriverMissing] when the PC (Windows) lacks the driver for it.
     */
    suspend fun remotePadPlugIn(id: String, pad: app.nectarlink.android.ui.remote.PadSnapshot): PadAccess {
        startJob?.join()
        val node = node ?: return PadAccess.Offline
        return try {
            sendPad(node, id, pad, reliable = true)
            PadAccess.Allowed
        } catch (e: NectarlinkException) {
            when (e) {
                is NectarlinkException.Denied -> PadAccess.Denied
                is NectarlinkException.Unsupported -> PadAccess.DriverMissing
                is NectarlinkException.Internal -> PadAccess.Failed
                else -> PadAccess.Offline
            }
        }
    }

    private val pendingPad = java.util.concurrent.atomic.AtomicReference<Pair<String, app.nectarlink.android.ui.remote.PadSnapshot>?>(null)

    /**
     * Sends this phone's controller as it is now in a datagram. Called on every change and
     * every 100 ms while the Gamepad is open. With [coalesce] (a stick moved, or the repeat),
     * only the newest waiting one is sent; without (a button or trigger changed), it goes
     * out as is, so a quick tap's press and release both reach the PC.
     */
    fun remotePad(id: String, pad: app.nectarlink.android.ui.remote.PadSnapshot, coalesce: Boolean) {
        if (!coalesce) {
            // This one is newer than any waiting update, which then has nothing to send.
            pendingPad.set(null)
            enqueueRemoteOp { node -> runCatching { sendPad(node, id, pad, reliable = false) } }
            return
        }
        if (pendingPad.getAndSet(id to pad) != null) return
        enqueueRemoteOp { node ->
            val (targetId, latest) = pendingPad.getAndSet(null) ?: return@enqueueRemoteOp
            runCatching { sendPad(node, targetId, latest, reliable = false) }
        }
    }

    /** Unplugs this phone's controller from a PC. */

    fun remotePadOff(id: String) {
        pendingPad.set(null)
        // In the same queue as the updates, so none lands after it and plugs it back in.
        enqueueRemoteOp { runCatching { it.remotePadOff(id) } }
    }

    private suspend fun sendPad(
        node: NectarlinkNode,
        id: String,
        pad: app.nectarlink.android.ui.remote.PadSnapshot,
        reliable: Boolean,
    ) = node.remotePad(
        id,
        pad.buttons.toUShort(),
        pad.lt.coerceIn(0, 255).toUByte(),
        pad.rt.coerceIn(0, 255).toUByte(),
        pad.lx.coerceIn(-32768, 32767).toShort(),
        pad.ly.coerceIn(-32768, 32767).toShort(),
        pad.rx.coerceIn(-32768, 32767).toShort(),
        pad.ry.coerceIn(-32768, 32767).toShort(),
        reliable,
    )

    /**
     * Asks a paired PC to start streaming its desktop screen to this phone (`mirror.start`,
     * session 0), or with [watch], what that PC player plays, with its sound (Play on phone).
     */
    fun startPcMirror(
        id: String,
        maxSize: Int = 1280,
        fps: Int = 30,
        bitrate: Int = 4_000_000,
        watch: String? = null,
        display: Int? = null,
    ) {
        _pcMirrorCaptureFailed.compareAndSet(id, null)
        command {
            it.startPcMirror(
                id,
                maxSize.coerceIn(320, 1920).toUInt(),
                fps.coerceIn(10, 60).toUInt(),
                bitrate.coerceIn(500_000, 20_000_000).toUInt(),
                watch,
                display?.takeIf { it >= 0 }?.toUInt(),
            )
        }
    }

    /** Stops an active PC-to-phone screen mirror session (`mirror.stop`, session 0). */

    fun stopPcMirror(id: String) {
        _pcMirrorCaptureFailed.compareAndSet(id, null)
        if (_pcMirrorConfig.value?.pcId == id) {
            _pcMirrorConfig.value = null
        }
        if (lastPcMirrorKeyframe?.pcId == id) {
            lastPcMirrorKeyframe = null
        }
        scope.launch(Dispatchers.IO) {
            runCatching { node?.mirrorStop(id, 0u) }
        }
    }

    /** Requests an immediate IDR keyframe from a paired PC streaming its screen. */

    fun requestPcMirrorKeyframe(id: String) {
        enqueueRemoteOp { runCatching { it.requestPcMirrorKeyframe(id) } }
    }

    /** Sends a normalized touch, scroll, key, or text event to a paired PC during reverse mirroring. */

    fun sendPcMirrorInput(id: String, input: app.nectarlink.core.MirrorInputEvent) {
        enqueueRemoteOp { node ->
            runCatching { node.sendPcMirrorInput(id, input) }
                .onFailure { android.util.Log.w("Nectarlink", "screen input not sent", it) }
        }
    }

    private fun remoteCommand(onStatus: ((RemoteAccess) -> Unit)?, block: suspend (NectarlinkNode) -> Unit) {
        enqueueRemoteOp { node ->
            try {
                block(node)
                onStatus?.invoke(RemoteAccess.Allowed)
            } catch (e: NectarlinkException) {
                val status = when (e) {
                    is NectarlinkException.Denied -> RemoteAccess.Denied
                    is NectarlinkException.Unsupported -> RemoteAccess.Unsupported
                    else -> RemoteAccess.Offline
                }
                onStatus?.invoke(status)
            }
        }
    }

    // ---- Deck (phone -> PC) ----

    fun setPcAudio(id: String, volume: Int? = null, muted: Boolean? = null) {
        val isSpeakerRelayToggle = volume == 200 || volume == 201
        val wireVol = if (isSpeakerRelayToggle) {
            volume.toUByte()
        } else {
            volume?.coerceIn(0, 100)?.toUByte()
        }
        // Optimistic local state update so the slider, mute button, and phone speaker switch don't snap back while the RPC runs.
        _state.update { s ->
            val current = s.device(id)?.deckState
            if (current != null) {
                val updatedOutputs = when (volume) {
                    201 -> if (current.outputDevices.any { it.id == PHONE_SPEAKER_OUTPUT }) {
                        current.outputDevices
                    } else {
                        current.outputDevices + app.nectarlink.core.AudioOutputDevice(
                            id = PHONE_SPEAKER_OUTPUT,
                            name = "Phone speaker (Nectar Control)",
                            isDefault = false,
                        )
                    }
                    200 -> current.outputDevices.filterNot { it.id == PHONE_SPEAKER_OUTPUT }
                    else -> current.outputDevices
                }
                s.reduce(
                    Event.DeckState(
                        id = id,
                        state = current.copy(
                            volume = if (isSpeakerRelayToggle) current.volume else (wireVol ?: current.volume),
                            muted = muted ?: current.muted,
                            outputDevices = updatedOutputs,
                        ),
                    ),
                )
            } else {
                s
            }
        }
        enqueueRemoteOp { node ->
            try {
                node.setPcAudio(id, wireVol, muted)
            } catch (e: NectarlinkException) {
                if (e is NectarlinkException.Denied) {
                    val name = _state.value.nameOf(id).orEmpty()
                    _messages.tryEmit(context.getString(R.string.remote_denied_title, name))
                } else if (e !is NectarlinkException.Offline) {
                    _messages.tryEmit(describe(e))
                }
            }
        }
    }

    /** Turns the PC's Wi-Fi and/or Bluetooth on or off (`pc.radio.set`, #636). */

    fun setOwnName(name: String) {
        val clean = name.trim().take(OWN_NAME_MAX)
        app.nectarlink.android.ui.Preferences.setOwnName(context, clean)
        scope.launch(Dispatchers.IO) {
            startJob?.join()
            val running = node ?: return@launch
            runCatching { running.updateDeviceInfo(deviceInfo(context, _state.value.activeMediaColor)) }
                .onFailure { Log.w(TAG, "can't send the new device name", it) }
        }
    }

    /** Lets this phone unlock a paired PC with the owner's biometric. */
    fun setUnlockEnabled(pcId: String, enabled: Boolean) {
        _state.update { it.withUnlockEnabled(pcId, enabled) }
        scope.launch(Dispatchers.IO) {
            startJob?.join()
            val currentNode = node ?: return@launch
            runCatching { currentNode.setDeviceToggle(pcId, UNLOCK_TOGGLE, enabled) }
                .onFailure { Log.w(TAG, "can't change the unlock toggle", it) }
        }
    }

    /** Stops reconnecting to a paired PC by itself ("Stop reconnecting"), or starts again. */

    fun setReconnect(pcId: String, on: Boolean) {
        _state.update { it.reduce(Event.ReconnectChanged(pcId, on)) }
        onDialing { reviewDialing() }
        scope.launch(Dispatchers.IO) {
            startJob?.join()
            val currentNode = node ?: return@launch
            runCatching { currentNode.setReconnect(pcId, on) }
                .onFailure { Log.w(TAG, "set reconnect failed", it) }
        }
    }

    private fun command(block: suspend (NectarlinkNode) -> Unit) {
        scope.launch {
            startJob?.join()
            val node = node ?: return@launch
            try {
                block(node)
            } catch (e: NectarlinkException) {
                _messages.tryEmit(describe(e))
            }
        }
    }

    private fun describe(e: NectarlinkException): String = when (e) {
        is NectarlinkException.Offline -> context.getString(R.string.error_not_connected)
        is NectarlinkException.NotPaired -> context.getString(R.string.error_not_paired)
        is NectarlinkException.Timeout -> context.getString(R.string.error_timed_out)
        is NectarlinkException.Unsupported -> context.getString(R.string.error_unsupported)
        is NectarlinkException.QueueFull -> e.reason.ifBlank { context.getString(R.string.send_queue_full) }
        else -> context.getString(R.string.error_generic)
    }

    private fun syncActiveMediaColor() {
        val nextColor = pcMedia.activeSeedColor
        if (_state.value.activeMediaColor != nextColor) {
            _state.update { if (it.activeMediaColor != nextColor) it.copy(activeMediaColor = nextColor) else it }
        }
        accent.updateMediaColor(nextColor)
    }

    private companion object {
        const val TAG = "Nectarlink"
        /** Longest name a device gives itself (the core keeps 64). */
        const val OWN_NAME_MAX = 64
        /** How often, at most, waking the screen checks the connections. */
        const val RECONNECT_CHECK_EVERY_MS = 30_000L
        /** The per-PC toggle for unlocking it with this phone. */
        const val UNLOCK_TOGGLE = "unlock"
        /** The core's per-device remote input switch (`remote_input`). */
        const val CONTROL_TOGGLE = "remote_input"
    }
}
