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
import com.example.transfer.BridgeInteroperabilityManager
import com.example.transfer.BridgeRadioState
import com.example.transfer.LocalHttpBridgeServer
import com.example.transfer.NfcHardwareStatus
import com.example.transfer.NfcTransferManager
import com.example.transfer.QrConnectionHelper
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

    private val _nfcStatus = MutableStateFlow(NfcTransferManager.inspectStatus(appContext))
    val nfcStatus: StateFlow<NfcHardwareStatus> = _nfcStatus.asStateFlow()

    private val _nfcReceivedText = MutableStateFlow<String?>(null)
    val nfcReceivedText: StateFlow<String?> = _nfcReceivedText.asStateFlow()

    private val _nfcFeedbackMessage = MutableStateFlow<String?>(null)
    val nfcFeedbackMessage: StateFlow<String?> = _nfcFeedbackMessage.asStateFlow()

    private val _shareRadarSignal = MutableStateFlow(0)
    val shareRadarSignal: StateFlow<Int> = _shareRadarSignal.asStateFlow()

    private val _hasWifiPermission = MutableStateFlow(coordinator.hasWifiPermission())
    val hasWifiPermission: StateFlow<Boolean> = _hasWifiPermission.asStateFlow()

    init {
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

    // --- SHAREit / ShareMe Isolated Bridge Functions ---

    fun refreshBridgeRadioState() {
        _bridgeRadioState.value = BridgeInteroperabilityManager.inspectRadioState(appContext)
    }

    fun startBridgeSession(sendingMode: Boolean, peerLabel: String) {
        refreshBridgeRadioState()
        coordinator.lanNsdManager.refreshLocalIp()
        httpBridgeServer.start(
            sendingMode = sendingMode,
            files = queuedFiles.value,
            label = peerLabel
        )
    }

    fun stopBridgeSession() {
        httpBridgeServer.stop()
    }

    fun handleBridgeQrScanned(rawText: String): ExternalQrParseResult {
        val parsed = QrConnectionHelper.decodeExternalQr(rawText)
        if (parsed is ExternalQrParseResult.SimpleSharePair) {
            coordinator.connectByQrCode(QrConnectionHelper.encodePayload(parsed.payload))
            _shareRadarSignal.value += 1
        }
        return parsed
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
        coordinator.connectByQrCode(rawQrText)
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
