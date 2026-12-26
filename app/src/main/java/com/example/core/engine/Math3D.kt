package com.example.core.engine

import android.opengl.Matrix
import kotlin.math.sqrt

data class Vec3(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    fun length(): Float = sqrt(x * x + y * y + z * z)
    fun normalized(): Vec3 {
        val len = length()
        return if (len > 1e-6f) Vec3(x / len, y / len, z / len) else Vec3(0f, 0f, 0f)
    }
    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec3): Vec3 = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x,
    )
}

data class Aabb(
    val minX: Float, val minY: Float, val minZ: Float,
    val maxX: Float, val maxY: Float, val maxZ: Float,
) {
    val centerX: Float get() = (minX + maxX) * 0.5f
    val centerY: Float get() = (minY + maxY) * 0.5f
    val centerZ: Float get() = (minZ + maxZ) * 0.5f
    val sizeX: Float get() = (maxX - minX).coerceAtLeast(0f)
    val sizeY: Float get() = (maxY - minY).coerceAtLeast(0f)
    val sizeZ: Float get() = (maxZ - minZ).coerceAtLeast(0f)

    fun intersectsSphereXZ(cx: Float, cz: Float, bottomY: Float, topY: Float, radius: Float): Boolean {
        if (topY <= minY || bottomY >= maxY) return false
        val closestX = cx.coerceIn(minX, maxX)
        val closestZ = cz.coerceIn(minZ, maxZ)
        val dx = cx - closestX
        val dz = cz - closestZ
        return dx * dx + dz * dz < radius * radius
    }

    fun containsXZ(x: Float, z: Float): Boolean =
        x in minX..maxX && z in minZ..maxZ

    fun rayDistance(origin: Vec3, dir: Vec3, maxDist: Float): Float? {
        var tMin = 0f
        var tMax = maxDist
        fun slab(o: Float, d: Float, lo: Float, hi: Float): Boolean {
            if (kotlin.math.abs(d) < 1e-6f) return o in lo..hi
            var t1 = (lo - o) / d
            var t2 = (hi - o) / d
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = maxOf(tMin, t1)
            tMax = minOf(tMax, t2)
            return tMin <= tMax
        }
        return if (slab(origin.x, dir.x, minX, maxX) &&
            slab(origin.y, dir.y, minY, maxY) &&
            slab(origin.z, dir.z, minZ, maxZ)
        ) tMin else null
    }
}

object Mat4Helper {
    fun perspective(out: FloatArray, fovDeg: Float, aspect: Float, near: Float, far: Float) {
        Matrix.perspectiveM(out, 0, fovDeg, aspect, near, far)
    }

    fun lookAt(out: FloatArray, eye: Vec3, center: Vec3, up: Vec3) {
        Matrix.setLookAtM(out, 0, eye.x, eye.y, eye.z, center.x, center.y, center.z, up.x, up.y, up.z)
    }
}
