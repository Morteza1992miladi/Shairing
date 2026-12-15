package com.example

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.AppLanguageHelper
import com.example.model.BridgeSessionRequest
import com.example.ui.MainViewModel
import com.example.ui.components.BridgeTransferDialog
import com.example.ui.components.NfcTransferDialog
import com.example.ui.components.syncActivityWindowLocalization
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.RadarScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.ShetabFileTheme
import com.example.ui.theme.ThemePreference
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data object RadarRoute
@Serializable data object HistoryRoute
@Serializable data object SettingsRoute

private data class NavTab(
    val route: Any,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
)

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun attachBaseContext(newBase: Context) {
        val cachedTag = AppLanguageHelper.readCachedLanguageTag(newBase)
        super.attachBaseContext(AppLanguageHelper.createLocalizedContext(newBase, cachedTag))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            viewModel.handleIncomingShareIntent(intent)
            viewModel.handleIncomingNfcIntent(intent)
        }
        setContent {
            val themePreference by viewModel.themePreference.collectAsStateWithLifecycle()
            val languageTag by viewModel.languageTag.collectAsStateWithLifecycle()
            val baseContext = LocalContext.current
            val localizedContext = remember(baseContext, languageTag) {
                AppLanguageHelper.syncCachedLanguageTag(baseContext, languageTag)
                AppLanguageHelper.createLocalizedContext(baseContext, languageTag)
            }
            val layoutDirection = remember(languageTag) {
                AppLanguageHelper.layoutDirectionFor(languageTag)
            }
            val isDarkTheme = when (themePreference) {
                ThemePreference.SYSTEM -> isSystemInDarkTheme()
                ThemePreference.DARK -> true
                ThemePreference.LIGHT -> false
            }

            SideEffect {
                syncActivityWindowLocalization(
                    activity = this@MainActivity,
                    isRtl = layoutDirection == LayoutDirection.Rtl,
                    isDarkTheme = isDarkTheme
                )
            }

            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration,
                LocalLayoutDirection provides layoutDirection,
                LocalActivityResultRegistryOwner provides this@MainActivity,
                LocalLifecycleOwner provides this@MainActivity
            ) {
                ShetabFileTheme(themePreference = themePreference) {
                    ShetabFileApp(viewModel = viewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleIncomingShareIntent(intent)
        viewModel.handleIncomingNfcIntent(intent)
    }
}

@Composable
private fun ShetabFileApp(viewModel: MainViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val deviceNickname by viewModel.deviceNickname.collectAsStateWithLifecycle()
    val profilePhotoPath by viewModel.profilePhotoPath.collectAsStateWithLifecycle()
    val allowProfileDownload by viewModel.allowProfileDownload.collectAsStateWithLifecycle()
    val backgroundPhotoPath by viewModel.backgroundPhotoPath.collectAsStateWithLifecycle()
    val buttonAppearance by viewModel.buttonAppearance.collectAsStateWithLifecycle()
    val themePreference by viewModel.themePreference.collectAsStateWithLifecycle()
    val languageTag by viewModel.languageTag.collectAsStateWithLifecycle()
    val storageConfig by viewModel.storageConfig.collectAsStateWithLifecycle()
    val queuedFiles by viewModel.queuedFiles.collectAsStateWithLifecycle()
    val historyRecords by viewModel.transferHistory.collectAsStateWithLifecycle()
    val role by viewModel.role.collectAsStateWithLifecycle()
    val phase by viewModel.phase.collectAsStateWithLifecycle()
    val hasWifiPermission by viewModel.hasWifiPermission.collectAsStateWithLifecycle()
    val discoveredPeers by viewModel.discoveredPeers.collectAsStateWithLifecycle()
    val connectedPeerName by viewModel.connectedPeerName.collectAsStateWithLifecycle()
    val connectedPeerProfile by viewModel.connectedPeerProfile.collectAsStateWithLifecycle()
    val transferProgress by viewModel.transferProgress.collectAsStateWithLifecycle()
    val localIpAddress by viewModel.localIpAddress.collectAsStateWithLifecycle()
    val receiverQrPayload by viewModel.receiverQrPayload.collectAsStateWithLifecycle()
    val statusError by viewModel.statusError.collectAsStateWithLifecycle()
    val is5GhzSupported by viewModel.is5GhzSupported.collectAsStateWithLifecycle()
    val activeLanesCount by viewModel.activeLanesCount.collectAsStateWithLifecycle()
    val shareRadarSignal by viewModel.shareRadarSignal.collectAsStateWithLifecycle()
    val bridgeRadioState by viewModel.bridgeRadioState.collectAsStateWithLifecycle()
    val bridgeHttpPort by viewModel.bridgeHttpPort.collectAsStateWithLifecycle()
    val bridgeReceivedCount by viewModel.bridgeReceivedCount.collectAsStateWithLifecycle()
    val bridgeDownloadedCount by viewModel.bridgeDownloadedCount.collectAsStateWithLifecycle()
    val bridgeRemoteUrl by viewModel.bridgeRemoteUrl.collectAsStateWithLifecycle()
    val bridgeRemoteFiles by viewModel.bridgeRemoteFiles.collectAsStateWithLifecycle()
    val bridgeSyncStatus by viewModel.bridgeSyncStatus.collectAsStateWithLifecycle()
    val bridgeIsSyncing by viewModel.bridgeIsSyncing.collectAsStateWithLifecycle()
    val bridgeBluetoothPeers by viewModel.bridgeBluetoothPeers.collectAsStateWithLifecycle()
    val nfcStatus by viewModel.nfcStatus.collectAsStateWithLifecycle()
    val nfcReceivedText by viewModel.nfcReceivedText.collectAsStateWithLifecycle()
    val nfcFeedbackMessage by viewModel.nfcFeedbackMessage.collectAsStateWithLifecycle()
    val pendingBridgeQrAutoOpen by viewModel.pendingBridgeQrAutoOpen.collectAsStateWithLifecycle()
    var lastHandledShareSignal by rememberSaveable { mutableIntStateOf(0) }
    var activeBridgeSession by remember { mutableStateOf<BridgeSessionRequest?>(null) }
    var activeNfcSending by remember { mutableStateOf<Boolean?>(null) }

    val tabs = listOf(
        NavTab(HomeRoute, R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
        NavTab(RadarRoute, R.string.nav_radar, Icons.Rounded.Radar, Icons.Outlined.Radar, "nav_radar"),
        NavTab(HistoryRoute, R.string.nav_history, Icons.Rounded.Folder, Icons.Outlined.Folder, "nav_history"),
        NavTab(SettingsRoute, R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
    )

    fun navigateToTab(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(shareRadarSignal) {
        if (shareRadarSignal > lastHandledShareSignal) {
            lastHandledShareSignal = shareRadarSignal
            activeNfcSending = null
            activeBridgeSession = null
            navigateToTab(RadarRoute)
        }
    }

    LaunchedEffect(pendingBridgeQrAutoOpen) {
        val pending = pendingBridgeQrAutoOpen ?: return@LaunchedEffect
        val (target, rawQr) = pending
        val sending = role == com.example.model.TransferRole.SENDER || queuedFiles.isNotEmpty()
        activeBridgeSession = BridgeSessionRequest(target, sending, initialQrText = rawQr)
        viewModel.consumePendingBridgeQrAutoOpen()
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.navigationBars,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        tabs.forEach { tab ->
                            val selected = currentDestination?.hasRoute(tab.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        tabs.forEach { tab ->
                            val selected = currentDestination?.hasRoute(tab.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = HomeRoute,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .statusBarsPadding()
                        .displayCutoutPadding()
                ) {
                    composable<HomeRoute> {
                        HomeScreen(
                            deviceNickname = deviceNickname,
                            profilePhotoPath = profilePhotoPath,
                            allowProfileDownload = allowProfileDownload,
                            backgroundPhotoPath = backgroundPhotoPath,
                            buttonAppearance = buttonAppearance,
                            queuedFiles = queuedFiles,
                            recentHistory = historyRecords,
                            onPickProfilePhoto = viewModel::updateProfilePhoto,
                            onSetAllowProfileDownload = viewModel::setAllowProfileDownload,
                            onDownloadOwnProfilePhoto = {
                                viewModel.downloadProfilePhoto(
                                    displayName = deviceNickname,
                                    localPath = profilePhotoPath,
                                    imageBytes = null
                                )
                            },
                            onPickBackgroundPhoto = viewModel::updateBackgroundPhoto,
                            onClearBackgroundPhoto = viewModel::clearBackgroundPhoto,
                            onUpdateButtonAppearance = viewModel::updateButtonAppearance,
                            onResetButtonAppearance = viewModel::resetButtonAppearance,
                            onAddUris = viewModel::addPickedUris,
                            onAddSelectedFiles = { files ->
                                viewModel.addSelectedFiles(files, autoSendIfConnected = false)
                            },
                            onRemoveQueuedFile = viewModel::removeQueuedFile,
                            onClearQueue = viewModel::clearQueue,
                            onGoToSendRadar = {
                                viewModel.prepareSendMode()
                                navigateToTab(RadarRoute)
                            },
                            onGoToReceiveRadar = {
                                viewModel.prepareReceiveMode()
                                navigateToTab(RadarRoute)
                            },
                            onOpenBridge = { target, isSending ->
                                activeBridgeSession = BridgeSessionRequest(target, isSending)
                            },
                            onOpenNfc = { isSending ->
                                viewModel.clearNfcFeedback()
                                activeNfcSending = isSending
                            },
                            onGoToHistory = { navigateToTab(HistoryRoute) },
                            modifier = Modifier
                                .widthIn(max = 720.dp)
                                .align(Alignment.CenterVertically)
                        )
                    }

                    composable<RadarRoute> {
                        RadarScreen(
                            role = role,
                            phase = phase,
                            hasWifiPermission = hasWifiPermission,
                            discoveredPeers = discoveredPeers,
                            queuedFiles = queuedFiles,
                            connectedPeerName = connectedPeerName,
                            connectedPeerProfile = connectedPeerProfile,
                            progress = transferProgress,
                            localIpAddress = localIpAddress,
                            receiverQrPayload = receiverQrPayload,
                            statusError = statusError,
                            is5GhzSupported = is5GhzSupported,
                            activeLanesCount = activeLanesCount,
                            onPermissionResult = viewModel::refreshPermissionState,
                            onSwitchRole = { targetRole ->
                                if (targetRole == com.example.model.TransferRole.RECEIVER) {
                                    viewModel.prepareReceiveMode()
                                } else {
                                    viewModel.prepareSendMode()
                                }
                            },
                            onRefreshDiscovery = viewModel::refreshDiscovery,
                            onConnectPeer = viewModel::connectToPeer,
                            onConnectManualIp = viewModel::connectByManualIp,
                            onConnectQrCode = viewModel::connectByQrCode,
                            onAddUris = viewModel::addPickedUris,
                            onAddAndSendUris = { uris ->
                                viewModel.addPickedUris(uris, autoSendIfConnected = true)
                            },
                            onAddSelectedFiles = { files ->
                                viewModel.addSelectedFiles(files, autoSendIfConnected = false)
                            },
                            onAddAndSendSelectedFiles = { files ->
                                viewModel.addSelectedFiles(files, autoSendIfConnected = true)
                            },
                            onRemoveQueuedFile = viewModel::removeQueuedFile,
                            onClearQueue = viewModel::clearQueue,
                            onSendQueuedNow = viewModel::sendQueuedNow,
                            onCancelTransfer = viewModel::cancelTransfer,
                            onResetCompleted = viewModel::resetCompleted,
                            onDisconnect = viewModel::disconnectPeer,
                            onDownloadPeerProfilePhoto = { peerName, bytes ->
                                viewModel.downloadProfilePhoto(
                                    displayName = peerName,
                                    localPath = null,
                                    imageBytes = bytes
                                )
                            },
                            onGoToHistory = { navigateToTab(HistoryRoute) },
                            modifier = Modifier.widthIn(max = 720.dp)
                        )
                    }

                    composable<HistoryRoute> {
                        HistoryScreen(
                            records = historyRecords,
                            onOpenFile = viewModel::openHistoryFile,
                            onShareFile = viewModel::shareHistoryFile,
                            onClearHistory = viewModel::clearHistory,
                            modifier = Modifier.widthIn(max = 720.dp)
                        )
                    }

                    composable<SettingsRoute> {
                        SettingsScreen(
                            deviceNickname = deviceNickname,
                            profilePhotoPath = profilePhotoPath,
                            allowProfileDownload = allowProfileDownload,
                            backgroundPhotoPath = backgroundPhotoPath,
                            buttonAppearance = buttonAppearance,
                            themePreference = themePreference,
                            languageTag = languageTag,
                            storageConfig = storageConfig,
                            hasWifiPermission = hasWifiPermission,
                            onSaveNickname = viewModel::updateNickname,
                            onPickProfilePhoto = viewModel::updateProfilePhoto,
                            onRemoveProfilePhoto = viewModel::removeProfilePhoto,
                            onSetAllowProfileDownload = viewModel::setAllowProfileDownload,
                            onDownloadOwnProfilePhoto = {
                                viewModel.downloadProfilePhoto(
                                    displayName = deviceNickname,
                                    localPath = profilePhotoPath,
                                    imageBytes = null
                                )
                            },
                            onPickBackgroundPhoto = viewModel::updateBackgroundPhoto,
                            onClearBackgroundPhoto = viewModel::clearBackgroundPhoto,
                            onUpdateButtonAppearance = viewModel::updateButtonAppearance,
                            onResetButtonAppearance = viewModel::resetButtonAppearance,
                            onSelectTheme = viewModel::setThemePreference,
                            onSelectLanguage = viewModel::setLanguageTag,
                            onFolderPickedFromSystem = viewModel::onFolderPickedFromSystem,
                            onSaveStorageConfig = viewModel::saveCustomStorage,
                            onResetStorageConfig = viewModel::resetCustomStorage,
                            onPermissionResult = viewModel::refreshPermissionState,
                            modifier = Modifier.widthIn(max = 720.dp)
                        )
                    }
                }
            }
        }
    }

    activeBridgeSession?.let { req ->
        BridgeTransferDialog(
            target = req.target,
            isSending = req.isSending,
            radioState = bridgeRadioState,
            localIpAddress = localIpAddress,
            httpPort = bridgeHttpPort,
            receivedCount = bridgeReceivedCount + bridgeDownloadedCount,
            queuedFiles = queuedFiles,
            discoveredPeers = discoveredPeers,
            bluetoothPeers = bridgeBluetoothPeers,
            remoteUrl = bridgeRemoteUrl,
            remoteFiles = bridgeRemoteFiles,
            syncStatus = bridgeSyncStatus,
            isSyncing = bridgeIsSyncing,
            backgroundPhotoPath = backgroundPhotoPath,
            initialQrText = req.initialQrText,
            onStartSession = viewModel::startBridgeSession,
            onStopSession = viewModel::stopBridgeSession,
            onRefreshRadios = viewModel::refreshBridgeRadioState,
            onRefreshPeers = { viewModel.refreshBridgePeers(req.isSending) },
            onConnectPeer = viewModel::connectBridgePeer,
            onConnectManualEndpoint = { endpoint ->
                viewModel.connectBridgeManualEndpoint(endpoint, req.isSending)
            },
            onProbeHotspot = { viewModel.probeHotspotGateway(req.isSending) },
            onSendViaRemoteHttp = { viewModel.sendQueuedViaBridgeHttp() },
            onDownloadRemoteFile = viewModel::downloadBridgeRemoteFile,
            onDownloadAllRemoteFiles = viewModel::downloadAllBridgeRemoteFiles,
            onAddUris = { uris -> viewModel.addPickedUris(uris) },
            onAddSelectedFiles = { files -> viewModel.addSelectedFiles(files) },
            onScanExternalQr = { raw -> viewModel.handleBridgeQrScanned(raw, req.isSending) },
            onDismiss = { activeBridgeSession = null }
        )
    }

    activeNfcSending?.let { isSending ->
        NfcTransferDialog(
            isSending = isSending,
            nfcStatus = nfcStatus,
            queuedFiles = queuedFiles,
            receivedText = nfcReceivedText,
            feedbackMessage = nfcFeedbackMessage,
            onRefreshStatus = viewModel::refreshNfcStatus,
            onPrepareSender = viewModel::prepareNfcSenderSession,
            onPrepareReceiver = viewModel::prepareNfcReceiverSession,
            onDeactivate = viewModel::deactivateNfcSession,
            onBuildOutgoingPayload = viewModel::buildOutgoingNfcPayload,
            onExchanged = viewModel::handleNfcExchangeCompleted,
            onIncomingPayload = viewModel::handleIncomingNfcPayload,
            onWriteError = viewModel::reportNfcWriteError,
            onAddUris = { uris -> viewModel.addPickedUris(uris) },
            onAddSelectedFiles = { files -> viewModel.addSelectedFiles(files) },
            onDismiss = { activeNfcSending = null },
            backgroundPhotoPath = backgroundPhotoPath
        )
    }
}
