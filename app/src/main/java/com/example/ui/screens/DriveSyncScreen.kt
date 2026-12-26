package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.drive.BundledAssetCatalog
import com.example.core.engine.LoadedMapScene
import com.example.core.model.AssetCategory
import com.example.core.model.CompatibilityStatus
import com.example.core.model.DriveAssetRecord
import com.example.core.model.DriveScanState
import com.example.core.model.NexusDriveConfig
import com.example.ui.components.MetricPill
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
import com.example.ui.theme.NexusWarningAmber
import com.example.ui.viewmodel.DriveAssetsViewModel

@Composable
fun DriveSyncScreen(
    driveViewModel: DriveAssetsViewModel,
    onRequestDriveAuthAndScan: () -> Unit,
    onLaunchMapPreview: () -> Unit,
    onAddAssetToInventory: (DriveAssetRecord) -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val scanState by driveViewModel.scanState.collectAsState()
    val selectedCategory by driveViewModel.selectedCategory.collectAsState()
    val searchQuery by driveViewModel.searchQuery.collectAsState()
    val loadedScene by driveViewModel.loadedMapScene.collectAsState()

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
                title = "Analyse Google Drive",
                subtitle = "Source unique obligatoire • ${NexusDriveConfig.MANDATORY_FOLDER_ID}",
                trailing = {
                    IconButton(
                        onClick = onRequestDriveAuthAndScan,
                        modifier = Modifier.testTag("drive_refresh_button"),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Rescanner Drive", tint = NexusRadarCyan)
                    }
                },
            )
        }

        item {
            TacticalCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = NexusBallisticOrange)
                        Text(
                            text = "Dossier Officiel NEXUS FRONT",
                            style = MaterialTheme.typography.titleLarge,
                            color = NexusTextPrimary,
                        )
                    }
                    Text(
                        text = "Aucun asset externe ni remplacement fictif n'est utilise. Autorisez Google Drive (lecture seule) pour analyser recursivement la carte originale et ses dependances.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NexusTextSecondary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onRequestDriveAuthAndScan,
                            shape = CutCornerShape(6.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = NexusBallisticOrange),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("drive_authorize_scan_button"),
                        ) {
                            Icon(Icons.Rounded.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("SCANNER DRIVE", style = MaterialTheme.typography.labelLarge)
                        }
                        if (scanState is DriveScanState.Ready) {
                            OutlinedButton(
                                onClick = { driveViewModel.downloadMapBundle() },
                                shape = CutCornerShape(6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("drive_download_map_bundle_button"),
                            ) {
                                Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("VERIFIER CARTE", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }

        when (val state = scanState) {
            is DriveScanState.Idle -> {
                item {
                    TacticalCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "En attente d'autorisation Google Drive. Aucun fichier n'a encore ete analyse.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NexusTextSecondary,
                        )
                    }
                }
            }
            is DriveScanState.Authorizing -> {
                item {
                    TacticalCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(state.message, style = MaterialTheme.typography.bodyLarge, color = NexusRadarCyan)
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = NexusRadarCyan)
                        }
                    }
                }
            }
            is DriveScanState.Scanning -> {
                item {
                    TacticalCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Scan recursif en cours...",
                                style = MaterialTheme.typography.titleLarge,
                                color = NexusRadarCyan,
                            )
                            Text(
                                "Dossiers : ${state.foldersVisited}  •  Fichiers indexes : ${state.filesIndexed}",
                                style = MaterialTheme.typography.labelMedium,
                                color = NexusTextPrimary,
                            )
                            Text(
                                "Dossier actif : ${state.currentFolder}",
                                style = MaterialTheme.typography.labelSmall,
                                color = NexusTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = NexusBallisticOrange)
                        }
                    }
                }
            }
            is DriveScanState.Downloading -> {
                item {
                    TacticalCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Telechargement (${state.completedCount + 1}/${state.totalCount}) : ${state.currentFileName}",
                                style = MaterialTheme.typography.bodyLarge,
                                color = NexusRadarCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            LinearProgressIndicator(
                                progress = { state.fileProgress },
                                modifier = Modifier.fillMaxWidth(),
                                color = NexusRadarCyan,
                            )
                        }
                    }
                }
            }
            is DriveScanState.Error -> {
                item {
                    TacticalCard(
                        modifier = Modifier.fillMaxWidth(),
                        borderColor = NexusDangerRed,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.Warning, contentDescription = null, tint = NexusDangerRed)
                                Text("Erreur Google Drive", style = MaterialTheme.typography.titleLarge, color = NexusDangerRed)
                            }
                            Text(state.message, style = MaterialTheme.typography.bodyMedium, color = NexusTextPrimary)
                            Button(
                                onClick = onRequestDriveAuthAndScan,
                                shape = CutCornerShape(6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = NexusDangerRed),
                                modifier = Modifier.height(48.dp),
                            ) {
                                Text("REESSAYER", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
            is DriveScanState.Ready -> {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MetricPill("Fichiers", "${state.report.totalFiles}", NexusRadarCyan, Modifier.weight(1f))
                        MetricPill("Dossiers", "${state.report.totalFolders}", NexusTextPrimary, Modifier.weight(1f))
                        MetricPill("Volume", formatBytes(state.report.totalSizeBytes), NexusBallisticOrange, Modifier.weight(1f))
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MetricPill("Natifs GL3", "${state.report.nativeReadyCount}", NexusReadyGreen, Modifier.weight(1f))
                        MetricPill("A convertir", "${state.report.requiresConversionCount}", NexusWarningAmber, Modifier.weight(1f))
                    }
                }
                item {
                    OriginalMapManifestCard(
                        manifest = state.mapManifest,
                        loadedScene = loadedScene,
                        onLaunchMapPreview = onLaunchMapPreview,
                    )
                }
                if (state.report.unresolvedDependencies.isNotEmpty() || state.report.missingCategories.isNotEmpty()) {
                    item {
                        TacticalCard(
                            modifier = Modifier.fillMaxWidth(),
                            borderColor = NexusWarningAmber.copy(alpha = 0.6f),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("RAPPORT DE DEPENDANCES & MANQUES", style = MaterialTheme.typography.labelLarge, color = NexusWarningAmber)
                                if (state.report.missingCategories.isNotEmpty()) {
                                    Text(
                                        "Categories absentes sur Drive : ${state.report.missingCategories.joinToString { it.label }}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = NexusTextSecondary,
                                    )
                                }
                                state.report.unresolvedDependencies.take(6).forEach { dep ->
                                    Text("• $dep", style = MaterialTheme.typography.labelSmall, color = NexusWarningAmber)
                                }
                            }
                        }
                    }
                }
                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = driveViewModel::setSearchQuery,
                        placeholder = { Text("Filtrer un asset, format, chemin...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("drive_search_input"),
                    )
                }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = selectedCategory == null,
                                onClick = { driveViewModel.selectCategory(null) },
                                label = { Text("Tous (${state.report.totalFiles})") },
                            )
                        }
                        items(state.report.categoryCounts.entries.toList()) { (cat, count) ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { driveViewModel.selectCategory(if (selectedCategory == cat) null else cat) },
                                label = { Text("${cat.label} ($count)") },
                            )
                        }
                    }
                }

                val filtered = state.assets.filter { asset ->
                    !asset.isFolder &&
                        (selectedCategory == null || asset.category == selectedCategory) &&
                        (searchQuery.isBlank() ||
                            asset.name.contains(searchQuery, ignoreCase = true) ||
                            asset.relativePath.contains(searchQuery, ignoreCase = true) ||
                            asset.formatExtension.contains(searchQuery, ignoreCase = true))
                }

                items(filtered, key = { it.driveFileId }) { asset ->
                    AssetCatalogRow(
                        asset = asset,
                        onDownload = { driveViewModel.downloadAsset(asset) },
                        onAddToInventory = { onAddAssetToInventory(asset) },
                    )
                }
            }
        }
    }
}

@Composable
private fun OriginalMapManifestCard(
    manifest: com.example.core.model.OriginalMapManifest,
    loadedScene: LoadedMapScene?,
    onLaunchMapPreview: () -> Unit,
) {
    val primary = manifest.primaryMapAsset
    val statusColor = when {
        loadedScene != null -> NexusReadyGreen
        manifest.nativeLoadable -> NexusRadarCyan
        else -> NexusWarningAmber
    }
    TacticalCard(modifier = Modifier.fillMaxWidth(), borderColor = statusColor.copy(alpha = 0.7f)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Map, contentDescription = null, tint = statusColor)
                    Text("CARTE BATTLE ROYALE ORIGINALE", style = MaterialTheme.typography.titleLarge, color = NexusTextPrimary)
                }
                TacticalBadge(
                    label = if (loadedScene != null) "CHARGEE" else if (manifest.nativeLoadable) "PRETE" else "EXPORT REQUIS",
                    accentColor = statusColor,
                )
            }
            if (primary != null) {
                Text(
                    "${primary.name} (${primary.formatExtension.uppercase()} • ${formatBytes(primary.sizeBytes)})",
                    style = MaterialTheme.typography.labelMedium,
                    color = NexusTextPrimary,
                )
                Text(primary.relativePath, style = MaterialTheme.typography.labelSmall, color = NexusTextSecondary)
            }
            val ctx = LocalContext.current
            val previewBitmap = androidx.compose.runtime.remember(ctx) {
                runCatching {
                    ctx.assets.open(BundledAssetCatalog.BUNDLED_MAP_PREVIEW_PATH).use {
                        BitmapFactory.decodeStream(it)?.asImageBitmap()
                    }
                }.getOrNull()
            }
            if (previewBitmap != null) {
                Image(
                    bitmap = previewBitmap,
                    contentDescription = "Rendu 3D officiel de la carte V6",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(CutCornerShape(6.dp)),
                )
            }
            Text(manifest.diagnosticNote, style = MaterialTheme.typography.bodyMedium, color = NexusTextSecondary)
            if (loadedScene != null) {
                Text(
                    "Modeles: ${loadedScene.templates.size} • Instances: ${loadedScene.drawInstanceCount} • Triangles: ${loadedScene.totalTriangles} • Colliders: ${loadedScene.colliders.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = NexusReadyGreen,
                )
                Button(
                    onClick = onLaunchMapPreview,
                    shape = CutCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = NexusReadyGreen),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("launch_loaded_map_button"),
                ) {
                    Text("EXPLORER LA CARTE EN FPS 3D", style = MaterialTheme.typography.labelLarge, color = NexusTextPrimary)
                }
            }
        }
    }
}

@Composable
private fun AssetCatalogRow(
    asset: DriveAssetRecord,
    onDownload: () -> Unit,
    onAddToInventory: () -> Unit,
) {
    val badgeColor = when (asset.compatibility) {
        CompatibilityStatus.NATIVE_READY -> NexusReadyGreen
        CompatibilityStatus.REQUIRES_CONVERSION -> NexusWarningAmber
        CompatibilityStatus.MISSING_DEPENDENCY -> NexusDangerRed
        CompatibilityStatus.METADATA_ONLY -> NexusRadarCyan
    }
    TacticalCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    asset.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = NexusTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${asset.category.label} • ${asset.formatExtension.uppercase()} • ${formatBytes(asset.sizeBytes)} • ${asset.dimensions}",
                    style = MaterialTheme.typography.labelSmall,
                    color = NexusTextSecondary,
                )
                Text(
                    "ID: ${asset.driveFileId.take(12)}... • ${asset.relativePath}",
                    style = MaterialTheme.typography.labelSmall,
                    color = NexusTextSecondary.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TacticalBadge(asset.compatibility.label, badgeColor)
                    if (!asset.bundledAssetPath.isNullOrBlank()) {
                        TacticalBadge("INTEGRE APK", NexusReadyGreen)
                    } else if (asset.downloaded) {
                        TacticalBadge("EN CACHE", NexusRadarCyan)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                IconButton(onClick = onDownload, modifier = Modifier.testTag("download_asset_${asset.driveFileId.take(8)}")) {
                    Icon(
                        imageVector = if (asset.isAvailableLocally) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                        contentDescription = if (asset.isAvailableLocally) "Disponible hors-ligne" else "Telecharger depuis Drive public",
                        tint = if (asset.isAvailableLocally) NexusReadyGreen else NexusRadarCyan,
                    )
                }
                if (asset.category in setOf(AssetCategory.WEAPON, AssetCategory.ATTACHMENT, AssetCategory.OPERATOR)) {
                    OutlinedButton(
                        onClick = onAddToInventory,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(48.dp),
                    ) {
                        Text("+ INV", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
