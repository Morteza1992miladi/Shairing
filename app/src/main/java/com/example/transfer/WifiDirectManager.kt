package com.example.transfer

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.MacAddress
import android.net.NetworkInfo
import android.net.wifi.WifiManager
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.AppLanguageHelper
import com.example.model.DiscoveredPeer
import com.example.model.PeerChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class WifiDirectManager(private val context: Context) {

    private fun lctx(): Context = AppLanguageHelper.createLocalizedContext(context)

    private val manager: WifiP2pManager? =
        context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private val wifiManager: WifiManager? =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private var channel: WifiP2pManager.Channel? = null
    private var isReceiverRegistered = false

    private val _isP2pEnabled = MutableStateFlow(true)
    val isP2pEnabled: StateFlow<Boolean> = _isP2pEnabled.asStateFlow()

    private val _is5GhzSupported = MutableStateFlow(check5GhzSupport())
    val is5GhzSupported: StateFlow<Boolean> = _is5GhzSupported.asStateFlow()

    private val _peers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
    val peers: StateFlow<List<DiscoveredPeer>> = _peers.asStateFlow()

    private val _connectionInfo = MutableStateFlow<WifiP2pInfo?>(null)
    val connectionInfo: StateFlow<WifiP2pInfo?> = _connectionInfo.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _p2pGroupNetworkName = MutableStateFlow<String?>(null)
    val p2pGroupNetworkName: StateFlow<String?> = _p2pGroupNetworkName.asStateFlow()

    private val _p2pGroupPassphrase = MutableStateFlow<String?>(null)
    val p2pGroupPassphrase: StateFlow<String?> = _p2pGroupPassphrase.asStateFlow()

    private val _p2pGroupOwnerIp = MutableStateFlow<String?>(null)
    val p2pGroupOwnerIp: StateFlow<String?> = _p2pGroupOwnerIp.asStateFlow()

    private val _thisDeviceAddress = MutableStateFlow<String?>(null)
    val thisDeviceAddress: StateFlow<String?> = _thisDeviceAddress.asStateFlow()

    private fun check5GhzSupport(): Boolean {
        return runCatching { wifiManager?.is5GHzBandSupported == true }.getOrDefault(false)
    }

    private val receiver = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                    _isP2pEnabled.value = (state == WifiP2pManager.WIFI_P2P_STATE_ENABLED)
                    _is5GhzSupported.value = check5GhzSupport()
                }

                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                    requestPeers()
                }

                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    val networkInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO, NetworkInfo::class.java)
                    } else {
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO)
                    }
                    if (networkInfo?.isConnected == true) {
                        requestConnectionInfo()
                    } else {
                        _connectionInfo.value = null
                        _p2pGroupOwnerIp.value = null
                    }
                }

                WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION -> {
                    val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE, WifiP2pDevice::class.java)
                    } else {
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE)
                    }
                    val addr = device?.deviceAddress?.takeIf { it.isNotBlank() && it != "02:00:00:00:00:00" }
                    if (addr != null) {
                        _thisDeviceAddress.value = addr
                    }
                }
            }
        }
    }

    fun hasRequiredPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.NEARBY_WIFI_DEVICES
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun initialize() {
        val mgr = manager ?: return
        if (channel == null) {
            channel = runCatching {
                mgr.initialize(context, Looper.getMainLooper(), null)
            }.getOrNull()
        }
        if (!isReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
            }
            runCatching {
                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                isReceiverRegistered = true
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery() {
        if (!hasRequiredPermission() || manager == null || channel == null) return
        _errorMessage.value = null
        manager.discoverPeers(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                requestPeers()
            }

            override fun onFailure(reason: Int) {
                _errorMessage.value = when (reason) {
                    WifiP2pManager.P2P_UNSUPPORTED -> lctx().getString(R.string.err_p2p_unsupported)
                    WifiP2pManager.BUSY -> lctx().getString(R.string.err_p2p_busy)
                    else -> null
                }
            }
        })
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        val mgr = manager ?: return
        val ch = channel ?: return
        runCatching {
            mgr.stopPeerDiscovery(ch, null)
        }
    }

    @SuppressLint("MissingPermission")
    fun createReceiverGroup(retryAttempt: Int = 0) {
        val mgr = manager ?: return
        val ch = channel ?: return
        if (!hasRequiredPermission()) return
        _errorMessage.value = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                mgr.requestDeviceInfo(ch) { device ->
                    val addr = device?.deviceAddress?.takeIf { it.isNotBlank() && it != "02:00:00:00:00:00" }
                    if (addr != null) {
                        _thisDeviceAddress.value = addr
                    }
                }
            }
        }
        mgr.requestGroupInfo(ch) { existingGroup ->
            if (existingGroup == null) {
                mgr.createGroup(ch, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        requestGroupAndConnectionInfo()
                    }

                    override fun onFailure(reason: Int) {
                        if (reason == WifiP2pManager.BUSY && retryAttempt == 0) {
                            stopDiscovery()
                            android.os.Handler(Looper.getMainLooper()).postDelayed({
                                createReceiverGroup(retryAttempt = 1)
                            }, 600L)
                        }
                    }
                })
            } else {
                _p2pGroupNetworkName.value = existingGroup.networkName
                _p2pGroupPassphrase.value = existingGroup.passphrase
                requestConnectionInfo()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestGroupAndConnectionInfo() {
        if (!hasRequiredPermission() || manager == null || channel == null) return
        manager.requestGroupInfo(channel) { group ->
            _p2pGroupNetworkName.value = group?.networkName
            _p2pGroupPassphrase.value = group?.passphrase
        }
        requestConnectionInfo()
    }

    @SuppressLint("MissingPermission")
    fun connectToPeer(deviceAddress: String, onInitiated: (Boolean) -> Unit = {}) {
        if (!hasRequiredPermission() || manager == null || channel == null) {
            onInitiated(false)
            return
        }

        val preferred5GhzConfig = buildPreferredConfig(deviceAddress, prefer5Ghz = true)
        if (preferred5GhzConfig != null) {
            manager.connect(channel, preferred5GhzConfig, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    onInitiated(true)
                }

                override fun onFailure(reason: Int) {
                    // Fallback to standard auto-band config if 5GHz negotiation is rejected
                    connectWithStandardConfig(deviceAddress, onInitiated)
                }
            })
        } else {
            connectWithStandardConfig(deviceAddress, onInitiated)
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectWithStandardConfig(deviceAddress: String, onInitiated: (Boolean) -> Unit) {
        val mgr = manager ?: run { onInitiated(false); return }
        val ch = channel ?: run { onInitiated(false); return }
        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
            wps.setup = WpsInfo.PBC
        }
        mgr.connect(ch, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                onInitiated(true)
            }

            override fun onFailure(reason: Int) {
                _errorMessage.value = lctx().getString(R.string.err_p2p_connect_failed, reason)
                onInitiated(false)
            }
        })
    }

    private fun buildPreferredConfig(deviceAddress: String, prefer5Ghz: Boolean): WifiP2pConfig? {
        if (!prefer5Ghz || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !_is5GhzSupported.value) {
            return null
        }
        return runCatching {
            WifiP2pConfig.Builder()
                .setDeviceAddress(MacAddress.fromString(deviceAddress))
                .setGroupOperatingBand(WifiP2pConfig.GROUP_OWNER_BAND_5GHZ)
                .build()
        }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    fun connectByQrCredentials(
        ssid: String?,
        passphrase: String?,
        fallbackMac: String?,
        onInitiated: (Boolean) -> Unit = {}
    ) {
        if (!hasRequiredPermission() || manager == null || channel == null) {
            onInitiated(false)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !ssid.isNullOrBlank() && !passphrase.isNullOrBlank()) {
            val directConfig = runCatching {
                WifiP2pConfig.Builder()
                    .setNetworkName(ssid)
                    .setPassphrase(passphrase)
                    .build()
            }.getOrNull()

            if (directConfig != null) {
                manager.connect(channel, directConfig, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        onInitiated(true)
                    }

                    override fun onFailure(reason: Int) {
                        val validMac = fallbackMac?.takeIf { it.isNotBlank() && it != "02:00:00:00:00:00" }
                        if (validMac != null) {
                            connectToPeer(validMac, onInitiated)
                        } else {
                            _errorMessage.value = lctx().getString(R.string.err_p2p_direct_connect_failed, reason)
                            onInitiated(false)
                        }
                    }
                })
                return
            }
        }

        val validMac = fallbackMac?.takeIf { it.isNotBlank() && it != "02:00:00:00:00:00" }
        if (validMac != null) {
            connectToPeer(validMac, onInitiated)
        } else {
            onInitiated(false)
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        val mgr = manager ?: return
        val ch = channel ?: return
        runCatching {
            mgr.cancelConnect(ch, null)
            mgr.removeGroup(ch, null)
        }
        _connectionInfo.value = null
        _p2pGroupNetworkName.value = null
        _p2pGroupPassphrase.value = null
        _p2pGroupOwnerIp.value = null
    }

    @SuppressLint("MissingPermission")
    fun clearIdleGroup() {
        if (_connectionInfo.value?.groupFormed == true) return
        val mgr = manager ?: return
        val ch = channel ?: return
        runCatching { mgr.removeGroup(ch, null) }
        _p2pGroupNetworkName.value = null
        _p2pGroupPassphrase.value = null
        _p2pGroupOwnerIp.value = null
    }

    @SuppressLint("MissingPermission")
    private fun requestPeers() {
        if (!hasRequiredPermission() || manager == null || channel == null) return
        manager.requestPeers(channel) { peerList ->
            val mapped = peerList.deviceList.map { device ->
                DiscoveredPeer(
                    id = "p2p_${device.deviceAddress}",
                    name = device.deviceName.ifBlank { lctx().getString(R.string.default_nearby_phone) },
                    address = device.deviceAddress,
                    port = TransferProtocol.PORT_WIFI_DIRECT,
                    channel = PeerChannel.WIFI_DIRECT,
                    statusLabel = deviceStatusLabel(device.status)
                )
            }
            _peers.value = mapped
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestConnectionInfo() {
        if (!hasRequiredPermission() || manager == null || channel == null) return
        manager.requestConnectionInfo(channel) { info ->
            _connectionInfo.value = info
            _p2pGroupOwnerIp.value = info?.groupOwnerAddress?.hostAddress
        }
    }

    private fun deviceStatusLabel(status: Int): String {
        val resId = when (status) {
            WifiP2pDevice.AVAILABLE -> R.string.peer_status_available
            WifiP2pDevice.INVITED -> R.string.peer_status_invited
            WifiP2pDevice.CONNECTED -> R.string.peer_status_connected
            WifiP2pDevice.FAILED -> R.string.peer_status_failed
            else -> R.string.peer_status_ready
        }
        return lctx().getString(resId)
    }

    fun release() {
        stopDiscovery()
        if (isReceiverRegistered) {
            runCatching { context.unregisterReceiver(receiver) }
            isReceiverRegistered = false
        }
    }
}
