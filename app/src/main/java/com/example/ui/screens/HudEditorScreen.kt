package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.core.model.HudLayoutConfig
import com.example.ui.theme.NexusBallisticOrange
import com.example.ui.theme.NexusBgDeep
import com.example.ui.theme.NexusRadarCyan
import com.example.ui.theme.NexusSurface
import com.example.ui.theme.NexusSurfaceBorder
import com.example.ui.theme.NexusTextPrimary
import com.example.ui.theme.NexusTextSecondary
import kotlin.math.roundToInt

@Composable
fun HudEditorScreen(
    initialLayout: HudLayoutConfig,
    onSave: (HudLayoutConfig) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }
    var layout by remember(initialLayout) { mutableStateOf(initialLayout) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NexusBgDeep)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(NexusSurface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Retour", tint = NexusTextPrimary)
                }
                Text("EDITEUR HUD TACTILE", style = MaterialTheme.typography.titleLarge, color = NexusTextPrimary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(onClick = { layout = HudLayoutConfig() }, modifier = Modifier.testTag("hud_reset_button")) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = "Reinitialiser", tint = NexusRadarCyan)
                }
                Button(
                    onClick = { onSave(layout); onBack() },
                    shape = CutCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = NexusBallisticOrange),
                    modifier = Modifier.height(48.dp).testTag("hud_save_button"),
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("  SAUVER", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(10.dp)
                .border(1.dp, NexusSurfaceBorder, CutCornerShape(8.dp))
                .background(Color(0xFF0E151C), CutCornerShape(8.dp))
                .alpha(layout.globalOpacity.toFloat()),
        ) {
            val w = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val h = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            val s = layout.globalScale.toFloat()

            Text(
                "Glissez chaque commande pour personnaliser votre disposition",
                style = MaterialTheme.typography.labelSmall,
                color = NexusTextSecondary,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
            )

            DraggableHudChip("JOY", layout.joystickX, layout.joystickY, w, h, (88f * s).coerceAtLeast(48f), NexusRadarCyan) { nx, ny ->
                layout = layout.copy(joystickX = nx, joystickY = ny)
            }
            DraggableHudChip("TIR", layout.fireX, layout.fireY, w, h, (66f * s).coerceAtLeast(48f), NexusBallisticOrange) { nx, ny ->
                layout = layout.copy(fireX = nx, fireY = ny)
            }
            DraggableHudChip("VISER", layout.adsX, layout.adsY, w, h, (52f * s).coerceAtLeast(48f), NexusRadarCyan) { nx, ny ->
                layout = layout.copy(adsX = nx, adsY = ny)
            }
            DraggableHudChip("SAUT", layout.jumpX, layout.jumpY, w, h, (52f * s).coerceAtLeast(48f), NexusTextPrimary) { nx, ny ->
                layout = layout.copy(jumpX = nx, jumpY = ny)
            }
            DraggableHudChip("ACC", layout.crouchX, layout.crouchY, w, h, (50f * s).coerceAtLeast(48f), NexusTextPrimary) { nx, ny ->
                layout = layout.copy(crouchX = nx, crouchY = ny)
            }
            DraggableHudChip("GLIS", layout.slideX, layout.slideY, w, h, (50f * s).coerceAtLeast(48f), NexusBallisticOrange) { nx, ny ->
                layout = layout.copy(slideX = nx, slideY = ny)
            }
            DraggableHudChip("RECH", layout.reloadX, layout.reloadY, w, h, (50f * s).coerceAtLeast(48f), NexusTextPrimary) { nx, ny ->
                layout = layout.copy(reloadX = nx, reloadY = ny)
            }
            DraggableHudChip("ARME", layout.swapX, layout.swapY, w, h, (50f * s).coerceAtLeast(48f), NexusTextPrimary) { nx, ny ->
                layout = layout.copy(swapX = nx, swapY = ny)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(NexusSurface)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Taille des commandes : ${"%.0f".format(layout.globalScale * 100)}%", style = MaterialTheme.typography.labelMedium, color = NexusTextPrimary)
            Slider(
                value = layout.globalScale.toFloat(),
                onValueChange = { layout = layout.copy(globalScale = it.toDouble()) },
                valueRange = 0.75f..1.4f,
            )
            Text("Opacite : ${"%.0f".format(layout.globalOpacity * 100)}%", style = MaterialTheme.typography.labelMedium, color = NexusTextPrimary)
            Slider(
                value = layout.globalOpacity.toFloat(),
                onValueChange = { layout = layout.copy(globalOpacity = it.toDouble()) },
                valueRange = 0.35f..1.0f,
            )
        }
    }
}

@Composable
private fun DraggableHudChip(
    label: String,
    xFrac: Double,
    yFrac: Double,
    wPx: Float,
    hPx: Float,
    sizeDp: Float,
    accent: Color,
    onMove: (Double, Double) -> Unit,
) {
    val sizePx = with(LocalDensity.current) { sizeDp.dp.toPx() }
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    (wPx * xFrac.toFloat() - sizePx * 0.5f).roundToInt()
                        .coerceIn(8, (wPx - sizePx - 8f).roundToInt().coerceAtLeast(8)),
                    (hPx * yFrac.toFloat() - sizePx * 0.5f).roundToInt()
                        .coerceIn(8, (hPx - sizePx - 8f).roundToInt().coerceAtLeast(8)),
                )
            }
            .size(sizeDp.dp)
            .background(accent.copy(alpha = 0.25f), CircleShape)
            .border(1.5.dp, accent, CircleShape)
            .pointerInput(wPx, hPx) {
                detectDragGestures { change, drag ->
                    change.consume()
                    val nx = (xFrac + drag.x / wPx).coerceIn(0.06, 0.94)
                    val ny = (yFrac + drag.y / hPx).coerceIn(0.08, 0.92)
                    onMove(nx, ny)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = NexusTextPrimary)
    }
}
