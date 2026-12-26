package com.example.core.drive

import android.content.Context
import com.example.core.model.AssetCategory
import com.example.core.model.CompatibilityStatus
import com.example.core.model.DriveAssetRecord
import com.example.core.model.NexusDriveConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class DriveRepository(
    context: Context,
    private val apiClient: DriveApiClient = DriveApiClient(),
) {
    private val appContext = context.applicationContext
    private val cacheRoot = File(appContext.filesDir, "drive_assets").apply { mkdirs() }
    private val catalogFile = File(cacheRoot, "asset_catalog.json")

    fun localFileFor(asset: DriveAssetRecord): File {
        val safeRelative = asset.relativePath
            .split('/')
            .joinToString("/") { part -> part.replace(Regex("[^a-zA-Z0-9._\\-]"), "_") }
        return File(cacheRoot, "${asset.driveFileId}_$safeRelative")
    }

    suspend fun scanMandatoryFolder(
        accessToken: String,
        onProgress: (foldersVisited: Int, filesIndexed: Int, currentFolder: String) -> Unit,
    ): List<DriveAssetRecord> {
        val scanned = apiClient.listFolderRecursive(
            accessToken = accessToken,
            rootFolderId = NexusDriveConfig.MANDATORY_FOLDER_ID,
            onProgress = onProgress,
        ).map { asset ->
            if (asset.isFolder) asset
            else {
                val target = localFileFor(asset)
                if (target.exists() && target.length() > 0L) {
                    asset.copy(localCachePath = target.absolutePath, downloaded = true)
                } else asset
            }
        }
        saveCatalog(scanned)
        return scanned
    }

    suspend fun downloadAsset(
        accessToken: String,
        asset: DriveAssetRecord,
        onProgress: (Float) -> Unit,
    ): DriveAssetRecord {
        val target = localFileFor(asset)
        apiClient.downloadFile(accessToken, asset, target, onProgress)
        return asset.copy(localCachePath = target.absolutePath, downloaded = true)
    }

    suspend fun downloadPublicAsset(
        asset: DriveAssetRecord,
        onProgress: (Float) -> Unit,
    ): DriveAssetRecord = withContext(Dispatchers.IO) {
        val urlStr = asset.publicDownloadUrl
            ?: BundledAssetCatalog.publicDownloadUrl(asset.driveFileId)
        val target = localFileFor(asset)
        target.parentFile?.mkdirs()

        val conn = (java.net.URL(urlStr).openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 45_000
            setRequestProperty("User-Agent", "NEXUS-FRONT-Android/1.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Telechargement public refuse (HTTP $code) pour ${asset.name}.")
            }
            val total = conn.contentLengthLong.coerceAtLeast(asset.sizeBytes)
            conn.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buf = ByteArray(16 * 1024)
                    var copied = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        copied += read
                        if (total > 0L) onProgress((copied.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
            if (target.length() < 128L) {
                target.delete()
                throw IllegalStateException("Le fichier telecharge semble invalide ou HTML : ${asset.name}.")
            }
            asset.copy(localCachePath = target.absolutePath, downloaded = true, sizeBytes = target.length())
        } finally {
            conn.disconnect()
        }
    }

    suspend fun loadBundledOrCachedCatalog(): Pair<Long, List<DriveAssetRecord>> = withContext(Dispatchers.IO) {
        val cached = loadCachedCatalog()
        val bundled = BundledAssetCatalog.allAssets()
        if (cached == null || cached.second.isEmpty()) {
            return@withContext System.currentTimeMillis() to bundled
        }
        val cachedById = cached.second.associateBy { it.driveFileId }
        val merged = bundled.map { b ->
            val c = cachedById[b.driveFileId]
            if (c != null && c.downloaded && !c.localCachePath.isNullOrBlank() && File(c.localCachePath).exists()) {
                b.copy(
                    localCachePath = c.localCachePath,
                    downloaded = true,
                    sizeBytes = if (c.sizeBytes > 0L) c.sizeBytes else b.sizeBytes,
                )
            } else {
                b
            }
        }
        val extra = cached.second.filter { c -> bundled.none { it.driveFileId == c.driveFileId } }
        cached.first to (merged + extra)
    }

    suspend fun saveCatalog(assets: List<DriveAssetRecord>) = withContext(Dispatchers.IO) {
        val array = JSONArray()
        for (a in assets) {
            array.put(
                JSONObject().apply {
                    put("driveFileId", a.driveFileId)
                    put("name", a.name)
                    put("relativePath", a.relativePath)
                    put("parentId", a.parentId)
                    put("mimeType", a.mimeType)
                    put("formatExtension", a.formatExtension)
                    put("category", a.category.name)
                    put("sizeBytes", a.sizeBytes)
                    put("dimensions", a.dimensions)
                    put("md5Checksum", a.md5Checksum)
                    put("compatibility", a.compatibility.name)
                    put("intendedUse", a.intendedUse)
                    put("localCachePath", a.localCachePath ?: "")
                    put("downloaded", a.downloaded)
                    put("bundledAssetPath", a.bundledAssetPath ?: "")
                    put("publicDownloadUrl", a.publicDownloadUrl ?: "")
                }
            )
        }
        catalogFile.writeText(
            JSONObject()
                .put("rootFolderId", NexusDriveConfig.MANDATORY_FOLDER_ID)
                .put("savedAt", System.currentTimeMillis())
                .put("assets", array)
                .toString()
        )
    }

    suspend fun loadCachedCatalog(): Pair<Long, List<DriveAssetRecord>>? = withContext(Dispatchers.IO) {
        if (!catalogFile.exists()) return@withContext null
        runCatching {
            val root = JSONObject(catalogFile.readText())
            val savedAt = root.optLong("savedAt", 0L)
            val arr = root.optJSONArray("assets") ?: return@runCatching null
            val list = mutableListOf<DriveAssetRecord>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val localPath = obj.optString("localCachePath", "").takeIf { it.isNotBlank() }
                val exists = localPath != null && File(localPath).exists()
                val bundledPath = obj.optString("bundledAssetPath", "").takeIf { it.isNotBlank() }
                val publicUrl = obj.optString("publicDownloadUrl", "").takeIf { it.isNotBlank() }
                val catName = obj.optString("category", AssetCategory.OTHER.name)
                val compName = obj.optString("compatibility", CompatibilityStatus.METADATA_ONLY.name)
                list.add(
                    DriveAssetRecord(
                        driveFileId = obj.getString("driveFileId"),
                        name = obj.getString("name"),
                        relativePath = obj.getString("relativePath"),
                        parentId = obj.optString("parentId", ""),
                        mimeType = obj.optString("mimeType", "application/octet-stream"),
                        formatExtension = obj.optString("formatExtension", "bin"),
                        category = AssetCategory.entries.firstOrNull { it.name == catName } ?: AssetCategory.OTHER,
                        sizeBytes = obj.optLong("sizeBytes", 0L),
                        dimensions = obj.optString("dimensions", "-"),
                        md5Checksum = obj.optString("md5Checksum", ""),
                        compatibility = CompatibilityStatus.entries.firstOrNull { it.name == compName } ?: CompatibilityStatus.METADATA_ONLY,
                        intendedUse = obj.optString("intendedUse", ""),
                        localCachePath = if (exists) localPath else null,
                        downloaded = exists || bundledPath != null,
                        bundledAssetPath = bundledPath,
                        publicDownloadUrl = publicUrl,
                    )
                )
            }
            savedAt to list
        }.getOrNull()
    }
}
