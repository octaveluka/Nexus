package com.example

import com.example.core.drive.AssetAnalyzer
import com.example.core.engine.Aabb
import com.example.core.engine.BattleRoyaleSimulation
import com.example.core.engine.FpsInputState
import com.example.core.engine.MovementStance
import com.example.core.firebase.AntiCheatValidator
import com.example.core.model.AssetCategory
import com.example.core.model.CompatibilityStatus
import com.example.core.model.DriveAssetRecord
import com.example.core.model.GameMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun assetAnalyzer_identifiesNativeMapAndMissingCategories() {
        val assets = listOf(
            DriveAssetRecord(
                driveFileId = "f1",
                name = "nexus_br_map.glb",
                relativePath = "Maps/nexus_br_map.glb",
                parentId = "root",
                mimeType = "model/gltf-binary",
                formatExtension = "glb",
                category = AssetCategory.MAP,
                sizeBytes = 12_000_000L,
                dimensions = "-",
                md5Checksum = "abc",
                compatibility = CompatibilityStatus.NATIVE_READY,
                intendedUse = "Map",
            ),
            DriveAssetRecord(
                driveFileId = "f2",
                name = "rifle_ak.obj",
                relativePath = "Weapons/rifle_ak.obj",
                parentId = "root",
                mimeType = "text/plain",
                formatExtension = "obj",
                category = AssetCategory.WEAPON,
                sizeBytes = 500_000L,
                dimensions = "-",
                md5Checksum = "def",
                compatibility = CompatibilityStatus.NATIVE_READY,
                intendedUse = "Weapon",
            ),
        )
        val (report, manifest) = AssetAnalyzer.buildReportAndManifest(assets)
        assertEquals(2, report.totalFiles)
        assertEquals("nexus_br_map.glb", manifest.primaryMapAsset?.name)
        assertTrue(manifest.nativeLoadable)
        assertTrue(report.missingCategories.contains(AssetCategory.AUDIO))
    }

    @Test
    fun antiCheatValidator_acceptsValidAndFlagsAnomalies() {
        val ok = AntiCheatValidator.validateMatchSummary(
            placement = 3,
            eliminations = 6,
            damageDealt = 1200,
            survivalSeconds = 600,
            peakSpeedMps = 11.2f,
        )
        assertTrue(ok.validated)

        val suspicious = AntiCheatValidator.validateMatchSummary(
            placement = 1,
            eliminations = 40,
            damageDealt = 24000,
            survivalSeconds = 30,
            peakSpeedMps = 29.0f,
        )
        assertFalse(suspicious.validated)
        assertTrue(suspicious.anomalies.isNotEmpty())
    }

    @Test
    fun battleRoyaleSimulation_parachuteLandsAndZoneShrinks() {
        val sim = BattleRoyaleSimulation(GameMode.SOLO)
        val bounds = Aabb(-50f, 0f, -50f, 50f, 12f, 50f)
        sim.configureForLoadedMap(bounds, emptyList())
        assertEquals(MovementStance.PARACHUTE, sim.controller.stance)
        val initialRadius = sim.zoneRadius
        repeat(200) {
            sim.step(0.05f, FpsInputState(moveY = 1f), bounds, emptyList())
        }
        assertTrue(sim.zoneRadius < initialRadius)
        assertNotNull(sim.weapons.firstOrNull())
        assertTrue(sim.lootPoints.isNotEmpty())
        assertEquals(sim.lootPoints.size, sim.physicsWorld.bodies.size)
    }

    @Test
    fun fpsController_landsOnExactGroundAndSlidesAlongWallsWithoutStuck() {
        val sim = BattleRoyaleSimulation(GameMode.SOLO)
        val bounds = Aabb(-40f, -0.9f, -40f, 40f, 20f, 40f)
        val wall = Aabb(2f, 0f, -5f, 6f, 8f, 5f)
        val exactGroundY = -0.1f

        sim.configureForLoadedMap(bounds, emptyList(), groundY = exactGroundY)
        // Drop to exact groundY (NOT sinking to bounds.minY = -0.9!)
        repeat(160) {
            sim.step(0.04f, FpsInputState(), bounds, listOf(wall), exactGroundY)
        }
        assertEquals(MovementStance.STAND, sim.controller.stance)
        assertEquals(exactGroundY, sim.controller.posY, 0.05f)
        assertTrue(sim.controller.grounded)

        // Move straight + diagonally toward wall; verify smooth depenetration & never trapped inside wall
        sim.controller.yawDeg = 90f // Facing +X toward wall
        repeat(80) {
            sim.step(0.02f, FpsInputState(moveX = 0.6f, moveY = 0.8f), bounds, listOf(wall), exactGroundY)
        }
        val insideWall = sim.controller.posX > wall.minX && sim.controller.posX < wall.maxX &&
            sim.controller.posZ > wall.minZ && sim.controller.posZ < wall.maxZ
        assertFalse("Player must never get stuck inside a wall collider", insideWall)
        assertTrue("Player position must stay finite", sim.controller.posX.isFinite() && sim.controller.posZ.isFinite())

        // Verify thread-safe jump buffer works reliably
        val startY = sim.controller.posY
        sim.controller.queueJump()
        repeat(6) {
            sim.step(0.02f, FpsInputState(), bounds, listOf(wall), exactGroundY)
        }
        assertTrue("Queued jump must lift player above groundY", sim.controller.posY > startY + 0.3f)
    }

    @Test
    fun physicsWorld_bouncesBodiesAndRicochetsBallisticProjectiles() {
        val world = com.example.core.engine.PhysicsWorld()
        val floorY = 0f
        val wall = Aabb(8f, 0f, -10f, 12f, 10f, 10f)

        // Dynamic loot body dropped from 5m height
        world.addBody(
            com.example.core.engine.PhysicsBody(
                id = "crate_1",
                position = com.example.core.engine.Vec3(0f, 5f, 0f),
                restitution = 0.6f,
                radius = 0.5f,
            )
        )
        // High-speed ballistic projectile aimed at the wall (no tunneling!)
        world.spawnProjectile(
            origin = com.example.core.engine.Vec3(0f, 2f, 0f),
            direction = com.example.core.engine.Vec3(1f, 0.05f, 0f),
            speedMps = 180f,
            damage = 30,
            bounces = 1,
        )

        var anyHit = false
        repeat(120) {
            if (world.step(1f / 60f, floorY, null, listOf(wall))) anyHit = true
        }
        assertTrue("Ballistic projectile must hit wall without tunneling", anyHit)
        assertTrue("Physics world must register real bounces/ricochets", world.totalBounces > 0)
        val crate = world.bodies.first()
        assertTrue("Crate must rest cleanly at or above floor plane", crate.position.y >= floorY + crate.radius - 0.05f)
        assertTrue("Crate Y must settle near floor after falling", crate.position.y < 1.8f)
    }
}
