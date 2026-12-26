package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Leaderboard
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.model.FriendEntry
import com.example.core.model.GraphicsProfile
import com.example.core.model.LeaderboardEntry
import com.example.core.model.MatchHistoryEntry
import com.example.core.model.PhaseStatus
import com.example.core.model.ProductionPhaseRecord
import com.example.core.model.UiState
import com.example.core.model.UserProfile
import com.example.ui.components.SectionHeader
import com.example.ui.components.TacticalBadge
import com.example.ui.components.TacticalCard
import com.example.ui.theme.NexusBallisticOrange
import com.example.ui.theme.NexusDangerRed
import com.example.ui.theme.NexusRadarCyan
import com.example.ui.theme.NexusReadyGreen
import com.example.ui.theme.NexusTextPrimary
import com.example.ui.theme.NexusTextSecondary
import com.example.ui.theme.NexusWarningAmber

@Composable
fun EcosystemScreen(
    profile: UserProfile?,
    leaderboardState: UiState<List<LeaderboardEntry>>,
    friendsState: UiState<List<FriendEntry>>,
    matchesState: UiState<List<MatchHistoryEntry>>,
    phases: List<ProductionPhaseRecord>,
    onUpdateCallsign: (String) -> Unit,
    onUpdateGraphicsProfile: (GraphicsProfile) -> Unit,
    onUpdateControls: (Double, Double) -> Unit,
    onOpenHudEditor: () -> Unit,
    onAddFriend: (String) -> Unit,
    onSubmitReport: (String, String, String) -> Unit,
    onSignOut: () -> Unit,
    contentPadding: PaddingValues,
) {
    var callsignInput by remember(profile?.callsign) { mutableStateOf(profile?.callsign ?: "") }
    var sensValue by remember(profile?.sensitivity) { mutableDoubleStateOf(profile?.sensitivity ?: 1.4) }
    var volValue by remember(profile?.audioVolume) { mutableDoubleStateOf(profile?.audioVolume ?: 0.8) }
    var friendInput by remember { mutableStateOf("") }
    var reportTarget by remember { mutableStateOf("") }
    var reportReason by remember { mutableStateOf("") }

    val leaderboard = (leaderboardState as? UiState.Success)?.data.orEmpty()
    val friends = (friendsState as? UiState.Success)?.data.orEmpty()
    val matches = (matchesState as? UiState.Success)?.data.orEmpty()
    val activeGraphics = GraphicsProfile.fromRaw(profile?.graphicsProfile)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionHeader(title = "Parametres & Graphismes", subtitle = "4 profils Android • Objectif 60 FPS")
        }
        item {
            TacticalCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = callsignInput,
                            onValueChange = { callsignInput = it },
                            label = { Text("Pseudo tactique") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("callsign_input"),
                        )
                        Button(
                            onClick = { onUpdateCallsign(callsignInput) },
                            modifier = Modifier.height(48.dp).testTag("save_callsign_button"),
                        ) { Text("OK") }
                    }

                    Text("PROFIL GRAPHIQUE", style = MaterialTheme.typography.labelMedium, color = NexusRadarCyan)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        GraphicsProfile.entries.forEach { gp ->
                            FilterChip(
                                selected = activeGraphics == gp,
                                onClick = { onUpdateGraphicsProfile(gp) },
                                label = { Text(gp.label) },
                                modifier = Modifier.testTag("graphics_chip_${gp.name.lowercase()}"),
                            )
                        }
                    }

                    Text("Sensibilite regard : ${"%.2f".format(sensValue)}", style = MaterialTheme.typography.labelMedium, color = NexusTextPrimary)
                    Slider(value = sensValue.toFloat(), onValueChange = { sensValue = it.toDouble() }, valueRange = 0.2f..5.0f)

                    Text("Volume audio (Drive) : ${"%.0f".format(volValue * 100)}%", style = MaterialTheme.typography.labelMedium, color = NexusTextPrimary)
                    Slider(value = volValue.toFloat(), onValueChange = { volValue = it.toDouble() }, valueRange = 0.0f..1.0f)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onUpdateControls(sensValue, volValue) },
                            shape = CutCornerShape(6.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("save_controls_button"),
                        ) {
                            Icon(Icons.Rounded.Settings, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("ENREGISTRER")
                        }
                        OutlinedButton(
                            onClick = onOpenHudEditor,
                            shape = CutCornerShape(6.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("open_hud_editor_button"),
                        ) {
                            Icon(Icons.Rounded.TouchApp, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("EDITEUR HUD")
                        }
                    }
                }
            }
        }

        // Leaderboard
        item { SectionHeader(title = "Classement Global", subtitle = "Scores non-PII valides") }
        if (leaderboard.isEmpty()) {
            item {
                TacticalCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Aucune entree de classement chargee.", style = MaterialTheme.typography.bodyMedium, color = NexusTextSecondary)
                }
            }
        } else {
            items(leaderboard.take(8), key = { it.id }) { entry ->
                TacticalCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Leaderboard, contentDescription = null, tint = NexusWarningAmber)
                            Column {
                                Text(entry.callsign, style = MaterialTheme.typography.titleMedium, color = NexusTextPrimary)
                                Text("${entry.wins} V • ${entry.eliminations} elim. • ${entry.matchesPlayed} parties", style = MaterialTheme.typography.labelSmall, color = NexusTextSecondary)
                            }
                        }
                        TacticalBadge("${entry.score} PTS", NexusBallisticOrange)
                    }
                }
            }
        }

        // Friends
        item { SectionHeader(title = "Amis & Escouades", subtitle = "${friends.size} contacts") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = friendInput,
                    onValueChange = { friendInput = it },
                    label = { Text("Ajouter un pseudo") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("friend_input"),
                )
                Button(
                    onClick = {
                        if (friendInput.isNotBlank()) {
                            onAddFriend(friendInput)
                            friendInput = ""
                        }
                    },
                    modifier = Modifier.height(48.dp).testTag("add_friend_button"),
                ) { Icon(Icons.Rounded.PersonAdd, contentDescription = "Ajouter ami") }
            }
        }
        items(friends, key = { it.id }) { friend ->
            TacticalCard(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(friend.friendCallsign, style = MaterialTheme.typography.titleMedium, color = NexusTextPrimary)
                    TacticalBadge(friend.status, NexusRadarCyan)
                }
            }
        }

        // Match History
        item { SectionHeader(title = "Historique des Parties", subtitle = "${matches.size} recentes") }
        items(matches.take(6), key = { it.id }) { m ->
            TacticalCard(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("Top ${m.placement} • ${m.mode}", style = MaterialTheme.typography.titleMedium, color = NexusTextPrimary)
                        Text("${m.mapFileName} • ${m.eliminations} elim. • ${m.survivalSeconds}s", style = MaterialTheme.typography.labelSmall, color = NexusTextSecondary)
                    }
                    TacticalBadge(
                        if (m.validated) "VALIDE" else "SUSPECT",
                        if (m.validated) NexusReadyGreen else NexusDangerRed,
                    )
                }
            }
        }

        // Anti-cheat Report
        item { SectionHeader(title = "Securite & Anti-Triche", subtitle = "Journalisation Firestore") }
        item {
            TacticalCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = reportTarget,
                        onValueChange = { reportTarget = it },
                        label = { Text("ID / Pseudo concerne") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = reportReason,
                        onValueChange = { reportReason = it },
                        label = { Text("Motif du signalement") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            onSubmitReport("EXPLOIT", reportTarget, reportReason)
                            reportTarget = ""
                            reportReason = ""
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NexusWarningAmber),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("submit_report_button"),
                    ) {
                        Icon(Icons.Rounded.Flag, contentDescription = null, tint = MaterialTheme.colorScheme.background)
                        Text("  SIGNALER UN COMPORTEMENT", color = MaterialTheme.colorScheme.background, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // 16-Phase Production Progress Tracker
        item {
            SectionHeader(title = "Suivi de Production (16 Phases)", subtitle = "Avancement reel sans gonflage")
        }
        items(phases, key = { it.number }) { phase ->
            val color = when (phase.status) {
                PhaseStatus.VALIDATED -> NexusReadyGreen
                PhaseStatus.IMPLEMENTED -> NexusRadarCyan
                PhaseStatus.IN_PROGRESS, PhaseStatus.TESTING -> NexusWarningAmber
                PhaseStatus.BLOCKED -> NexusDangerRed
                PhaseStatus.NOT_STARTED -> NexusTextSecondary
            }
            TacticalCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("P${phase.number}. ${phase.title}", style = MaterialTheme.typography.titleMedium, color = NexusTextPrimary, modifier = Modifier.weight(1f))
                        TacticalBadge("${phase.status.label} • ${phase.progressPercent}%", color)
                    }
                    LinearProgressIndicator(
                        progress = { phase.progressPercent / 100f },
                        color = color,
                        modifier = Modifier.fillMaxWidth().height(5.dp),
                    )
                    Text("Tests : ${phase.testsDone}", style = MaterialTheme.typography.labelSmall, color = NexusTextSecondary)
                    Text("Prochaine etape : ${phase.nextTask}", style = MaterialTheme.typography.labelSmall, color = color)
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onSignOut,
                shape = CutCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("sign_out_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, tint = NexusDangerRed)
                Spacer(Modifier.width(8.dp))
                Text("DECONNEXION GOOGLE", color = NexusDangerRed, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
