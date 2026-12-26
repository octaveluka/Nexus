package com.example.ui.screens

import android.opengl.GLSurfaceView
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AdsClick
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.core.engine.BattleRoyaleSimulation
import com.example.core.engine.CombatHudSnapshot
import com.example.core.engine.FpsInputState
import com.example.core.engine.LoadedMapScene
import com.example.core.engine.LoadedWeaponModel
import com.example.core.engine.MovementStance
import com.example.core.engine.NexusGLRenderer
import com.example.core.engine.SpatialAudioEngine
import com.example.core.model.DriveAssetRecord
import com.example.core.model.GameMode
import com.example.core.model.GraphicsProfile
import com.example.core.model.HudLayoutConfig
import com.example.core.model.ItemRarity
import com.example.core.model.WeaponCategory
import com.example.ui.components.TacticalBadge
import com.example.ui.components.TacticalCard
import com.example.ui.theme.NexusBallisticOrange
import com.example.ui.theme.NexusBgDeep
import com.example.ui.theme.NexusDangerRed
import com.example.ui.theme.NexusRadarCyan
import com.example.ui.theme.NexusReadyGreen
import com.example.ui.theme.NexusTextPrimary
import com.example.ui.theme.NexusTextSecondary
import com.example.ui.theme.NexusWarningAmber
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@Composable
fun BattleScreen(
    mode: GameMode,
    loadedScene: LoadedMapScene?,
    loadedWeapons: Map<String, LoadedWeaponModel> = emptyMap(),
    isMapLoading: Boolean = false,
    driveAssets: List<DriveAssetRecord>,
    graphicsProfile: GraphicsProfile,
    sensitivity: Float,
    audioVolume: Float,
    hudLayout: HudLayoutConfig,
    mapDiagnostic: String,
    onExitBattle: (CombatHudSnapshot?) -> Unit,
    onOpenDriveSync: () -> Unit,
) {
    BackHandler { onExitBattle(null) }

    val view = LocalView.current
    val simulation = remember(mode) { BattleRoyaleSimulation(mode) }
    val audioEngine = remember { SpatialAudioEngine() }
    var hudSnapshot by remember { mutableStateOf(CombatHudSnapshot()) }

    val renderer = remember {
        NexusGLRenderer(
            simulation = simulation,
            onHudUpdate = { snap -> hudSnapshot = snap },
        )
    }

    var joyX by remember { mutableFloatStateOf(0f) }
    var joyY by remember { mutableFloatStateOf(0f) }
    var crouchActive by remember { mutableStateOf(false) }
    var adsActive by remember { mutableStateOf(false) }
    var sprintActive by remember { mutableStateOf(false) }
    var sprintLock by remember { mutableStateOf(false) }
    var fireHeld by remember { mutableStateOf(false) }

    LaunchedEffect(loadedScene) {
        if (loadedScene != null) {
            val weaponAssets = driveAssets
                .filter { it.category == com.example.core.model.AssetCategory.WEAPON }
                .map { it.driveFileId to it.name }
            simulation.configureForLoadedMap(loadedScene.worldBounds, weaponAssets, loadedScene.groundY)
            renderer.pendingScene = loadedScene
        } else {
            renderer.diagnosticMessage = mapDiagnostic.ifBlank {
                "Aucune carte originale chargee depuis Google Drive."
            }
        }
    }
    val activeWeaponAssetId = hudSnapshot.weapons.getOrNull(hudSnapshot.activeSlotIndex)?.driveAssetId.orEmpty()
    LaunchedEffect(loadedWeapons, activeWeaponAssetId) {
        val model = loadedWeapons[activeWeaponAssetId] ?: loadedWeapons.values.firstOrNull()
        if (model != null) {
            renderer.pendingWeapon = model
        }
    }
    LaunchedEffect(driveAssets, audioVolume) {
        audioEngine.masterVolume = audioVolume
        audioEngine.bindDriveAudioAssets(driveAssets)
    }
    LaunchedEffect(graphicsProfile) {
        renderer.graphicsProfile = graphicsProfile
    }
    LaunchedEffect(joyX, joyY, crouchActive, adsActive, sprintActive, sprintLock) {
        renderer.inputState = FpsInputState(
            moveX = joyX,
            moveY = if (sprintLock && joyY < 0.2f && !crouchActive && !adsActive) 1f else joyY,
            sprintRequested = sprintActive || sprintLock,
            jumpQueued = false,
            crouchActive = crouchActive,
            slideQueued = false,
            adsActive = adsActive,
        )
    }

    // Hold-to-fire full-auto loop firing at the real weapon's RPM
    LaunchedEffect(fireHeld, loadedScene) {
        val scene = loadedScene ?: return@LaunchedEffect
        while (fireHeld && !hudSnapshot.matchEnded) {
            val fired = simulation.tryFire(scene.colliders)
            if (fired) {
                renderer.triggerWeaponKick()
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                audioEngine.playCue("shot")
            }
            val rpm = simulation.weapons.getOrNull(simulation.activeSlotIndex)?.rpm?.coerceAtLeast(50) ?: 600
            val waitMs = (60_000L / rpm).coerceIn(55L, 700L)
            delay(waitMs)
        }
    }

    DisposableEffect(Unit) {
        onDispose { audioEngine.release() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NexusBgDeep),
    ) {
        // Real OpenGL ES 3.0 3D Viewport (Sky Dome + Original V6 City + Real Weapon GLB + Physics FX)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    setEGLContextClientVersion(3)
                    setRenderer(renderer)
                    renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                }
            },
        )

        // Full-screen smooth look surface (buttons & joystick consume their own pointer events first)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(sensitivity) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        simulation.controller.addLookDelta(dragAmount.x, dragAmount.y, sensitivity)
                    }
                }
        )

        // Honest loading/missing overlay
        if (loadedScene == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(NexusBgDeep.copy(alpha = 0.85f))
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                TacticalCard(borderColor = NexusWarningAmber, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = NexusWarningAmber, modifier = Modifier.size(40.dp))
                        Text(
                            if (isMapLoading) "CHARGEMENT DE LA CARTE ORIGINALE..." else "CARTE ORIGINALE NON CHARGEE",
                            style = MaterialTheme.typography.headlineMedium,
                            color = NexusTextPrimary,
                        )
                        if (isMapLoading) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = NexusBallisticOrange)
                        }
                        Text(
                            if (isMapLoading) {
                                "Lecture des 275 365 triangles et des textures de CARTE - Ville Complete V6 (.glb)..."
                            } else mapDiagnostic.ifBlank {
                                "Conformement a la regle de source unique, aucune carte de remplacement n'est generee. Scannez et telechargez la carte originale depuis Google Drive."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = NexusTextSecondary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onOpenDriveSync,
                                shape = CutCornerShape(6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = NexusBallisticOrange),
                                modifier = Modifier.height(48.dp).testTag("battle_open_drive_button"),
                            ) {
                                Icon(Icons.Rounded.CloudSync, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("OUVRIR DRIVE")
                            }
                            Button(
                                onClick = { onExitBattle(null) },
                                shape = CutCornerShape(6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = NexusBgDeep),
                                modifier = Modifier.height(48.dp),
                            ) {
                                Text("RETOUR LOBBY")
                            }
                        }
                    }
                }
            }
            return@Box
        }

        // Dynamic Tactical Crosshair + Hit-Marker X
        val moveSpread = hypot(joyX, joyY) * (if (sprintActive || sprintLock) 10f else 5f)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width * 0.5f, size.height * 0.5f)
            val gap = (if (adsActive) 4f else 10f + moveSpread)
            val arm = if (adsActive) 7f else 10f
            val color = if (hudSnapshot.hitMarkerFlash) NexusBallisticOrange else Color.White.copy(alpha = 0.90f)
            drawCircle(color, 2.2f, c)
            drawLine(color, Offset(c.x - gap - arm, c.y), Offset(c.x - gap, c.y), 2.8f)
            drawLine(color, Offset(c.x + gap, c.y), Offset(c.x + gap + arm, c.y), 2.8f)
            drawLine(color, Offset(c.x, c.y - gap - arm), Offset(c.x, c.y - gap), 2.8f)
            drawLine(color, Offset(c.x, c.y + gap), Offset(c.x, c.y + gap + arm), 2.8f)
            if (hudSnapshot.hitMarkerFlash) {
                val xIn = 6f; val xOut = 17f
                drawLine(NexusBallisticOrange, Offset(c.x - xOut, c.y - xOut), Offset(c.x - xIn, c.y - xIn), 3.2f)
                drawLine(NexusBallisticOrange, Offset(c.x + xIn, c.y - xIn), Offset(c.x + xOut, c.y - xOut), 3.2f)
                drawLine(NexusBallisticOrange, Offset(c.x - xOut, c.y + xOut), Offset(c.x - xIn, c.y + xIn), 3.2f)
                drawLine(NexusBallisticOrange, Offset(c.x + xIn, c.y + xIn), Offset(c.x + xOut, c.y + xOut), 3.2f)
            }
        }

        // Top Tactical Bar (Compact Telemetry + Live Safe-Zone / Loot Mini-Radar)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(
                    onClick = { onExitBattle(hudSnapshot) },
                    modifier = Modifier.background(NexusBgDeep.copy(alpha = 0.72f), CircleShape).testTag("battle_exit_button"),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Quitter la partie", tint = NexusTextPrimary)
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TacticalBadge("${hudSnapshot.fps} FPS", NexusReadyGreen)
                        TacticalBadge("PHYS ${hudSnapshot.physicsBodies}/${hudSnapshot.totalBounces}", NexusWarningAmber)
                        TacticalBadge(
                            if (hudSnapshot.insideSafeZone) "Z${hudSnapshot.zoneStage}" else "HORS ZONE",
                            if (hudSnapshot.insideSafeZone) NexusRadarCyan else NexusDangerRed,
                        )
                    }
                    Text(
                        "${hudSnapshot.stance.name} • Alt ${hudSnapshot.playerY.roundToInt()}m • ${hudSnapshot.triangleCount} tris",
                        style = MaterialTheme.typography.labelSmall,
                        color = NexusTextPrimary.copy(alpha = 0.85f),
                    )
                }
            }

            // Live Mini-Radar showing player heading, safe zone center/scale, and bouncing physics loot dots
            Canvas(
                modifier = Modifier
                    .size(80.dp)
                    .background(NexusBgDeep.copy(alpha = 0.72f), CircleShape)
                    .border(1.5.dp, NexusRadarCyan.copy(alpha = 0.65f), CircleShape)
            ) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val r = size.minDimension * 0.44f
                val radarRangeM = 120f
                drawCircle(NexusTextSecondary.copy(alpha = 0.28f), r * 0.55f, c, style = Stroke(1f))

                // Relative safe-zone perimeter
                val zDx = (hudSnapshot.zoneCenterX - hudSnapshot.playerX) / radarRangeM * r
                val zDz = (hudSnapshot.zoneCenterZ - hudSnapshot.playerZ) / radarRangeM * r
                val zRad = (hudSnapshot.zoneRadius / radarRangeM * r).coerceAtMost(r * 2.5f)
                drawCircle(NexusRadarCyan.copy(alpha = 0.55f), zRad, Offset(c.x + zDx, c.y + zDz), style = Stroke(1.8f))

                // Dynamic physics loot points projected onto radar
                for (loot in simulation.lootPoints) {
                    if (loot.collected) continue
                    val lx = ((loot.x - hudSnapshot.playerX) / radarRangeM * r)
                    val lz = ((loot.z - hudSnapshot.playerZ) / radarRangeM * r)
                    if (lx * lx + lz * lz > r * r) continue
                    val lColor = when (loot.rarity) {
                        ItemRarity.LEGENDARY -> Color(0xFFFFC720)
                        ItemRarity.EPIC -> Color(0xFFCC4DFF)
                        ItemRarity.RARE -> NexusRadarCyan
                        ItemRarity.COMMON -> Color.White
                    }
                    drawCircle(lColor, 3.6f, Offset(c.x + lx, c.y + lz))
                }

                // Player arrow
                val rad = Math.toRadians((hudSnapshot.playerYawDeg - 90f).toDouble())
                drawCircle(NexusBallisticOrange, 4.5f, c)
                drawLine(
                    NexusBallisticOrange,
                    c,
                    Offset(c.x + (cos(rad) * 16f).toFloat(), c.y + (sin(rad) * 16f).toFloat()),
                    3f,
                )
            }
        }

        // Nearby Loot Pickup Chip (centered above controls when close to a bouncing crate)
        if (hudSnapshot.nearbyLoot != null) {
            Button(
                onClick = {
                    simulation.interactNearbyLoot()
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    audioEngine.playCue("pickup")
                },
                colors = ButtonDefaults.buttonColors(containerColor = NexusWarningAmber),
                shape = CutCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(y = 110.dp)
                    .height(48.dp)
                    .testTag("battle_loot_interact"),
            ) {
                Text("RAMASSER : ${hudSnapshot.nearbyLoot?.label}", color = NexusBgDeep, style = MaterialTheme.typography.labelLarge)
            }
        }

        // Customizable Touch HUD Controls (DPI-accurate portrait positioning + Hold-to-Fire + Sprint Lock)
        val density = LocalDensity.current
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .alpha(hudLayout.globalOpacity.toFloat()),
        ) {
            val wPx = constraints.maxWidth.toFloat()
            val hPx = constraints.maxHeight.toFloat()
            val scale = hudLayout.globalScale.toFloat()

            // Virtual Joystick with Sprint Lock pill right above it
            val joySizeDp = (106f * scale).coerceAtLeast(84f)
            val joySizePx = with(density) { joySizeDp.dp.toPx() }
            val joyLeft = (wPx * hudLayout.joystickX.toFloat() - joySizePx * 0.5f).roundToInt()
                .coerceIn(10, (wPx - joySizePx - 10f).roundToInt().coerceAtLeast(10))
            val joyTop = (hPx * hudLayout.joystickY.toFloat() - joySizePx * 0.5f).roundToInt()
                .coerceIn(10, (hPx - joySizePx - 10f).roundToInt().coerceAtLeast(10))

            Box(
                modifier = Modifier
                    .offset { IntOffset(joyLeft, joyTop) }
                    .size(joySizeDp.dp)
                    .background(NexusBgDeep.copy(alpha = 0.48f), CircleShape)
                    .border(1.5.dp, if (sprintActive || sprintLock) NexusBallisticOrange else NexusRadarCyan.copy(alpha = 0.5f), CircleShape)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragEnd = { joyX = 0f; joyY = 0f; sprintActive = false },
                            onDragCancel = { joyX = 0f; joyY = 0f; sprintActive = false },
                            onDrag = { change, _ ->
                                change.consume()
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val maxR = cx.coerceAtLeast(1f)
                                val rawX = (change.position.x - cx) / maxR
                                val rawY = (cy - change.position.y) / maxR
                                val mag = sqrt(rawX * rawX + rawY * rawY)
                                joyX = if (mag > 1f) rawX / mag else rawX
                                joyY = if (mag > 1f) rawY / mag else rawY
                                sprintActive = joyY > 0.72f
                                if (joyY < -0.35f) sprintLock = false
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .offset((joyX * 26f).dp, (-joyY * 26f).dp)
                        .size(44.dp)
                        .background(
                            if (sprintActive || sprintLock) NexusBallisticOrange.copy(alpha = 0.78f)
                            else NexusRadarCyan.copy(alpha = 0.68f),
                            CircleShape,
                        )
                )
            }

            // Sprint Lock toggle chip
            HudActionButton(
                xFrac = hudLayout.joystickX.toFloat(),
                yFrac = (hudLayout.joystickY.toFloat() - 0.12f).coerceAtLeast(0.28f),
                wPx = wPx, hPx = hPx,
                sizeDp = (48f * scale).coerceAtLeast(48f),
                bgColor = if (sprintLock) NexusBallisticOrange else NexusBgDeep.copy(alpha = 0.72f),
                contentDescription = "Sprint auto",
                tag = "hud_sprint_button",
                onClick = { sprintLock = !sprintLock },
            ) { Icon(Icons.Rounded.DirectionsRun, contentDescription = null, tint = NexusTextPrimary) }

            // FULL-AUTO Hold-to-Fire Trigger
            val fireSizeDp = (72f * scale).coerceAtLeast(56f)
            val fireSizePx = with(density) { fireSizeDp.dp.toPx() }
            Surface(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (wPx * hudLayout.fireX.toFloat() - fireSizePx * 0.5f).roundToInt()
                                .coerceIn(8, (wPx - fireSizePx - 8f).roundToInt().coerceAtLeast(8)),
                            (hPx * hudLayout.fireY.toFloat() - fireSizePx * 0.5f).roundToInt()
                                .coerceIn(8, (hPx - fireSizePx - 8f).roundToInt().coerceAtLeast(8)),
                        )
                    }
                    .size(fireSizeDp.dp)
                    .testTag("hud_fire_button")
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                fireHeld = true
                                tryAwaitRelease()
                                fireHeld = false
                            }
                        )
                    },
                shape = CircleShape,
                color = if (fireHeld) NexusDangerRed else NexusBallisticOrange,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(if (fireHeld) "FEU" else "TIR", style = MaterialTheme.typography.titleMedium, color = NexusTextPrimary)
                }
            }

            // ADS
            HudActionButton(
                xFrac = hudLayout.adsX.toFloat(),
                yFrac = hudLayout.adsY.toFloat(),
                wPx = wPx, hPx = hPx,
                sizeDp = (52f * scale).coerceAtLeast(48f),
                bgColor = if (adsActive) NexusRadarCyan else NexusBgDeep.copy(alpha = 0.76f),
                contentDescription = "Viser",
                tag = "hud_ads_button",
                onClick = { adsActive = !adsActive },
            ) { Icon(Icons.Rounded.AdsClick, contentDescription = null, tint = NexusTextPrimary) }

            // Jump (thread-safe queued buffer)
            HudActionButton(
                xFrac = hudLayout.jumpX.toFloat(),
                yFrac = hudLayout.jumpY.toFloat(),
                wPx = wPx, hPx = hPx,
                sizeDp = (52f * scale).coerceAtLeast(48f),
                bgColor = NexusBgDeep.copy(alpha = 0.76f),
                contentDescription = "Sauter",
                tag = "hud_jump_button",
                onClick = {
                    simulation.controller.queueJump()
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                },
            ) { Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = null, tint = NexusTextPrimary) }

            // Crouch
            HudActionButton(
                xFrac = hudLayout.crouchX.toFloat(),
                yFrac = hudLayout.crouchY.toFloat(),
                wPx = wPx, hPx = hPx,
                sizeDp = (50f * scale).coerceAtLeast(48f),
                bgColor = if (crouchActive) NexusWarningAmber else NexusBgDeep.copy(alpha = 0.76f),
                contentDescription = "Accroupir",
                tag = "hud_crouch_button",
                onClick = { crouchActive = !crouchActive; if (crouchActive) sprintLock = false },
            ) { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = NexusTextPrimary) }

            // Slide (thread-safe queued buffer)
            HudActionButton(
                xFrac = hudLayout.slideX.toFloat(),
                yFrac = hudLayout.slideY.toFloat(),
                wPx = wPx, hPx = hPx,
                sizeDp = (50f * scale).coerceAtLeast(48f),
                bgColor = if (hudSnapshot.stance == MovementStance.SLIDE) NexusBallisticOrange else NexusBgDeep.copy(alpha = 0.76f),
                contentDescription = "Glissade",
                tag = "hud_slide_button",
                onClick = {
                    simulation.controller.queueSlide()
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                },
            ) { Text("GL", style = MaterialTheme.typography.labelLarge, color = NexusTextPrimary) }

            // Reload
            HudActionButton(
                xFrac = hudLayout.reloadX.toFloat(),
                yFrac = hudLayout.reloadY.toFloat(),
                wPx = wPx, hPx = hPx,
                sizeDp = (50f * scale).coerceAtLeast(48f),
                bgColor = if (hudSnapshot.reloading) NexusWarningAmber else NexusBgDeep.copy(alpha = 0.76f),
                contentDescription = "Recharger",
                tag = "hud_reload_button",
                onClick = {
                    simulation.startReload()
                    audioEngine.playCue("reload")
                },
            ) { Icon(Icons.Rounded.Autorenew, contentDescription = null, tint = NexusTextPrimary) }

            // Swap weapon cycle
            HudActionButton(
                xFrac = hudLayout.swapX.toFloat(),
                yFrac = hudLayout.swapY.toFloat(),
                wPx = wPx, hPx = hPx,
                sizeDp = (50f * scale).coerceAtLeast(48f),
                bgColor = NexusBgDeep.copy(alpha = 0.76f),
                contentDescription = "Changer d'arme",
                tag = "hud_swap_button",
                onClick = { simulation.swapWeapon() },
            ) { Icon(Icons.Rounded.SwapHoriz, contentDescription = null, tint = NexusTextPrimary) }
        }

        // Compact Non-Overlapping Bottom Dock: PV/Armor + Active Ammo + Quick 5-Weapon Switcher
        val activeWeapon = hudSnapshot.weapons.getOrNull(hudSnapshot.activeSlotIndex)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .background(NexusBgDeep.copy(alpha = 0.80f), CutCornerShape(8.dp))
                .border(1.dp, NexusRadarCyan.copy(alpha = 0.25f), CutCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.width(76.dp)) {
                        Text("PV ${hudSnapshot.health}", style = MaterialTheme.typography.labelSmall, color = NexusReadyGreen)
                        LinearProgressIndicator(
                            progress = { hudSnapshot.health / 100f },
                            color = NexusReadyGreen,
                            modifier = Modifier.fillMaxWidth().height(5.dp),
                        )
                    }
                    Column(modifier = Modifier.width(76.dp)) {
                        Text("ARM ${hudSnapshot.armor}", style = MaterialTheme.typography.labelSmall, color = NexusRadarCyan)
                        LinearProgressIndicator(
                            progress = { hudSnapshot.armor / 100f },
                            color = NexusRadarCyan,
                            modifier = Modifier.fillMaxWidth().height(5.dp),
                        )
                    }
                }
                if (activeWeapon != null) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            "${activeWeapon.ammoInMag} / ${activeWeapon.reserveAmmo}",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (activeWeapon.ammoInMag <= activeWeapon.magSize / 4) NexusWarningAmber else NexusTextPrimary,
                        )
                        Text(
                            activeWeapon.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = NexusTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (hudSnapshot.reloading) {
                LinearProgressIndicator(
                    progress = { hudSnapshot.reloadProgress },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = NexusWarningAmber,
                )
            }
            if (hudSnapshot.weapons.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    hudSnapshot.weapons.forEachIndexed { idx, w ->
                        val active = idx == hudSnapshot.activeSlotIndex
                        val short = when (w.category) {
                            WeaponCategory.ASSAULT_RIFLE -> "AR"
                            WeaponCategory.SMG -> "SMG"
                            WeaponCategory.SHOTGUN -> "PMP"
                            WeaponCategory.SNIPER -> "SNP"
                            WeaponCategory.PISTOL -> "PST"
                            else -> "W${idx + 1}"
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clickable { simulation.selectWeaponSlot(idx) }
                                .testTag("weapon_slot_$idx"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(34.dp),
                                shape = CutCornerShape(4.dp),
                                color = if (active) NexusBallisticOrange else Color(0xFF1A222C),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        short,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (active) NexusBgDeep else NexusTextPrimary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // End of match overlay
        if (hudSnapshot.matchEnded) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(NexusBgDeep.copy(alpha = 0.84f))
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                TacticalCard(borderColor = NexusBallisticOrange) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("FIN DE PARTIE", style = MaterialTheme.typography.displayMedium, color = NexusBallisticOrange)
                        Text(
                            "Top ${hudSnapshot.placement} • Survie ${hudSnapshot.survivalSeconds}s • ${hudSnapshot.eliminations} elim.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = NexusTextPrimary,
                        )
                        Button(
                            onClick = { onExitBattle(hudSnapshot) },
                            colors = ButtonDefaults.buttonColors(containerColor = NexusBallisticOrange),
                            modifier = Modifier.height(48.dp),
                        ) {
                            Text("ENREGISTRER & RETOUR LOBBY")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HudActionButton(
    xFrac: Float,
    yFrac: Float,
    wPx: Float,
    hPx: Float,
    sizeDp: Float,
    bgColor: Color,
    contentDescription: String,
    tag: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val sizePx = with(LocalDensity.current) { sizeDp.dp.toPx() }
    Surface(
        modifier = Modifier
            .offset {
                IntOffset(
                    (wPx * xFrac - sizePx * 0.5f).roundToInt()
                        .coerceIn(8, (wPx - sizePx - 8f).roundToInt().coerceAtLeast(8)),
                    (hPx * yFrac - sizePx * 0.5f).roundToInt()
                        .coerceIn(8, (hPx - sizePx - 8f).roundToInt().coerceAtLeast(8)),
                )
            }
            .size(sizeDp.dp)
            .semantics { this.contentDescription = contentDescription }
            .testTag(tag)
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = bgColor,
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}
