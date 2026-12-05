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
import com.example.model.DiscoveredPeer
import com.example.model.PeerChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class WifiDirectManager(private val context: Context) {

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
        if (manager == null) return
        if (channel == null) {
            channel = manager.initialize(context, Looper.getMainLooper(), null)
        }
        if (!isReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
            }
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            isReceiverRegistered = true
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
                    WifiP2pManager.P2P_UNSUPPORTED -> "این دستگاه از وای‌فای دایرکت پشتیبانی نمی‌کند (از شبکه محلی استفاده کنید)"
                    WifiP2pManager.BUSY -> "سیستم وای‌فای دایرکت موقتاً مشغول است"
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
    fun createReceiverGroup() {
        if (!hasRequiredPermission() || manager == null || channel == null) return
        _errorMessage.value = null
        manager.requestGroupInfo(channel) { existingGroup ->
            if (existingGroup == null) {
                manager.createGroup(channel, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        requestConnectionInfo()
                    }

                    override fun onFailure(reason: Int) {
                        // Fallback: still keep discovery / LAN NSD active
                    }
                })
            } else {
                requestConnectionInfo()
            }
        }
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
                _errorMessage.value = "برقراری اتصال وای‌فای دایرکت ناموفق بود (کد $reason)"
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
    fun disconnect() {
        val mgr = manager ?: return
        val ch = channel ?: return
        runCatching {
            mgr.cancelConnect(ch, null)
            mgr.removeGroup(ch, null)
        }
        _connectionInfo.value = null
    }

    @SuppressLint("MissingPermission")
    private fun requestPeers() {
        if (!hasRequiredPermission() || manager == null || channel == null) return
        manager.requestPeers(channel) { peerList ->
            val mapped = peerList.deviceList.map { device ->
                DiscoveredPeer(
                    id = "p2p_${device.deviceAddress}",
                    name = device.deviceName.ifBlank { "گوشی نزدیک" },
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
        }
    }

    private fun deviceStatusLabel(status: Int): String = when (status) {
        WifiP2pDevice.AVAILABLE -> "آماده اتصال"
        WifiP2pDevice.INVITED -> "در حال دعوت"
        WifiP2pDevice.CONNECTED -> "متصل"
        WifiP2pDevice.FAILED -> "ناموفق"
        else -> "در دسترس"
    }

    fun release() {
        stopDiscovery()
        if (isReceiverRegistered) {
            runCatching { context.unregisterReceiver(receiver) }
            isReceiverRegistered = false
        }
    }
}
