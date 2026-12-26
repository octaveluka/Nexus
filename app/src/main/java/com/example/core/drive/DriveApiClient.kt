package com.example.core.drive

import com.example.core.model.AssetCategory
import com.example.core.model.CompatibilityStatus
import com.example.core.model.DriveAssetRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class DriveApiException(val code: Int, override val message: String) : Exception(message)

class DriveApiClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()
) {
    suspend fun listFolderRecursive(
        accessToken: String,
        rootFolderId: String,
        onProgress: (foldersVisited: Int, filesIndexed: Int, currentFolder: String) -> Unit,
    ): List<DriveAssetRecord> = withContext(Dispatchers.IO) {
        val queue = ArrayDeque<Pair<String, String>>()
        val visitedFolders = mutableSetOf<String>()
        val results = mutableListOf<DriveAssetRecord>()
        queue.add(rootFolderId to "")

        while (queue.isNotEmpty()) {
            val (folderId, currentPath) = queue.removeFirst()
            if (!visitedFolders.add(folderId)) continue
            onProgress(visitedFolders.size, results.count { !it.isFolder }, currentPath.ifEmpty { "Racine" })

            var pageToken: String? = null
            do {
                val query = URLEncoder.encode("'$folderId' in parents and trashed = false", "UTF-8")
                val fields = URLEncoder.encode(
                    "nextPageToken,files(id,name,mimeType,size,md5Checksum,parents,imageMediaMetadata(width,height),videoMediaMetadata(width,height))",
                    "UTF-8"
                )
                val tokenParam = if (!pageToken.isNullOrBlank()) "&pageToken=${URLEncoder.encode(pageToken, "UTF-8")}" else ""
                val url = "https://www.googleapis.com/drive/v3/files" +
                    "?q=$query&fields=$fields&pageSize=100" +
                    "&includeItemsFromAllDrives=true&supportsAllDrives=true$tokenParam"

                val request = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $accessToken")
                    .get()
                    .build()

                val bodyString = client.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val hint = when (response.code) {
                            401 -> "Jeton OAuth expire ou invalide. Reautorisez Google Drive."
                            403 -> "Acces refuse au dossier Drive. Verifiez les permissions de votre compte Google."
                            404 -> "Dossier Google Drive introuvable ($rootFolderId)."
                            else -> "Erreur Google Drive API (${response.code})."
                        }
                        throw DriveApiException(response.code, hint)
                    }
                    raw
                }

                val json = JSONObject(bodyString)
                val files = json.optJSONArray("files")
                if (files != null) {
                    for (i in 0 until files.length()) {
                        val obj = files.getJSONObject(i)
                        val id = obj.optString("id")
                        val name = obj.optString("name", "sans_nom")
                        val mime = obj.optString("mimeType", "application/octet-stream")
                        val size = obj.optString("size", "0").toLongOrNull() ?: 0L
                        val md5 = obj.optString("md5Checksum", "")
                        val relPath = if (currentPath.isEmpty()) name else "$currentPath/$name"
                        val imgMeta = obj.optJSONObject("imageMediaMetadata")
                        val vidMeta = obj.optJSONObject("videoMediaMetadata")
                        val dims = when {
                            imgMeta != null && imgMeta.optInt("width", 0) > 0 ->
                                "${imgMeta.optInt("width")}x${imgMeta.optInt("height")} px"
                            vidMeta != null && vidMeta.optInt("width", 0) > 0 ->
                                "${vidMeta.optInt("width")}x${vidMeta.optInt("height")} px"
                            else -> "-"
                        }
                        val ext = name.substringAfterLast('.', "").lowercase()
                        val isFolder = mime == "application/vnd.google-apps.folder"
                        val record = DriveAssetRecord(
                            driveFileId = id,
                            name = name,
                            relativePath = relPath,
                            parentId = folderId,
                            mimeType = mime,
                            formatExtension = if (isFolder) "dossier" else ext.ifEmpty { "bin" },
                            category = AssetAnalyzer.classify(name, relPath, mime, ext),
                            sizeBytes = size,
                            dimensions = dims,
                            md5Checksum = md5,
                            compatibility = if (isFolder) CompatibilityStatus.METADATA_ONLY else AssetAnalyzer.checkCompatibility(ext, mime),
                            intendedUse = AssetAnalyzer.describeUse(AssetAnalyzer.classify(name, relPath, mime, ext)),
                        )
                        results.add(record)
                        if (isFolder) {
                            queue.add(id to relPath)
                        }
                    }
                }
                pageToken = json.optString("nextPageToken", "").takeIf { it.isNotBlank() }
                onProgress(visitedFolders.size, results.count { !it.isFolder }, currentPath.ifEmpty { "Racine" })
            } while (pageToken != null)
        }
        results
    }

    suspend fun downloadFile(
        accessToken: String,
        asset: DriveAssetRecord,
        destinationFile: File,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        destinationFile.parentFile?.mkdirs()
        val url = "https://www.googleapis.com/drive/v3/files/${asset.driveFileId}?alt=media&supportsAllDrives=true"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw DriveApiException(
                    response.code,
                    "Telechargement refuse pour ${asset.name} (${response.code})."
                )
            }
            val body = response.body ?: throw DriveApiException(500, "Corps vide pour ${asset.name}.")
            val total = body.contentLength().takeIf { it > 0L } ?: asset.sizeBytes
            val tmp = File(destinationFile.parentFile, "${destinationFile.name}.part")
            body.byteStream().use { input ->
                FileOutputStream(tmp).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var readTotal = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        readTotal += read
                        if (total > 0L) {
                            onProgress((readTotal.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                    output.flush()
                }
            }
            if (destinationFile.exists()) destinationFile.delete()
            tmp.renameTo(destinationFile)
            onProgress(1f)
        }
        destinationFile
    }
}
