package com.example.transfer

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.example.R
import com.example.data.AppLanguageHelper
import com.example.model.DiscoveredPeer
import com.example.model.PeerChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.NetworkInterface

class LanNsdManager(private val context: Context) {

    companion object {
        private const val SERVICE_TYPE = "_simpleshare._tcp."
    }

    private val nsdManager: NsdManager? =
        context.getSystemService(Context.NSD_SERVICE) as? NsdManager

    private val _lanPeers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
    val lanPeers: StateFlow<List<DiscoveredPeer>> = _lanPeers.asStateFlow()

    private val _localIpAddress = MutableStateFlow<String?>(null)
    val localIpAddress: StateFlow<String?> = _localIpAddress.asStateFlow()

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var registeredServiceName: String? = null

    fun refreshLocalIp() {
        _localIpAddress.value = findLocalIpv4Address()
    }

    fun startAdvertising(deviceName: String, port: Int = TransferProtocol.PORT_LAN) {
        stopAdvertising()
        refreshLocalIp()
        val manager = nsdManager ?: return

        val serviceInfo = NsdServiceInfo().apply {
            serviceName = "SimpleShare_$deviceName"
            serviceType = SERVICE_TYPE
            setPort(port)
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                registeredServiceName = info.serviceName
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(arg0: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        registrationListener = listener
        runCatching {
            manager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    fun stopAdvertising() {
        val manager = nsdManager ?: return
        registrationListener?.let { listener ->
            runCatching { manager.unregisterService(listener) }
        }
        registrationListener = null
        registeredServiceName = null
    }

    fun startDiscovery() {
        stopDiscovery()
        refreshLocalIp()
        val manager = nsdManager ?: return

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}

            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType != SERVICE_TYPE) return
                if (service.serviceName == registeredServiceName) return
                resolvePeerService(service)
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                val cleanName = service.serviceName.removePrefix("SimpleShare_")
                _lanPeers.value = _lanPeers.value.filterNot { it.name == cleanName }
            }

            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        discoveryListener = listener
        runCatching {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    @Suppress("DEPRECATION")
    private fun resolvePeerService(service: NsdServiceInfo) {
        val manager = nsdManager ?: return
        val resolveListener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}

            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                val hostAddress = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    serviceInfo.hostAddresses.firstOrNull { it is Inet4Address }?.hostAddress
                        ?: serviceInfo.hostAddresses.firstOrNull()?.hostAddress
                } else {
                    serviceInfo.host?.hostAddress
                } ?: return

                if (hostAddress == _localIpAddress.value) return

                val fallbackName = AppLanguageHelper.createLocalizedContext(context)
                    .getString(R.string.default_lan_phone)
                val displayName = serviceInfo.serviceName.removePrefix("SimpleShare_").ifBlank { fallbackName }
                val peer = DiscoveredPeer(
                    id = "lan_$hostAddress:${serviceInfo.port}",
                    name = displayName,
                    address = hostAddress,
                    port = serviceInfo.port,
                    channel = PeerChannel.LOCAL_NETWORK,
                    statusLabel = hostAddress
                )
                val current = _lanPeers.value.filterNot { it.address == hostAddress }
                _lanPeers.value = current + peer
            }
        }
        runCatching {
            manager.resolveService(service, resolveListener)
        }
    }

    fun stopDiscovery() {
        val manager = nsdManager ?: return
        discoveryListener?.let { listener ->
            runCatching { manager.stopServiceDiscovery(listener) }
        }
        discoveryListener = null
        _lanPeers.value = emptyList()
    }

    private fun findLocalIpv4Address(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            var p2pFallback: String? = null
            var otherFallback: String? = null
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val name = intf.name.lowercase()
                if (name.startsWith("rmnet") ||
                    name.startsWith("ccmni") ||
                    name.startsWith("pdp") ||
                    name.startsWith("clat") ||
                    name.startsWith("tun") ||
                    name.startsWith("ppp") ||
                    name.startsWith("dummy") ||
                    name.startsWith("v4-") ||
                    name.startsWith("sit")
                ) {
                    continue
                }
                val addrs = intf.inetAddresses
                for (addr in addrs) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        when {
                            name.startsWith("wlan") || name.startsWith("swlan") ||
                                name.startsWith("ap") || name.startsWith("eth") -> return ip
                            name.startsWith("p2p") -> if (p2pFallback == null) p2pFallback = ip
                            else -> if (otherFallback == null && addr.isSiteLocalAddress) otherFallback = ip
                        }
                    }
                }
            }
            p2pFallback ?: otherFallback
        }.getOrNull()
    }
}
