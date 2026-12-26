package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.drive.BundledAssetCatalog
import com.example.core.engine.LoadedMapScene
import com.example.core.model.GameMode
import com.example.core.model.LobbyMessage
import com.example.core.model.LobbyStatus
import com.example.core.model.MatchLobby
import com.example.core.model.UiState
import com.example.core.model.UserProfile
import com.example.ui.components.MetricPill
import com.example.ui.components.SectionHeader
import com.example.ui.components.TacticalBadge
import com.example.ui.components.TacticalCard
import com.example.ui.theme.NexusBallisticOrange
import com.example.ui.theme.NexusRadarCyan
import com.example.ui.theme.NexusReadyGreen
import com.example.ui.theme.NexusTextPrimary
import com.example.ui.theme.NexusTextSecondary
import com.example.ui.theme.NexusWarningAmber

@Composable
fun LobbyScreen(
    profile: UserProfile?,
    loadedScene: LoadedMapScene?,
    mapDriveFileId: String,
    lobbiesState: UiState<List<MatchLobby>>,
    activeLobbyId: String?,
    messagesState: UiState<List<LobbyMessage>>,
    selectedMode: GameMode,
    onSelectMode: (GameMode) -> Unit,
    onCreateLobby: (GameMode, String) -> Unit,
    onJoinLobby: (String) -> Unit,
    onSelectLobby: (String?) -> Unit,
    onAdvanceLobbyStatus: (String, LobbyStatus) -> Unit,
    onSendChat: (MatchLobby, String, String) -> Unit,
    onDeployBattle: (GameMode) -> Unit,
    onOpenDriveTab: () -> Unit,
    contentPadding: PaddingValues,
) {
    var joinIdInput by remember { mutableStateOf("") }
    var chatInput by remember { mutableStateOf("") }

    val lobbies = (lobbiesState as? UiState.Success)?.data.orEmpty()
    val activeLobby = lobbies.firstOrNull { it.id == activeLobbyId } ?: lobbies.firstOrNull()
    val messages = (messagesState as? UiState.Success)?.data.orEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionHeader(
                title = "NEXUS FRONT",
                subtitle = if (profile != null) "${profile.callsign} • Niv. ${profile.level}" else "Initialisation profil...",
                trailing = {
                    TacticalBadge(
                        label = if (loadedScene != null) "CARTE PRETE" else "DRIVE REQUIS",
                        accentColor = if (loadedScene != null) NexusReadyGreen else NexusWarningAmber,
                    )
                },
            )
        }

        // Player stats bar
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricPill("Parties", "${profile?.matchesPlayed ?: 0}", NexusTextPrimary, Modifier.weight(1f))
                MetricPill("Victoires", "${profile?.wins ?: 0}", NexusReadyGreen, Modifier.weight(1f))
                MetricPill("Elim.", "${profile?.eliminations ?: 0}", NexusBallisticOrange, Modifier.weight(1f))
            }
        }

        // Original Map & Mode Deploy Card
        item {
            TacticalCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = if (loadedScene != null) NexusBallisticOrange else NexusWarningAmber.copy(alpha = 0.6f),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("DEPLOIEMENT BATTLE ROYALE", style = MaterialTheme.typography.titleLarge, color = NexusTextPrimary)
                        TacticalBadge("100 MAX", NexusRadarCyan)
                    }

                    val ctx = LocalContext.current
                    val previewBitmap = remember(ctx) {
                        runCatching {
                            ctx.assets.open(BundledAssetCatalog.BUNDLED_MAP_PREVIEW_PATH).use {
                                BitmapFactory.decodeStream(it)?.asImageBitmap()
                            }
                        }.getOrNull()
                    }
                    if (previewBitmap != null) {
                        Image(
                            bitmap = previewBitmap,
                            contentDescription = "Apercu officiel de la carte Battle Royale V6",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(150.dp)
                                .clip(CutCornerShape(6.dp)),
                        )
                    }

                    Text(
                        text = if (loadedScene != null) {
                            "Carte originale : ${loadedScene.sourceFileName} (${loadedScene.format} • ${loadedScene.totalTriangles} tris • ${loadedScene.drawInstanceCount} instances)"
                        } else {
                            "Chargement automatique de CARTE - Ville Complete V6 (sol genere).glb integre..."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = NexusTextSecondary,
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GameMode.entries.forEach { mode ->
                            FilterChip(
                                selected = selectedMode == mode,
                                onClick = { onSelectMode(mode) },
                                label = { Text(mode.label) },
                                modifier = Modifier.testTag("mode_chip_${mode.name.lowercase()}"),
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onDeployBattle(selectedMode) },
                            shape = CutCornerShape(6.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = NexusBallisticOrange),
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("deploy_battle_button"),
                        ) {
                            Icon(Icons.Rounded.RocketLaunch, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("DEPLOYER (${selectedMode.label.uppercase()})", style = MaterialTheme.typography.labelLarge)
                        }
                        if (loadedScene == null) {
                            OutlinedButton(
                                onClick = onOpenDriveTab,
                                shape = CutCornerShape(6.dp),
                                modifier = Modifier.height(52.dp).testTag("lobby_open_drive_button"),
                            ) {
                                Icon(Icons.Rounded.CloudSync, contentDescription = "Ouvrir Drive")
                            }
                        }
                    }
                }
            }
        }

        // Matchmaking & Squad Lobby
        item {
            SectionHeader(title = "Lobby & Matchmaking", subtitle = "Synchronisation Firebase Firestore")
        }
        item {
            TacticalCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { onCreateLobby(selectedMode, mapDriveFileId) },
                            shape = CutCornerShape(6.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = NexusRadarCyan),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("create_lobby_button"),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = MaterialTheme.colorScheme.background)
                            Text("  CREER LOBBY", color = MaterialTheme.colorScheme.background, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = joinIdInput,
                            onValueChange = { joinIdInput = it },
                            label = { Text("ID de lobby a rejoindre") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("join_lobby_input"),
                        )
                        Button(
                            onClick = {
                                if (joinIdInput.isNotBlank()) {
                                    onJoinLobby(joinIdInput)
                                    joinIdInput = ""
                                }
                            },
                            shape = CutCornerShape(6.dp),
                            modifier = Modifier.height(48.dp).testTag("join_lobby_button"),
                        ) {
                            Icon(Icons.Rounded.Groups, contentDescription = "Rejoindre")
                        }
                    }
                }
            }
        }

        if (activeLobby != null) {
            item {
                TacticalCard(modifier = Modifier.fillMaxWidth(), borderColor = NexusRadarCyan.copy(alpha = 0.6f)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("ESCOUADE • CODE ${activeLobby.code}", style = MaterialTheme.typography.titleLarge, color = NexusTextPrimary)
                            TacticalBadge(LobbyStatus.fromRaw(activeLobby.status).label, NexusRadarCyan)
                        }
                        Text(
                            "Mode : ${activeLobby.mode} • Membres : ${activeLobby.memberUids.size}/${GameMode.fromRaw(activeLobby.mode).teamSize} • ID : ${activeLobby.id}",
                            style = MaterialTheme.typography.labelSmall,
                            color = NexusTextSecondary,
                        )
                        if (activeLobby.hostUserId == profile?.userId && activeLobby.status != LobbyStatus.FINISHED.name) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onAdvanceLobbyStatus(activeLobby.id, LobbyStatus.AIRDROP) },
                                    modifier = Modifier.height(48.dp),
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                    Text("Lancer Airdrop")
                                }
                                OutlinedButton(
                                    onClick = { onAdvanceLobbyStatus(activeLobby.id, LobbyStatus.FINISHED) },
                                    modifier = Modifier.height(48.dp),
                                ) {
                                    Text("Cloturer")
                                }
                            }
                        }

                        // Squad Chat
                        Text("CHAT D'ESCOUADE", style = MaterialTheme.typography.labelMedium, color = NexusRadarCyan)
                        if (messages.isEmpty()) {
                            Text("Aucun message pour le moment.", style = MaterialTheme.typography.labelSmall, color = NexusTextSecondary)
                        } else {
                            messages.takeLast(6).forEach { msg ->
                                Text(
                                    "${msg.senderCallsign} : ${msg.text}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = NexusTextPrimary,
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = chatInput,
                                onValueChange = { chatInput = it },
                                placeholder = { Text("Message escouade...") },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("squad_chat_input"),
                            )
                            IconButton(
                                onClick = {
                                    if (chatInput.isNotBlank()) {
                                        onSendChat(activeLobby, profile?.callsign ?: "OPERATEUR", chatInput)
                                        chatInput = ""
                                    }
                                },
                                modifier = Modifier.testTag("squad_chat_send_button"),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Envoyer", tint = NexusBallisticOrange)
                            }
                        }
                    }
                }
            }
        }

        if (lobbies.size > 1) {
            item { Text("Autres lobbies actifs", style = MaterialTheme.typography.labelMedium, color = NexusTextSecondary) }
            items(lobbies.filter { it.id != activeLobby?.id }, key = { it.id }) { lobby ->
                TacticalCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("Code ${lobby.code} (${lobby.mode})", style = MaterialTheme.typography.titleMedium, color = NexusTextPrimary)
                            Text("Statut : ${lobby.status}", style = MaterialTheme.typography.labelSmall, color = NexusTextSecondary)
                        }
                        OutlinedButton(
                            onClick = { onSelectLobby(lobby.id) },
                            modifier = Modifier.height(48.dp),
                        ) { Text("Ouvrir") }
                    }
                }
            }
        }
    }
}
