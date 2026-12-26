package com.example.core.model

enum class AssetCategory(val label: String) {
    MAP("Carte principale"),
    TERRAIN("Terrain"),
    BUILDING("Batiments & Structures"),
    ENVIRONMENT("Environnement & Decor"),
    OPERATOR("Personnages / Operateurs"),
    WEAPON("Armes"),
    ATTACHMENT("Accessoires d'armes"),
    VEHICLE("Vehicules"),
    ANIMATION("Animations"),
    RIG("Squelettes & Rigs"),
    TEXTURE("Textures"),
    MATERIAL("Materiaux"),
    AUDIO("Audio & SFX"),
    VFX("Effets & Particules"),
    UI("Interfaces & Icones"),
    CONFIG("Configurations"),
    OTHER("Autres"),
}

enum class CompatibilityStatus(val label: String) {
    NATIVE_READY("Compatible OpenGL ES 3.0"),
    REQUIRES_CONVERSION("Conversion requise (ex: glTF/OBJ)"),
    METADATA_ONLY("Reference / Donnees"),
    MISSING_DEPENDENCY("Dependance manquante"),
}

data class DriveAssetRecord(
    val driveFileId: String,
    val name: String,
    val relativePath: String,
    val parentId: String,
    val mimeType: String,
    val formatExtension: String,
    val category: AssetCategory,
    val sizeBytes: Long,
    val dimensions: String,
    val md5Checksum: String,
    val compatibility: CompatibilityStatus,
    val intendedUse: String,
    val dependencies: List<String> = emptyList(),
    val localCachePath: String? = null,
    val downloaded: Boolean = false,
    val bundledAssetPath: String? = null,
    val publicDownloadUrl: String? = null,
) {
    val isFolder: Boolean
        get() = mimeType == "application/vnd.google-apps.folder"
    val isAvailableLocally: Boolean
        get() = downloaded || !bundledAssetPath.isNullOrBlank()
}

data class DependencyReport(
    val totalFiles: Int,
    val totalFolders: Int,
    val totalSizeBytes: Long,
    val categoryCounts: Map<AssetCategory, Int>,
    val nativeReadyCount: Int,
    val requiresConversionCount: Int,
    val unresolvedDependencies: List<String>,
    val missingCategories: List<AssetCategory>,
)

data class OriginalMapManifest(
    val primaryMapAsset: DriveAssetRecord?,
    val associatedMapAssets: List<DriveAssetRecord>,
    val terrainAssets: List<DriveAssetRecord>,
    val buildingAssets: List<DriveAssetRecord>,
    val materialAssets: List<DriveAssetRecord>,
    val textureAssets: List<DriveAssetRecord>,
    val unresolvedDependencies: List<String>,
    val nativeLoadable: Boolean,
    val diagnosticNote: String,
)

sealed interface DriveScanState {
    data object Idle : DriveScanState
    data class Authorizing(val message: String = "Autorisation Google Drive en cours...") : DriveScanState
    data class Scanning(
        val foldersVisited: Int,
        val filesIndexed: Int,
        val currentFolder: String,
    ) : DriveScanState
    data class Downloading(
        val currentFileName: String,
        val completedCount: Int,
        val totalCount: Int,
        val fileProgress: Float,
    ) : DriveScanState
    data class Ready(
        val rootFolderId: String,
        val assets: List<DriveAssetRecord>,
        val mapManifest: OriginalMapManifest,
        val report: DependencyReport,
        val lastScannedEpochMs: Long,
    ) : DriveScanState
    data class Error(val message: String, val needsAuth: Boolean = false) : DriveScanState
}

object NexusDriveConfig {
    const val MANDATORY_FOLDER_ID = "1ZPq14LYcnDu3uCbolGojIrxZ7RT_k9zC"
    const val MANDATORY_FOLDER_URL =
        "https://drive.google.com/drive/folders/1ZPq14LYcnDu3uCbolGojIrxZ7RT_k9zC"
    const val DRIVE_READONLY_SCOPE = "https://www.googleapis.com/auth/drive.readonly"
}
