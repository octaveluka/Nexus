package com.example.ui.viewmodel

import android.content.res.AssetManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.drive.AssetAnalyzer
import com.example.core.drive.BundledAssetCatalog
import com.example.core.drive.DriveRepository
import com.example.core.engine.LoadedMapScene
import com.example.core.engine.LoadedWeaponModel
import com.example.core.engine.OriginalMapLoader
import com.example.core.model.AssetCategory
import com.example.core.model.CompatibilityStatus
import com.example.core.model.DriveAssetRecord
import com.example.core.model.DriveScanState
import com.example.core.model.NexusDriveConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DriveAssetsViewModel(
    private val driveRepository: DriveRepository,
    private val assetManager: AssetManager? = null,
) : ViewModel() {

    private val _scanState = MutableStateFlow<DriveScanState>(DriveScanState.Idle)
    val scanState: StateFlow<DriveScanState> = _scanState.asStateFlow()

    private val _selectedCategory = MutableStateFlow<AssetCategory?>(null)
    val selectedCategory: StateFlow<AssetCategory?> = _selectedCategory.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _loadedMapScene = MutableStateFlow<LoadedMapScene?>(null)
    val loadedMapScene: StateFlow<LoadedMapScene?> = _loadedMapScene.asStateFlow()

    private val _loadedWeapons = MutableStateFlow<Map<String, LoadedWeaponModel>>(emptyMap())
    val loadedWeapons: StateFlow<Map<String, LoadedWeaponModel>> = _loadedWeapons.asStateFlow()

    private val _mapLoadError = MutableStateFlow<String?>(null)
    val mapLoadError: StateFlow<String?> = _mapLoadError.asStateFlow()

    private val _isMapLoading = MutableStateFlow(false)
    val isMapLoading: StateFlow<Boolean> = _isMapLoading.asStateFlow()

    @Volatile
    private var cachedAccessToken: String? = null

    init {
        viewModelScope.launch {
            val (savedAt, list) = driveRepository.loadBundledOrCachedCatalog()
            publishReady(list, savedAt)
            tryLoadPrimaryMapFromCache(list)
            loadBundledWeapons(list)
        }
    }

    fun hasAccessToken(): Boolean = !cachedAccessToken.isNullOrBlank()

    fun setAccessTokenAndScan(token: String) {
        cachedAccessToken = token
        runRecursiveScan(token)
    }

    fun notifyAuthError(message: String) {
        _scanState.value = DriveScanState.Error(message, needsAuth = true)
    }

    fun selectCategory(category: AssetCategory?) {
        _selectedCategory.value = category
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun runRecursiveScan(tokenOverride: String? = null) {
        val token = tokenOverride ?: cachedAccessToken
        if (token.isNullOrBlank()) {
            _scanState.value = DriveScanState.Error(
                "Autorisation Google Drive requise pour explorer les mises a jour du dossier officiel.",
                needsAuth = true,
            )
            return
        }
        viewModelScope.launch {
            _scanState.value = DriveScanState.Scanning(0, 0, "Racine")
            try {
                val scanned = driveRepository.scanMandatoryFolder(token) { folders, files, path ->
                    _scanState.value = DriveScanState.Scanning(folders, files, path)
                }.map { record ->
                    // Preserve bundled flags for files already embedded inside the APK
                    val bundled = BundledAssetCatalog.allAssets().firstOrNull { it.driveFileId == record.driveFileId }
                    if (bundled != null) {
                        record.copy(
                            bundledAssetPath = bundled.bundledAssetPath,
                            publicDownloadUrl = bundled.publicDownloadUrl,
                            downloaded = record.downloaded || bundled.bundledAssetPath != null,
                        )
                    } else {
                        record.copy(publicDownloadUrl = BundledAssetCatalog.publicDownloadUrl(record.driveFileId))
                    }
                }
                driveRepository.saveCatalog(scanned)
                publishReady(scanned, System.currentTimeMillis())
                tryLoadPrimaryMapFromCache(scanned)
                loadBundledWeapons(scanned)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val needsAuth = e.message?.contains("OAuth", ignoreCase = true) == true ||
                    e.message?.contains("401") == true
                _scanState.value = DriveScanState.Error(
                    e.localizedMessage ?: "Echec du scan Google Drive.",
                    needsAuth = needsAuth,
                )
            }
        }
    }

    fun downloadAsset(asset: DriveAssetRecord) {
        if (asset.isAvailableLocally) return
        val current = _scanState.value as? DriveScanState.Ready ?: return
        val token = cachedAccessToken
        viewModelScope.launch {
            try {
                _scanState.value = DriveScanState.Downloading(asset.name, 0, 1, 0f)
                val updated = if (!token.isNullOrBlank()) {
                    driveRepository.downloadAsset(token, asset) { progress ->
                        _scanState.value = DriveScanState.Downloading(asset.name, 0, 1, progress)
                    }
                } else {
                    // Folder is public: direct download works with no OAuth token
                    driveRepository.downloadPublicAsset(asset) { progress ->
                        _scanState.value = DriveScanState.Downloading(asset.name, 0, 1, progress)
                    }
                }
                val newList = current.assets.map {
                    if (it.driveFileId == updated.driveFileId) updated else it
                }
                driveRepository.saveCatalog(newList)
                publishReady(newList, System.currentTimeMillis())
                if (updated.category == AssetCategory.WEAPON) {
                    loadBundledWeapons(newList)
                } else {
                    tryLoadPrimaryMapFromCache(newList)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                publishReady(current.assets, current.lastScannedEpochMs)
                _mapLoadError.value = e.localizedMessage ?: "Echec du telechargement de ${asset.name}."
            }
        }
    }

    fun downloadMapBundle() {
        val current = _scanState.value as? DriveScanState.Ready ?: return
        val targets = current.assets.filter {
            !it.isFolder &&
                !it.isAvailableLocally &&
                it.compatibility == CompatibilityStatus.NATIVE_READY &&
                it.category in setOf(
                    AssetCategory.MAP, AssetCategory.TERRAIN, AssetCategory.BUILDING,
                    AssetCategory.ENVIRONMENT, AssetCategory.MATERIAL, AssetCategory.TEXTURE,
                    AssetCategory.AUDIO
                )
        }
        if (targets.isEmpty()) {
            tryLoadPrimaryMapFromCache(current.assets)
            return
        }
        val token = cachedAccessToken
        viewModelScope.launch {
            val mutable = current.assets.toMutableList()
            try {
                targets.forEachIndexed { idx, asset ->
                    _scanState.value = DriveScanState.Downloading(asset.name, idx, targets.size, 0f)
                    val updated = if (!token.isNullOrBlank()) {
                        driveRepository.downloadAsset(token, asset) { p ->
                            _scanState.value = DriveScanState.Downloading(asset.name, idx, targets.size, p)
                        }
                    } else {
                        driveRepository.downloadPublicAsset(asset) { p ->
                            _scanState.value = DriveScanState.Downloading(asset.name, idx, targets.size, p)
                        }
                    }
                    val pos = mutable.indexOfFirst { it.driveFileId == updated.driveFileId }
                    if (pos >= 0) mutable[pos] = updated
                }
                driveRepository.saveCatalog(mutable)
                publishReady(mutable, System.currentTimeMillis())
                tryLoadPrimaryMapFromCache(mutable)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                driveRepository.saveCatalog(mutable)
                publishReady(mutable, System.currentTimeMillis())
                _mapLoadError.value = e.localizedMessage ?: "Erreur lors du telechargement des assets."
            }
        }
    }

    private fun publishReady(assets: List<DriveAssetRecord>, timestamp: Long) {
        val (report, manifest) = AssetAnalyzer.buildReportAndManifest(assets)
        _scanState.value = DriveScanState.Ready(
            rootFolderId = NexusDriveConfig.MANDATORY_FOLDER_ID,
            assets = assets,
            mapManifest = manifest,
            report = report,
            lastScannedEpochMs = timestamp,
        )
    }

    private fun loadBundledWeapons(assets: List<DriveAssetRecord>) {
        val am = assetManager ?: return
        val weaponRecords = assets.filter {
            !it.isFolder && it.category == AssetCategory.WEAPON && it.isAvailableLocally
        }
        if (weaponRecords.isEmpty()) return
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                buildMap {
                    for (w in weaponRecords) {
                        OriginalMapLoader.loadWeaponFromAssetManager(am, w).onSuccess { model ->
                            put(w.driveFileId, model)
                        }
                    }
                }
            }
            if (loaded.isNotEmpty()) {
                _loadedWeapons.value = loaded
            }
        }
    }

    private fun tryLoadPrimaryMapFromCache(assets: List<DriveAssetRecord>) {
        val (_, manifest) = AssetAnalyzer.buildReportAndManifest(assets)
        val primary = manifest.primaryMapAsset
        if (primary == null || !primary.isAvailableLocally) {
            _loadedMapScene.value = null
            _mapLoadError.value = manifest.diagnosticNote
            return
        }
        if (_loadedMapScene.value?.sourceFileName == primary.name) return
        _isMapLoading.value = true
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                OriginalMapLoader.loadFromCachedAssets(primary, assets, assetManager)
            }
            res.onSuccess { scene ->
                _loadedMapScene.value = scene
                _mapLoadError.value = null
            }.onFailure { err ->
                _loadedMapScene.value = null
                _mapLoadError.value = err.message ?: "Impossible de parser la carte originale."
            }
            _isMapLoading.value = false
        }
    }
}
