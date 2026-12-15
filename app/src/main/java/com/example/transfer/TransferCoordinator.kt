package com.example.transfer

import android.content.Context
import com.example.R
import com.example.data.AppLanguageHelper
import com.example.data.AppPreferencesRepository
import com.example.data.FileStorageHelper
import com.example.model.ConnectionPhase
import com.example.model.DiscoveredPeer
import com.example.model.PeerChannel
import com.example.model.PeerProfileInfo
import com.example.model.SelectedFileItem
import com.example.model.SimpleShareQrPayload
import com.example.model.TransferProgressState
import com.example.model.TransferRole
import com.example.model.WireHandshake
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

class TransferCoordinator(
    private val context: Context,
    private val prefsRepo: AppPreferencesRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun lctx(): Context = AppLanguageHelper.createLocalizedContext(context)

    val wifiDirectManager = WifiDirectManager(context)
    val lanNsdManager = LanNsdManager(context)
    private val powerLock = TransferPowerLock(context)

    private val _role = MutableStateFlow(TransferRole.SENDER)
    val role: StateFlow<TransferRole> = _role.asStateFlow()

    private val _phase = MutableStateFlow(ConnectionPhase.IDLE)
    val phase: StateFlow<ConnectionPhase> = _phase.asStateFlow()

    private val _connectedPeerName = MutableStateFlow<String?>(null)
    val connectedPeerName: StateFlow<String?> = _connectedPeerName.asStateFlow()

    private val _connectedPeerProfile = MutableStateFlow<PeerProfileInfo?>(null)
    val connectedPeerProfile: StateFlow<PeerProfileInfo?> = _connectedPeerProfile.asStateFlow()

    private val _progress = MutableStateFlow(TransferProgressState())
    val progress: StateFlow<TransferProgressState> = _progress.asStateFlow()

    private val _statusError = MutableStateFlow<String?>(null)
    val statusError: StateFlow<String?> = _statusError.asStateFlow()

    private val _activeLanesCount = MutableStateFlow(1)
    val activeLanesCount: StateFlow<Int> = _activeLanesCount.asStateFlow()

    val discoveredPeers: StateFlow<List<DiscoveredPeer>> = combine(
        wifiDirectManager.peers,
        lanNsdManager.lanPeers
    ) { p2p, lan ->
        p2p + lan
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val qrP2pSnapshot: StateFlow<List<String?>> = combine(
        wifiDirectManager.p2pGroupNetworkName,
        wifiDirectManager.p2pGroupPassphrase,
        wifiDirectManager.p2pGroupOwnerIp,
        wifiDirectManager.thisDeviceAddress
    ) { ssid, pass, ownerIp, mac ->
        listOf(ssid, pass, ownerIp, mac)
    }.stateIn(scope, SharingStarted.Eagerly, listOf(null, null, null, null))

    val receiverQrPayload: StateFlow<SimpleShareQrPayload> = combine(
        prefsRepo.deviceNickname,
        lanNsdManager.localIpAddress,
        qrP2pSnapshot
    ) { nickname, lanIp, p2p ->
        SimpleShareQrPayload(
            deviceName = nickname.ifBlank { "SimpleShare" },
            lanIp = lanIp,
            lanPort = TransferProtocol.PORT_LAN,
            p2pIp = p2p.getOrNull(2),
            p2pPort = TransferProtocol.PORT_WIFI_DIRECT,
            p2pSsid = p2p.getOrNull(0),
            p2pPass = p2p.getOrNull(1),
            p2pMac = p2p.getOrNull(3)
        )
    }.stateIn(scope, SharingStarted.Eagerly, SimpleShareQrPayload(deviceName = "SimpleShare"))

    @Volatile
    private var activeControlSocket: Socket? = null

    @Volatile
    private var activeSessionId: String? = null

    @Volatile
    private var activeReceiveCoordinator: TransferProtocol.ReceiveSessionCoordinator? = null

    private val workerSockets = CopyOnWriteArrayList<Socket>()
    private val workerJobs = CopyOnWriteArrayList<Job>()

    private var serverJobP2p: Job? = null
    private var serverJobLan: Job? = null
    private var sessionJob: Job? = null
    private var transferJob: Job? = null
    private var p2pWatcherJob: Job? = null
    private val cancelFlag = AtomicBoolean(false)
    private val queueLock = Any()
    private val _queuedFiles = MutableStateFlow<List<SelectedFileItem>>(emptyList())
    val queuedFiles: StateFlow<List<SelectedFileItem>> = _queuedFiles.asStateFlow()

    init {
        wifiDirectManager.initialize()
        lanNsdManager.refreshLocalIp()
        TransferForegroundService.onCancelRequested = { cancelActiveTransfer() }
        observeWifiDirectConnection()
        scope.launch {
            prefsRepo.languageTag.collect { tag ->
                AppLanguageHelper.updateActiveLanguageTag(tag)
            }
        }
    }

    fun hasWifiPermission(): Boolean = wifiDirectManager.hasRequiredPermission()

    fun isConnected(): Boolean = activeControlSocket?.let { it.isConnected && !it.isClosed } == true

    fun enqueueFiles(newFiles: List<SelectedFileItem>) {
        if (newFiles.isEmpty()) return
        synchronized(queueLock) {
            val existingUris = _queuedFiles.value.map { it.uri }.toSet()
            val uniqueNew = newFiles.filterNot { it.uri in existingUris }
            if (uniqueNew.isNotEmpty()) {
                _queuedFiles.value = _queuedFiles.value + uniqueNew
            }
        }
    }

    fun removeQueuedFile(id: String) {
        synchronized(queueLock) {
            _queuedFiles.value = _queuedFiles.value.filterNot { it.id == id }
        }
    }

    fun clearQueuedFiles() {
        synchronized(queueLock) {
            _queuedFiles.value = emptyList()
        }
    }

    private fun dequeueAllQueuedFilesUnlocked(): List<SelectedFileItem> {
        val current = _queuedFiles.value
        if (current.isNotEmpty()) {
            _queuedFiles.value = emptyList()
        }
        return current
    }

    fun setRoleAndActivate(newRole: TransferRole) {
        _role.value = newRole
        _statusError.value = null

        if (isConnected()) {
            if (newRole == TransferRole.SENDER && _queuedFiles.value.isNotEmpty()) {
                sendQueuedFiles()
            }
            return
        }

        if (newRole == TransferRole.RECEIVER) {
            activateReceiverMode()
        } else {
            activateSenderDiscovery()
        }
    }

    fun activateReceiverMode() {
        cancelFlag.set(false)
        _role.value = TransferRole.RECEIVER
        _statusError.value = null
        _phase.value = ConnectionPhase.ADVERTISING
        lanNsdManager.stopDiscovery()
        wifiDirectManager.stopDiscovery()

        scope.launch {
            val nickname = prefsRepo.deviceNickname.first()
            lanNsdManager.startAdvertising(nickname, TransferProtocol.PORT_LAN)
        }
        wifiDirectManager.createReceiverGroup()
        startServerListeners()
    }

    fun activateSenderDiscovery() {
        cancelFlag.set(false)
        _role.value = TransferRole.SENDER
        _statusError.value = null
        _phase.value = ConnectionPhase.DISCOVERING
        lanNsdManager.stopAdvertising()
        if (!isConnected()) {
            wifiDirectManager.clearIdleGroup()
        }
        wifiDirectManager.startDiscovery()
        lanNsdManager.startDiscovery()
        startServerListeners()
    }

    fun refreshDiscovery() {
        if (_role.value == TransferRole.RECEIVER) {
            activateReceiverMode()
        } else {
            activateSenderDiscovery()
        }
    }

    fun connectToPeer(peer: DiscoveredPeer) {
        cancelFlag.set(false)
        _statusError.value = null
        _phase.value = ConnectionPhase.CONNECTING

        when (peer.channel) {
            PeerChannel.WIFI_DIRECT -> {
                wifiDirectManager.connectToPeer(peer.address) { initiated ->
                    if (!initiated) {
                        _phase.value = ConnectionPhase.ERROR
                        _statusError.value = wifiDirectManager.errorMessage.value
                            ?: lctx().getString(R.string.err_qr_connect_failed, peer.name)
                    }
                }
            }

            PeerChannel.LOCAL_NETWORK -> {
                connectTcpSocket(peer.address, peer.port)
            }
        }
    }

    fun connectByManualIp(ipAddress: String, port: Int = TransferProtocol.PORT_LAN) {
        val cleanIp = ipAddress.trim()
        if (cleanIp.isEmpty()) return
        cancelFlag.set(false)
        _statusError.value = null
        _phase.value = ConnectionPhase.CONNECTING
        connectTcpSocket(cleanIp, port)
    }

    fun connectByQrCode(rawQrText: String) {
        val payload = QrConnectionHelper.decodePayload(rawQrText)
        if (payload == null) {
            _statusError.value = lctx().getString(R.string.radar_qr_invalid)
            return
        }
        cancelFlag.set(false)
        _statusError.value = null
        _phase.value = ConnectionPhase.CONNECTING

        scope.launch {
            val hasP2pEndpoint = !payload.p2pSsid.isNullOrBlank() ||
                !payload.p2pMac.isNullOrBlank() ||
                !payload.p2pIp.isNullOrBlank()

            val lanHost = payload.lanIp?.trim()?.takeIf { it.isNotEmpty() }
            if (lanHost != null && tryConnectTcpSocket(lanHost, payload.lanPort, if (hasP2pEndpoint) 2500 else 7000)) {
                return@launch
            }

            val p2pHost = payload.p2pIp?.trim()?.takeIf { it.isNotEmpty() && it != lanHost }
            if (p2pHost != null && tryConnectTcpSocket(p2pHost, payload.p2pPort, 2500)) {
                return@launch
            }

            if (!payload.p2pSsid.isNullOrBlank() || !payload.p2pMac.isNullOrBlank()) {
                wifiDirectManager.connectByQrCredentials(
                    ssid = payload.p2pSsid,
                    passphrase = payload.p2pPass,
                    fallbackMac = payload.p2pMac
                ) { initiated ->
                    if (!initiated) {
                        _phase.value = ConnectionPhase.ERROR
                        _statusError.value = if (!wifiDirectManager.hasRequiredPermission()) {
                            lctx().getString(R.string.err_qr_permission)
                        } else {
                            wifiDirectManager.errorMessage.value
                                ?: lctx().getString(R.string.err_qr_connect_failed, payload.deviceName)
                        }
                    }
                }
                return@launch
            }

            _phase.value = ConnectionPhase.ERROR
            val targetLabel = "${payload.deviceName}${lanHost?.let { " ($it)" } ?: ""}"
            _statusError.value = lctx().getString(R.string.err_qr_connect_failed, targetLabel)
        }
    }

    fun sendQueuedFiles(explicitFiles: List<SelectedFileItem> = emptyList()) {
        if (explicitFiles.isNotEmpty()) {
            enqueueFiles(explicitFiles)
        }
        val controlSocket = activeControlSocket
        if (controlSocket == null || controlSocket.isClosed || !controlSocket.isConnected) {
            _statusError.value = lctx().getString(R.string.err_connect_peer_first)
            return
        }
        if (_phase.value == ConnectionPhase.TRANSFERRING && !_progress.value.isSending) {
            // Receiving is in progress; keep newly picked files in _queuedFiles until ready
            return
        }

        synchronized(queueLock) {
            if (transferJob?.isActive == true) {
                return
            }
            if (_queuedFiles.value.isEmpty()) return

            _role.value = TransferRole.SENDER
            cancelFlag.set(false)
            transferJob = scope.launch {
                val myName = prefsRepo.deviceNickname.first()
                val peer = _connectedPeerName.value ?: lctx().getString(R.string.default_peer_name)
                _phase.value = ConnectionPhase.TRANSFERRING
                powerLock.acquire()
                var lastNotifTime = 0L

                try {
                    // Wait briefly (up to 250ms) for parallel worker lanes if just connected
                    var waitTries = 0
                    while (workerSockets.size < TransferProtocol.MAX_PARALLEL_LANES - 1 && waitTries < 5) {
                        delay(50)
                        waitTries++
                    }

                    while (true) {
                        val batch = synchronized(queueLock) { dequeueAllQueuedFilesUnlocked() }
                        if (batch.isEmpty()) {
                            var hasMore = false
                            synchronized(queueLock) {
                                if (_queuedFiles.value.isEmpty()) {
                                    _phase.value = ConnectionPhase.COMPLETED
                                    transferJob = null
                                } else {
                                    hasMore = true
                                }
                            }
                            if (!hasMore) {
                                TransferForegroundService.stop(context)
                                break
                            } else {
                                continue
                            }
                        }

                        val allLanes = buildList {
                            add(controlSocket)
                            addAll(workerSockets.filter { !it.isClosed && it.isConnected })
                        }
                        _activeLanesCount.value = allLanes.size

                        TransferProtocol.sendBatchParallel(
                            context = context,
                            controlSocket = controlSocket,
                            allLanes = allLanes,
                            senderName = myName,
                            peerName = peer,
                            files = batch,
                            cancelFlag = cancelFlag,
                            onProgress = { state ->
                                _progress.value = state
                                val now = System.currentTimeMillis()
                                if (now - lastNotifTime > 500L) {
                                    lastNotifTime = now
                                    TransferForegroundService.startOrUpdate(
                                        context = context,
                                        isSending = true,
                                        fileName = state.currentFileName,
                                        progressPercent = (state.overallProgress * 100).toInt(),
                                        speedBytesPerSec = state.speedBytesPerSec
                                    )
                                }
                            },
                            onFileSent = { record ->
                                prefsRepo.addHistoryRecords(listOf(record))
                            }
                        )
                    }
                } catch (e: CancellationException) {
                    TransferForegroundService.stop(context)
                    throw e
                } catch (e: TransferCancelledException) {
                    TransferForegroundService.stop(context)
                    powerLock.release()
                    closeActiveSockets()
                    refreshDiscovery()
                    _statusError.value = e.message
                } catch (e: Exception) {
                    TransferForegroundService.stop(context)
                    _statusError.value = e.message ?: lctx().getString(R.string.err_send_failed)
                    _phase.value = ConnectionPhase.ERROR
                    closeActiveSockets()
                } finally {
                    synchronized(queueLock) {
                        transferJob = null
                    }
                    powerLock.release()
                }
            }
        }
    }

    fun cancelActiveTransfer() {
        cancelFlag.set(true)
        powerLock.release()
        TransferForegroundService.stop(context)
    }

    fun resetCompletedState() {
        if (activeControlSocket?.isConnected == true && activeControlSocket?.isClosed == false) {
            _phase.value = ConnectionPhase.CONNECTED
        } else {
            refreshDiscovery()
        }
    }

    fun disconnect() {
        cancelFlag.set(true)
        transferJob?.cancel()
        sessionJob?.cancel()
        closeActiveSockets()
        wifiDirectManager.disconnect()
        powerLock.release()
        TransferForegroundService.stop(context)
        _statusError.value = null
        _connectedPeerName.value = null
        _phase.value = if (_role.value == TransferRole.RECEIVER) {
            ConnectionPhase.ADVERTISING
        } else {
            ConnectionPhase.DISCOVERING
        }
    }

    private fun observeWifiDirectConnection() {
        p2pWatcherJob?.cancel()
        p2pWatcherJob = scope.launch {
            wifiDirectManager.connectionInfo.collect { info ->
                if (info != null && info.groupFormed) {
                    lanNsdManager.refreshLocalIp()
                    if (info.isGroupOwner) {
                        startServerListeners()
                    } else {
                        val ownerIp = info.groupOwnerAddress?.hostAddress
                        if (!ownerIp.isNullOrBlank() && activeControlSocket?.isConnected != true) {
                            connectTcpSocket(ownerIp, TransferProtocol.PORT_WIFI_DIRECT)
                        }
                    }
                }
            }
        }
    }

    private fun startServerListeners() {
        if (serverJobP2p?.isActive != true) {
            serverJobP2p = launchServerLoop(TransferProtocol.PORT_WIFI_DIRECT)
        }
        if (serverJobLan?.isActive != true) {
            serverJobLan = launchServerLoop(TransferProtocol.PORT_LAN)
        }
    }

    private fun launchServerLoop(port: Int): Job = scope.launch {
        runCatching {
            ServerSocket().use { server ->
                TransferProtocol.configureServerSocket(server)
                server.bind(InetSocketAddress(port))
                while (true) {
                    val client = server.accept()
                    handleIncomingAcceptedSocket(client)
                }
            }
        }
    }

    private fun connectTcpSocket(host: String, port: Int) {
        scope.launch {
            if (!tryConnectTcpSocket(host, port, 8000)) {
                _statusError.value = lctx().getString(R.string.err_tcp_connect_failed, "$host:$port")
                _phase.value = ConnectionPhase.ERROR
            }
        }
    }

    private suspend fun tryConnectTcpSocket(host: String, port: Int, timeoutMs: Int): Boolean {
        val socket = Socket()
        return try {
            TransferProtocol.configureHighSpeedSocket(socket)
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            socket.soTimeout = timeoutMs
            val sessionId = UUID.randomUUID().toString()
            val ok = handleControlSocketConnected(
                socket = socket,
                sessionId = sessionId,
                remoteHostForWorkers = host,
                remotePortForWorkers = port
            )
            if (ok) {
                runCatching { socket.soTimeout = 0 }
            }
            ok
        } catch (_: Exception) {
            runCatching { socket.close() }
            false
        }
    }

    private fun handleIncomingAcceptedSocket(socket: Socket) {
        scope.launch {
            try {
                TransferProtocol.configureHighSpeedSocket(socket)
                val input = DataInputStream(socket.getInputStream())
                val out = DataOutputStream(socket.getOutputStream())
                val remoteHandshake = TransferProtocol.readHandshake(input, context)

                if (remoteHandshake.laneIndex > 0 && remoteHandshake.sessionId == activeSessionId) {
                    val myName = prefsRepo.deviceNickname.first()
                    TransferProtocol.writeHandshake(
                        out,
                        WireHandshake(
                            deviceName = myName,
                            role = _role.value.name,
                            protocolVersion = 2,
                            sessionId = remoteHandshake.sessionId,
                            laneIndex = remoteHandshake.laneIndex
                        )
                    )
                    attachWorkerSocket(socket)
                } else if (activeControlSocket?.isConnected == true && activeControlSocket?.isClosed == false) {
                    runCatching { socket.close() }
                } else {
                    val sessionId = remoteHandshake.sessionId.ifBlank { UUID.randomUUID().toString() }
                    val myName = prefsRepo.deviceNickname.first()
                    val allowProfileDl = prefsRepo.allowProfileDownload.first()
                    val avatarBase64 = FileStorageHelper.encodeAvatarThumbnailBase64(prefsRepo.profilePhotoPath.first())
                    TransferProtocol.writeHandshake(
                        out,
                        WireHandshake(
                            deviceName = myName,
                            role = _role.value.name,
                            protocolVersion = 2,
                            sessionId = sessionId,
                            laneIndex = 0,
                            allowProfileDownload = allowProfileDl,
                            profilePhotoBase64 = avatarBase64
                        )
                    )
                    val peerName = remoteHandshake.deviceName.ifBlank { lctx().getString(R.string.default_peer_name) }
                    _connectedPeerProfile.value = PeerProfileInfo(
                        deviceName = peerName,
                        allowDownload = remoteHandshake.allowProfileDownload,
                        photoBase64 = remoteHandshake.profilePhotoBase64
                    )
                    startControlSessionLoop(
                        socket = socket,
                        sessionId = sessionId,
                        peerName = peerName
                    )
                }
            } catch (_: Exception) {
                runCatching { socket.close() }
            }
        }
    }

    private suspend fun handleControlSocketConnected(
        socket: Socket,
        sessionId: String,
        remoteHostForWorkers: String,
        remotePortForWorkers: Int
    ): Boolean {
        if (activeControlSocket?.isConnected == true && activeControlSocket?.isClosed == false) {
            runCatching { socket.close() }
            return false
        }
        return try {
            val myName = prefsRepo.deviceNickname.first()
            val allowProfileDl = prefsRepo.allowProfileDownload.first()
            val avatarBase64 = FileStorageHelper.encodeAvatarThumbnailBase64(prefsRepo.profilePhotoPath.first())
            val out = DataOutputStream(socket.getOutputStream())
            val input = DataInputStream(socket.getInputStream())

            TransferProtocol.writeHandshake(
                out,
                WireHandshake(
                    deviceName = myName,
                    role = _role.value.name,
                    protocolVersion = 2,
                    sessionId = sessionId,
                    laneIndex = 0,
                    allowProfileDownload = allowProfileDl,
                    profilePhotoBase64 = avatarBase64
                )
            )
            val remoteHandshake = TransferProtocol.readHandshake(input, context)
            runCatching { socket.soTimeout = 0 }
            val peerName = remoteHandshake.deviceName.ifBlank { lctx().getString(R.string.default_peer_name) }
            _connectedPeerProfile.value = PeerProfileInfo(
                deviceName = peerName,
                allowDownload = remoteHandshake.allowProfileDownload,
                photoBase64 = remoteHandshake.profilePhotoBase64
            )

            startControlSessionLoop(
                socket = socket,
                sessionId = sessionId,
                peerName = peerName
            )

            // Spawn parallel worker TCP lanes in background for max hardware speed
            if (remoteHandshake.protocolVersion >= 2) {
                spawnParallelWorkerLanes(
                    host = remoteHostForWorkers,
                    port = remotePortForWorkers,
                    sessionId = sessionId,
                    myName = myName
                )
            }
            true
        } catch (_: Exception) {
            runCatching { socket.close() }
            false
        }
    }

    private fun spawnParallelWorkerLanes(
        host: String,
        port: Int,
        sessionId: String,
        myName: String
    ) {
        for (laneIdx in 1 until TransferProtocol.MAX_PARALLEL_LANES) {
            scope.launch {
                runCatching {
                    val worker = Socket()
                    TransferProtocol.configureHighSpeedSocket(worker)
                    worker.connect(InetSocketAddress(host, port), 5000)
                    val out = DataOutputStream(worker.getOutputStream())
                    val input = DataInputStream(worker.getInputStream())
                    TransferProtocol.writeHandshake(
                        out,
                        WireHandshake(
                            deviceName = myName,
                            role = _role.value.name,
                            protocolVersion = 2,
                            sessionId = sessionId,
                            laneIndex = laneIdx
                        )
                    )
                    TransferProtocol.readHandshake(input, context)
                    if (activeSessionId == sessionId) {
                        attachWorkerSocket(worker)
                    } else {
                        worker.close()
                    }
                }
            }
        }
    }

    private fun attachWorkerSocket(worker: Socket) {
        workerSockets.add(worker)
        _activeLanesCount.value = 1 + workerSockets.size
        val coordinator = activeReceiveCoordinator ?: return
        val job = scope.launch {
            try {
                coordinator.runSocketReceiveLoop(worker, isControlLane = false)
            } catch (t: Throwable) {
                coordinator.failBatch(t)
            }
        }
        workerJobs.add(job)
    }

    private fun startControlSessionLoop(
        socket: Socket,
        sessionId: String,
        peerName: String
    ) {
        cancelFlag.set(false)
        lanNsdManager.refreshLocalIp()
        activeControlSocket = socket
        activeSessionId = sessionId
        _connectedPeerName.value = peerName
        _statusError.value = null
        _phase.value = ConnectionPhase.CONNECTED
        _activeLanesCount.value = 1 + workerSockets.size

        var lastNotifTime = 0L
        val receiveCoordinator = TransferProtocol.ReceiveSessionCoordinator(
            context = context,
            peerName = peerName,
            cancelFlag = cancelFlag,
            activeLaneCounter = { 1 + workerSockets.count { !it.isClosed && it.isConnected } },
            storageConfigProvider = { prefsRepo.storageConfig.first() },
            onBatchStarted = { state ->
                cancelFlag.set(false)
                powerLock.acquire()
                _progress.value = state
                _phase.value = ConnectionPhase.TRANSFERRING
                TransferForegroundService.startOrUpdate(
                    context = context,
                    isSending = false,
                    fileName = state.currentFileName,
                    progressPercent = 0,
                    speedBytesPerSec = 0.0
                )
            },
            onProgress = { state ->
                _progress.value = state
                val now = System.currentTimeMillis()
                if (now - lastNotifTime > 500L) {
                    lastNotifTime = now
                    TransferForegroundService.startOrUpdate(
                        context = context,
                        isSending = false,
                        fileName = state.currentFileName,
                        progressPercent = (state.overallProgress * 100).toInt(),
                        speedBytesPerSec = state.speedBytesPerSec
                    )
                }
            },
            onFileReceived = { record ->
                prefsRepo.addHistoryRecords(listOf(record))
            },
            onBatchCompleted = { finalState ->
                _progress.value = finalState
                powerLock.release()
                TransferForegroundService.stop(context)
                _phase.value = ConnectionPhase.COMPLETED
            }
        )
        activeReceiveCoordinator = receiveCoordinator

        // Attach receive loops to any already-connected worker lanes
        workerSockets.forEach { worker ->
            val job = scope.launch {
                try {
                    receiveCoordinator.runSocketReceiveLoop(worker, isControlLane = false)
                } catch (t: Throwable) {
                    receiveCoordinator.failBatch(t)
                }
            }
            workerJobs.add(job)
        }

        sessionJob?.cancel()
        sessionJob = scope.launch {
            try {
                if (_role.value == TransferRole.SENDER && _queuedFiles.value.isNotEmpty()) {
                    sendQueuedFiles()
                }
                receiveCoordinator.runSocketReceiveLoop(socket, isControlLane = true)
                // Clean peer EOF when idle: return to discovery/advertising cleanly
                powerLock.release()
                TransferForegroundService.stop(context)
                closeActiveSockets()
                if (_phase.value != ConnectionPhase.TRANSFERRING && _phase.value != ConnectionPhase.COMPLETED) {
                    refreshDiscovery()
                }
            } catch (e: CancellationException) {
                powerLock.release()
                TransferForegroundService.stop(context)
                throw e
            } catch (e: TransferCancelledException) {
                receiveCoordinator.discardAllActiveSlices()
                powerLock.release()
                TransferForegroundService.stop(context)
                closeActiveSockets()
                refreshDiscovery()
                _statusError.value = e.message
            } catch (e: Exception) {
                receiveCoordinator.discardAllActiveSlices()
                powerLock.release()
                TransferForegroundService.stop(context)
                val wasTransferring = _phase.value == ConnectionPhase.TRANSFERRING
                closeActiveSockets()
                if (wasTransferring) {
                    _statusError.value = lctx().getString(R.string.err_transfer_disconnected)
                    _phase.value = ConnectionPhase.ERROR
                } else {
                    refreshDiscovery()
                }
            }
        }
    }

    private fun closeActiveSockets() {
        workerJobs.forEach { it.cancel() }
        workerJobs.clear()
        workerSockets.forEach { runCatching { it.close() } }
        workerSockets.clear()
        runCatching { activeControlSocket?.close() }
        activeControlSocket = null
        activeSessionId = null
        activeReceiveCoordinator = null
        _activeLanesCount.value = 1
        _connectedPeerName.value = null
        _connectedPeerProfile.value = null
    }

    fun release() {
        TransferForegroundService.onCancelRequested = null
        serverJobP2p?.cancel()
        serverJobLan?.cancel()
        lanNsdManager.stopAdvertising()
        lanNsdManager.stopDiscovery()
        wifiDirectManager.release()
        powerLock.release()
        closeActiveSockets()
    }
}
