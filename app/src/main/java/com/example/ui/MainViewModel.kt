package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.AppLanguageHelper
import com.example.data.AppPreferencesRepository
import com.example.data.FileStorageHelper
import com.example.data.StorageFolderConfig
import com.example.model.ConnectionPhase
import com.example.model.DiscoveredPeer
import com.example.model.SelectedFileItem
import com.example.model.SimpleShareQrPayload
import com.example.model.TransferHistoryRecord
import com.example.model.TransferProgressState
import com.example.model.TransferRole
import com.example.transfer.TransferCoordinator
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val prefsRepo = AppPreferencesRepository(appContext)
    private val coordinator = TransferCoordinator(appContext, prefsRepo)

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

    val role: StateFlow<TransferRole> = coordinator.role
    val phase: StateFlow<ConnectionPhase> = coordinator.phase
    val connectedPeerName: StateFlow<String?> = coordinator.connectedPeerName
    val transferProgress: StateFlow<TransferProgressState> = coordinator.progress
    val discoveredPeers: StateFlow<List<DiscoveredPeer>> = coordinator.discoveredPeers
    val statusError: StateFlow<String?> = coordinator.statusError
    val localIpAddress: StateFlow<String?> = coordinator.lanNsdManager.localIpAddress
    val isWifiP2pEnabled: StateFlow<Boolean> = coordinator.wifiDirectManager.isP2pEnabled
    val is5GhzSupported: StateFlow<Boolean> = coordinator.wifiDirectManager.is5GhzSupported
    val activeLanesCount: StateFlow<Int> = coordinator.activeLanesCount
    val receiverQrPayload: StateFlow<SimpleShareQrPayload> = coordinator.receiverQrPayload

    val queuedFiles: StateFlow<List<SelectedFileItem>> = coordinator.queuedFiles

    private val _shareRadarSignal = MutableStateFlow(0)
    val shareRadarSignal: StateFlow<Int> = _shareRadarSignal.asStateFlow()

    private val _hasWifiPermission = MutableStateFlow(coordinator.hasWifiPermission())
    val hasWifiPermission: StateFlow<Boolean> = _hasWifiPermission.asStateFlow()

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
        coordinator.release()
    }
}
