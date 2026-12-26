package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backpack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.AssetCategory
import com.example.core.model.DriveAssetRecord
import com.example.core.model.InventoryItem
import com.example.core.model.ItemRarity
import com.example.core.model.UiState
import com.example.core.model.UserProfile
import com.example.ui.components.MissingAssetNotice
import com.example.ui.components.SectionHeader
import com.example.ui.components.TacticalBadge
import com.example.ui.components.TacticalCard
import com.example.ui.components.formatBytes
import com.example.ui.theme.NexusBallisticOrange
import com.example.ui.theme.NexusDangerRed
import com.example.ui.theme.NexusRadarCyan
import com.example.ui.theme.NexusReadyGreen
import com.example.ui.theme.NexusTextPrimary
import com.example.ui.theme.NexusTextSecondary

@Composable
fun ArsenalAndOperatorsScreen(
    profile: UserProfile?,
    driveAssets: List<DriveAssetRecord>,
    inventoryState: UiState<List<InventoryItem>>,
    onEquipOperator: (String, String) -> Unit,
    onEquipWeapon: (String, String) -> Unit,
    onDownloadAsset: (DriveAssetRecord) -> Unit = {},
    onAddAssetToInventory: (DriveAssetRecord, ItemRarity) -> Unit,
    onToggleInventoryEquipped: (String, Boolean) -> Unit,
    onRemoveInventoryItem: (String) -> Unit,
    contentPadding: PaddingValues,
) {
    var tabIndex by remember { mutableIntStateOf(0) }
    val operators = driveAssets.filter { !it.isFolder && it.category == AssetCategory.OPERATOR }
    val weapons = driveAssets.filter {
        !it.isFolder && (it.category == AssetCategory.WEAPON || it.category == AssetCategory.ATTACHMENT)
    }
    val inventory = (inventoryState as? UiState.Success)?.data.orEmpty()

    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
        TabRow(
            selectedTabIndex = tabIndex,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = NexusBallisticOrange,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("OPERATEURS (${operators.size})") })
            Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("ARSENAL (${weapons.size})") })
            Tab(selected = tabIndex == 2, onClick = { tabIndex = 2 }, text = { Text("INVENTAIRE (${inventory.size})") })
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (tabIndex) {
                0 -> {
                    item { SectionHeader("Operateurs du Drive", "Personnages issus exclusivement du dossier Google Drive") }
                    if (operators.isEmpty()) {
                        item {
                            MissingAssetNotice(
                                icon = Icons.Rounded.Person,
                                title = "Aucun operateur detecte",
                                description = "Scannez le dossier Google Drive officiel pour lister vos modeles de personnages. Aucun personnage fictif n'est affiche.",
                            )
                        }
                    } else {
                        items(operators, key = { it.driveFileId }) { asset ->
                            val selected = profile?.selectedOperatorId == asset.driveFileId
                            TacticalCard(
                                modifier = Modifier.fillMaxWidth(),
                                borderColor = if (selected) NexusReadyGreen else MaterialTheme.colorScheme.outline,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(asset.name, style = MaterialTheme.typography.titleMedium, color = NexusTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            if (asset.sizeBytes > 0L) "${asset.formatExtension.uppercase()} • ${formatBytes(asset.sizeBytes)}"
                                            else "${asset.formatExtension.uppercase()} • Drive public",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NexusTextSecondary,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            TacticalBadge(
                                                if (!asset.bundledAssetPath.isNullOrBlank()) "INTEGRE APK"
                                                else if (asset.downloaded) "EN CACHE"
                                                else "A TELECHARGER",
                                                if (asset.isAvailableLocally) NexusReadyGreen else NexusRadarCyan,
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (!asset.isAvailableLocally) {
                                            OutlinedButton(
                                                onClick = { onDownloadAsset(asset) },
                                                modifier = Modifier.height(48.dp),
                                            ) {
                                                Text("DL", style = MaterialTheme.typography.labelLarge)
                                            }
                                        }
                                        Button(
                                            onClick = { onEquipOperator(asset.driveFileId, asset.name) },
                                            colors = ButtonDefaults.buttonColors(containerColor = if (selected) NexusReadyGreen else NexusBallisticOrange),
                                            modifier = Modifier.height(48.dp),
                                        ) {
                                            Text(if (selected) "EQUIPE" else "CHOISIR", style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                1 -> {
                    item { SectionHeader("Arsenal & Accessoires", "Armes chargees depuis le dossier Drive officiel") }
                    if (weapons.isEmpty()) {
                        item {
                            MissingAssetNotice(
                                icon = Icons.Rounded.GpsFixed,
                                title = "Aucune arme detectee sur Drive",
                                description = "Des que vos modeles d'armes et accessoires seront presents et scannes sur Google Drive, ils apparaitront ici avec leurs caracteristiques.",
                            )
                        }
                    } else {
                        items(weapons, key = { it.driveFileId }) { asset ->
                            val selected = profile?.selectedWeaponId == asset.driveFileId
                            TacticalCard(
                                modifier = Modifier.fillMaxWidth(),
                                borderColor = if (selected) NexusReadyGreen else MaterialTheme.colorScheme.outline,
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(asset.name, style = MaterialTheme.typography.titleMedium, color = NexusTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${asset.category.label} • ${asset.formatExtension.uppercase()} • ${formatBytes(asset.sizeBytes)}", style = MaterialTheme.typography.labelSmall, color = NexusTextSecondary)
                                        }
                                        TacticalBadge(if (selected) "ACTIVE" else asset.compatibility.label, if (selected) NexusReadyGreen else NexusRadarCyan)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = { onEquipWeapon(asset.driveFileId, asset.name) },
                                            modifier = Modifier.weight(1f).height(48.dp),
                                        ) { Text(if (selected) "EQUIPEE" else "EQUIPER") }
                                        OutlinedButton(
                                            onClick = { onAddAssetToInventory(asset, ItemRarity.RARE) },
                                            modifier = Modifier.weight(1f).height(48.dp),
                                        ) { Text("STOCKER INVENTAIRE") }
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    item { SectionHeader("Inventaire Joueur", "Persistance cloud Firebase Firestore (${inventory.size}/50)") }
                    if (inventory.isEmpty()) {
                        item {
                            MissingAssetNotice(
                                icon = Icons.Rounded.Backpack,
                                title = "Inventaire vide",
                                description = "Ajoutez des armes ou accessoires depuis le catalogue Drive ou l'onglet Arsenal pour les stocker dans votre sac tactique.",
                            )
                        }
                    } else {
                        items(inventory, key = { it.id }) { item ->
                            TacticalCard(
                                modifier = Modifier.fillMaxWidth(),
                                borderColor = if (item.equipped) NexusReadyGreen else MaterialTheme.colorScheme.outline,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.name, style = MaterialTheme.typography.titleMedium, color = NexusTextPrimary)
                                        Text("${item.category} • x${item.quantity} • ${ItemRarity.fromRaw(item.rarity).label}", style = MaterialTheme.typography.labelSmall, color = NexusTextSecondary)
                                    }
                                    Row {
                                        IconButton(onClick = { onToggleInventoryEquipped(item.id, !item.equipped) }) {
                                            Icon(
                                                Icons.Rounded.CheckCircle,
                                                contentDescription = "Equiper",
                                                tint = if (item.equipped) NexusReadyGreen else NexusTextSecondary,
                                            )
                                        }
                                        IconButton(onClick = { onRemoveInventoryItem(item.id) }) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Retirer", tint = NexusDangerRed)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
