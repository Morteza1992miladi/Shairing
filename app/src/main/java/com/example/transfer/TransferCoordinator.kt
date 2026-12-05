package com.example.transfer

import android.content.Context
import com.example.data.AppPreferencesRepository
import com.example.model.ConnectionPhase
import com.example.model.DiscoveredPeer
import com.example.model.PeerChannel
import com.example.model.SelectedFileItem
import com.example.model.TransferProgressState
import com.example.model.TransferRole
import com.example.model.WireHandshake
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
import java.util.concurrent.atomic.AtomicBoolean

class TransferCoordinator(
    private val context: Context,
    private val prefsRepo: AppPreferencesRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val wifiDirectManager = WifiDirectManager(context)
    val lanNsdManager = LanNsdManager(context)

    private val _role = MutableStateFlow(TransferRole.SENDER)
    val role: StateFlow<TransferRole> = _role.asStateFlow()

    private val _phase = MutableStateFlow(ConnectionPhase.IDLE)
    val phase: StateFlow<ConnectionPhase> = _phase.asStateFlow()

    private val _connectedPeerName = MutableStateFlow<String?>(null)
    val connectedPeerName: StateFlow<String?> = _connectedPeerName.asStateFlow()

    private val _progress = MutableStateFlow(TransferProgressState())
    val progress: StateFlow<TransferProgressState> = _progress.asStateFlow()

    private val _statusError = MutableStateFlow<String?>(null)
    val statusError: StateFlow<String?> = _statusError.asStateFlow()

    val discoveredPeers: StateFlow<List<DiscoveredPeer>> = combine(
        wifiDirectManager.peers,
        lanNsdManager.lanPeers
    ) { p2p, lan ->
        p2p + lan
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private var activeSocket: Socket? = null
    private var serverJobP2p: Job? = null
    private var serverJobLan: Job? = null
    private var sessionJob: Job? = null
    private var transferJob: Job? = null
    private var p2pWatcherJob: Job? = null
    private val cancelFlag = AtomicBoolean(false)
    private var pendingSendFiles: List<SelectedFileItem> = emptyList()

    init {
        wifiDirectManager.initialize()
        lanNsdManager.refreshLocalIp()
        TransferForegroundService.onCancelRequested = { cancelActiveTransfer() }
        observeWifiDirectConnection()
    }

    fun hasWifiPermission(): Boolean = wifiDirectManager.hasRequiredPermission()

    fun setRoleAndActivate(newRole: TransferRole, queuedFiles: List<SelectedFileItem> = emptyList()) {
        pendingSendFiles = queuedFiles
        _role.value = newRole
        _statusError.value = null

        if (activeSocket?.isConnected == true) {
            if (newRole == TransferRole.SENDER && queuedFiles.isNotEmpty()) {
                sendQueuedFiles(queuedFiles)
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
        _role.value = TransferRole.SENDER
        _statusError.value = null
        _phase.value = ConnectionPhase.DISCOVERING
        lanNsdManager.stopAdvertising()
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

    fun connectToPeer(peer: DiscoveredPeer, queuedFiles: List<SelectedFileItem>) {
        pendingSendFiles = queuedFiles
        _statusError.value = null
        _phase.value = ConnectionPhase.CONNECTING

        when (peer.channel) {
            PeerChannel.WIFI_DIRECT -> {
                wifiDirectManager.connectToPeer(peer.address) { initiated ->
                    if (!initiated) {
                        _phase.value = ConnectionPhase.ERROR
                        _statusError.value = wifiDirectManager.errorMessage.value
                            ?: "اتصال وای‌فای دایرکت برقرار نشد"
                    }
                }
            }

            PeerChannel.LOCAL_NETWORK -> {
                connectTcpSocket(peer.address, peer.port)
            }
        }
    }

    fun connectByManualIp(ipAddress: String, port: Int = TransferProtocol.PORT_LAN, queuedFiles: List<SelectedFileItem>) {
        val cleanIp = ipAddress.trim()
        if (cleanIp.isEmpty()) return
        pendingSendFiles = queuedFiles
        _statusError.value = null
        _phase.value = ConnectionPhase.CONNECTING
        connectTcpSocket(cleanIp, port)
    }

    fun sendQueuedFiles(files: List<SelectedFileItem>) {
        if (files.isEmpty()) return
        pendingSendFiles = files
        val socket = activeSocket
        if (socket == null || socket.isClosed || !socket.isConnected) {
            _statusError.value = "ابتدا به گوشی مقابل متصل شوید"
            return
        }
        if (transferJob?.isActive == true) return

        cancelFlag.set(false)
        transferJob = scope.launch {
            val myName = prefsRepo.deviceNickname.first()
            val peer = _connectedPeerName.value ?: "گوشی مقابل"
            _phase.value = ConnectionPhase.TRANSFERRING
            var lastNotifTime = 0L

            try {
                TransferProtocol.sendBatch(
                    context = context,
                    socket = socket,
                    senderName = myName,
                    peerName = peer,
                    files = files,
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
                TransferForegroundService.stop(context)
                _phase.value = ConnectionPhase.COMPLETED
                pendingSendFiles = emptyList()
            } catch (e: TransferCancelledException) {
                TransferForegroundService.stop(context)
                _statusError.value = e.message
                _phase.value = ConnectionPhase.CONNECTED
            } catch (e: Exception) {
                TransferForegroundService.stop(context)
                _statusError.value = e.message ?: "خطا در ارسال فایل‌ها"
                _phase.value = ConnectionPhase.ERROR
                closeActiveSocket()
            }
        }
    }

    fun cancelActiveTransfer() {
        cancelFlag.set(true)
        TransferForegroundService.stop(context)
    }

    fun resetCompletedState() {
        if (activeSocket?.isConnected == true && activeSocket?.isClosed == false) {
            _phase.value = ConnectionPhase.CONNECTED
        } else {
            refreshDiscovery()
        }
    }

    fun disconnect() {
        cancelFlag.set(true)
        transferJob?.cancel()
        sessionJob?.cancel()
        closeActiveSocket()
        wifiDirectManager.disconnect()
        TransferForegroundService.stop(context)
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
                    if (info.isGroupOwner) {
                        startServerListeners()
                    } else {
                        val ownerIp = info.groupOwnerAddress?.hostAddress
                        if (!ownerIp.isNullOrBlank() && activeSocket?.isConnected != true) {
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
                server.reuseAddress = true
                server.bind(InetSocketAddress(port))
                while (true) {
                    val client = server.accept()
                    handleSocketConnected(client)
                }
            }
        }
    }

    private fun connectTcpSocket(host: String, port: Int) {
        scope.launch {
            try {
                val socket = Socket()
                TransferProtocol.configureHighSpeedSocket(socket)
                socket.connect(InetSocketAddress(host, port), 8000)
                handleSocketConnected(socket)
            } catch (e: Exception) {
                _statusError.value = "عدم امکان اتصال به $host:$port"
                _phase.value = ConnectionPhase.ERROR
            }
        }
    }

    private fun handleSocketConnected(socket: Socket) {
        if (activeSocket?.isConnected == true && activeSocket?.isClosed == false) {
            runCatching { socket.close() }
            return
        }
        TransferProtocol.configureHighSpeedSocket(socket)
        activeSocket = socket

        sessionJob?.cancel()
        sessionJob = scope.launch {
            try {
                val myName = prefsRepo.deviceNickname.first()
                val out = DataOutputStream(socket.getOutputStream())
                val input = DataInputStream(socket.getInputStream())

                TransferProtocol.writeHandshake(
                    out,
                    WireHandshake(deviceName = myName, role = _role.value.name)
                )
                val remoteHandshake = TransferProtocol.readHandshake(input)
                val peerName = remoteHandshake.deviceName.ifBlank { "گوشی مقابل" }

                _connectedPeerName.value = peerName
                _statusError.value = null
                _phase.value = ConnectionPhase.CONNECTED

                if (_role.value == TransferRole.SENDER && pendingSendFiles.isNotEmpty()) {
                    sendQueuedFiles(pendingSendFiles)
                }

                // Listen for incoming batches from remote side
                var lastNotifTime = 0L
                TransferProtocol.receiveSessionLoop(
                    context = context,
                    socket = socket,
                    peerName = peerName,
                    cancelFlag = cancelFlag,
                    onBatchStarted = { state ->
                        cancelFlag.set(false)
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
                        TransferForegroundService.stop(context)
                        _phase.value = ConnectionPhase.COMPLETED
                    }
                )
            } catch (e: TransferCancelledException) {
                TransferForegroundService.stop(context)
                _statusError.value = e.message
                _phase.value = ConnectionPhase.CONNECTED
            } catch (e: Exception) {
                TransferForegroundService.stop(context)
                if (_phase.value == ConnectionPhase.TRANSFERRING) {
                    _statusError.value = "ارتباط حین انتقال قطع شد"
                    _phase.value = ConnectionPhase.ERROR
                } else {
                    _phase.value = if (_role.value == TransferRole.RECEIVER) {
                        ConnectionPhase.ADVERTISING
                    } else {
                        ConnectionPhase.DISCOVERING
                    }
                }
                closeActiveSocket()
            }
        }
    }

    private fun closeActiveSocket() {
        runCatching { activeSocket?.close() }
        activeSocket = null
        _connectedPeerName.value = null
    }

    fun release() {
        TransferForegroundService.onCancelRequested = null
        serverJobP2p?.cancel()
        serverJobLan?.cancel()
        lanNsdManager.stopAdvertising()
        lanNsdManager.stopDiscovery()
        wifiDirectManager.release()
        closeActiveSocket()
    }
}
