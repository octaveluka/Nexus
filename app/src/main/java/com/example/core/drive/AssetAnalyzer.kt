package com.example.core.drive

import com.example.core.model.AssetCategory
import com.example.core.model.CompatibilityStatus
import com.example.core.model.DependencyReport
import com.example.core.model.DriveAssetRecord
import com.example.core.model.OriginalMapManifest
import java.io.File

object AssetAnalyzer {
    private val NATIVE_MESH_EXTS = setOf("obj", "gltf", "glb")
    private val CONVERSION_MESH_EXTS = setOf("fbx", "dae", "blend", "3ds", "stl", "uasset", "umap", "unity", "unitypackage", "prefab", "scene", "max", "ma", "mb")
    private val IMAGE_EXTS = setOf("png", "jpg", "jpeg", "webp")
    private val AUDIO_EXTS = setOf("wav", "ogg", "mp3", "m4a", "flac")
    private val MATERIAL_EXTS = setOf("mtl", "mat", "shader", "glsl", "frag", "vert")
    private val CONFIG_EXTS = setOf("json", "xml", "txt", "ini", "yaml", "yml", "csv", "cfg")

    fun classify(name: String, relativePath: String, mimeType: String, ext: String): AssetCategory {
        if (mimeType == "application/vnd.google-apps.folder") return AssetCategory.OTHER
        val p = "$relativePath $name".lowercase()
        return when {
            ext in AUDIO_EXTS || mimeType.startsWith("audio/") -> AssetCategory.AUDIO
            ext in MATERIAL_EXTS || p.contains("material") || p.contains("mat_") -> AssetCategory.MATERIAL
            ext in IMAGE_EXTS || mimeType.startsWith("image/") -> {
                when {
                    p.contains("icon") || p.contains("ui") || p.contains("hud") || p.contains("button") || p.contains("crosshair") -> AssetCategory.UI
                    else -> AssetCategory.TEXTURE
                }
            }
            p.contains("anim") || p.contains("motion") -> AssetCategory.ANIMATION
            p.contains("rig") || p.contains("skeleton") || p.contains("bone") -> AssetCategory.RIG
            p.contains("vfx") || p.contains("particle") || p.contains("muzzle") || p.contains("smoke") || p.contains("explosion") -> AssetCategory.VFX
            p.contains("weapon") || p.contains("gun") || p.contains("rifle") || p.contains("smg") || p.contains("sniper") || p.contains("shotgun") || p.contains("pistol") || p.contains("grenade") || p.contains("arme") -> AssetCategory.WEAPON
            p.contains("scope") || p.contains("suppressor") || p.contains("attach") || p.contains("mag") || p.contains("optic") || p.contains("accessoire") -> AssetCategory.ATTACHMENT
            p.contains("operator") || p.contains("character") || p.contains("soldier") || p.contains("player") || p.contains("personnage") || p.contains("hero") -> AssetCategory.OPERATOR
            p.contains("vehicle") || p.contains("car") || p.contains("truck") || p.contains("heli") || p.contains("vehicule") -> AssetCategory.VEHICLE
            p.contains("building") || p.contains("house") || p.contains("tower") || p.contains("wall") || p.contains("warehouse") || p.contains("batiment") || p.contains("structure") -> AssetCategory.BUILDING
            p.contains("terrain") || p.contains("ground") || p.contains("heightmap") || p.contains("landscape") -> AssetCategory.TERRAIN
            ext == "umap" || p.contains("map") || p.contains("carte") || p.contains("level") || p.contains("world") || p.contains("arena") || p.contains("br_") || p.contains("royale") -> AssetCategory.MAP
            p.contains("tree") || p.contains("rock") || p.contains("grass") || p.contains("prop") || p.contains("env") || p.contains("decor") || p.contains("road") -> AssetCategory.ENVIRONMENT
            ext in CONFIG_EXTS -> AssetCategory.CONFIG
            else -> AssetCategory.OTHER
        }
    }

    fun checkCompatibility(ext: String, mimeType: String): CompatibilityStatus = when {
        ext in NATIVE_MESH_EXTS || ext in IMAGE_EXTS || ext in AUDIO_EXTS || ext in MATERIAL_EXTS -> CompatibilityStatus.NATIVE_READY
        ext in CONVERSION_MESH_EXTS -> CompatibilityStatus.REQUIRES_CONVERSION
        ext in CONFIG_EXTS || mimeType.startsWith("application/vnd.google-apps.") -> CompatibilityStatus.METADATA_ONLY
        else -> CompatibilityStatus.REQUIRES_CONVERSION
    }

    fun describeUse(category: AssetCategory): String = when (category) {
        AssetCategory.MAP -> "Environnement principal Battle Royale"
        AssetCategory.TERRAIN -> "Sol et relief de la carte originale"
        AssetCategory.BUILDING -> "Structures et abris de la carte"
        AssetCategory.ENVIRONMENT -> "Vegetation, routes et decors"
        AssetCategory.OPERATOR -> "Modele de personnage jouable"
        AssetCategory.WEAPON -> "Armement FPS et balistique"
        AssetCategory.ATTACHMENT -> "Accessoires d'armes modulaires"
        AssetCategory.VEHICLE -> "Vehicules tactiques"
        AssetCategory.ANIMATION -> "Animations de deplacement/combat"
        AssetCategory.RIG -> "Squelette et rigging 3D"
        AssetCategory.TEXTURE -> "Textures PBR et albedo"
        AssetCategory.MATERIAL -> "Materiaux et shaders"
        AssetCategory.AUDIO -> "SFX armes, pas, impacts et ambiance"
        AssetCategory.VFX -> "Particules, fumee et explosions"
        AssetCategory.UI -> "Icones et elements HUD"
        AssetCategory.CONFIG -> "Configuration et manifestes"
        AssetCategory.OTHER -> "Ressource projet"
    }

    fun buildReportAndManifest(rawAssets: List<DriveAssetRecord>): Pair<DependencyReport, OriginalMapManifest> {
        val files = rawAssets.filter { !it.isFolder }
        val folders = rawAssets.filter { it.isFolder }

        val counts = AssetCategory.entries.associateWith { cat -> files.count { it.category == cat } }
            .filterValues { it > 0 }

        // Detect missing OBJ -> MTL references when OBJ is cached locally
        val knownNames = files.map { it.name.lowercase() }.toSet()
        val unresolved = mutableListOf<String>()

        val enrichedFiles = files.map { asset ->
            val deps = mutableListOf<String>()
            val local = asset.localCachePath?.let { File(it) }
            if (asset.formatExtension == "obj" && local != null && local.exists()) {
                runCatching {
                    local.useLines { seq ->
                        seq.filter { it.startsWith("mtllib ") }
                            .forEach { line ->
                                val mtlName = line.removePrefix("mtllib ").trim()
                                if (mtlName.isNotEmpty()) {
                                    deps.add(mtlName)
                                    if (mtlName.lowercase() !in knownNames) {
                                        unresolved.add("${asset.name} -> $mtlName (introuvable sur Drive)")
                                    }
                                }
                            }
                    }
                }
            } else if (asset.formatExtension == "mtl" && local != null && local.exists()) {
                runCatching {
                    local.useLines { seq ->
                        seq.filter { it.startsWith("map_Kd ") || it.startsWith("map_Bump ") }
                            .forEach { line ->
                                val texName = line.substringAfter(' ').trim().substringAfterLast('/').substringAfterLast('\\')
                                if (texName.isNotEmpty()) {
                                    deps.add(texName)
                                    if (texName.lowercase() !in knownNames) {
                                        unresolved.add("${asset.name} -> $texName (texture manquante)")
                                    }
                                }
                            }
                    }
                }
            }
            if (deps.isEmpty()) asset else asset.copy(dependencies = deps)
        }

        val mapCandidates = enrichedFiles.filter {
            it.category == AssetCategory.MAP ||
                (it.formatExtension in (NATIVE_MESH_EXTS + CONVERSION_MESH_EXTS) &&
                    (it.relativePath.lowercase().contains("map") || it.relativePath.lowercase().contains("carte") || it.relativePath.lowercase().contains("world")))
        }
        val primaryMap = mapCandidates
            .sortedWith(
                compareByDescending<DriveAssetRecord> { it.compatibility == CompatibilityStatus.NATIVE_READY }
                    .thenByDescending { it.formatExtension == "glb" || it.formatExtension == "gltf" || it.formatExtension == "obj" }
                    .thenByDescending { it.sizeBytes }
            )
            .firstOrNull()
            ?: enrichedFiles.filter { it.formatExtension in NATIVE_MESH_EXTS }.maxByOrNull { it.sizeBytes }

        val terrainAssets = enrichedFiles.filter { it.category == AssetCategory.TERRAIN }
        val buildingAssets = enrichedFiles.filter { it.category == AssetCategory.BUILDING }
        val materialAssets = enrichedFiles.filter { it.category == AssetCategory.MATERIAL }
        val textureAssets = enrichedFiles.filter { it.category == AssetCategory.TEXTURE }
        val associated = enrichedFiles.filter {
            it.driveFileId != primaryMap?.driveFileId &&
                it.category in setOf(AssetCategory.MAP, AssetCategory.TERRAIN, AssetCategory.BUILDING, AssetCategory.ENVIRONMENT)
        }

        val nativeLoadable = primaryMap != null && primaryMap.compatibility == CompatibilityStatus.NATIVE_READY
        val note = when {
            files.isEmpty() ->
                "Aucun fichier trouve dans le dossier Google Drive. Verifiez les permissions de partage ou le contenu du dossier."
            primaryMap == null ->
                "Aucun fichier de carte principale (.glb, .gltf, .obj, .umap, .unity, .fbx) identifie automatiquement."
            nativeLoadable && primaryMap.downloaded ->
                "Carte originale '${primaryMap.name}' prete pour le rendu OpenGL ES 3.0."
            nativeLoadable ->
                "Carte originale '${primaryMap.name}' detectee (${primaryMap.formatExtension.uppercase()}). Telechargez-la pour lancer la partie."
            else ->
                "Carte originale '${primaryMap.name}' au format ${primaryMap.formatExtension.uppercase()}. Exportez-la en .glb/.gltf ou .obj + .mtl dans ce meme Drive pour un rendu OpenGL ES 3.0 direct."
        }

        val essentialCategories = listOf(
            AssetCategory.MAP, AssetCategory.OPERATOR, AssetCategory.WEAPON,
            AssetCategory.TEXTURE, AssetCategory.AUDIO, AssetCategory.ANIMATION
        )
        val missingCategories = essentialCategories.filter { (counts[it] ?: 0) == 0 }

        val report = DependencyReport(
            totalFiles = files.size,
            totalFolders = folders.size,
            totalSizeBytes = files.sumOf { it.sizeBytes },
            categoryCounts = counts,
            nativeReadyCount = files.count { it.compatibility == CompatibilityStatus.NATIVE_READY },
            requiresConversionCount = files.count { it.compatibility == CompatibilityStatus.REQUIRES_CONVERSION },
            unresolvedDependencies = unresolved.distinct(),
            missingCategories = missingCategories,
        )

        val manifest = OriginalMapManifest(
            primaryMapAsset = primaryMap,
            associatedMapAssets = associated,
            terrainAssets = terrainAssets,
            buildingAssets = buildingAssets,
            materialAssets = materialAssets,
            textureAssets = textureAssets,
            unresolvedDependencies = unresolved.distinct(),
            nativeLoadable = nativeLoadable,
            diagnosticNote = note,
        )

        return report to manifest
    }
}
