package com.example.transfer

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.model.ExternalBridgeTarget
import com.example.model.SelectedFileItem
import java.io.File

data class BridgeRadioState(
    val isWifiEnabled: Boolean = false,
    val isBluetoothEnabled: Boolean = false,
    val isLocationEnabled: Boolean = false,
    val hasBluetoothPermission: Boolean = false,
    val hasLocationPermission: Boolean = false,
    val shareItInstalled: Boolean = false,
    val shareMeInstalled: Boolean = false
) {
    val allRadiosReady: Boolean
        get() = isWifiEnabled && isBluetoothEnabled && isLocationEnabled
}

object BridgeInteroperabilityManager {

    fun requiredBridgePermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        } else {
            arrayOf(
                Manifest.permission.BLUETOOTH,
                Manifest.permission.BLUETOOTH_ADMIN,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        }
    }

    fun inspectRadioState(context: Context): BridgeRadioState {
        val wifiMgr = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val btMgr = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val locMgr = context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

        val wifiOn = runCatching { wifiMgr?.isWifiEnabled == true }.getOrDefault(false)
        val btOn = runCatching { btMgr?.adapter?.isEnabled == true }.getOrDefault(false)
        val locOn = runCatching {
            if (locMgr == null) false
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) locMgr.isLocationEnabled
            else locMgr.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                locMgr.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)

        val hasBtPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val hasLocPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        return BridgeRadioState(
            isWifiEnabled = wifiOn,
            isBluetoothEnabled = btOn,
            isLocationEnabled = locOn,
            hasBluetoothPermission = hasBtPerm,
            hasLocationPermission = hasLocPerm,
            shareItInstalled = isPackageInstalled(context, ExternalBridgeTarget.SHAREIT.packageName),
            shareMeInstalled = isPackageInstalled(context, ExternalBridgeTarget.SHAREME.packageName)
        )
    }

    fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            true
        }.getOrDefault(false)
    }

    fun buildEnableBluetoothIntent(): Intent {
        return Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
    }

    fun openWifiPanel(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_WIFI)
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
        }.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        runCatching { context.startActivity(intent) }
    }

    fun openLocationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun openWebUrl(context: Context, url: String): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun copyToClipboard(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun openExternalBridgeApp(context: Context, target: ExternalBridgeTarget): Boolean {
        return runCatching {
            val launch = context.packageManager.getLaunchIntentForPackage(target.packageName)
                ?: return false
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
            true
        }.getOrDefault(false)
    }

    fun sendFilesToExternalApp(
        context: Context,
        target: ExternalBridgeTarget,
        files: List<SelectedFileItem>
    ): Boolean {
        val uris = toShareableUris(context, files)
        if (uris.isEmpty()) return false
        return runCatching {
            val intent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = files.first().mimeType.ifBlank { "*/*" }
                    putExtra(Intent.EXTRA_STREAM, uris.first())
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                }
            }
            attachClipData(context, intent, uris)
            intent.setPackage(target.packageName)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun sendFilesViaBluetooth(
        context: Context,
        files: List<SelectedFileItem>,
        chooserTitle: String
    ): Boolean {
        val uris = toShareableUris(context, files)
        if (uris.isEmpty()) return false
        val btIntent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = files.first().mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, uris.first())
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }
        }.apply {
            attachClipData(context, this, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        // Prefer Android system Bluetooth OPP directly when resolvable, else fall back to chooser
        val directBt = Intent(btIntent).apply {
            setPackage("com.android.bluetooth")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(directBt) }.isSuccess) {
            return true
        }
        return runCatching {
            val chooser = Intent.createChooser(btIntent, chooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    private fun attachClipData(context: Context, intent: Intent, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val clip = ClipData.newUri(context.contentResolver, "files", uris.first())
        for (i in 1 until uris.size) {
            clip.addItem(ClipData.Item(uris[i]))
        }
        intent.clipData = clip
    }

    private fun toShareableUris(context: Context, files: List<SelectedFileItem>): List<Uri> {
        return files.mapNotNull { item ->
            runCatching {
                val uri = item.uri
                if (uri.scheme.equals("file", ignoreCase = true)) {
                    val src = uri.path?.let { File(it) } ?: return@runCatching null
                    val shareDir = File(context.cacheDir, "shared_apks").apply { if (!exists()) mkdirs() }
                    val safeName = item.name
                        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                        .trim()
                        .ifBlank { src.name }
                    val cachedCopy = File(shareDir, safeName)
                    if (!cachedCopy.exists() || cachedCopy.length() != src.length()) {
                        src.inputStream().use { input ->
                            cachedCopy.outputStream().use { out -> input.copyTo(out) }
                        }
                    }
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cachedCopy)
                } else {
                    uri
                }
            }.getOrNull()
        }
    }

    private var activeWifiCallback: android.net.ConnectivityManager.NetworkCallback? = null

    fun connectToHotspotWifi(
        context: Context,
        ssid: String,
        password: String,
        onResult: (connected: Boolean, boundGatewayIp: String?) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (password.isNotBlank()) copyToClipboard(context, "Wi-Fi", password)
            openWifiPanel(context)
            onResult(false, null)
            return
        }

        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        if (cm == null) {
            onResult(false, null)
            return
        }
        releaseWifiNetworkRequest(context)

        val specBuilder = android.net.wifi.WifiNetworkSpecifier.Builder().setSsid(ssid)
        if (password.isNotBlank()) {
            specBuilder.setWpa2Passphrase(password)
        }
        val request = android.net.NetworkRequest.Builder()
            .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specBuilder.build())
            .build()

        val handled = java.util.concurrent.atomic.AtomicBoolean(false)
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                runCatching { cm.bindProcessToNetwork(network) }
                if (handled.compareAndSet(false, true)) {
                    val gw = discoverGatewayCandidates(context).firstOrNull()
                    onResult(true, gw)
                }
            }

            override fun onUnavailable() {
                activeWifiCallback = null
                if (handled.compareAndSet(false, true)) {
                    onResult(false, null)
                }
            }

            override fun onLost(network: android.net.Network) {
                runCatching { cm.bindProcessToNetwork(null) }
            }
        }
        activeWifiCallback = callback
        runCatching {
            cm.requestNetwork(request, callback, 20_000)
        }.onFailure {
            activeWifiCallback = null
            if (handled.compareAndSet(false, true)) {
                onResult(false, null)
            }
        }
    }

    fun releaseWifiNetworkRequest(context: Context) {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
            ?: return
        activeWifiCallback?.let { cb ->
            runCatching { cm.unregisterNetworkCallback(cb) }
            activeWifiCallback = null
        }
        runCatching { cm.bindProcessToNetwork(null) }
    }

    @Suppress("DEPRECATION")
    fun discoverGatewayCandidates(context: Context): List<String> {
        val list = mutableListOf<String>()
        val wifiMgr = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val dhcpGw = wifiMgr?.dhcpInfo?.gateway ?: 0
        if (dhcpGw != 0) {
            val gwIp = String.format(
                java.util.Locale.US,
                "%d.%d.%d.%d",
                dhcpGw and 0xff,
                (dhcpGw shr 8) and 0xff,
                (dhcpGw shr 16) and 0xff,
                (dhcpGw shr 24) and 0xff
            )
            if (gwIp != "0.0.0.0") list.add(gwIp)
        }
        // Standard Android Hotspot & Wi-Fi Direct Group Owner gateway IPs for SHAREit/ShareMe
        list.addAll(listOf("192.168.43.1", "192.168.49.1"))
        return list.distinct()
    }

    fun inspectBondedBluetoothNames(context: Context): List<String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            return emptyList()
        }
        val btMgr = context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return runCatching {
            btMgr?.adapter?.bondedDevices?.mapNotNull { dev ->
                dev.name?.takeIf { it.isNotBlank() }
            }?.distinct().orEmpty()
        }.getOrDefault(emptyList())
    }
}
