package com.example.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.example.core.model.DriveScanState
import com.example.core.model.GameMode
import com.example.core.model.GraphicsProfile
import com.example.core.model.HudLayoutConfig
import com.example.core.model.UiState
import com.example.ui.theme.NexusBallisticOrange
import com.example.ui.theme.NexusBgDeep
import com.example.ui.theme.NexusSurface
import com.example.ui.viewmodel.DriveAssetsViewModel
import com.example.ui.viewmodel.NexusViewModel

enum class HubTab(val label: String, val icon: ImageVector) {
    LOBBY("Lobby", Icons.Rounded.Home),
    DRIVE("Drive", Icons.Rounded.CloudSync),
    ARSENAL("Arsenal", Icons.Rounded.GpsFixed),
    SYSTEM("Systeme", Icons.Rounded.Tune),
}

private sealed interface ActiveOverlay {
    data object None : ActiveOverlay
    data class Battle(val mode: GameMode) : ActiveOverlay
    data object HudEditor : ActiveOverlay
}

@Composable
fun MainHubScreen(
    nexusViewModel: NexusViewModel,
    driveViewModel: DriveAssetsViewModel,
    onRequestDriveAuthAndScan: () -> Unit,
    onSignOut: () -> Unit,
) {
    val profileUi by nexusViewModel.profileState.collectAsState()
    val inventoryUi by nexusViewModel.inventoryState.collectAsState()
    val matchesUi by nexusViewModel.matchesState.collectAsState()
    val friendsUi by nexusViewModel.friendsState.collectAsState()
    val lobbiesUi by nexusViewModel.lobbiesState.collectAsState()
    val leaderboardUi by nexusViewModel.leaderboardState.collectAsState()
    val messagesUi by nexusViewModel.lobbyMessagesState.collectAsState()
    val activeLobbyId by nexusViewModel.activeLobbyId.collectAsState()
    val toastMsg by nexusViewModel.toastMessage.collectAsState()

    val scanState by driveViewModel.scanState.collectAsState()
    val loadedScene by driveViewModel.loadedMapScene.collectAsState()
    val loadedWeapons by driveViewModel.loadedWeapons.collectAsState()
    val isMapLoading by driveViewModel.isMapLoading.collectAsState()
    val mapLoadError by driveViewModel.mapLoadError.collectAsState()

    val profile = (profileUi as? UiState.Success)?.data
    val driveAssets = (scanState as? DriveScanState.Ready)?.assets.orEmpty()
    val primaryMapId = (scanState as? DriveScanState.Ready)?.mapManifest?.primaryMapAsset?.driveFileId.orEmpty()
    val hudLayout = HudLayoutConfig.fromMap(profile?.hudLayout)
    val graphicsProfile = GraphicsProfile.fromRaw(profile?.graphicsProfile)
    val audioAssetsCount = driveAssets.count { it.category == com.example.core.model.AssetCategory.AUDIO && it.downloaded }

    var activeTab by remember { mutableStateOf(HubTab.LOBBY) }
    var selectedMode by remember { mutableStateOf(GameMode.SOLO) }
    var overlay by remember { mutableStateOf<ActiveOverlay>(ActiveOverlay.None) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(toastMsg) {
        val msg = toastMsg
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            nexusViewModel.consumeToast()
        }
    }

    when (val active = overlay) {
        is ActiveOverlay.Battle -> {
            BattleScreen(
                mode = active.mode,
                loadedScene = loadedScene,
                loadedWeapons = loadedWeapons,
                isMapLoading = isMapLoading,
                driveAssets = driveAssets,
                graphicsProfile = graphicsProfile,
                sensitivity = (profile?.sensitivity ?: 1.4).toFloat(),
                audioVolume = (profile?.audioVolume ?: 0.8).toFloat(),
                hudLayout = hudLayout,
                mapDiagnostic = mapLoadError.orEmpty(),
                onExitBattle = { snapshot ->
                    if (snapshot != null && snapshot.survivalSeconds >= 5) {
                        nexusViewModel.recordMatch(
                            mode = active.mode,
                            placement = snapshot.placement,
                            eliminations = snapshot.eliminations,
                            damageDealt = snapshot.damageDealt,
                            survivalSeconds = snapshot.survivalSeconds,
                            peakSpeedMps = snapshot.peakSpeedMps,
                            mapFileName = snapshot.mapName.ifBlank { "Carte_Drive" },
                        )
                    }
                    overlay = ActiveOverlay.None
                },
                onOpenDriveSync = {
                    overlay = ActiveOverlay.None
                    activeTab = HubTab.DRIVE
                },
            )
            return
        }
        is ActiveOverlay.HudEditor -> {
            HudEditorScreen(
                initialLayout = hudLayout,
                onSave = { nexusViewModel.updateHudLayout(it) },
                onBack = { overlay = ActiveOverlay.None },
            )
            return
        }
        ActiveOverlay.None -> Unit
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            containerColor = NexusBgDeep,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = NexusSurface,
                        windowInsets = WindowInsets.navigationBars,
                    ) {
                        HubTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = activeTab == tab,
                                onClick = { activeTab = tab },
                                icon = {
                                    Icon(
                                        tab.icon,
                                        contentDescription = tab.label,
                                        tint = if (activeTab == tab) NexusBallisticOrange else androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                label = { Text(tab.label) },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Row(modifier = Modifier.fillMaxSize()) {
                if (useRail) {
                    NavigationRail(containerColor = NexusSurface) {
                        HubTab.entries.forEach { tab ->
                            NavigationRailItem(
                                selected = activeTab == tab,
                                onClick = { activeTab = tab },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                            )
                        }
                    }
                }
                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (activeTab) {
                        HubTab.LOBBY -> LobbyScreen(
                            profile = profile,
                            loadedScene = loadedScene,
                            mapDriveFileId = primaryMapId,
                            lobbiesState = lobbiesUi,
                            activeLobbyId = activeLobbyId,
                            messagesState = messagesUi,
                            selectedMode = selectedMode,
                            onSelectMode = { selectedMode = it },
                            onCreateLobby = nexusViewModel::createLobby,
                            onJoinLobby = nexusViewModel::joinLobby,
                            onSelectLobby = nexusViewModel::selectLobby,
                            onAdvanceLobbyStatus = nexusViewModel::updateLobbyStatus,
                            onSendChat = nexusViewModel::sendChat,
                            onDeployBattle = { mode -> overlay = ActiveOverlay.Battle(mode) },
                            onOpenDriveTab = { activeTab = HubTab.DRIVE },
                            contentPadding = padding,
                        )
                        HubTab.DRIVE -> DriveSyncScreen(
                            driveViewModel = driveViewModel,
                            onRequestDriveAuthAndScan = onRequestDriveAuthAndScan,
                            onLaunchMapPreview = { overlay = ActiveOverlay.Battle(selectedMode) },
                            onAddAssetToInventory = { asset ->
                                nexusViewModel.addAssetToInventory(
                                    asset.driveFileId, asset.name, asset.category.name, com.example.core.model.ItemRarity.COMMON
                                )
                            },
                            contentPadding = padding,
                        )
                        HubTab.ARSENAL -> ArsenalAndOperatorsScreen(
                            profile = profile,
                            driveAssets = driveAssets,
                            inventoryState = inventoryUi,
                            onEquipOperator = nexusViewModel::equipOperator,
                            onEquipWeapon = nexusViewModel::equipWeapon,
                            onDownloadAsset = driveViewModel::downloadAsset,
                            onAddAssetToInventory = { asset, rarity ->
                                nexusViewModel.addAssetToInventory(asset.driveFileId, asset.name, asset.category.name, rarity)
                            },
                            onToggleInventoryEquipped = nexusViewModel::toggleInventoryEquipped,
                            onRemoveInventoryItem = nexusViewModel::removeInventoryItem,
                            contentPadding = padding,
                        )
                        HubTab.SYSTEM -> EcosystemScreen(
                            profile = profile,
                            leaderboardState = leaderboardUi,
                            friendsState = friendsUi,
                            matchesState = matchesUi,
                            phases = nexusViewModel.buildProductionTracker(
                                hasDriveScan = scanState is DriveScanState.Ready,
                                hasMapLoaded = loadedScene != null,
                                audioCount = audioAssetsCount,
                            ),
                            onUpdateCallsign = nexusViewModel::updateCallsign,
                            onUpdateGraphicsProfile = nexusViewModel::updateGraphicsProfile,
                            onUpdateControls = nexusViewModel::updateSensitivityAndAudio,
                            onOpenHudEditor = { overlay = ActiveOverlay.HudEditor },
                            onAddFriend = nexusViewModel::addFriend,
                            onSubmitReport = nexusViewModel::submitReport,
                            onSignOut = onSignOut,
                            contentPadding = padding,
                        )
                    }
                }
            }
        }
    }
}
