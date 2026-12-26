package com.example.core.engine

import android.media.AudioAttributes
import android.media.SoundPool
import com.example.core.model.AssetCategory
import com.example.core.model.DriveAssetRecord
import java.io.File
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Spatial audio engine that loads EXCLUSIVELY real audio assets downloaded from Google Drive.
 * Never synthesizes placeholder audio or bundles external SFX.
 */
class SpatialAudioEngine {
    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(12)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val loadedByKeyword = mutableMapOf<String, Int>()
    var masterVolume: Float = 0.8f
    var loadedAssetCount: Int = 0
        private set

    fun bindDriveAudioAssets(assets: List<DriveAssetRecord>) {
        loadedByKeyword.values.forEach { runCatching { soundPool.unload(it) } }
        loadedByKeyword.clear()
        var count = 0
        for (asset in assets) {
            if (asset.category != AssetCategory.AUDIO || !asset.downloaded) continue
            val path = asset.localCachePath ?: continue
            if (!File(path).exists()) continue
            val soundId = runCatching { soundPool.load(path, 1) }.getOrDefault(0)
            if (soundId != 0) {
                loadedByKeyword[asset.name.lowercase()] = soundId
                count++
            }
        }
        loadedAssetCount = count
    }

    fun playCue(keyword: String, gain: Float = 1f) {
        val match = loadedByKeyword.entries.firstOrNull { it.key.contains(keyword.lowercase()) }?.value ?: return
        val vol = (masterVolume * gain).coerceIn(0f, 1f)
        soundPool.play(match, vol, vol, 1, 0, 1f)
    }

    fun playSpatialCue(
        keyword: String,
        sourceX: Float,
        sourceZ: Float,
        listenerX: Float,
        listenerZ: Float,
        listenerYawDeg: Float,
    ) {
        val match = loadedByKeyword.entries.firstOrNull { it.key.contains(keyword.lowercase()) }?.value ?: return
        val dx = sourceX - listenerX
        val dz = sourceZ - listenerZ
        val dist = hypot(dx, dz).coerceAtLeast(1f)
        val attenuation = (1f / (1f + dist * 0.04f)).coerceIn(0.05f, 1f) * masterVolume
        val rad = Math.toRadians(listenerYawDeg.toDouble())
        val rightX = cos(rad).toFloat()
        val rightZ = sin(rad).toFloat()
        val pan = ((dx * rightX + dz * rightZ) / dist).coerceIn(-1f, 1f)
        val leftVol = (attenuation * (1f - pan.coerceAtLeast(0f))).coerceIn(0f, 1f)
        val rightVol = (attenuation * (1f + pan.coerceAtMost(0f))).coerceIn(0f, 1f)
        soundPool.play(match, leftVol, rightVol, 1, 0, 1f)
    }

    fun release() {
        soundPool.release()
    }
}
