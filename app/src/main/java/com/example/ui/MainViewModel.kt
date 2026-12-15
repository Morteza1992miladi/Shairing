package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.AppLanguageHelper
import com.example.data.AppPreferencesRepository
import com.example.data.FileStorageHelper
import com.example.data.StorageFolderConfig
import com.example.model.ButtonAppearanceConfig
import com.example.model.ConnectionPhase
import com.example.model.DiscoveredPeer
import com.example.model.ExternalQrParseResult
import com.example.model.FileCategory
import com.example.model.NfcExchangePayload
import com.example.model.PeerProfileInfo
import com.example.model.SelectedFileItem
import com.example.model.SimpleShareQrPayload
import com.example.model.TransferHistoryRecord
import com.example.model.TransferProgressState
import com.example.model.TransferRole
import com.example.transfer.BridgeHttpClient
import com.example.transfer.BridgeInteroperabilityManager
import com.example.transfer.BridgeRadioState
import com.example.transfer.LocalHttpBridgeServer
import com.example.transfer.NfcHardwareStatus
import com.example.transfer.NfcTransferManager
import com.example.transfer.QrConnectionHelper
import com.example.transfer.RemoteBridgeFileEntry
import com.example.transfer.SimpleShareNfcHceService
import com.example.transfer.TransferCoordinator
import com.example.transfer.TransferProtocol
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val prefsRepo = AppPreferencesRepository(appContext)
    private val coordinator = TransferCoordinator(appContext, prefsRepo)

    private val httpBridgeServer = LocalHttpBridgeServer(
        context = appContext,
        storageConfigProvider = { prefsRepo.storageConfig.first() },
        onFilesReceived = { records -> prefsRepo.addHistoryRecords(records) }
    )

    val deviceNickname: StateFlow<String> = prefsRepo.deviceNickname
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            AppLanguageHelper.createLocalizedContext(appContext).getString(R.string.default_device_name)
        )

    val themePreference: StateFlow<ThemePreference> = prefsRepo.themePreference
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemePreference.DARK)

    val languageTag: StateFlow<String> = prefsRepo.languageTag
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppPreferencesRepository.DEFAULT_LANGUAGE_TAG)

    val storageConfig: StateFlow<StorageFolderConfig> = prefsRepo.storageConfig
        .stateIn(viewModelScope, SharingStarted.Eagerly, StorageFolderConfig())

    val transferHistory: StateFlow<List<TransferHistoryRecord>> = prefsRepo.transferHistory
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val profilePhotoPath: StateFlow<String?> = prefsRepo.profilePhotoPath
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val allowProfileDownload: StateFlow<Boolean> = prefsRepo.allowProfileDownload
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val backgroundPhotoPath: StateFlow<String?> = prefsRepo.backgroundPhotoPath
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val buttonAppearance: StateFlow<ButtonAppearanceConfig> = prefsRepo.buttonAppearance
        .stateIn(viewModelScope, SharingStarted.Eagerly, ButtonAppearanceConfig())

    val role: StateFlow<TransferRole> = coordinator.role
    val phase: StateFlow<ConnectionPhase> = coordinator.phase
    val connectedPeerName: StateFlow<String?> = coordinator.connectedPeerName
    val connectedPeerProfile: StateFlow<PeerProfileInfo?> = coordinator.connectedPeerProfile
    val transferProgress: StateFlow<TransferProgressState> = coordinator.progress
    val discoveredPeers: StateFlow<List<DiscoveredPeer>> = coordinator.discoveredPeers
    val statusError: StateFlow<String?> = coordinator.statusError
    val localIpAddress: StateFlow<String?> = coordinator.lanNsdManager.localIpAddress
    val isWifiP2pEnabled: StateFlow<Boolean> = coordinator.wifiDirectManager.isP2pEnabled
    val is5GhzSupported: StateFlow<Boolean> = coordinator.wifiDirectManager.is5GhzSupported
    val activeLanesCount: StateFlow<Int> = coordinator.activeLanesCount
    val receiverQrPayload: StateFlow<SimpleShareQrPayload> = coordinator.receiverQrPayload
    val queuedFiles: StateFlow<List<SelectedFileItem>> = coordinator.queuedFiles

    val bridgeHttpPort: StateFlow<Int?> = httpBridgeServer.activePort
    val bridgeReceivedCount: StateFlow<Int> = httpBridgeServer.receivedCount

    private val _bridgeRadioState = MutableStateFlow(BridgeRadioState())
    val bridgeRadioState: StateFlow<BridgeRadioState> = _bridgeRadioState.asStateFlow()

    private val _bridgeRemoteUrl = MutableStateFlow<String?>(null)
    val bridgeRemoteUrl: StateFlow<String?> = _bridgeRemoteUrl.asStateFlow()

    private val _bridgeRemoteFiles = MutableStateFlow<List<RemoteBridgeFileEntry>>(emptyList())
    val bridgeRemoteFiles: StateFlow<List<RemoteBridgeFileEntry>> = _bridgeRemoteFiles.asStateFlow()

    private val _bridgeSyncStatus = MutableStateFlow<String?>(null)
    val bridgeSyncStatus: StateFlow<String?> = _bridgeSyncStatus.asStateFlow()

    private val _bridgeIsSyncing = MutableStateFlow(false)
    val bridgeIsSyncing: StateFlow<Boolean> = _bridgeIsSyncing.asStateFlow()

    private val _bridgeBluetoothPeers = MutableStateFlow<List<String>>(emptyList())
    val bridgeBluetoothPeers: StateFlow<List<String>> = _bridgeBluetoothPeers.asStateFlow()

    private val _bridgeDownloadedCount = MutableStateFlow(0)
    val bridgeDownloadedCount: StateFlow<Int> = _bridgeDownloadedCount.asStateFlow()

    @Volatile
    private var activeBridgePeerLabel: String = "SHAREit / ShareMe"

    private val _nfcStatus = MutableStateFlow(NfcTransferManager.inspectStatus(appContext))
    val nfcStatus: StateFlow<NfcHardwareStatus> = _nfcStatus.asStateFlow()

    private val _nfcReceivedText = MutableStateFlow<String?>(null)
    val nfcReceivedText: StateFlow<String?> = _nfcReceivedText.asStateFlow()

    private val _nfcFeedbackMessage = MutableStateFlow<String?>(null)
    val nfcFeedbackMessage: StateFlow<String?> = _nfcFeedbackMessage.asStateFlow()

    private val _shareRadarSignal = MutableStateFlow(0)
    val shareRadarSignal: StateFlow<Int> = _shareRadarSignal.asStateFlow()

    private val _pendingBridgeQrAutoOpen = MutableStateFlow<Pair<com.example.model.ExternalBridgeTarget, String>?>(null)
    val pendingBridgeQrAutoOpen: StateFlow<Pair<com.example.model.ExternalBridgeTarget, String>?> =
        _pendingBridgeQrAutoOpen.asStateFlow()

    private val _hasWifiPermission = MutableStateFlow(coordinator.hasWifiPermission())
    val hasWifiPermission: StateFlow<Boolean> = _hasWifiPermission.asStateFlow()

    init {
        viewModelScope.launch {
            prefsRepo.languageTag.collect { tag ->
                AppLanguageHelper.syncCachedLanguageTag(appContext, tag)
            }
        }
        viewModelScope.launch {
            queuedFiles.collect { files ->
                httpBridgeServer.updateSharedFiles(files)
            }
        }
        viewModelScope.launch {
            receiverQrPayload.collect { payload ->
                SimpleShareNfcHceService.receiverPairJsonBytes =
                    QrConnectionHelper.encodePayload(payload).toByteArray(Charsets.UTF_8)
            }
        }
    }

    fun refreshPermissionState() {
        _hasWifiPermission.value = coordinator.hasWifiPermission()
        if (_hasWifiPermission.value) {
            coordinator.refreshDiscovery()
        }
    }

    fun addPickedUris(uris: List<Uri>, autoSendIfConnected: Boolean = false) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val resolved = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    runCatching {
                        appContext.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                    FileStorageHelper.resolveSelectedFile(appContext, uri)
                }
            }
            if (resolved.isNotEmpty()) {
                coordinator.enqueueFiles(resolved)
                if (autoSendIfConnected && coordinator.isConnected()) {
                    coordinator.setRoleAndActivate(TransferRole.SENDER)
                }
            }
        }
    }

    fun addSelectedFiles(files: List<SelectedFileItem>, autoSendIfConnected: Boolean = false) {
        if (files.isEmpty()) return
        coordinator.enqueueFiles(files)
        if (autoSendIfConnected && coordinator.isConnected()) {
            coordinator.setRoleAndActivate(TransferRole.SENDER)
        }
    }

    fun handleIncomingShareIntent(intent: Intent?) {
        val uris = FileStorageHelper.extractSharedUris(appContext, intent)
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val resolved = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    runCatching {
                        appContext.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                    FileStorageHelper.resolveSelectedFile(appContext, uri)
                }
            }
            if (resolved.isNotEmpty()) {
                coordinator.enqueueFiles(resolved)
                _shareRadarSignal.value += 1
                coordinator.setRoleAndActivate(TransferRole.SENDER)
            }
        }
    }

    // --- SHAREit / ShareMe Isolated Standalone Bridge Functions ---

    fun refreshBridgeRadioState() {
        _bridgeRadioState.value = BridgeInteroperabilityManager.inspectRadioState(appContext)
        _bridgeBluetoothPeers.value = BridgeInteroperabilityManager.inspectBondedBluetoothNames(appContext)
    }

    fun startBridgeSession(sendingMode: Boolean, peerLabel: String, initialQrText: String? = null) {
        activeBridgePeerLabel = peerLabel
        _bridgeRemoteUrl.value = null
        _bridgeRemoteFiles.value = emptyList()
        _bridgeSyncStatus.value = null
        _bridgeIsSyncing.value = false
        _bridgeDownloadedCount.value = 0

        refreshBridgeRadioState()
        coordinator.lanNsdManager.refreshLocalIp()
        httpBridgeServer.start(
            sendingMode = sendingMode,
            files = queuedFiles.value,
            label = peerLabel
        )
        if (coordinator.hasWifiPermission()) {
            coordinator.wifiDirectManager.startDiscovery()
            if (!sendingMode) {
                coordinator.wifiDirectManager.createReceiverGroup()
            }
        }
        coordinator.lanNsdManager.startDiscovery()
        if (!initialQrText.isNullOrBlank()) {
            handleBridgeQrScanned(initialQrText, sendingMode)
        }
    }

    fun refreshBridgePeers(sendingMode: Boolean) {
        refreshBridgeRadioState()
        coordinator.lanNsdManager.refreshLocalIp()
        if (coordinator.hasWifiPermission()) {
            coordinator.wifiDirectManager.startDiscovery()
        }
        coordinator.lanNsdManager.startDiscovery()
        probeHotspotGateway(sendingMode = sendingMode)
    }

    fun stopBridgeSession() {
        httpBridgeServer.stop()
        BridgeInteroperabilityManager.releaseWifiNetworkRequest(appContext)
        if (coordinator.phase.value == ConnectionPhase.IDLE) {
            coordinator.wifiDirectManager.stopDiscovery()
            coordinator.lanNsdManager.stopDiscovery()
        }
    }

    fun connectBridgePeer(peer: DiscoveredPeer) {
        coordinator.connectToPeer(peer)
        _shareRadarSignal.value += 1
    }

    fun handleBridgeQrScanned(rawText: String, sendingMode: Boolean): ExternalQrParseResult {
        val parsed = QrConnectionHelper.decodeExternalQr(rawText)
        val lctx = AppLanguageHelper.createLocalizedContext(appContext)
        when (parsed) {
            is ExternalQrParseResult.SimpleSharePair -> {
                coordinator.connectByQrCode(QrConnectionHelper.encodePayload(parsed.payload))
                _shareRadarSignal.value += 1
            }
            is ExternalQrParseResult.WebUrl -> {
                _bridgeRemoteUrl.value = parsed.url
                if (sendingMode && queuedFiles.value.isNotEmpty()) {
                    sendQueuedViaBridgeHttp(parsed.url)
                } else {
                    probeRemoteBridgeUrl(parsed.url)
                }
            }
            is ExternalQrParseResult.WifiCredentials -> {
                parsed.peerName?.takeIf { it.isNotBlank() }?.let { peer ->
                    activeBridgePeerLabel = peer
                }
                if (parsed.password.isNotBlank()) {
                    BridgeInteroperabilityManager.copyToClipboard(appContext, "Wi-Fi", parsed.password)
                }
                _bridgeSyncStatus.value = lctx.getString(R.string.bridge_joining_hotspot, parsed.ssid)
                _bridgeIsSyncing.value = true

                viewModelScope.launch {
                    // Check first if peer is already reachable on the current LAN/hotspot
                    val alreadyReachable = parsed.url ?: parsed.hostIp?.let { ip ->
                        BridgeHttpClient.probeBridgeEndpoint(ip, parsed.port)
                    }
                    if (alreadyReachable != null) {
                        _bridgeRemoteUrl.value = alreadyReachable
                        if (sendingMode && queuedFiles.value.isNotEmpty()) {
                            sendQueuedViaBridgeHttp(alreadyReachable)
                        } else {
                            probeRemoteBridgeUrl(alreadyReachable)
                        }
                        return@launch
                    }

                    BridgeInteroperabilityManager.connectToHotspotWifi(
                        context = appContext,
                        ssid = parsed.ssid,
                        password = parsed.password
                    ) { connected, gatewayIp ->
                        viewModelScope.launch {
                            if (!connected) {
                                _bridgeIsSyncing.value = false
                                _bridgeSyncStatus.value = lctx.getString(
                                    R.string.bridge_wifi_password_copied,
                                    parsed.password.ifBlank { parsed.ssid }
                                )
                                return@launch
                            }
                            val directUrl = parsed.url
                                ?: parsed.hostIp?.let { ip -> BridgeHttpClient.probeBridgeEndpoint(ip, parsed.port) }
                                ?: gatewayIp?.let { BridgeHttpClient.probeBridgeEndpoint(it) }
                                ?: BridgeInteroperabilityManager.discoverGatewayCandidates(appContext)
                                    .firstNotNullOfOrNull { BridgeHttpClient.probeBridgeEndpoint(it) }

                            if (directUrl != null) {
                                _bridgeRemoteUrl.value = directUrl
                                if (sendingMode && queuedFiles.value.isNotEmpty()) {
                                    sendQueuedViaBridgeHttp(directUrl)
                                } else {
                                    probeRemoteBridgeUrl(directUrl)
                                }
                            } else {
                                val proprietaryHost = parsed.hostIp ?: gatewayIp.orEmpty()
                                val proprietaryPort = parsed.port
                                val isProprietarySocket = (proprietaryPort == 8181 || proprietaryPort == 55283) &&
                                    (proprietaryHost.isBlank() || BridgeHttpClient.isTcpPortOpen(proprietaryHost, proprietaryPort))
                                _bridgeIsSyncing.value = false
                                _bridgeSyncStatus.value = if (isProprietarySocket) {
                                    lctx.getString(
                                        R.string.bridge_proprietary_mode_notice,
                                        parsed.peerName?.takeIf { it.isNotBlank() } ?: activeBridgePeerLabel,
                                        parsed.ssid
                                    )
                                } else {
                                    lctx.getString(R.string.bridge_hotspot_connected_no_server)
                                }
                            }
                        }
                    }
                }
            }
            ExternalQrParseResult.Unsupported -> Unit
        }
        return parsed
    }

    fun connectBridgeManualEndpoint(rawEndpoint: String, sendingMode: Boolean) {
        val clean = rawEndpoint.trim()
        if (clean.isEmpty()) return
        val lctx = AppLanguageHelper.createLocalizedContext(appContext)
        viewModelScope.launch {
            _bridgeIsSyncing.value = true
            _bridgeSyncStatus.value = lctx.getString(R.string.bridge_probing_device)

            val hasScheme = clean.startsWith("http://", ignoreCase = true) ||
                clean.startsWith("https://", ignoreCase = true) ||
                clean.startsWith("ftp://", ignoreCase = true)
            val resolvedUrl = when {
                hasScheme -> clean
                clean.contains(':') -> BridgeHttpClient.normalizeUrl(clean)
                else -> BridgeHttpClient.probeBridgeEndpoint(clean) ?: "http://$clean:${LocalHttpBridgeServer.DEFAULT_PORT}"
            }

            _bridgeRemoteUrl.value = resolvedUrl
            if (sendingMode && queuedFiles.value.isNotEmpty()) {
                val filesToUpload = queuedFiles.value
                val uploaded = BridgeHttpClient.uploadFilesToRemoteHttp(appContext, resolvedUrl, filesToUpload)
                _bridgeIsSyncing.value = false
                _bridgeSyncStatus.value = if (uploaded > 0) {
                    recordBridgeUploadedHistory(filesToUpload, uploaded)
                    lctx.getString(R.string.bridge_upload_success_count, uploaded)
                } else {
                    lctx.getString(R.string.bridge_remote_no_files)
                }
            } else {
                val entries = BridgeHttpClient.probeAndListRemoteFiles(resolvedUrl)
                _bridgeRemoteFiles.value = entries
                _bridgeIsSyncing.value = false
                _bridgeSyncStatus.value = if (entries.isNotEmpty()) {
                    lctx.getString(R.string.bridge_remote_files_found, entries.size)
                } else {
                    lctx.getString(R.string.bridge_remote_no_files)
                }
            }
        }
    }

    fun probeHotspotGateway(sendingMode: Boolean) {
        val lctx = AppLanguageHelper.createLocalizedContext(appContext)
        viewModelScope.launch {
            _bridgeIsSyncing.value = true
            _bridgeSyncStatus.value = lctx.getString(R.string.bridge_probing_device)
            val candidates = BridgeInteroperabilityManager.discoverGatewayCandidates(appContext)
            val discoveredUrl = candidates.firstNotNullOfOrNull { host ->
                BridgeHttpClient.probeBridgeEndpoint(host)
            }
            if (discoveredUrl != null) {
                _bridgeRemoteUrl.value = discoveredUrl
                if (sendingMode && queuedFiles.value.isNotEmpty()) {
                    val filesToUpload = queuedFiles.value
                    val uploaded = BridgeHttpClient.uploadFilesToRemoteHttp(appContext, discoveredUrl, filesToUpload)
                    _bridgeIsSyncing.value = false
                    _bridgeSyncStatus.value = if (uploaded > 0) {
                        recordBridgeUploadedHistory(filesToUpload, uploaded)
                        lctx.getString(R.string.bridge_upload_success_count, uploaded)
                    } else {
                        lctx.getString(R.string.bridge_remote_endpoint_ready, discoveredUrl)
                    }
                } else {
                    val entries = BridgeHttpClient.probeAndListRemoteFiles(discoveredUrl)
                    _bridgeRemoteFiles.value = entries
                    _bridgeIsSyncing.value = false
                    _bridgeSyncStatus.value = if (entries.isNotEmpty()) {
                        lctx.getString(R.string.bridge_remote_files_found, entries.size)
                    } else {
                        lctx.getString(R.string.bridge_remote_endpoint_ready, discoveredUrl)
                    }
                }
            } else {
                _bridgeIsSyncing.value = false
                _bridgeSyncStatus.value = lctx.getString(R.string.bridge_remote_no_files)
            }
        }
    }

    private fun probeRemoteBridgeUrl(url: String) {
        val lctx = AppLanguageHelper.createLocalizedContext(appContext)
        viewModelScope.launch {
            _bridgeIsSyncing.value = true
            _bridgeSyncStatus.value = lctx.getString(R.string.bridge_probing_device)
            val entries = BridgeHttpClient.probeAndListRemoteFiles(url)
            _bridgeRemoteFiles.value = entries
            _bridgeIsSyncing.value = false
            _bridgeSyncStatus.value = if (entries.isNotEmpty()) {
                lctx.getString(R.string.bridge_remote_files_found, entries.size)
            } else {
                lctx.getString(R.string.bridge_remote_endpoint_ready, url)
            }
        }
    }

    fun sendQueuedViaBridgeHttp(explicitUrl: String? = null) {
        val targetUrl = explicitUrl ?: _bridgeRemoteUrl.value ?: return
        val files = queuedFiles.value
        if (files.isEmpty()) return
        val lctx = AppLanguageHelper.createLocalizedContext(appContext)
        viewModelScope.launch {
            _bridgeIsSyncing.value = true
            _bridgeSyncStatus.value = lctx.getString(R.string.transfer_sending)
            val uploaded = BridgeHttpClient.uploadFilesToRemoteHttp(appContext, targetUrl, files)
            _bridgeIsSyncing.value = false
            _bridgeSyncStatus.value = if (uploaded > 0) {
                recordBridgeUploadedHistory(files, uploaded)
                lctx.getString(R.string.bridge_upload_success_count, uploaded)
            } else {
                lctx.getString(R.string.err_send_failed)
            }
        }
    }

    private suspend fun recordBridgeUploadedHistory(files: List<SelectedFileItem>, uploadedCount: Int) {
        val count = uploadedCount.coerceIn(0, files.size)
        if (count <= 0) return
        val records = files.take(count).map { item ->
            TransferHistoryRecord(
                id = item.id,
                fileName = item.name,
                sizeBytes = item.sizeBytes,
                mimeType = item.mimeType,
                category = item.category,
                peerName = activeBridgePeerLabel,
                isIncoming = false,
                savedUriString = item.uri.toString(),
                timestampMillis = System.currentTimeMillis(),
                apkPackageName = item.apkPackageName
            )
        }
        prefsRepo.addHistoryRecords(records)
    }

    fun downloadBridgeRemoteFile(entry: RemoteBridgeFileEntry) {
        val lctx = AppLanguageHelper.createLocalizedContext(appContext)
        viewModelScope.launch {
            _bridgeIsSyncing.value = true
            val cfg = prefsRepo.storageConfig.first()
            val record = BridgeHttpClient.downloadRemoteFile(
                context = appContext,
                entry = entry,
                storageConfig = cfg,
                peerLabel = activeBridgePeerLabel
            )
            if (record != null) {
                prefsRepo.addHistoryRecords(listOf(record))
                _bridgeDownloadedCount.value += 1
                _bridgeSyncStatus.value = lctx.getString(R.string.bridge_download_single_done, entry.name)
            } else {
                _bridgeSyncStatus.value = lctx.getString(R.string.err_create_received_file)
            }
            _bridgeIsSyncing.value = false
        }
    }

    fun downloadAllBridgeRemoteFiles() {
        val entries = _bridgeRemoteFiles.value
        if (entries.isEmpty()) return
        val lctx = AppLanguageHelper.createLocalizedContext(appContext)
        viewModelScope.launch {
            _bridgeIsSyncing.value = true
            val cfg = prefsRepo.storageConfig.first()
            val downloaded = ArrayList<TransferHistoryRecord>()
            for (entry in entries) {
                val rec = BridgeHttpClient.downloadRemoteFile(
                    context = appContext,
                    entry = entry,
                    storageConfig = cfg,
                    peerLabel = activeBridgePeerLabel
                )
                if (rec != null) {
                    downloaded.add(rec)
                }
            }
            if (downloaded.isNotEmpty()) {
                prefsRepo.addHistoryRecords(downloaded)
                _bridgeDownloadedCount.value += downloaded.size
                _bridgeSyncStatus.value = lctx.getString(R.string.bridge_received_count, downloaded.size)
            } else {
                _bridgeSyncStatus.value = lctx.getString(R.string.err_create_received_file)
            }
            _bridgeIsSyncing.value = false
        }
    }

    // --- NFC Functions ---

    fun refreshNfcStatus() {
        _nfcStatus.value = NfcTransferManager.inspectStatus(appContext)
    }

    fun prepareNfcReceiverSession() {
        refreshNfcStatus()
        coordinator.activateReceiverMode()
        SimpleShareNfcHceService.receiverPairJsonBytes =
            QrConnectionHelper.encodePayload(receiverQrPayload.value).toByteArray(Charsets.UTF_8)
        SimpleShareNfcHceService.onIncomingJsonReceived = { rawJson ->
            val payload = runCatching {
                TransferProtocol.json.decodeFromString<NfcExchangePayload>(rawJson)
            }.getOrNull()
            if (payload != null) {
                handleIncomingNfcPayload(payload)
            }
        }
    }

    fun prepareNfcSenderSession() {
        refreshNfcStatus()
        coordinator.lanNsdManager.refreshLocalIp()
        SimpleShareNfcHceService.onIncomingJsonReceived = null
    }

    fun deactivateNfcSession() {
        SimpleShareNfcHceService.onIncomingJsonReceived = null
    }

    fun buildOutgoingNfcPayload(textInput: String): NfcExchangePayload {
        val cleanText = textInput.trim()
        return if (cleanText.isNotEmpty() && queuedFiles.value.isEmpty()) {
            NfcExchangePayload(kind = "TEXT", text = cleanText)
        } else if (cleanText.isNotEmpty() && queuedFiles.value.isNotEmpty()) {
            NfcExchangePayload(
                kind = "PAIR",
                text = cleanText,
                pair = receiverQrPayload.value
            )
        } else {
            NfcExchangePayload(
                kind = "PAIR",
                pair = receiverQrPayload.value
            )
        }
    }

    fun handleNfcExchangeCompleted(remotePair: SimpleShareQrPayload?, sentPayload: NfcExchangePayload) {
        val lctx = AppLanguageHelper.createLocalizedContext(appContext)
        if (remotePair != null && queuedFiles.value.isNotEmpty()) {
            _nfcFeedbackMessage.value = lctx.getString(R.string.nfc_connecting_peer)
            coordinator.setRoleAndActivate(TransferRole.SENDER)
            coordinator.connectByQrCode(QrConnectionHelper.encodePayload(remotePair))
            _shareRadarSignal.value += 1
        } else {
            _nfcFeedbackMessage.value = lctx.getString(R.string.nfc_payload_sent)
            if (sentPayload.kind == "PAIR" && queuedFiles.value.isNotEmpty()) {
                coordinator.activateReceiverMode()
                coordinator.setRoleAndActivate(TransferRole.SENDER)
            }
        }
    }

    fun handleIncomingNfcIntent(intent: Intent?) {
        val payload = NfcTransferManager.extractPayloadFromNdefIntent(intent) ?: return
        handleIncomingNfcPayload(payload)
    }

    fun handleIncomingNfcPayload(payload: NfcExchangePayload) {
        val lctx = AppLanguageHelper.createLocalizedContext(appContext)
        if (payload.text.isNotBlank()) {
            _nfcReceivedText.value = payload.text
            viewModelScope.launch(Dispatchers.IO) {
                val cfg = prefsRepo.storageConfig.first()
                val fileName = "NFC_Note_${System.currentTimeMillis()}.txt"
                val dest = FileStorageHelper.createIncomingDestination(
                    context = appContext,
                    rawFileName = fileName,
                    mimeType = "text/plain",
                    category = FileCategory.DOCUMENT,
                    storageConfig = cfg
                )
                val bytes = payload.text.toByteArray(Charsets.UTF_8)
                runCatching {
                    dest.outputStream.use { out ->
                        out.write(bytes)
                        out.flush()
                    }
                    dest.finalizeFile()
                    prefsRepo.addHistoryRecords(
                        listOf(
                            TransferHistoryRecord(
                                id = UUID.randomUUID().toString(),
                                fileName = fileName,
                                sizeBytes = bytes.size.toLong(),
                                mimeType = "text/plain",
                                category = FileCategory.DOCUMENT,
                                peerName = "NFC",
                                isIncoming = true,
                                savedUriString = dest.uri.toString(),
                                timestampMillis = System.currentTimeMillis()
                            )
                        )
                    )
                }.onFailure { dest.discardFile() }
            }
            _nfcFeedbackMessage.value = lctx.getString(R.string.nfc_received_text_saved)
        }

        val pair = payload.pair
        if (pair != null && payload.kind == "PAIR") {
            _nfcFeedbackMessage.value = lctx.getString(R.string.nfc_connecting_peer)
            coordinator.connectByQrCode(QrConnectionHelper.encodePayload(pair))
            _shareRadarSignal.value += 1
        }
    }

    fun clearNfcFeedback() {
        _nfcFeedbackMessage.value = null
    }

    fun clearNfcReceivedText() {
        _nfcReceivedText.value = null
    }

    fun reportNfcWriteError() {
        val lctx = AppLanguageHelper.createLocalizedContext(appContext)
        _nfcFeedbackMessage.value = lctx.getString(R.string.nfc_write_error)
    }

    // --- Standard Transfer Controls ---

    fun removeQueuedFile(id: String) {
        coordinator.removeQueuedFile(id)
    }

    fun clearQueue() {
        coordinator.clearQueuedFiles()
    }

    fun prepareSendMode() {
        coordinator.setRoleAndActivate(TransferRole.SENDER)
    }

    fun prepareReceiveMode() {
        coordinator.setRoleAndActivate(TransferRole.RECEIVER)
    }

    fun refreshDiscovery() {
        _hasWifiPermission.value = coordinator.hasWifiPermission()
        coordinator.refreshDiscovery()
    }

    fun connectToPeer(peer: DiscoveredPeer) {
        coordinator.connectToPeer(peer)
    }

    fun connectByManualIp(ip: String) {
        coordinator.connectByManualIp(ipAddress = ip)
    }

    fun connectByQrCode(rawQrText: String) {
        when (val parsed = QrConnectionHelper.decodeExternalQr(rawQrText)) {
            is ExternalQrParseResult.SimpleSharePair -> {
                coordinator.connectByQrCode(rawQrText)
            }
            is ExternalQrParseResult.WifiCredentials -> {
                val target = parsed.detectedTarget
                    ?: QrConnectionHelper.detectBridgeTarget(rawQrText, parsed.ssid, parsed.peerName, parsed.url)
                    ?: com.example.model.ExternalBridgeTarget.SHAREME
                _pendingBridgeQrAutoOpen.value = target to rawQrText
            }
            is ExternalQrParseResult.WebUrl -> {
                val target = parsed.detectedTarget
                    ?: QrConnectionHelper.detectBridgeTarget(rawQrText, parsed.url, parsed.peerName)
                    ?: com.example.model.ExternalBridgeTarget.SHAREIT
                _pendingBridgeQrAutoOpen.value = target to rawQrText
            }
            ExternalQrParseResult.Unsupported -> {
                coordinator.connectByQrCode(rawQrText)
            }
        }
    }

    fun consumePendingBridgeQrAutoOpen() {
        _pendingBridgeQrAutoOpen.value = null
    }

    fun sendQueuedNow() {
        coordinator.sendQueuedFiles()
    }

    fun cancelTransfer() {
        coordinator.cancelActiveTransfer()
    }

    fun resetCompleted() {
        coordinator.resetCompletedState()
    }

    fun disconnectPeer() {
        coordinator.disconnect()
    }

    fun updateNickname(name: String) {
        viewModelScope.launch {
            prefsRepo.setDeviceNickname(name)
            if (role.value == TransferRole.RECEIVER) {
                coordinator.activateReceiverMode()
            }
        }
    }

    fun setThemePreference(pref: ThemePreference) {
        viewModelScope.launch {
            prefsRepo.setThemePreference(pref)
        }
    }

    fun setLanguageTag(tag: String) {
        AppLanguageHelper.updateActiveLanguageTag(tag)
        viewModelScope.launch {
            prefsRepo.setLanguageTag(tag)
        }
    }

    fun onFolderPickedFromSystem(treeUri: Uri, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val created = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.takePersistableUriPermission(
                        treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                }
                val pickedName = runCatching {
                    DocumentFile.fromTreeUri(appContext, treeUri)?.name
                }.getOrNull()?.takeIf { it.isNotBlank() }

                prefsRepo.setStorageTreeUri(treeUri.toString())
                if (pickedName != null) {
                    prefsRepo.setStorageFolderName(pickedName)
                }
                val cfg = StorageFolderConfig(
                    treeUriString = treeUri.toString(),
                    folderName = pickedName ?: ""
                )
                FileStorageHelper.ensureCustomSubfolders(appContext, cfg)
            }
            onResult(created)
        }
    }

    fun saveCustomStorage(
        treeUriString: String?,
        folderName: String,
        onResult: (Boolean) -> Unit = {}
    ) {
        viewModelScope.launch {
            val created = withContext(Dispatchers.IO) {
                prefsRepo.setStorageTreeUri(treeUriString)
                prefsRepo.setStorageFolderName(folderName)
                val cfg = StorageFolderConfig(
                    treeUriString = treeUriString,
                    folderName = folderName.trim()
                )
                FileStorageHelper.ensureCustomSubfolders(appContext, cfg)
            }
            onResult(created)
        }
    }

    fun resetCustomStorage() {
        viewModelScope.launch {
            prefsRepo.setStorageTreeUri(null)
            prefsRepo.setStorageFolderName(AppPreferencesRepository.DEFAULT_STORAGE_FOLDER)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            prefsRepo.clearHistory()
        }
    }

    fun updateProfilePhoto(uri: Uri) {
        viewModelScope.launch {
            val savedPath = withContext(Dispatchers.IO) {
                FileStorageHelper.saveInternalImageCopy(
                    context = appContext,
                    sourceUri = uri,
                    prefix = "profile_avatar",
                    maxDimensionPx = 900,
                    previousPath = profilePhotoPath.value
                )
            }
            if (savedPath != null) {
                prefsRepo.setProfilePhotoPath(savedPath)
            }
        }
    }

    fun removeProfilePhoto() {
        viewModelScope.launch {
            val oldPath = profilePhotoPath.value
            withContext(Dispatchers.IO) {
                FileStorageHelper.deleteInternalImageFile(oldPath)
            }
            prefsRepo.setProfilePhotoPath(null)
        }
    }

    fun setAllowProfileDownload(allowed: Boolean) {
        viewModelScope.launch {
            prefsRepo.setAllowProfileDownload(allowed)
        }
    }

    fun downloadProfilePhoto(displayName: String, localPath: String?, imageBytes: ByteArray?) {
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) {
                FileStorageHelper.exportProfileImageToDownloads(
                    context = appContext,
                    displayName = displayName,
                    localFilePath = localPath,
                    imageBytes = imageBytes,
                    storageConfig = storageConfig.value
                )
            }
            val lctx = AppLanguageHelper.createLocalizedContext(appContext)
            val msg = if (uri != null) {
                lctx.getString(R.string.profile_saved_toast)
            } else {
                lctx.getString(R.string.profile_save_failed_toast)
            }
            Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show()
        }
    }

    fun updateBackgroundPhoto(uri: Uri) {
        viewModelScope.launch {
            val savedPath = withContext(Dispatchers.IO) {
                FileStorageHelper.saveInternalImageCopy(
                    context = appContext,
                    sourceUri = uri,
                    prefix = "home_bg",
                    maxDimensionPx = 2000,
                    previousPath = backgroundPhotoPath.value
                )
            }
            if (savedPath != null) {
                prefsRepo.setBackgroundPhotoPath(savedPath)
            }
        }
    }

    fun clearBackgroundPhoto() {
        viewModelScope.launch {
            val oldPath = backgroundPhotoPath.value
            withContext(Dispatchers.IO) {
                FileStorageHelper.deleteInternalImageFile(oldPath)
            }
            prefsRepo.setBackgroundPhotoPath(null)
        }
    }

    fun updateButtonAppearance(config: ButtonAppearanceConfig) {
        viewModelScope.launch {
            prefsRepo.setButtonAppearance(config)
        }
    }

    fun resetButtonAppearance() {
        viewModelScope.launch {
            prefsRepo.setButtonAppearance(ButtonAppearanceConfig())
        }
    }

    fun openHistoryFile(record: TransferHistoryRecord): Boolean {
        return FileStorageHelper.openReceivedFile(
            context = appContext,
            uriString = record.savedUriString,
            mimeType = record.mimeType,
            apkPackageName = record.apkPackageName
        )
    }

    fun shareHistoryFile(record: TransferHistoryRecord): Boolean {
        return FileStorageHelper.shareFile(appContext, record.savedUriString, record.mimeType)
    }

    override fun onCleared() {
        super.onCleared()
        SimpleShareNfcHceService.onIncomingJsonReceived = null
        httpBridgeServer.stop()
        coordinator.release()
    }
}
