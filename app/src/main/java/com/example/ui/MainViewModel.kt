package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppPreferencesRepository
import com.example.data.FileStorageHelper
import com.example.model.ConnectionPhase
import com.example.model.DiscoveredPeer
import com.example.model.SelectedFileItem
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
        .stateIn(viewModelScope, SharingStarted.Eagerly, "گوشی اندرویدی")

    val themePreference: StateFlow<ThemePreference> = prefsRepo.themePreference
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemePreference.DARK)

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

    private val _queuedFiles = MutableStateFlow<List<SelectedFileItem>>(emptyList())
    val queuedFiles: StateFlow<List<SelectedFileItem>> = _queuedFiles.asStateFlow()

    private val _shareRadarSignal = MutableStateFlow(0)
    val shareRadarSignal: StateFlow<Int> = _shareRadarSignal.asStateFlow()

    private val _hasWifiPermission = MutableStateFlow(coordinator.hasWifiPermission())
    val hasWifiPermission: StateFlow<Boolean> = _hasWifiPermission.asStateFlow()

    init {
        viewModelScope.launch {
            coordinator.phase.collect { currentPhase ->
                if (currentPhase == ConnectionPhase.COMPLETED && coordinator.progress.value.isSending) {
                    _queuedFiles.value = emptyList()
                }
            }
        }
    }

    fun refreshPermissionState() {
        _hasWifiPermission.value = coordinator.hasWifiPermission()
        if (_hasWifiPermission.value) {
            coordinator.refreshDiscovery()
        }
    }

    fun addPickedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val resolved = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    FileStorageHelper.resolveSelectedFile(appContext, uri)
                }
            }
            if (resolved.isNotEmpty()) {
                val existingUris = _queuedFiles.value.map { it.uri }.toSet()
                val uniqueNew = resolved.filterNot { it.uri in existingUris }
                _queuedFiles.value = _queuedFiles.value + uniqueNew
            }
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
                val existingUris = _queuedFiles.value.map { it.uri }.toSet()
                val uniqueNew = resolved.filterNot { it.uri in existingUris }
                val updatedQueue = _queuedFiles.value + uniqueNew
                _queuedFiles.value = updatedQueue
                _shareRadarSignal.value += 1
                coordinator.setRoleAndActivate(TransferRole.SENDER, updatedQueue)
            }
        }
    }

    fun removeQueuedFile(id: String) {
        _queuedFiles.value = _queuedFiles.value.filterNot { it.id == id }
    }

    fun clearQueue() {
        _queuedFiles.value = emptyList()
    }

    fun prepareSendMode() {
        coordinator.setRoleAndActivate(TransferRole.SENDER, _queuedFiles.value)
    }

    fun prepareReceiveMode() {
        coordinator.setRoleAndActivate(TransferRole.RECEIVER)
    }

    fun refreshDiscovery() {
        _hasWifiPermission.value = coordinator.hasWifiPermission()
        coordinator.refreshDiscovery()
    }

    fun connectToPeer(peer: DiscoveredPeer) {
        coordinator.connectToPeer(peer, _queuedFiles.value)
    }

    fun connectByManualIp(ip: String) {
        coordinator.connectByManualIp(ipAddress = ip, queuedFiles = _queuedFiles.value)
    }

    fun sendQueuedNow() {
        coordinator.sendQueuedFiles(_queuedFiles.value)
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

    fun clearHistory() {
        viewModelScope.launch {
            prefsRepo.clearHistory()
        }
    }

    fun openHistoryFile(record: TransferHistoryRecord): Boolean {
        return FileStorageHelper.openReceivedFile(appContext, record.savedUriString, record.mimeType)
    }

    fun shareHistoryFile(record: TransferHistoryRecord): Boolean {
        return FileStorageHelper.shareFile(appContext, record.savedUriString, record.mimeType)
    }

    override fun onCleared() {
        super.onCleared()
        coordinator.release()
    }
}
