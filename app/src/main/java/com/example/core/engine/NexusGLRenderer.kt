package com.example.core.engine

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.example.core.model.GraphicsProfile
import com.example.core.model.ItemRarity
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

private class GpuMeshTemplate(
    val vboId: Int,
    val iboId: Int,
    val indexOrVertexCount: Int,
    val isIndexed: Boolean,
    val r: Float,
    val g: Float,
    val b: Float,
    val textureId: Int,
    val doubleSided: Boolean,
)

class NexusGLRenderer(
    private val simulation: BattleRoyaleSimulation,
    private val onHudUpdate: (CombatHudSnapshot) -> Unit,
) : GLSurfaceView.Renderer {

    @Volatile var inputState: FpsInputState = FpsInputState()
    @Volatile var graphicsProfile: GraphicsProfile = GraphicsProfile.HIGH
    @Volatile var pendingScene: LoadedMapScene? = null
    @Volatile var pendingWeapon: LoadedWeaponModel? = null
    @Volatile var diagnosticMessage: String = "Aucune carte originale chargee depuis Google Drive."

    private var meshProgram: Int = 0
    private var ringProgram: Int = 0
    private var skyProgram: Int = 0
    private var activeScene: LoadedMapScene? = null
    private var activeWeapon: LoadedWeaponModel? = null

    private val gpuTemplates = mutableListOf<GpuMeshTemplate>()
    private val gpuWeaponTemplates = mutableListOf<GpuMeshTemplate>()
    private val uploadedSceneTexIds = mutableListOf<Int>()

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val viewProjMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val weaponProjMatrix = FloatArray(16)
    private val weaponModelMatrix = FloatArray(16)
    private val weaponMvpMatrix = FloatArray(16)

    private var widthPx: Int = 1
    private var heightPx: Int = 1
    private var lastFrameNs: Long = 0L
    private var fpsAccumTime: Float = 0f
    private var fpsFrames: Int = 0
    private var currentFps: Int = 0
    private var hudEmitAccum: Float = 0f
    private var ringBuffer: FloatBuffer? = null
    private var zoneWallBuffer: FloatBuffer? = null
    private var lineBuffer: FloatBuffer? = null
    private var skyBuffer: FloatBuffer? = null
    private var muzzleBuffer: FloatBuffer? = null

    @Volatile private var recoilAnim: Float = 0f
    @Volatile private var muzzleFlashAnim: Float = 0f
    private var adsBlend: Float = 0f
    private var reloadTilt: Float = 0f
    private var bobTime: Float = 0f
    private var worldTime: Float = 0f

    private var uMvpLoc = -1
    private var uModelLoc = -1
    private var uSunDirLoc = -1
    private var uBaseColorLoc = -1
    private var uCamPosLoc = -1
    private var uFogColorLoc = -1
    private var uFogEndLoc = -1
    private var uHasTexLoc = -1
    private var uAlbedoTexLoc = -1
    private var uQualityLoc = -1

    private var rMvpLoc = -1
    private var rColorLoc = -1

    private var sCamFwdLoc = -1
    private var sCamRightLoc = -1
    private var sCamUpLoc = -1
    private var sSunDirLoc = -1
    private var sTanHalfFovLoc = -1
    private var sAspectLoc = -1

    fun triggerWeaponKick() {
        recoilAnim = 1f
        muzzleFlashAnim = 1f
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glClearColor(0.61f, 0.835f, 0.941f, 1f)

        meshProgram = ShaderPrograms.compileProgram(ShaderPrograms.MESH_VERT, ShaderPrograms.MESH_FRAG)
        uMvpLoc = GLES30.glGetUniformLocation(meshProgram, "uMvp")
        uModelLoc = GLES30.glGetUniformLocation(meshProgram, "uModel")
        uSunDirLoc = GLES30.glGetUniformLocation(meshProgram, "uSunDir")
        uBaseColorLoc = GLES30.glGetUniformLocation(meshProgram, "uBaseColor")
        uCamPosLoc = GLES30.glGetUniformLocation(meshProgram, "uCameraPos")
        uFogColorLoc = GLES30.glGetUniformLocation(meshProgram, "uFogColor")
        uFogEndLoc = GLES30.glGetUniformLocation(meshProgram, "uFogEnd")
        uHasTexLoc = GLES30.glGetUniformLocation(meshProgram, "uHasTexture")
        uAlbedoTexLoc = GLES30.glGetUniformLocation(meshProgram, "uAlbedoTex")
        uQualityLoc = GLES30.glGetUniformLocation(meshProgram, "uQualityLevel")

        ringProgram = ShaderPrograms.compileProgram(ShaderPrograms.RING_VERT, ShaderPrograms.RING_FRAG)
        rMvpLoc = GLES30.glGetUniformLocation(ringProgram, "uMvp")
        rColorLoc = GLES30.glGetUniformLocation(ringProgram, "uColor")

        skyProgram = ShaderPrograms.compileProgram(ShaderPrograms.SKY_VERT, ShaderPrograms.SKY_FRAG)
        sCamFwdLoc = GLES30.glGetUniformLocation(skyProgram, "uCamForward")
        sCamRightLoc = GLES30.glGetUniformLocation(skyProgram, "uCamRight")
        sCamUpLoc = GLES30.glGetUniformLocation(skyProgram, "uCamUp")
        sSunDirLoc = GLES30.glGetUniformLocation(skyProgram, "uSunDir")
        sTanHalfFovLoc = GLES30.glGetUniformLocation(skyProgram, "uTanHalfFov")
        sAspectLoc = GLES30.glGetUniformLocation(skyProgram, "uAspect")

        ringBuffer = ByteBuffer.allocateDirect((RING_SEGMENTS + 1) * 3 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        zoneWallBuffer = ByteBuffer.allocateDirect((RING_SEGMENTS + 1) * 2 * 3 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        lineBuffer = ByteBuffer.allocateDirect(MAX_LINE_VERTS * 3 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        muzzleBuffer = ByteBuffer.allocateDirect(12 * 3 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()

        val skyQuad = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        skyBuffer = ByteBuffer.allocateDirect(skyQuad.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(skyQuad).position(0)
            }

        lastFrameNs = System.nanoTime()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        widthPx = width.coerceAtLeast(1)
        heightPx = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, widthPx, heightPx)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = ((now - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        lastFrameNs = now
        worldTime += dt

        fpsAccumTime += dt
        fpsFrames++
        if (fpsAccumTime >= 0.5f) {
            currentFps = (fpsFrames / fpsAccumTime).toInt()
            fpsAccumTime = 0f
            fpsFrames = 0
        }

        recoilAnim = (recoilAnim - dt * 8.5f).coerceAtLeast(0f)
        muzzleFlashAnim = (muzzleFlashAnim - dt * 22f).coerceAtLeast(0f)
        val adsTarget = if (inputState.adsActive) 1f else 0f
        adsBlend += (adsTarget - adsBlend) * (dt * 14f).coerceIn(0f, 1f)
        val reloadTarget = if (simulation.isReloading) 1f else 0f
        reloadTilt += (reloadTarget - reloadTilt) * (dt * 10f).coerceIn(0f, 1f)

        val moveSpeed = sqrt(inputState.moveX * inputState.moveX + inputState.moveY * inputState.moveY)
        if (moveSpeed > 0.1f && simulation.controller.grounded) {
            bobTime += dt * (if (inputState.sprintRequested) 12.5f else 8.5f)
        }

        // Upload real Drive map scene & weapon GLB via GPU VBOs once
        val queued = pendingScene
        if (queued != null && queued !== activeScene) uploadScene(queued)
        val queuedWep = pendingWeapon
        if (queuedWep != null && queuedWep !== activeWeapon) uploadWeapon(queuedWep)

        val scene = activeScene
        simulation.step(dt, inputState, scene?.worldBounds, scene?.colliders.orEmpty(), scene?.groundY)

        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val aspect = widthPx.toFloat() / heightPx.toFloat()
        val profile = graphicsProfile
        val effectiveDrawDist = maxOf(profile.drawDistance * 2.6f, 950f)
        val portraitFovBoost = if (aspect < 0.85f) 10f else 0f
        val activeFov = simulation.controller.currentFovDeg + portraitFovBoost

        val eye = simulation.controller.eyePosition()
        val fwd = simulation.controller.lookDirection()
        val worldUp = Vec3(0f, 1f, 0f)
        val right = fwd.cross(worldUp).normalized().let { if (it.length() > 0.01f) it else Vec3(1f, 0f, 0f) }
        val up = right.cross(fwd).normalized()

        // 1. Render bright daylight sky dome gradient + sun halo behind everything
        drawSkyDome(fwd, right, up, activeFov, aspect)

        // 2. Render real Battle Royale city map (carte_ville_complete_v6.glb)
        Mat4Helper.perspective(projMatrix, activeFov, aspect, 0.25f, effectiveDrawDist * 1.45f)
        Mat4Helper.lookAt(viewMatrix, eye, eye + fwd, worldUp)
        Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)

        if (scene != null && gpuTemplates.isNotEmpty() && meshProgram != 0) {
            GLES30.glUseProgram(meshProgram)
            GLES30.glUniform3f(uSunDirLoc, SUN_DIR.x, SUN_DIR.y, SUN_DIR.z)
            GLES30.glUniform3f(uCamPosLoc, eye.x, eye.y, eye.z)
            GLES30.glUniform3f(uFogColorLoc, 0.72f, 0.88f, 0.96f)
            GLES30.glUniform1f(uFogEndLoc, effectiveDrawDist)
            GLES30.glUniform1f(uQualityLoc, profile.shadowQuality.toFloat())
            GLES30.glUniform1i(uAlbedoTexLoc, 0)

            val cullDistSq = effectiveDrawDist * effectiveDrawDist
            for (inst in scene.instances) {
                val b = inst.worldBounds
                val isLargeGround = b.sizeX > 250f || b.sizeZ > 250f
                if (!isLargeGround) {
                    val dx = b.centerX - eye.x
                    val dz = b.centerZ - eye.z
                    if (dx * dx + dz * dz > cullDistSq) continue
                }
                Matrix.multiplyMM(mvpMatrix, 0, viewProjMatrix, 0, inst.worldMatrix, 0)
                GLES30.glUniformMatrix4fv(uModelLoc, 1, false, inst.worldMatrix, 0)
                GLES30.glUniformMatrix4fv(uMvpLoc, 1, false, mvpMatrix, 0)
                for (tIdx in inst.templateIndices) {
                    val gpu = gpuTemplates.getOrNull(tIdx) ?: continue
                    drawGpuTemplate(gpu)
                }
            }
            unbindMeshAttribs()

            // Towering translucent cyan Battle Royale safe-zone wall + floor ring
            drawZoneWallAndRing(
                cx = simulation.zoneCenterX,
                cy = scene.groundY + 0.6f,
                cz = simulation.zoneCenterZ,
                radius = simulation.zoneRadius,
            )

            // Real-time physics visuals (tracers, ricochet impacts, rarity-colored loot beacons)
            drawPhysicsVisuals()
        }

        // 3. Render real FPS weapon .glb viewmodel (portrait-safe framing + smooth ADS + reload tilt + muzzle flash)
        if (gpuWeaponTemplates.isNotEmpty() && meshProgram != 0) {
            GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
            GLES30.glUseProgram(meshProgram)
            val isPortrait = aspect < 0.9f
            Mat4Helper.perspective(weaponProjMatrix, if (isPortrait) 68f else 58f, aspect, 0.05f, 10f)

            val swayAmp = 1f - adsBlend * 0.78f
            val bobX = cos(bobTime) * 0.009f * swayAmp
            val bobY = sin(bobTime * 2f) * 0.007f * swayAmp
            val hipX = if (isPortrait) 0.11f else 0.22f
            val hipY = if (isPortrait) -0.21f else -0.19f
            val hipZ = if (isPortrait) -0.50f else -0.44f
            val adsZ = if (isPortrait) -0.38f else -0.33f

            val wx = hipX + (0f - hipX) * adsBlend + bobX
            val wy = hipY + (-0.105f - hipY) * adsBlend + bobY + recoilAnim * 0.015f - reloadTilt * 0.09f
            val wz = hipZ + (adsZ - hipZ) * adsBlend + recoilAnim * 0.058f

            val weaponScale = if (isPortrait) 0.50f else 0.58f
            Matrix.setIdentityM(weaponModelMatrix, 0)
            Matrix.translateM(weaponModelMatrix, 0, wx, wy, wz)
            Matrix.rotateM(weaponModelMatrix, 0, 180f, 0f, 1f, 0f)
            Matrix.rotateM(weaponModelMatrix, 0, -recoilAnim * 5.2f + reloadTilt * 24f, 1f, 0f, 0f)
            Matrix.rotateM(weaponModelMatrix, 0, reloadTilt * -22f, 0f, 0f, 1f)
            Matrix.scaleM(weaponModelMatrix, 0, weaponScale, weaponScale, weaponScale)
            Matrix.multiplyMM(weaponMvpMatrix, 0, weaponProjMatrix, 0, weaponModelMatrix, 0)

            GLES30.glUniformMatrix4fv(uModelLoc, 1, false, weaponModelMatrix, 0)
            GLES30.glUniformMatrix4fv(uMvpLoc, 1, false, weaponMvpMatrix, 0)
            GLES30.glUniform3f(uSunDirLoc, 0.35f, 0.78f, 0.55f)
            GLES30.glUniform3f(uCamPosLoc, 0f, 0f, 0f)
            GLES30.glUniform1f(uFogEndLoc, 9999f)
            GLES30.glUniform1f(uQualityLoc, 2f)

            for (gpu in gpuWeaponTemplates) {
                drawGpuTemplate(gpu)
            }
            unbindMeshAttribs()

            // Crisp muzzle flash star burst in view space when firing
            if (muzzleFlashAnim > 0.08f) {
                drawMuzzleFlash(wx, wy + 0.03f, wz - 0.38f, muzzleFlashAnim)
            }
        }

        hudEmitAccum += dt
        if (hudEmitAccum >= 0.08f) {
            hudEmitAccum = 0f
            onHudUpdate(
                simulation.snapshot(
                    fps = currentFps,
                    triangles = scene?.totalTriangles ?: 0,
                    mapLoaded = scene != null,
                    mapName = scene?.sourceFileName.orEmpty(),
                    mapFormat = scene?.format.orEmpty(),
                    diagnosticMessage = if (scene != null) "" else diagnosticMessage,
                )
            )
        }
    }

    private fun drawSkyDome(fwd: Vec3, right: Vec3, up: Vec3, fovDeg: Float, aspect: Float) {
        val buf = skyBuffer ?: return
        if (skyProgram == 0) return
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glUseProgram(skyProgram)
        GLES30.glUniform3f(sCamFwdLoc, fwd.x, fwd.y, fwd.z)
        GLES30.glUniform3f(sCamRightLoc, right.x, right.y, right.z)
        GLES30.glUniform3f(sCamUpLoc, up.x, up.y, up.z)
        GLES30.glUniform3f(sSunDirLoc, SUN_DIR.x, SUN_DIR.y, SUN_DIR.z)
        GLES30.glUniform1f(sTanHalfFovLoc, tan((fovDeg * 0.5f * PI / 180.0).toFloat()))
        GLES30.glUniform1f(sAspectLoc, aspect)
        buf.position(0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, buf)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
    }

    private fun drawMuzzleFlash(cx: Float, cy: Float, cz: Float, intensity: Float) {
        val buf = muzzleBuffer ?: return
        if (ringProgram == 0) return
        val s = 0.085f * intensity
        val diag = s * 0.72f
        val verts = floatArrayOf(
            cx - s, cy, cz, cx + s, cy, cz,
            cx, cy - s, cz, cx, cy + s, cz,
            cx - diag, cy - diag, cz, cx + diag, cy + diag, cz,
            cx - diag, cy + diag, cz, cx + diag, cy - diag, cz,
        )
        buf.position(0)
        buf.put(verts).position(0)
        GLES30.glUseProgram(ringProgram)
        GLES30.glUniformMatrix4fv(rMvpLoc, 1, false, weaponProjMatrix, 0)
        GLES30.glUniform4f(rColorLoc, 1f, 0.85f, 0.35f, (intensity * 0.95f).coerceIn(0f, 1f))
        GLES30.glLineWidth(5f)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, buf)
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, 8)
        GLES30.glDisableVertexAttribArray(0)
    }

    private fun drawZoneWallAndRing(cx: Float, cy: Float, cz: Float, radius: Float) {
        val rBuf = ringBuffer ?: return
        val wBuf = zoneWallBuffer ?: return
        if (ringProgram == 0) return

        val wallHeight = 140f
        rBuf.position(0)
        wBuf.position(0)
        for (i in 0..RING_SEGMENTS) {
            val angle = (i.toFloat() / RING_SEGMENTS) * (2f * PI.toFloat())
            val x = cx + cos(angle) * radius
            val z = cz + sin(angle) * radius
            rBuf.put(x); rBuf.put(cy + 0.6f); rBuf.put(z)
            wBuf.put(x); wBuf.put(cy); wBuf.put(z)
            wBuf.put(x); wBuf.put(cy + wallHeight); wBuf.put(z)
        }
        rBuf.position(0)
        wBuf.position(0)

        GLES30.glUseProgram(ringProgram)
        GLES30.glUniformMatrix4fv(rMvpLoc, 1, false, viewProjMatrix, 0)
        GLES30.glEnableVertexAttribArray(0)

        // Towering translucent cyan energy barrier
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(false)
        val pulse = 0.14f + sin(worldTime * 2.2f) * 0.03f
        GLES30.glUniform4f(rColorLoc, 0.0f, 0.88f, 1.0f, pulse)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, wBuf)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, (RING_SEGMENTS + 1) * 2)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_CULL_FACE)

        // Bright ground perimeter line
        GLES30.glUniform4f(rColorLoc, 0f, 0.96f, 1f, 0.95f)
        GLES30.glLineWidth(5f)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, rBuf)
        GLES30.glDrawArrays(GLES30.GL_LINE_STRIP, 0, RING_SEGMENTS + 1)
        GLES30.glDisableVertexAttribArray(0)
    }

    private fun drawPhysicsVisuals() {
        val buf = lineBuffer ?: return
        if (ringProgram == 0) return
        val world = simulation.physicsWorld
        GLES30.glUseProgram(ringProgram)
        GLES30.glUniformMatrix4fv(rMvpLoc, 1, false, viewProjMatrix, 0)
        GLES30.glLineWidth(3.5f)
        GLES30.glEnableVertexAttribArray(0)

        // Ballistic projectile tracers (warm orange-gold streaks)
        if (world.projectiles.isNotEmpty()) {
            buf.position(0)
            var vertCount = 0
            for (p in world.projectiles) {
                if (vertCount + 2 > MAX_LINE_VERTS) break
                val tail = p.position - p.velocity.normalized() * 3.8f
                buf.put(tail.x); buf.put(tail.y); buf.put(tail.z)
                buf.put(p.position.x); buf.put(p.position.y); buf.put(p.position.z)
                vertCount += 2
            }
            if (vertCount > 0) {
                buf.position(0)
                GLES30.glUniform4f(rColorLoc, 1f, 0.72f, 0.14f, 0.95f)
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, buf)
                GLES30.glDrawArrays(GLES30.GL_LINES, 0, vertCount)
            }
        }

        // Wall/ground ricochet impact normal sparks
        if (world.impacts.isNotEmpty()) {
            buf.position(0)
            var vertCount = 0
            for (imp in world.impacts) {
                if (vertCount + 2 > MAX_LINE_VERTS) break
                val tip = imp.position + imp.normal * (1.1f * imp.intensity)
                buf.put(imp.position.x); buf.put(imp.position.y); buf.put(imp.position.z)
                buf.put(tip.x); buf.put(tip.y); buf.put(tip.z)
                vertCount += 2
            }
            if (vertCount > 0) {
                buf.position(0)
                GLES30.glUniform4f(rColorLoc, 1f, 0.95f, 0.4f, 0.95f)
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, buf)
                GLES30.glDrawArrays(GLES30.GL_LINES, 0, vertCount)
            }
        }

        // Rarity-colored pulsing vertical beacons synced to real bouncing/rolling PhysicsBody loot items
        val lootById = simulation.lootPoints.associateBy { it.id }
        for (b in world.bodies) {
            val lp = lootById[b.id] ?: continue
            val (cr, cg, cb) = when (lp.rarity) {
                ItemRarity.LEGENDARY -> Triple(1.0f, 0.78f, 0.12f)
                ItemRarity.EPIC -> Triple(0.80f, 0.30f, 1.0f)
                ItemRarity.RARE -> Triple(0.0f, 0.92f, 1.0f)
                ItemRarity.COMMON -> Triple(0.92f, 0.96f, 0.98f)
            }
            val r = b.radius * 1.15f
            val c = b.position
            val bob = sin(worldTime * 3.5f + b.spinAngleRad) * 0.18f
            val spireTop = c.y + 4.8f + bob
            buf.position(0)
            buf.put(c.x - r); buf.put(c.y); buf.put(c.z); buf.put(c.x + r); buf.put(c.y); buf.put(c.z)
            buf.put(c.x); buf.put(c.y); buf.put(c.z - r); buf.put(c.x); buf.put(c.y); buf.put(c.z + r)
            buf.put(c.x); buf.put(c.y - r); buf.put(c.z); buf.put(c.x); buf.put(spireTop); buf.put(c.z)
            // Diamond halo
            val dY = c.y + 1.1f + bob
            buf.put(c.x - r); buf.put(dY); buf.put(c.z); buf.put(c.x); buf.put(dY); buf.put(c.z + r)
            buf.put(c.x); buf.put(dY); buf.put(c.z + r); buf.put(c.x + r); buf.put(dY); buf.put(c.z)
            buf.put(c.x + r); buf.put(dY); buf.put(c.z); buf.put(c.x); buf.put(dY); buf.put(c.z - r)
            buf.put(c.x); buf.put(dY); buf.put(c.z - r); buf.put(c.x - r); buf.put(dY); buf.put(c.z)
            buf.position(0)
            GLES30.glUniform4f(rColorLoc, cr, cg, cb, 0.94f)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, buf)
            GLES30.glDrawArrays(GLES30.GL_LINES, 0, 14)
        }

        GLES30.glDisableVertexAttribArray(0)
    }

    private fun drawGpuTemplate(gpu: GpuMeshTemplate) {
        if (gpu.doubleSided) GLES30.glDisable(GLES30.GL_CULL_FACE) else GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glUniform3f(uBaseColorLoc, gpu.r, gpu.g, gpu.b)
        if (gpu.textureId != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, gpu.textureId)
            GLES30.glUniform1f(uHasTexLoc, 1f)
        } else {
            GLES30.glUniform1f(uHasTexLoc, 0f)
        }
        val stride = 8 * 4
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gpu.vboId)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 6 * 4)
        if (gpu.isIndexed) {
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, gpu.iboId)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpu.indexOrVertexCount, GLES30.GL_UNSIGNED_INT, 0)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        } else {
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, gpu.indexOrVertexCount)
        }
    }

    private fun unbindMeshAttribs() {
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
    }

    private fun uploadScene(scene: LoadedMapScene) {
        releaseTemplates(gpuTemplates)
        if (uploadedSceneTexIds.isNotEmpty()) {
            val arr = uploadedSceneTexIds.toIntArray()
            GLES30.glDeleteTextures(arr.size, arr, 0)
            uploadedSceneTexIds.clear()
        }
        val highQuality = graphicsProfile == GraphicsProfile.HIGH || graphicsProfile == GraphicsProfile.ULTRA
        val imageTexCache = mutableMapOf<Int, Int>()
        for ((imgIdx, bytes) in scene.embeddedImages) {
            val tid = TextureLoader.loadFromBytes(bytes, highQuality)
            if (tid != 0) {
                imageTexCache[imgIdx] = tid
                uploadedSceneTexIds.add(tid)
            }
        }
        val fileTexCache = mutableMapOf<String, Int>()
        for (tpl in scene.templates) {
            val mat = scene.materials.getOrNull(tpl.materialIndex) ?: ParsedMaterial("default")
            val texId = when {
                mat.embeddedImageIndex >= 0 -> imageTexCache[mat.embeddedImageIndex] ?: 0
                mat.textureFile != null -> fileTexCache.getOrPut(mat.textureFile.absolutePath) {
                    TextureLoader.loadFromFile(mat.textureFile, highQuality).also {
                        if (it != 0) uploadedSceneTexIds.add(it)
                    }
                }
                else -> 0
            }
            gpuTemplates.add(uploadTemplateToVbo(tpl, mat, texId))
        }
        activeScene = scene
    }

    private fun uploadWeapon(weapon: LoadedWeaponModel) {
        releaseTemplates(gpuWeaponTemplates)
        for (tpl in weapon.templates) {
            val mat = weapon.materials.getOrNull(tpl.materialIndex) ?: ParsedMaterial("default")
            gpuWeaponTemplates.add(uploadTemplateToVbo(tpl, mat, textureId = 0))
        }
        activeWeapon = weapon
    }

    private fun uploadTemplateToVbo(tpl: ParsedMeshTemplate, mat: ParsedMaterial, textureId: Int): GpuMeshTemplate {
        val vboBuf = ByteBuffer.allocateDirect(tpl.vertices.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        vboBuf.put(tpl.vertices).position(0)
        val vboIds = IntArray(1)
        GLES30.glGenBuffers(1, vboIds, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboIds[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, tpl.vertices.size * 4, vboBuf, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        val idxArr = tpl.indices
        if (idxArr != null && idxArr.isNotEmpty()) {
            val iboBuf = ByteBuffer.allocateDirect(idxArr.size * 4)
                .order(ByteOrder.nativeOrder()).asIntBuffer()
            iboBuf.put(idxArr).position(0)
            val iboIds = IntArray(1)
            GLES30.glGenBuffers(1, iboIds, 0)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, iboIds[0])
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, idxArr.size * 4, iboBuf, GLES30.GL_STATIC_DRAW)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
            return GpuMeshTemplate(vboIds[0], iboIds[0], idxArr.size, true, mat.r, mat.g, mat.b, textureId, mat.doubleSided)
        }
        return GpuMeshTemplate(vboIds[0], 0, tpl.vertexCount, false, mat.r, mat.g, mat.b, textureId, mat.doubleSided)
    }

    private fun releaseTemplates(list: MutableList<GpuMeshTemplate>) {
        if (list.isEmpty()) return
        val vbos = list.map { it.vboId }.filter { it != 0 }.toIntArray()
        val ibos = list.map { it.iboId }.filter { it != 0 }.toIntArray()
        if (vbos.isNotEmpty()) GLES30.glDeleteBuffers(vbos.size, vbos, 0)
        if (ibos.isNotEmpty()) GLES30.glDeleteBuffers(ibos.size, ibos, 0)
        list.clear()
    }

    companion object {
        private const val RING_SEGMENTS = 64
        private const val MAX_LINE_VERTS = 256
        private val SUN_DIR = Vec3(0.42f, 0.78f, 0.44f).normalized()
    }
}
