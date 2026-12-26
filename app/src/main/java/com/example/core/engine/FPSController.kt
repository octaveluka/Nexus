package com.example.core.engine

import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class MovementStance {
    PARACHUTE,
    STAND,
    CROUCH,
    SLIDE,
}

data class FpsInputState(
    val moveX: Float = 0f, // -1..1
    val moveY: Float = 0f, // -1..1 (forward positive)
    val sprintRequested: Boolean = false,
    val jumpQueued: Boolean = false,
    val crouchActive: Boolean = false,
    val slideQueued: Boolean = false,
    val adsActive: Boolean = false,
)

/**
 * Hardened mobile FPS character controller engineered for zero stuck/jitter bugs:
 * - Accurate groundY + walkable rooftop/bridge supportY with smooth step-up
 * - Iterative 2-pass MTV cylinder/sphere-vs-AABB depenetration & smooth wall sliding
 * - Parachute collision avoidance (cannot land trapped inside a building)
 * - Thread-safe look deltas, jump buffer (0.14s), coyote time (0.12s), slide buffer (0.14s)
 * - NaN/Infinity guards on every position and velocity update
 */
class FPSController {
    @Volatile var posX: Float = 0f
    @Volatile var posY: Float = 24f
    @Volatile var posZ: Float = 0f
    @Volatile var velX: Float = 0f
    @Volatile var velY: Float = 0f
    @Volatile var velZ: Float = 0f

    @Volatile var yawDeg: Float = 180f
    @Volatile var pitchDeg: Float = -14f
    @Volatile var stance: MovementStance = MovementStance.PARACHUTE
    @Volatile var grounded: Boolean = false

    private val lookLock = Any()
    private var pendingLookDx: Float = 0f
    private var pendingLookDy: Float = 0f
    private var pendingLookSens: Float = 1.4f

    private val pendingJumpFlag = AtomicBoolean(false)
    private val pendingSlideFlag = AtomicBoolean(false)

    private var currentEyeHeight: Float = EYE_STAND
    private var coyoteTimer: Float = 0f
    private var jumpBufferTimer: Float = 0f
    private var slideBufferTimer: Float = 0f
    private var slideTimer: Float = 0f
    private var slideDirX: Float = 0f
    private var slideDirZ: Float = 0f
    private var headBobPhase: Float = 0f
    private var recoilPitchOffset: Float = 0f

    @Volatile var currentFovDeg: Float = BASE_FOV
        private set
    @Volatile var peakSpeedMps: Float = 0f
        private set

    fun queueJump() {
        pendingJumpFlag.set(true)
    }

    fun queueSlide() {
        pendingSlideFlag.set(true)
    }

    fun spawnOverBounds(bounds: Aabb, groundY: Float = bounds.minY) {
        posX = bounds.centerX
        posZ = bounds.centerZ
        val safeGround = if (groundY.isFinite()) groundY else bounds.minY
        val heightSpan = (bounds.maxY - safeGround).coerceIn(14f, 44f)
        posY = safeGround + heightSpan
        velX = 0f; velY = -8.2f; velZ = 0f
        yawDeg = 180f
        pitchDeg = -14f
        stance = MovementStance.PARACHUTE
        grounded = false
        coyoteTimer = 0f
        jumpBufferTimer = 0f
        slideBufferTimer = 0f
        slideTimer = 0f
        pendingJumpFlag.set(false)
        pendingSlideFlag.set(false)
        peakSpeedMps = 0f
        recoilPitchOffset = 0f
        currentEyeHeight = EYE_STAND
        synchronized(lookLock) {
            pendingLookDx = 0f
            pendingLookDy = 0f
        }
    }

    fun addLookDelta(dx: Float, dy: Float, sensitivity: Float) {
        if (!dx.isFinite() || !dy.isFinite()) return
        synchronized(lookLock) {
            pendingLookDx += dx.coerceIn(-220f, 220f)
            pendingLookDy += dy.coerceIn(-220f, 220f)
            pendingLookSens = sensitivity.coerceIn(0.3f, 4.0f)
        }
    }

    fun applyRecoil(kickDeg: Float) {
        val safe = kickDeg.coerceIn(0f, 10f)
        recoilPitchOffset = (recoilPitchOffset + safe).coerceAtMost(8f)
        pitchDeg = (pitchDeg + safe * 0.42f).coerceIn(-82f, 82f)
    }

    fun update(
        dtRaw: Float,
        input: FpsInputState,
        worldBounds: Aabb?,
        colliders: List<Aabb>,
        baseGroundY: Float? = null,
    ) {
        val dt = dtRaw.coerceIn(0.001f, 0.05f)

        // Apply buffered thread-safe look deltas atomically on GL thread
        val dx: Float; val dy: Float; val sens: Float
        synchronized(lookLock) {
            dx = pendingLookDx; dy = pendingLookDy; sens = pendingLookSens
            pendingLookDx = 0f; pendingLookDy = 0f
        }
        if (dx != 0f || dy != 0f) {
            val factor = sens * 0.145f
            yawDeg = normalizeYaw(yawDeg + dx * factor)
            pitchDeg = (pitchDeg - dy * factor).coerceIn(-82f, 82f)
        }

        // Consume thread-safe jump & slide requests into responsive mobile buffers
        if (input.jumpQueued || pendingJumpFlag.getAndSet(false)) {
            jumpBufferTimer = JUMP_BUFFER_SEC
        } else if (jumpBufferTimer > 0f) {
            jumpBufferTimer = (jumpBufferTimer - dt).coerceAtLeast(0f)
        }

        if (input.slideQueued || pendingSlideFlag.getAndSet(false)) {
            slideBufferTimer = SLIDE_BUFFER_SEC
        } else if (slideBufferTimer > 0f) {
            slideBufferTimer = (slideBufferTimer - dt).coerceAtLeast(0f)
        }

        val groundFloorY = baseGroundY ?: worldBounds?.minY ?: 0f
        val yawRad = (yawDeg * PI / 180.0).toFloat()
        val fwdX = sin(yawRad)
        val fwdZ = -cos(yawRad)
        val rightX = cos(yawRad)
        val rightZ = sin(yawRad)

        // Smooth recoil recovery
        recoilPitchOffset = (recoilPitchOffset - dt * 13f).coerceAtLeast(0f)

        // Clamp radial joystick vector so diagonal movement is never faster than cardinal
        val rawX = if (input.moveX.isFinite()) input.moveX else 0f
        val rawY = if (input.moveY.isFinite()) input.moveY else 0f
        val rawMag = sqrt(rawX * rawX + rawY * rawY)
        val inX = if (rawMag > 1f) rawX / rawMag else rawX
        val inY = if (rawMag > 1f) rawY / rawMag else rawY
        val moveMag = rawMag.coerceAtMost(1f)

        val wishX = fwdX * inY + rightX * inX
        val wishZ = fwdZ * inY + rightZ * inX

        // Parachute descent with full horizontal collision & rooftop landing safety
        if (stance == MovementStance.PARACHUTE) {
            val glideSpeed = 12.5f
            velX = lerp(velX, wishX * glideSpeed, dt * 6f)
            velZ = lerp(velZ, wishZ * glideSpeed, dt * 6f)
            velY = if (inY > 0.4f) -9.5f else -6.4f

            posX += velX * dt
            posZ += velZ * dt
            posY += velY * dt

            // Resolve horizontal penetration so parachute never lands inside a building wall
            resolveHorizontalDepenetration(colliders, posY, posY + EYE_STAND)
            clampToBounds(worldBounds)

            val supportY = findSupportY(posX, posZ, posY, groundFloorY, colliders, allowStepUp = 0.8f)
            if (posY <= supportY) {
                posY = supportY
                velY = 0f
                grounded = true
                coyoteTimer = COYOTE_TIME_SEC
                stance = MovementStance.STAND
                resolveHorizontalDepenetration(colliders, posY + STEP_HEIGHT, posY + EYE_STAND)
            }
            currentFovDeg = lerp(currentFovDeg, 84f, dt * 4f)
            sanitizeState(groundFloorY)
            return
        }

        // Update coyote time
        if (grounded) coyoteTimer = COYOTE_TIME_SEC
        else coyoteTimer = (coyoteTimer - dt).coerceAtLeast(0f)

        // Slide trigger (uses buffer so taps are never lost)
        if (slideBufferTimer > 0f && grounded && moveMag > 0.35f && stance != MovementStance.SLIDE) {
            stance = MovementStance.SLIDE
            slideTimer = 0.62f
            slideBufferTimer = 0f
            val len = sqrt(wishX * wishX + wishZ * wishZ).coerceAtLeast(0.001f)
            slideDirX = wishX / len
            slideDirZ = wishZ / len
        }

        val targetSpeed: Float
        when {
            stance == MovementStance.SLIDE -> {
                slideTimer -= dt
                val frac = (slideTimer / 0.62f).coerceIn(0.32f, 1f)
                targetSpeed = 11.4f * frac
                velX = slideDirX * targetSpeed
                velZ = slideDirZ * targetSpeed
                if (slideTimer <= 0f) {
                    stance = if (input.crouchActive) MovementStance.CROUCH else MovementStance.STAND
                }
            }
            input.crouchActive -> {
                stance = MovementStance.CROUCH
                targetSpeed = 3.6f
                val accel = if (grounded) 12f else 5f
                velX = lerp(velX, wishX * targetSpeed, dt * accel)
                velZ = lerp(velZ, wishZ * targetSpeed, dt * accel)
            }
            else -> {
                stance = MovementStance.STAND
                val sprinting = input.sprintRequested && inY > 0.45f && !input.adsActive
                targetSpeed = when {
                    input.adsActive -> 3.8f
                    sprinting -> 9.2f
                    else -> 6.2f
                }
                val accel = if (grounded) 13f else 4.5f
                velX = lerp(velX, wishX * targetSpeed, dt * accel)
                velZ = lerp(velZ, wishZ * targetSpeed, dt * accel)
            }
        }

        // Responsive jump with coyote time + jump buffer
        if (jumpBufferTimer > 0f && coyoteTimer > 0f) {
            velY = JUMP_VELOCITY
            grounded = false
            coyoteTimer = 0f
            jumpBufferTimer = 0f
            stance = MovementStance.STAND
        }

        velY = (velY - GRAVITY * dt).coerceAtLeast(-42f)

        val targetEye = when (stance) {
            MovementStance.CROUCH -> EYE_CROUCH
            MovementStance.SLIDE -> EYE_SLIDE
            else -> EYE_STAND
        }
        currentEyeHeight = lerp(currentEyeHeight, targetEye, dt * 12f)

        // Sub-step horizontal movement to eliminate tunneling through thin walls
        val moveDist = sqrt(velX * velX + velZ * velZ) * dt
        val subSteps = if (moveDist > PLAYER_RADIUS * 0.6f) 2 else 1
        val subDt = dt / subSteps
        for (s in 0 until subSteps) {
            posX += velX * subDt
            posZ += velZ * subDt
            resolveHorizontalDepenetration(colliders, posY + STEP_HEIGHT, posY + currentEyeHeight)
            clampToBounds(worldBounds)
        }

        // Vertical motion with walkable roof/bridge support detection
        val nextY = posY + velY * dt
        val supportY = findSupportY(posX, posZ, posY, groundFloorY, colliders, allowStepUp = if (grounded) STEP_HEIGHT else 0.12f)
        if (nextY <= supportY && velY <= 0f) {
            posY = supportY
            velY = 0f
            grounded = true
        } else if (grounded && (posY - supportY) in 0f..STEP_HEIGHT && velY <= 0f) {
            // Smoothly stick to small downward steps/ramps
            posY = supportY
            velY = 0f
        } else {
            posY = nextY
            grounded = false
        }

        // Ceiling check so player cannot jump through overhangs
        if (velY > 0f) {
            val topY = posY + currentEyeHeight + 0.15f
            for (box in colliders) {
                if (box.containsXZ(posX, posZ) && posY < box.minY && topY > box.minY) {
                    posY = box.minY - currentEyeHeight - 0.15f
                    velY = 0f
                    break
                }
            }
        }

        val horizSpeed = sqrt(velX * velX + velZ * velZ)
        if (horizSpeed > peakSpeedMps && horizSpeed.isFinite()) peakSpeedMps = horizSpeed
        if (grounded && horizSpeed > 1f && stance != MovementStance.SLIDE) {
            headBobPhase += dt * horizSpeed * 1.9f
        }

        val targetFov = when {
            input.adsActive -> ADS_FOV
            stance == MovementStance.SLIDE -> SLIDE_FOV
            input.sprintRequested && inY > 0.45f -> SPRINT_FOV
            else -> BASE_FOV
        }
        currentFovDeg = lerp(currentFovDeg, targetFov, dt * 9f)
        sanitizeState(groundFloorY)
    }

    /**
     * Iterative 2-pass Minimum Translation Vector (MTV) depenetration in XZ plane.
     * Eliminates corner snagging & lets player slide smoothly along angled/flat walls.
     */
    private fun resolveHorizontalDepenetration(colliders: List<Aabb>, bottomY: Float, topY: Float) {
        for (pass in 0 until 2) {
            var anyHit = false
            for (box in colliders) {
                if (topY <= box.minY || bottomY >= box.maxY) continue
                val closestX = posX.coerceIn(box.minX, box.maxX)
                val closestZ = posZ.coerceIn(box.minZ, box.maxZ)
                val dx = posX - closestX
                val dz = posZ - closestZ
                val distSq = dx * dx + dz * dz
                if (distSq >= PLAYER_RADIUS * PLAYER_RADIUS) continue

                anyHit = true
                val nx: Float
                val nz: Float
                val pen: Float
                if (distSq > 1e-6f) {
                    val dist = sqrt(distSq)
                    nx = dx / dist
                    nz = dz / dist
                    pen = PLAYER_RADIUS - dist
                } else {
                    // Inside box interior: escape through nearest vertical wall face
                    val dL = abs(posX - box.minX)
                    val dR = abs(box.maxX - posX)
                    val dB = abs(posZ - box.minZ)
                    val dF = abs(box.maxZ - posZ)
                    val minD = minOf(dL, dR, dB, dF)
                    when (minD) {
                        dL -> { nx = -1f; nz = 0f; pen = PLAYER_RADIUS + dL }
                        dR -> { nx = 1f; nz = 0f; pen = PLAYER_RADIUS + dR }
                        dB -> { nx = 0f; nz = -1f; pen = PLAYER_RADIUS + dB }
                        else -> { nx = 0f; nz = 1f; pen = PLAYER_RADIUS + dF }
                    }
                }
                posX += nx * pen
                posZ += nz * pen

                // Smooth wall sliding: remove only inward normal velocity component
                val vn = velX * nx + velZ * nz
                if (vn < 0f) {
                    velX -= nx * vn
                    velZ -= nz * vn
                }
            }
            if (!anyHit) break
        }
    }

    private fun findSupportY(
        x: Float,
        z: Float,
        currentFeetY: Float,
        baseGroundY: Float,
        colliders: List<Aabb>,
        allowStepUp: Float,
    ): Float {
        var support = baseGroundY
        val pad = PLAYER_RADIUS * 0.55f
        for (box in colliders) {
            if (x >= box.minX - pad && x <= box.maxX + pad &&
                z >= box.minZ - pad && z <= box.maxZ + pad
            ) {
                val top = box.maxY
                if (top <= currentFeetY + allowStepUp && top > support) {
                    support = top
                }
            }
        }
        return support
    }

    private fun clampToBounds(worldBounds: Aabb?) {
        if (worldBounds == null) return
        val minX = worldBounds.minX + PLAYER_RADIUS
        val maxX = worldBounds.maxX - PLAYER_RADIUS
        val minZ = worldBounds.minZ + PLAYER_RADIUS
        val maxZ = worldBounds.maxZ - PLAYER_RADIUS
        if (minX < maxX) {
            if (posX < minX) { posX = minX; if (velX < 0f) velX = 0f }
            if (posX > maxX) { posX = maxX; if (velX > 0f) velX = 0f }
        }
        if (minZ < maxZ) {
            if (posZ < minZ) { posZ = minZ; if (velZ < 0f) velZ = 0f }
            if (posZ > maxZ) { posZ = maxZ; if (velZ > 0f) velZ = 0f }
        }
    }

    private fun sanitizeState(fallbackGroundY: Float) {
        if (!posX.isFinite() || !posY.isFinite() || !posZ.isFinite()) {
            posX = 0f; posY = fallbackGroundY + 2f; posZ = 0f
            velX = 0f; velY = 0f; velZ = 0f
        }
        if (!velX.isFinite() || !velY.isFinite() || !velZ.isFinite()) {
            velX = 0f; velY = 0f; velZ = 0f
        }
        if (!yawDeg.isFinite()) yawDeg = 0f
        if (!pitchDeg.isFinite()) pitchDeg = 0f
    }

    private fun normalizeYaw(angle: Float): Float {
        var a = angle % 360f
        if (a < 0f) a += 360f
        return a
    }

    fun position(): Vec3 = Vec3(posX, posY, posZ)

    fun velocity(): Vec3 = Vec3(velX, velY, velZ)

    fun eyePosition(): Vec3 {
        val bob = if (grounded && stance == MovementStance.STAND) sin(headBobPhase) * 0.045f else 0f
        return Vec3(posX, posY + currentEyeHeight + bob, posZ)
    }

    fun lookDirection(): Vec3 {
        val yawRad = (yawDeg * PI / 180.0).toFloat()
        val pitchRad = ((pitchDeg + recoilPitchOffset) * PI / 180.0).toFloat()
        val cosPitch = cos(pitchRad)
        return Vec3(
            sin(yawRad) * cosPitch,
            sin(pitchRad),
            -cos(yawRad) * cosPitch,
        ).normalized()
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)

    companion object {
        const val PLAYER_RADIUS = 0.45f
        private const val EYE_STAND = 1.68f
        private const val EYE_CROUCH = 1.08f
        private const val EYE_SLIDE = 0.78f
        private const val STEP_HEIGHT = 0.58f
        private const val GRAVITY = 21.5f
        private const val JUMP_VELOCITY = 7.8f
        private const val COYOTE_TIME_SEC = 0.12f
        private const val JUMP_BUFFER_SEC = 0.14f
        private const val SLIDE_BUFFER_SEC = 0.14f
        private const val BASE_FOV = 74f
        private const val SPRINT_FOV = 83f
        private const val SLIDE_FOV = 87f
        private const val ADS_FOV = 50f
    }
}
