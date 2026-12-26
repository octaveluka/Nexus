package com.example.core.engine

import com.example.core.model.GameMode
import com.example.core.model.ItemRarity
import com.example.core.model.WeaponCategory
import kotlin.math.hypot
import kotlin.math.sin

data class WeaponLoadoutSlot(
    val id: String,
    val name: String,
    val category: WeaponCategory,
    val damage: Int,
    val rpm: Int,
    val magSize: Int,
    val ammoInMag: Int,
    val reserveAmmo: Int,
    val reloadSeconds: Float,
    val recoilKick: Float,
    val driveAssetId: String = "",
)

data class LootDropPoint(
    val id: String,
    val label: String,
    val category: String,
    val rarity: ItemRarity,
    val x: Float,
    val y: Float,
    val z: Float,
    val collected: Boolean = false,
)

data class CombatHudSnapshot(
    val health: Int = 100,
    val maxHealth: Int = 100,
    val armor: Int = 50,
    val maxArmor: Int = 100,
    val stance: MovementStance = MovementStance.PARACHUTE,
    val activeSlotIndex: Int = 0,
    val weapons: List<WeaponLoadoutSlot> = emptyList(),
    val reloading: Boolean = false,
    val reloadProgress: Float = 0f,
    val zoneStage: Int = 1,
    val zoneRadius: Float = 120f,
    val zoneCenterX: Float = 0f,
    val zoneCenterZ: Float = 0f,
    val distanceToZone: Float = 0f,
    val insideSafeZone: Boolean = true,
    val survivalSeconds: Int = 0,
    val eliminations: Int = 0,
    val damageDealt: Int = 0,
    val aliveCount: Int = 100,
    val nearbyLoot: LootDropPoint? = null,
    val hitMarkerFlash: Boolean = false,
    val playerX: Float = 0f,
    val playerY: Float = 0f,
    val playerZ: Float = 0f,
    val playerYawDeg: Float = 0f,
    val fps: Int = 0,
    val triangleCount: Int = 0,
    val mapLoaded: Boolean = false,
    val mapName: String = "",
    val mapFormat: String = "",
    val diagnosticMessage: String = "",
    val matchEnded: Boolean = false,
    val placement: Int = 1,
    val peakSpeedMps: Float = 0f,
    val physicsBodies: Int = 0,
    val activeProjectiles: Int = 0,
    val totalBounces: Int = 0,
)

/**
 * Battle Royale gameplay & physics systems layered strictly around the original loaded map.
 * Never mutates or replaces the map geometry.
 */
class BattleRoyaleSimulation(
    val mode: GameMode = GameMode.SOLO,
) {
    val controller = FPSController()
    val physicsWorld = PhysicsWorld()

    var groundY: Float = 0f
        private set
    var health: Float = 100f
        private set
    var armor: Float = 50f
        private set
    var zoneCenterX: Float = 0f
        private set
    var zoneCenterZ: Float = 0f
        private set
    var zoneRadius: Float = 120f
        private set
    var zoneStage: Int = 1
        private set
    var survivalSeconds: Float = 0f
        private set
    var eliminations: Int = 0
        private set
    var damageDealt: Int = 0
        private set
    var aliveCount: Int = mode.maxPlayers
        private set
    var matchEnded: Boolean = false
        private set

    var activeSlotIndex: Int = 0
        private set
    var weapons: MutableList<WeaponLoadoutSlot> = mutableListOf(
        WeaponLoadoutSlot("slot_ar", "NF-Rifle (Base)", WeaponCategory.ASSAULT_RIFLE, 28, 650, 30, 30, 120, 1.85f, 1.35f),
        WeaponLoadoutSlot("slot_smg", "NF-SMG (Base)", WeaponCategory.SMG, 21, 860, 36, 36, 144, 1.45f, 0.95f),
        WeaponLoadoutSlot("slot_pistol", "NF-Sidearm (Base)", WeaponCategory.PISTOL, 32, 340, 12, 12, 48, 1.2f, 1.8f),
    )

    var lootPoints: MutableList<LootDropPoint> = mutableListOf()
        private set

    private var fireCooldown: Float = 0f
    private var reloadTimer: Float = 0f
    private var reloading: Boolean = false
    private var hitFlashTimer: Float = 0f
    private var zoneDamageAccum: Float = 0f
    private var initialRadius: Float = 120f

    fun configureForLoadedMap(
        worldBounds: Aabb,
        driveWeaponNames: List<Pair<String, String>>,
        groundY: Float = worldBounds.minY,
    ) {
        this.groundY = if (groundY.isFinite()) groundY else worldBounds.minY
        controller.spawnOverBounds(worldBounds, this.groundY)
        physicsWorld.clear()

        zoneCenterX = worldBounds.centerX
        zoneCenterZ = worldBounds.centerZ
        initialRadius = (maxOf(worldBounds.sizeX, worldBounds.sizeZ) * 0.50f).coerceAtLeast(25f)
        zoneRadius = initialRadius
        zoneStage = 1
        health = 100f
        armor = 50f
        survivalSeconds = 0f
        eliminations = 0
        damageDealt = 0
        aliveCount = mode.maxPlayers
        matchEnded = false

        // Map ALL real Drive FPS weapon files onto loadout slots with realistic stats
        if (driveWeaponNames.isNotEmpty()) {
            weapons = driveWeaponNames.take(5).map { (id, name) ->
                val clean = name.substringBeforeLast('.').replace("ARME FPS - ", "").replace(" (GLB)", "")
                val lower = clean.lowercase()
                when {
                    "pompe" in lower || "shotgun" in lower ->
                        WeaponLoadoutSlot(id, clean, WeaponCategory.SHOTGUN, 72, 85, 8, 8, 32, 2.2f, 3.6f, id)
                    "sniper" in lower ->
                        WeaponLoadoutSlot(id, clean, WeaponCategory.SNIPER, 95, 52, 5, 5, 25, 2.5f, 4.2f, id)
                    "mitrailleur" in lower || "smg" in lower ->
                        WeaponLoadoutSlot(id, clean, WeaponCategory.SMG, 21, 880, 36, 36, 144, 1.45f, 0.9f, id)
                    "pistolet" in lower || "pistol" in lower ->
                        WeaponLoadoutSlot(id, clean, WeaponCategory.PISTOL, 30, 380, 14, 14, 56, 1.15f, 1.6f, id)
                    else ->
                        WeaponLoadoutSlot(id, clean, WeaponCategory.ASSAULT_RIFLE, 29, 670, 30, 30, 120, 1.8f, 1.3f, id)
                }
            }.toMutableList()
            activeSlotIndex = 0
        }

        // Spawn dynamic physics-driven loot drops inside the real map's walkable footprint
        val rx = (worldBounds.sizeX * 0.14f).coerceIn(4f, 48f)
        val rz = (worldBounds.sizeZ * 0.14f).coerceIn(4f, 48f)
        val dropY = this.groundY + 5.5f
        lootPoints = mutableListOf(
            LootDropPoint("loot_armor_1", "Plaque d'armure Tactique", "ARMOR", ItemRarity.RARE, zoneCenterX + rx * 0.55f, dropY, zoneCenterZ + rz * 0.35f),
            LootDropPoint("loot_med_1", "Kit de soins rapide", "HEAL", ItemRarity.COMMON, zoneCenterX - rx * 0.45f, dropY + 1.2f, zoneCenterZ + rz * 0.45f),
            LootDropPoint("loot_ammo_1", "Caisse de munitions", "AMMO", ItemRarity.COMMON, zoneCenterX + rx * 0.2f, dropY + 0.6f, zoneCenterZ - rz * 0.4f),
            LootDropPoint("loot_mod_1", "Optique tactique", "ATTACHMENT", ItemRarity.EPIC, zoneCenterX - rx * 0.55f, dropY + 1.8f, zoneCenterZ - rz * 0.25f),
            LootDropPoint("loot_armor_2", "Armure Renforcee Niv.3", "ARMOR", ItemRarity.LEGENDARY, zoneCenterX, dropY + 2.4f, zoneCenterZ - rz * 0.55f),
        )
        lootPoints.forEachIndexed { idx, loot ->
            physicsWorld.addBody(
                PhysicsBody(
                    id = loot.id,
                    position = Vec3(loot.x, loot.y, loot.z),
                    velocity = Vec3(sin(idx * 1.4f) * 1.6f, 0f, (idx % 2 - 0.5f) * 1.2f),
                    mass = when (loot.category) {
                        "ARMOR" -> 1.8f
                        "AMMO" -> 2.2f
                        else -> 1.1f
                    },
                    radius = 0.48f,
                    restitution = 0.44f,
                    friction = 0.55f,
                )
            )
        }
    }

    fun step(
        dtRaw: Float,
        input: FpsInputState,
        worldBounds: Aabb?,
        colliders: List<Aabb>,
        groundYOverride: Float? = null,
    ) {
        if (matchEnded) return
        val dt = dtRaw.coerceIn(0.001f, 0.05f)
        val activeGroundY = groundYOverride ?: groundY
        survivalSeconds += dt
        if (fireCooldown > 0f) fireCooldown -= dt
        if (hitFlashTimer > 0f) hitFlashTimer -= dt

        controller.update(dt, input, worldBounds, colliders, activeGroundY)

        // Advance deterministic fixed-timestep rigid-body & ballistic physics world
        val projectileHit = physicsWorld.step(
            dtRaw = dt,
            groundY = activeGroundY,
            worldBounds = worldBounds,
            colliders = colliders,
            playerPos = controller.position(),
            playerVel = controller.velocity(),
            playerRadius = FPSController.PLAYER_RADIUS,
        )
        if (projectileHit) {
            hitFlashTimer = 0.09f
        }

        // Sync loot interaction points with live rigid-body positions
        for (i in lootPoints.indices) {
            val lp = lootPoints[i]
            if (lp.collected) continue
            val body = physicsWorld.bodies.firstOrNull { it.id == lp.id } ?: continue
            lootPoints[i] = lp.copy(x = body.position.x, y = body.position.y, z = body.position.z)
        }

        // Progressive safe zone contraction
        val shrinkRate = (initialRadius / 240f).coerceAtLeast(0.18f)
        val minRadius = (initialRadius * 0.08f).coerceAtLeast(5f)
        zoneRadius = (zoneRadius - shrinkRate * dt).coerceAtLeast(minRadius)
        zoneStage = (1 + ((1f - zoneRadius / initialRadius) * 5f).toInt()).coerceIn(1, 5)

        val dist = hypot(controller.posX - zoneCenterX, controller.posZ - zoneCenterZ)
        if (dist > zoneRadius) {
            zoneDamageAccum += dt * (2.5f + zoneStage * 1.6f)
            if (zoneDamageAccum >= 1f) {
                val dmg = zoneDamageAccum.toInt()
                zoneDamageAccum -= dmg
                health = (health - dmg).coerceAtLeast(0f)
                if (health <= 0f) matchEnded = true
            }
        } else {
            zoneDamageAccum = 0f
        }

        if (reloading) {
            val w = weapons[activeSlotIndex]
            reloadTimer += dt
            if (reloadTimer >= w.reloadSeconds) {
                val needed = w.magSize - w.ammoInMag
                val taken = minOf(needed, w.reserveAmmo)
                weapons[activeSlotIndex] = w.copy(
                    ammoInMag = w.ammoInMag + taken,
                    reserveAmmo = w.reserveAmmo - taken,
                )
                reloading = false
                reloadTimer = 0f
            }
        }
    }

    fun tryFire(colliders: List<Aabb>): Boolean {
        if (matchEnded || reloading || fireCooldown > 0f) return false
        val w = weapons.getOrNull(activeSlotIndex) ?: return false
        if (w.ammoInMag <= 0) {
            startReload()
            return false
        }
        weapons[activeSlotIndex] = w.copy(ammoInMag = w.ammoInMag - 1)
        fireCooldown = 60f / w.rpm.coerceAtLeast(30)
        controller.applyRecoil(w.recoilKick)

        val eye = controller.eyePosition()
        val dir = controller.lookDirection()
        val muzzleOrigin = eye + dir * 0.85f

        when (w.category) {
            WeaponCategory.SHOTGUN -> {
                // Multi-pellet spread with short-range ricochet
                val spreads = listOf(-0.04f, -0.02f, 0f, 0.02f, 0.04f)
                spreads.forEachIndexed { idx, sx ->
                    val sy = ((idx % 2) - 0.5f) * 0.025f
                    val pDir = (dir + Vec3(sx, sy, -sx * 0.5f)).normalized()
                    physicsWorld.spawnProjectile(muzzleOrigin, pDir, 125f, w.damage / 5, gravityScale = 0.7f, bounces = 1)
                }
            }
            WeaponCategory.SNIPER -> {
                physicsWorld.spawnProjectile(muzzleOrigin, dir, 260f, w.damage, gravityScale = 0.55f, bounces = 1)
            }
            WeaponCategory.SMG -> {
                physicsWorld.spawnProjectile(muzzleOrigin, dir, 145f, w.damage, gravityScale = 0.85f, bounces = 1)
            }
            WeaponCategory.PISTOL -> {
                physicsWorld.spawnProjectile(muzzleOrigin, dir, 130f, w.damage, gravityScale = 0.9f, bounces = 1)
            }
            else -> {
                physicsWorld.spawnProjectile(muzzleOrigin, dir, 185f, w.damage, gravityScale = 0.65f, bounces = 1)
            }
        }

        // Immediate structure proximity hit feedback for snappy reticle response
        if (colliders.any { it.rayDistance(eye, dir, 14f) != null }) {
            hitFlashTimer = 0.08f
        }
        return true
    }

    fun startReload() {
        if (reloading) return
        val w = weapons.getOrNull(activeSlotIndex) ?: return
        if (w.ammoInMag >= w.magSize || w.reserveAmmo <= 0) return
        reloading = true
        reloadTimer = 0f
    }

    fun swapWeapon() {
        if (weapons.size <= 1) return
        reloading = false
        reloadTimer = 0f
        activeSlotIndex = (activeSlotIndex + 1) % weapons.size
    }

    fun selectWeaponSlot(index: Int) {
        if (index !in weapons.indices || index == activeSlotIndex) return
        reloading = false
        reloadTimer = 0f
        activeSlotIndex = index
    }

    val isReloading: Boolean get() = reloading

    fun interactNearbyLoot(): LootDropPoint? {
        val loot = findNearbyLoot() ?: return null
        val idx = lootPoints.indexOfFirst { it.id == loot.id }
        if (idx >= 0) {
            lootPoints[idx] = loot.copy(collected = true)
            physicsWorld.removeBody(loot.id)
            when (loot.category) {
                "ARMOR" -> armor = (armor + 50f).coerceAtMost(100f)
                "HEAL" -> health = (health + 45f).coerceAtMost(100f)
                "AMMO" -> {
                    val w = weapons[activeSlotIndex]
                    weapons[activeSlotIndex] = w.copy(reserveAmmo = w.reserveAmmo + w.magSize * 2)
                }
            }
        }
        return loot
    }

    fun findNearbyLoot(): LootDropPoint? {
        return lootPoints.firstOrNull { !it.collected && hypot(it.x - controller.posX, it.z - controller.posZ) < 4.2f }
    }

    fun snapshot(
        fps: Int,
        triangles: Int,
        mapLoaded: Boolean,
        mapName: String,
        mapFormat: String,
        diagnosticMessage: String,
    ): CombatHudSnapshot {
        val dist = hypot(controller.posX - zoneCenterX, controller.posZ - zoneCenterZ)
        val w = weapons.getOrNull(activeSlotIndex)
        val reloadProg = if (reloading && w != null) (reloadTimer / w.reloadSeconds).coerceIn(0f, 1f) else 0f
        val phys = physicsWorld.telemetry()
        return CombatHudSnapshot(
            health = health.toInt(),
            armor = armor.toInt(),
            stance = controller.stance,
            activeSlotIndex = activeSlotIndex,
            weapons = weapons.toList(),
            reloading = reloading,
            reloadProgress = reloadProg,
            zoneStage = zoneStage,
            zoneRadius = zoneRadius,
            zoneCenterX = zoneCenterX,
            zoneCenterZ = zoneCenterZ,
            distanceToZone = dist,
            insideSafeZone = dist <= zoneRadius,
            survivalSeconds = survivalSeconds.toInt(),
            eliminations = eliminations,
            damageDealt = damageDealt,
            aliveCount = aliveCount,
            nearbyLoot = findNearbyLoot(),
            hitMarkerFlash = hitFlashTimer > 0f,
            playerX = controller.posX,
            playerY = controller.posY,
            playerZ = controller.posZ,
            playerYawDeg = controller.yawDeg,
            fps = fps,
            triangleCount = triangles,
            mapLoaded = mapLoaded,
            mapName = mapName,
            mapFormat = mapFormat,
            diagnosticMessage = diagnosticMessage,
            matchEnded = matchEnded,
            placement = if (health <= 0f) aliveCount.coerceIn(2, 100) else 1,
            peakSpeedMps = controller.peakSpeedMps,
            physicsBodies = phys.activeBodies,
            activeProjectiles = phys.activeProjectiles,
            totalBounces = phys.totalBounces,
        )
    }
}
