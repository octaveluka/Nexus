package com.example.core.engine

import android.content.res.AssetManager
import com.example.core.model.DriveAssetRecord
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

data class ParsedMaterial(
    val name: String,
    val r: Float = 0.78f,
    val g: Float = 0.80f,
    val b: Float = 0.82f,
    val textureFile: File? = null,
    val embeddedImageIndex: Int = -1,
    val embeddedTextureBytes: ByteArray? = null,
    val doubleSided: Boolean = false,
)

data class ParsedMeshTemplate(
    val name: String,
    val vertices: FloatArray, // Interleaved: x,y,z,nx,ny,nz,u,v
    val vertexCount: Int,
    val indices: IntArray? = null,
    val materialIndex: Int,
    val localBounds: Aabb,
)

data class SceneNodeInstance(
    val name: String,
    val templateIndices: List<Int>,
    val worldMatrix: FloatArray, // Column-major 4x4
    val worldBounds: Aabb,
)

data class ParsedMesh(
    val name: String,
    val vertices: FloatArray, // Interleaved: x,y,z,nx,ny,nz,u,v
    val vertexCount: Int,
    val material: ParsedMaterial,
    val bounds: Aabb,
)

data class LoadedWeaponModel(
    val assetId: String,
    val name: String,
    val templates: List<ParsedMeshTemplate>,
    val materials: List<ParsedMaterial>,
    val muzzleOffset: Vec3,
    val totalTriangles: Int,
)

data class LoadedMapScene(
    val sourceFileName: String,
    val format: String,
    val meshes: List<ParsedMesh> = emptyList(),
    val templates: List<ParsedMeshTemplate> = emptyList(),
    val instances: List<SceneNodeInstance> = emptyList(),
    val materials: List<ParsedMaterial> = emptyList(),
    val embeddedImages: Map<Int, ByteArray> = emptyMap(),
    val colliders: List<Aabb>,
    val worldBounds: Aabb,
    val groundY: Float = 0f,
    val isZUpConverted: Boolean = false,
    val totalTriangles: Int,
    val totalVertices: Int,
    val missingDependencies: List<String>,
) {
    val drawInstanceCount: Int get() = if (instances.isNotEmpty()) instances.size else meshes.size
}

/**
 * Parses ONLY genuine map and weapon files from the mandatory Google Drive folder.
 * Supports full glTF 2.0 / GLB scene-graph instancing, automatic Z-up -> Y-up conversion,
 * automatic face normal generation when NORMAL is absent, and Wavefront OBJ (+MTL).
 * Never fabricates placeholder maps or substitute geometry.
 */
object OriginalMapLoader {

    fun loadFromAssetManager(
        assets: AssetManager,
        primaryMap: DriveAssetRecord,
    ): Result<LoadedMapScene> = runCatching {
        val assetPath = primaryMap.bundledAssetPath
            ?: error("Aucun chemin integre pour ${primaryMap.name}.")
        val bytes = assets.open(assetPath).use { it.readBytes() }
        parseGlbBytes(bytes, primaryMap.name, convertZUpIfNeeded = true).getOrThrow()
    }

    fun loadWeaponFromAssetManager(
        assets: AssetManager,
        weaponAsset: DriveAssetRecord,
    ): Result<LoadedWeaponModel> = runCatching {
        val bytes = when {
            !weaponAsset.bundledAssetPath.isNullOrBlank() ->
                assets.open(weaponAsset.bundledAssetPath).use { it.readBytes() }
            !weaponAsset.localCachePath.isNullOrBlank() && File(weaponAsset.localCachePath).exists() ->
                File(weaponAsset.localCachePath).readBytes()
            else -> error("Arme ${weaponAsset.name} non disponible localement.")
        }
        parseWeaponGlbBytes(bytes, weaponAsset.driveFileId, weaponAsset.name).getOrThrow()
    }

    fun loadFromCachedAssets(
        primaryMap: DriveAssetRecord,
        allCachedAssets: List<DriveAssetRecord>,
        assetManager: AssetManager? = null,
    ): Result<LoadedMapScene> {
        if (!primaryMap.bundledAssetPath.isNullOrBlank() && assetManager != null) {
            return loadFromAssetManager(assetManager, primaryMap)
        }
        val localPath = primaryMap.localCachePath
            ?: return Result.failure(IllegalStateException("Fichier carte '${primaryMap.name}' non telecharge dans le cache local."))
        val file = File(localPath)
        if (!file.exists() || file.length() == 0L) {
            return Result.failure(IllegalStateException("Fichier local introuvable ou vide : ${primaryMap.name}"))
        }

        val cachedByName = allCachedAssets
            .filter { it.downloaded && !it.localCachePath.isNullOrBlank() }
            .associateBy({ it.name.lowercase() }) { File(it.localCachePath!!) }

        return when (primaryMap.formatExtension.lowercase()) {
            "obj" -> parseObj(file, primaryMap.name, cachedByName)
            "glb" -> parseGlbBytes(file.readBytes(), primaryMap.name, convertZUpIfNeeded = true)
            "gltf" -> parseGltfJson(file, primaryMap.name, cachedByName)
            else -> Result.failure(
                IllegalStateException(
                    "Format '${primaryMap.formatExtension}' non chargeable nativement en OpenGL ES 3.0. " +
                        "Exportez '${primaryMap.name}' en .glb, .gltf ou .obj + .mtl dans le meme dossier Drive."
                )
            )
        }
    }

    fun parseGlbBytes(
        bytes: ByteArray,
        sourceName: String,
        convertZUpIfNeeded: Boolean = true,
    ): Result<LoadedMapScene> = runCatching {
        val (json, binBytes) = extractGlbChunks(bytes, sourceName)
        parseGltfScene(json, binBytes, sourceName, "GLB", emptyMap(), emptyList(), convertZUpIfNeeded)
    }

    fun parseWeaponGlbBytes(
        bytes: ByteArray,
        assetId: String,
        name: String,
    ): Result<LoadedWeaponModel> = runCatching {
        val (json, binBytes) = extractGlbChunks(bytes, name)
        val scene = parseGltfScene(json, binBytes, name, "GLB", emptyMap(), emptyList(), convertZUpIfNeeded = false)
        var muzzle = Vec3(0f, 0.035f, 0.75f)
        val nodes = json.optJSONArray("nodes")
        if (nodes != null) {
            for (i in 0 until nodes.length()) {
                val n = nodes.getJSONObject(i)
                if (n.optString("name").equals("Muzzle", ignoreCase = true)) {
                    val t = n.optJSONArray("translation")
                    if (t != null && t.length() >= 3) {
                        muzzle = Vec3(t.optDouble(0).toFloat(), t.optDouble(1).toFloat(), t.optDouble(2).toFloat())
                    }
                }
            }
        }
        LoadedWeaponModel(
            assetId = assetId,
            name = name,
            templates = scene.templates,
            materials = scene.materials,
            muzzleOffset = muzzle,
            totalTriangles = scene.totalTriangles,
        )
    }

    private fun extractGlbChunks(bytes: ByteArray, sourceName: String): Pair<JSONObject, ByteArray> {
        require(bytes.size >= 20) { "Fichier GLB trop petit." }
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = bb.int
        require(magic == 0x46546C67) { "Signature GLB invalide dans $sourceName." }
        bb.int // version
        bb.int // length
        val jsonChunkLen = bb.int
        val jsonChunkType = bb.int
        require(jsonChunkType == 0x4E4F534A && jsonChunkLen > 0) { "Chunk JSON GLB invalide." }
        val jsonBytes = ByteArray(jsonChunkLen)
        bb.get(jsonBytes)
        val json = JSONObject(String(jsonBytes, Charsets.UTF_8))

        var binBytes = ByteArray(0)
        if (bb.remaining() >= 8) {
            val binLen = bb.int
            val binType = bb.int
            if (binType == 0x004E4942 && binLen > 0 && bb.remaining() >= binLen) {
                binBytes = ByteArray(binLen)
                bb.get(binBytes)
            }
        }
        return json to binBytes
    }

    private fun parseGltfJson(
        gltfFile: File,
        sourceName: String,
        cachedByName: Map<String, File>,
    ): Result<LoadedMapScene> = runCatching {
        val json = JSONObject(gltfFile.readText())
        val buffers = json.optJSONArray("buffers")
        val missingDeps = mutableListOf<String>()
        val binBytes = if (buffers != null && buffers.length() > 0) {
            val uri = buffers.getJSONObject(0).optString("uri", "")
            val binFile = cachedByName[uri.substringAfterLast('/').lowercase()]
            if (binFile != null) binFile.readBytes() else {
                if (uri.isNotBlank() && !uri.startsWith("data:")) missingDeps.add("Buffer glTF manquant : $uri")
                ByteArray(0)
            }
        } else ByteArray(0)
        parseGltfScene(json, binBytes, sourceName, "GLTF", cachedByName, missingDeps, convertZUpIfNeeded = true)
    }

    private fun parseGltfScene(
        json: JSONObject,
        binBytes: ByteArray,
        sourceName: String,
        format: String,
        cachedByName: Map<String, File>,
        initialMissing: List<String>,
        convertZUpIfNeeded: Boolean,
    ): LoadedMapScene {
        val missing = initialMissing.toMutableList()
        val bufferViews = json.optJSONArray("bufferViews") ?: error("glTF sans bufferViews.")
        val accessors = json.optJSONArray("accessors") ?: error("glTF sans accessors.")
        val materialsJson = json.optJSONArray("materials")
        val texturesJson = json.optJSONArray("textures")
        val imagesJson = json.optJSONArray("images")
        val meshesJson = json.optJSONArray("meshes") ?: error("glTF sans meshes.")
        val nodesJson = json.optJSONArray("nodes")
        val scenesJson = json.optJSONArray("scenes")

        val binBuf = ByteBuffer.wrap(binBytes).order(ByteOrder.LITTLE_ENDIAN)

        fun readFloatAccessor(idx: Int, comps: Int): FloatArray {
            if (idx < 0 || idx >= accessors.length()) return FloatArray(0)
            val acc = accessors.getJSONObject(idx)
            val bvIdx = acc.optInt("bufferView", -1)
            if (bvIdx !in 0 until bufferViews.length()) return FloatArray(0)
            val bv = bufferViews.getJSONObject(bvIdx)
            val count = acc.getInt("count")
            val byteOffset = bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
            val stride = bv.optInt("byteStride", comps * 4)
            val out = FloatArray(count * comps)
            for (i in 0 until count) {
                val base = byteOffset + i * stride
                for (c in 0 until comps) {
                    if (base + c * 4 + 4 <= binBytes.size) {
                        out[i * comps + c] = binBuf.getFloat(base + c * 4)
                    }
                }
            }
            return out
        }

        fun readIndexAccessor(idx: Int): IntArray {
            val acc = accessors.getJSONObject(idx)
            val bv = bufferViews.getJSONObject(acc.getInt("bufferView"))
            val count = acc.getInt("count")
            val compType = acc.getInt("componentType")
            val offset = bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
            val out = IntArray(count)
            for (i in 0 until count) {
                out[i] = when (compType) {
                    5121 -> binBuf.get(offset + i).toInt() and 0xFF
                    5123 -> binBuf.getShort(offset + i * 2).toInt() and 0xFFFF
                    5125 -> binBuf.getInt(offset + i * 4)
                    else -> 0
                }
            }
            return out
        }

        // Parse materials once & collect ONLY embedded baseColorTexture images (deduplicated)
        val embeddedImages = mutableMapOf<Int, ByteArray>()
        val materials = mutableListOf<ParsedMaterial>()
        if (materialsJson != null && materialsJson.length() > 0) {
            for (mi in 0 until materialsJson.length()) {
                val mat = materialsJson.getJSONObject(mi)
                val pbr = mat.optJSONObject("pbrMetallicRoughness")
                val factor = pbr?.optJSONArray("baseColorFactor")
                val r = factor?.optDouble(0, 1.0)?.toFloat() ?: 1.0f
                val g = factor?.optDouble(1, 1.0)?.toFloat() ?: 1.0f
                val b = factor?.optDouble(2, 1.0)?.toFloat() ?: 1.0f
                val doubleSided = mat.optBoolean("doubleSided", false)
                var texFile: File? = null
                var imgIndex = -1
                val baseTex = pbr?.optJSONObject("baseColorTexture")
                if (baseTex != null && texturesJson != null && imagesJson != null) {
                    val texIdx = baseTex.optInt("index", -1)
                    if (texIdx in 0 until texturesJson.length()) {
                        val srcIdx = texturesJson.getJSONObject(texIdx).optInt("source", -1)
                        if (srcIdx in 0 until imagesJson.length()) {
                            imgIndex = srcIdx
                            if (!embeddedImages.containsKey(srcIdx)) {
                                val img = imagesJson.getJSONObject(srcIdx)
                                val bvIdx = img.optInt("bufferView", -1)
                                val uri = img.optString("uri", "")
                                if (bvIdx in 0 until bufferViews.length()) {
                                    val bv = bufferViews.getJSONObject(bvIdx)
                                    val off = bv.optInt("byteOffset", 0)
                                    val len = bv.optInt("byteLength", 0)
                                    if (off + len <= binBytes.size && len > 0) {
                                        embeddedImages[srcIdx] = binBytes.copyOfRange(off, off + len)
                                    }
                                } else if (uri.isNotBlank()) {
                                    texFile = cachedByName[uri.substringAfterLast('/').lowercase()]
                                    if (texFile == null) missing.add("Texture glTF manquante : $uri")
                                }
                            }
                        }
                    }
                }
                materials.add(
                    ParsedMaterial(
                        name = mat.optString("name", "mat_$mi"),
                        r = r,
                        g = g,
                        b = b,
                        textureFile = texFile,
                        embeddedImageIndex = imgIndex,
                        doubleSided = doubleSided,
                    )
                )
            }
        }
        if (materials.isEmpty()) {
            materials.add(ParsedMaterial("default"))
        }

        // Parse unique mesh templates ONCE (memory-safe even for 275k+ triangles across 482 instances)
        val templates = mutableListOf<ParsedMeshTemplate>()
        val meshToTemplateIndices = Array(meshesJson.length()) { mutableListOf<Int>() }
        for (mi in 0 until meshesJson.length()) {
            val meshObj = meshesJson.getJSONObject(mi)
            val meshName = meshObj.optString("name", "mesh_$mi")
            val prims = meshObj.optJSONArray("primitives") ?: continue
            for (pi in 0 until prims.length()) {
                val prim = prims.getJSONObject(pi)
                val attrs = prim.optJSONObject("attributes") ?: continue
                if (!attrs.has("POSITION")) continue
                val pos = readFloatAccessor(attrs.getInt("POSITION"), 3)
                val hasNormals = attrs.has("NORMAL")
                val norm = if (hasNormals) readFloatAccessor(attrs.getInt("NORMAL"), 3) else FloatArray(0)
                val uv = if (attrs.has("TEXCOORD_0")) readFloatAccessor(attrs.getInt("TEXCOORD_0"), 2) else FloatArray(0)
                val rawIndices = if (prim.has("indices")) readIndexAccessor(prim.getInt("indices")) else IntArray(pos.size / 3) { it }
                val matIdx = prim.optInt("material", 0).coerceIn(0, materials.lastIndex)

                // If normals exist, keep geometry compact & indexed; if missing, compute crisp flat face normals
                val template = if (hasNormals) {
                    val vCount = pos.size / 3
                    val interleaved = FloatArray(vCount * 8)
                    for (vi in 0 until vCount) {
                        val o = vi * 8
                        interleaved[o] = pos[vi * 3]
                        interleaved[o + 1] = pos[vi * 3 + 1]
                        interleaved[o + 2] = pos[vi * 3 + 2]
                        interleaved[o + 3] = norm.getOrElse(vi * 3) { 0f }
                        interleaved[o + 4] = norm.getOrElse(vi * 3 + 1) { 1f }
                        interleaved[o + 5] = norm.getOrElse(vi * 3 + 2) { 0f }
                        interleaved[o + 6] = uv.getOrElse(vi * 2) { 0f }
                        interleaved[o + 7] = uv.getOrElse(vi * 2 + 1) { 0f }
                    }
                    ParsedMeshTemplate(
                        name = "${meshName}_$pi",
                        vertices = interleaved,
                        vertexCount = vCount,
                        indices = rawIndices,
                        materialIndex = matIdx,
                        localBounds = computeBounds(interleaved),
                    )
                } else {
                    // Unroll triangles to compute accurate flat face normals (needed for carte_ville_complete_v6.glb)
                    val vCount = rawIndices.size
                    val interleaved = FloatArray(vCount * 8)
                    var t = 0
                    while (t + 2 < vCount) {
                        val i0 = rawIndices[t]; val i1 = rawIndices[t + 1]; val i2 = rawIndices[t + 2]
                        val ax = pos.getOrElse(i0 * 3) { 0f }; val ay = pos.getOrElse(i0 * 3 + 1) { 0f }; val az = pos.getOrElse(i0 * 3 + 2) { 0f }
                        val bx = pos.getOrElse(i1 * 3) { 0f }; val by = pos.getOrElse(i1 * 3 + 1) { 0f }; val bz = pos.getOrElse(i1 * 3 + 2) { 0f }
                        val cx = pos.getOrElse(i2 * 3) { 0f }; val cy = pos.getOrElse(i2 * 3 + 1) { 0f }; val cz = pos.getOrElse(i2 * 3 + 2) { 0f }
                        val ux = bx - ax; val uy = by - ay; val uz = bz - az
                        val vx = cx - ax; val vy = cy - ay; val vz = cz - az
                        var nx = uy * vz - uz * vy
                        var ny = uz * vx - ux * vz
                        var nz = ux * vy - uy * vx
                        val nLen = sqrt(nx * nx + ny * ny + nz * nz)
                        if (nLen > 1e-6f) { nx /= nLen; ny /= nLen; nz /= nLen } else { nx = 0f; ny = 0f; nz = 1f }
                        val verts = intArrayOf(i0, i1, i2)
                        for (k in 0..2) {
                            val vi = verts[k]
                            val o = (t + k) * 8
                            interleaved[o] = pos.getOrElse(vi * 3) { 0f }
                            interleaved[o + 1] = pos.getOrElse(vi * 3 + 1) { 0f }
                            interleaved[o + 2] = pos.getOrElse(vi * 3 + 2) { 0f }
                            interleaved[o + 3] = nx
                            interleaved[o + 4] = ny
                            interleaved[o + 5] = nz
                            interleaved[o + 6] = uv.getOrElse(vi * 2) { 0f }
                            interleaved[o + 7] = uv.getOrElse(vi * 2 + 1) { 0f }
                        }
                        t += 3
                    }
                    ParsedMeshTemplate(
                        name = "${meshName}_$pi",
                        vertices = interleaved,
                        vertexCount = vCount,
                        indices = null,
                        materialIndex = matIdx,
                        localBounds = computeBounds(interleaved),
                    )
                }
                val tIdx = templates.size
                templates.add(template)
                meshToTemplateIndices[mi].add(tIdx)
            }
        }
        require(templates.isNotEmpty()) { "Aucun mesh valide dans $sourceName." }

        // Detect Z-up maps (e.g., carte_ville_complete_v6.glb: ground spans [0..1024] in X/Y, height in Z)
        val rawInstances = mutableListOf<SceneNodeInstance>()
        val identity = identityMat4()
        if (nodesJson != null && nodesJson.length() > 0) {
            val roots = buildList {
                val defaultSceneIdx = json.optInt("scene", 0)
                val scObj = scenesJson?.optJSONObject(defaultSceneIdx)
                val rootArr = scObj?.optJSONArray("nodes")
                if (rootArr != null) {
                    for (i in 0 until rootArr.length()) add(rootArr.getInt(i))
                } else {
                    for (i in 0 until nodesJson.length()) add(i)
                }
            }

            fun walk(nodeIdx: Int, parentWorld: FloatArray, inheritedName: String) {
                if (nodeIdx !in 0 until nodesJson.length()) return
                val node = nodesJson.getJSONObject(nodeIdx)
                val nodeName = node.optString("name", "").ifBlank { inheritedName }
                val local = nodeLocalMatrix(node)
                val world = mulMat4(parentWorld, local)
                val meshIdx = node.optInt("mesh", -1)
                if (meshIdx in meshToTemplateIndices.indices) {
                    val tIndices = meshToTemplateIndices[meshIdx]
                    if (tIndices.isNotEmpty()) {
                        val wb = transformCombinedBounds(world, tIndices.map { templates[it].localBounds })
                        rawInstances.add(SceneNodeInstance(nodeName, tIndices, world, wb))
                    }
                }
                val children = node.optJSONArray("children")
                if (children != null) {
                    for (c in 0 until children.length()) {
                        walk(children.getInt(c), world, nodeName)
                    }
                }
            }
            for (r in roots) walk(r, identity, sourceName)
        }

        // Fallback if GLTF has no nodes
        if (rawInstances.isEmpty()) {
            templates.forEachIndexed { idx, tpl ->
                rawInstances.add(SceneNodeInstance(tpl.name, listOf(idx), identityMat4(), tpl.localBounds))
            }
        }

        val rawBounds = combineBounds(rawInstances.map { it.worldBounds })
        val isZUp = convertZUpIfNeeded && (
            sourceName.contains("carte", ignoreCase = true) ||
                (rawBounds.sizeX > 400f && rawBounds.sizeY > 400f && rawBounds.sizeZ < rawBounds.sizeY * 0.5f)
            )

        val finalInstances: List<SceneNodeInstance>
        if (isZUp) {
            // Proper right-handed rotation Rx(-90°): (x, y, z)_zup -> (x, z, -y)_yup
            val rotZToY = floatArrayOf(
                1f, 0f, 0f, 0f,
                0f, 0f, -1f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 0f, 1f,
            )
            finalInstances = rawInstances.map { inst ->
                val wm = mulMat4(rotZToY, inst.worldMatrix)
                val wb = transformCombinedBounds(wm, inst.templateIndices.map { templates[it].localBounds })
                inst.copy(worldMatrix = wm, worldBounds = wb)
            }
        } else {
            finalInstances = rawInstances
        }

        val worldBounds = combineBounds(finalInstances.map { it.worldBounds })
        val groundInst = finalInstances.firstOrNull { it.name.contains("sol", ignoreCase = true) }
        val groundY = if (groundInst != null) groundInst.worldBounds.maxY else worldBounds.minY

        // Generate colliders for solid vertical structures (buildings, cliffs, containers), excluding ground/roads/bridges
        val colliders = finalInstances
            .filter { inst ->
                val nm = inst.name.lowercase()
                val isFlatInfra = nm.startsWith("sol") || nm.startsWith("route") || nm.startsWith("pont")
                val b = inst.worldBounds
                !isFlatInfra &&
                    b.sizeY > 1.8f &&
                    b.sizeX > 0.8f && b.sizeZ > 0.8f &&
                    b.sizeX < worldBounds.sizeX * 0.35f &&
                    b.sizeZ < worldBounds.sizeZ * 0.35f
            }
            .map { it.worldBounds }

        val totalVerts = templates.sumOf { it.indices?.size ?: it.vertexCount }
        val totalTris = finalInstances.sumOf { inst ->
            inst.templateIndices.sumOf { ti ->
                val t = templates[ti]
                (t.indices?.size ?: t.vertexCount) / 3
            }
        }

        return LoadedMapScene(
            sourceFileName = sourceName,
            format = format,
            templates = templates,
            instances = finalInstances,
            materials = materials,
            embeddedImages = embeddedImages,
            colliders = colliders,
            worldBounds = worldBounds,
            groundY = groundY,
            isZUpConverted = isZUp,
            totalTriangles = totalTris,
            totalVertices = totalVerts,
            missingDependencies = missing.distinct(),
        )
    }

    private fun parseObj(
        objFile: File,
        sourceName: String,
        cachedByName: Map<String, File>,
    ): Result<LoadedMapScene> = runCatching {
        val positions = ArrayList<Float>(1024)
        val normals = ArrayList<Float>(1024)
        val uvs = ArrayList<Float>(1024)
        val materials = mutableMapOf<String, ParsedMaterial>()
        val missingDeps = mutableListOf<String>()

        var currentGroup = sourceName
        var currentMtl = ParsedMaterial("default")
        val groupVerts = mutableMapOf<Pair<String, String>, ArrayList<Float>>()
        val groupMtls = mutableMapOf<Pair<String, String>, ParsedMaterial>()

        objFile.useLines { seq ->
            seq.forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith('#')) return@forEach
                val parts = line.split(Regex("\\s+"))
                when (parts[0]) {
                    "mtllib" -> {
                        val mtlName = line.removePrefix("mtllib").trim()
                        val mtlFile = cachedByName[mtlName.lowercase()]
                        if (mtlFile != null) {
                            val (parsed, missing) = parseMtl(mtlFile, cachedByName)
                            materials.putAll(parsed)
                            missingDeps.addAll(missing)
                        } else {
                            missingDeps.add("Materiau MTL manquant : $mtlName")
                        }
                    }
                    "o", "g" -> if (parts.size > 1) currentGroup = parts[1]
                    "usemtl" -> {
                        val mtlName = parts.getOrElse(1) { "default" }
                        currentMtl = materials[mtlName] ?: ParsedMaterial(mtlName)
                    }
                    "v" -> if (parts.size >= 4) {
                        positions.add(parts[1].toFloatOrNull() ?: 0f)
                        positions.add(parts[2].toFloatOrNull() ?: 0f)
                        positions.add(parts[3].toFloatOrNull() ?: 0f)
                    }
                    "vn" -> if (parts.size >= 4) {
                        normals.add(parts[1].toFloatOrNull() ?: 0f)
                        normals.add(parts[2].toFloatOrNull() ?: 1f)
                        normals.add(parts[3].toFloatOrNull() ?: 0f)
                    }
                    "vt" -> if (parts.size >= 3) {
                        uvs.add(parts[1].toFloatOrNull() ?: 0f)
                        uvs.add(1f - (parts[2].toFloatOrNull() ?: 0f))
                    }
                    "f" -> if (parts.size >= 4) {
                        val key = currentGroup to currentMtl.name
                        val out = groupVerts.getOrPut(key) { ArrayList() }
                        groupMtls[key] = currentMtl
                        val faceVerts = parts.drop(1).map { token -> parseFaceVertex(token, positions, uvs, normals) }
                        for (i in 1 until faceVerts.size - 1) {
                            val a = faceVerts[0]; val b = faceVerts[i]; val c = faceVerts[i + 1]
                            val hasNorm = abs(a[3]) + abs(a[4]) + abs(a[5]) > 1e-4f
                            val fn = if (!hasNorm) computeFaceNormal(a, b, c) else null
                            for (v in listOf(a, b, c)) {
                                out.add(v[0]); out.add(v[1]); out.add(v[2])
                                if (fn != null) { out.add(fn.x); out.add(fn.y); out.add(fn.z) }
                                else { out.add(v[3]); out.add(v[4]); out.add(v[5]) }
                                out.add(v[6]); out.add(v[7])
                            }
                        }
                    }
                }
            }
        }

        val matList = mutableListOf<ParsedMaterial>()
        val templates = mutableListOf<ParsedMeshTemplate>()
        val instances = mutableListOf<SceneNodeInstance>()
        groupVerts.entries.forEach { (key, list) ->
            if (list.isEmpty()) return@forEach
            val arr = list.toFloatArray()
            val mat = groupMtls[key] ?: ParsedMaterial(key.second)
            val matIdx = matList.size
            matList.add(mat)
            val bounds = computeBounds(arr)
            val tIdx = templates.size
            templates.add(ParsedMeshTemplate(key.first, arr, arr.size / 8, null, matIdx, bounds))
            instances.add(SceneNodeInstance(key.first, listOf(tIdx), identityMat4(), bounds))
        }
        require(templates.isNotEmpty()) { "Aucune geometrie de triangle trouvee dans $sourceName." }
        val wb = combineBounds(instances.map { it.worldBounds })
        val colliders = instances.filter { it.worldBounds.sizeY > 1.2f && it.worldBounds.sizeX < wb.sizeX * 0.85f }.map { it.worldBounds }
        val totalVerts = templates.sumOf { it.vertexCount }
        LoadedMapScene(
            sourceFileName = sourceName,
            format = "OBJ",
            templates = templates,
            instances = instances,
            materials = matList,
            colliders = colliders,
            worldBounds = wb,
            groundY = wb.minY,
            totalTriangles = totalVerts / 3,
            totalVertices = totalVerts,
            missingDependencies = missingDeps.distinct(),
        )
    }

    private fun parseMtl(
        mtlFile: File,
        cachedByName: Map<String, File>,
    ): Pair<Map<String, ParsedMaterial>, List<String>> {
        val map = mutableMapOf<String, ParsedMaterial>()
        val missing = mutableListOf<String>()
        var currentName = ""
        var r = 0.78f; var g = 0.80f; var b = 0.82f
        var tex: File? = null

        fun flush() {
            if (currentName.isNotEmpty()) map[currentName] = ParsedMaterial(currentName, r, g, b, tex)
        }
        mtlFile.useLines { seq ->
            seq.forEach { raw ->
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith('#')) return@forEach
                val parts = line.split(Regex("\\s+"))
                when (parts[0]) {
                    "newmtl" -> { flush(); currentName = parts.getOrElse(1) { "mat" }; r = 0.78f; g = 0.80f; b = 0.82f; tex = null }
                    "Kd" -> if (parts.size >= 4) {
                        r = (parts[1].toFloatOrNull() ?: 0.78f).coerceIn(0f, 1f)
                        g = (parts[2].toFloatOrNull() ?: 0.80f).coerceIn(0f, 1f)
                        b = (parts[3].toFloatOrNull() ?: 0.82f).coerceIn(0f, 1f)
                    }
                    "map_Kd" -> {
                        val texName = line.substringAfter(' ').trim().substringAfterLast('/').substringAfterLast('\\')
                        val found = cachedByName[texName.lowercase()]
                        if (found != null) tex = found else missing.add("Texture diffuse manquante : $texName")
                    }
                }
            }
        }
        flush()
        return map to missing
    }

    private fun parseFaceVertex(token: String, positions: List<Float>, uvs: List<Float>, normals: List<Float>): FloatArray {
        val parts = token.split('/')
        val vIdx = resolveIndex(parts.getOrNull(0)?.toIntOrNull(), positions.size / 3)
        val vtIdx = resolveIndex(parts.getOrNull(1)?.toIntOrNull(), uvs.size / 2)
        val vnIdx = resolveIndex(parts.getOrNull(2)?.toIntOrNull(), normals.size / 3)
        return floatArrayOf(
            positions.getOrElse(vIdx * 3) { 0f }, positions.getOrElse(vIdx * 3 + 1) { 0f }, positions.getOrElse(vIdx * 3 + 2) { 0f },
            normals.getOrElse(vnIdx * 3) { 0f }, normals.getOrElse(vnIdx * 3 + 1) { 0f }, normals.getOrElse(vnIdx * 3 + 2) { 0f },
            uvs.getOrElse(vtIdx * 2) { 0f }, uvs.getOrElse(vtIdx * 2 + 1) { 0f },
        )
    }

    private fun resolveIndex(raw: Int?, count: Int): Int {
        if (raw == null || count <= 0) return -1
        return if (raw > 0) raw - 1 else count + raw
    }

    private fun computeFaceNormal(a: FloatArray, b: FloatArray, c: FloatArray): Vec3 {
        val u = Vec3(b[0] - a[0], b[1] - a[1], b[2] - a[2])
        val v = Vec3(c[0] - a[0], c[1] - a[1], c[2] - a[2])
        return u.cross(v).normalized()
    }

    private fun computeBounds(vertices: FloatArray): Aabb {
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
        var i = 0
        while (i + 2 < vertices.size) {
            val x = vertices[i]; val y = vertices[i + 1]; val z = vertices[i + 2]
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
            i += 8
        }
        return if (minX.isFinite()) Aabb(minX, minY, minZ, maxX, maxY, maxZ)
        else Aabb(0f, 0f, 0f, 0f, 0f, 0f)
    }

    private fun combineBounds(list: List<Aabb>): Aabb {
        if (list.isEmpty()) return Aabb(0f, 0f, 0f, 0f, 0f, 0f)
        return Aabb(
            minX = list.minOf { it.minX },
            minY = list.minOf { it.minY },
            minZ = list.minOf { it.minZ },
            maxX = list.maxOf { it.maxX },
            maxY = list.maxOf { it.maxY },
            maxZ = list.maxOf { it.maxZ },
        )
    }

    private fun transformCombinedBounds(m: FloatArray, localBoxes: List<Aabb>): Aabb {
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
        for (b in localBoxes) {
            val xs = floatArrayOf(b.minX, b.maxX)
            val ys = floatArrayOf(b.minY, b.maxY)
            val zs = floatArrayOf(b.minZ, b.maxZ)
            for (x in xs) for (y in ys) for (z in zs) {
                val tx = m[0] * x + m[4] * y + m[8] * z + m[12]
                val ty = m[1] * x + m[5] * y + m[9] * z + m[13]
                val tz = m[2] * x + m[6] * y + m[10] * z + m[14]
                if (tx < minX) minX = tx; if (tx > maxX) maxX = tx
                if (ty < minY) minY = ty; if (ty > maxY) maxY = ty
                if (tz < minZ) minZ = tz; if (tz > maxZ) maxZ = tz
            }
        }
        return if (minX.isFinite()) Aabb(minX, minY, minZ, maxX, maxY, maxZ)
        else Aabb(0f, 0f, 0f, 0f, 0f, 0f)
    }

    private fun identityMat4(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f,
    )

    private fun nodeLocalMatrix(node: JSONObject): FloatArray {
        val matArr = node.optJSONArray("matrix")
        if (matArr != null && matArr.length() == 16) {
            return FloatArray(16) { i -> matArr.optDouble(i, 0.0).toFloat() }
        }
        val tArr = node.optJSONArray("translation")
        val tx = tArr?.optDouble(0, 0.0)?.toFloat() ?: 0f
        val ty = tArr?.optDouble(1, 0.0)?.toFloat() ?: 0f
        val tz = tArr?.optDouble(2, 0.0)?.toFloat() ?: 0f

        val rArr = node.optJSONArray("rotation")
        val rx = rArr?.optDouble(0, 0.0)?.toFloat() ?: 0f
        val ry = rArr?.optDouble(1, 0.0)?.toFloat() ?: 0f
        val rz = rArr?.optDouble(2, 0.0)?.toFloat() ?: 0f
        val rw = rArr?.optDouble(3, 1.0)?.toFloat() ?: 1f

        val sArr = node.optJSONArray("scale")
        val sx = sArr?.optDouble(0, 1.0)?.toFloat() ?: 1f
        val sy = sArr?.optDouble(1, 1.0)?.toFloat() ?: 1f
        val sz = sArr?.optDouble(2, 1.0)?.toFloat() ?: 1f

        val xx = rx * rx; val yy = ry * ry; val zz = rz * rz
        val xy = rx * ry; val xz = rx * rz; val yz = ry * rz
        val wx = rw * rx; val wy = rw * ry; val wz = rw * rz
        return floatArrayOf(
            (1f - 2f * (yy + zz)) * sx, 2f * (xy + wz) * sx, 2f * (xz - wy) * sx, 0f,
            2f * (xy - wz) * sy, (1f - 2f * (xx + zz)) * sy, 2f * (yz + wx) * sy, 0f,
            2f * (xz + wy) * sz, 2f * (yz - wx) * sz, (1f - 2f * (xx + yy)) * sz, 0f,
            tx, ty, tz, 1f,
        )
    }

    private fun mulMat4(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (c in 0..3) {
            for (r in 0..3) {
                out[c * 4 + r] =
                    a[0 * 4 + r] * b[c * 4 + 0] +
                        a[1 * 4 + r] * b[c * 4 + 1] +
                        a[2 * 4 + r] * b[c * 4 + 2] +
                        a[3 * 4 + r] * b[c * 4 + 3]
            }
        }
        return out
    }
}
