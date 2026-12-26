package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.firebase.NexusRepository
import com.example.core.model.FriendEntry
import com.example.core.model.GameMode
import com.example.core.model.GraphicsProfile
import com.example.core.model.HudLayoutConfig
import com.example.core.model.InventoryItem
import com.example.core.model.ItemRarity
import com.example.core.model.LeaderboardEntry
import com.example.core.model.LobbyMessage
import com.example.core.model.LobbyStatus
import com.example.core.model.MatchHistoryEntry
import com.example.core.model.MatchLobby
import com.example.core.model.PhaseStatus
import com.example.core.model.ProductionPhaseRecord
import com.example.core.model.UiState
import com.example.core.model.UserProfile
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class NexusViewModel(
    private val repository: NexusRepository,
    private val currentUserId: String,
    initialDisplayName: String?,
) : ViewModel() {

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _activeLobbyId = MutableStateFlow<String?>(null)
    val activeLobbyId: StateFlow<String?> = _activeLobbyId.asStateFlow()

    init {
        viewModelScope.launch {
            repository.ensureUserProfile(initialDisplayName).onFailure {
                _toastMessage.value = "Synchronisation profil differee : ${it.localizedMessage}"
            }
        }
    }

    val profileState: StateFlow<UiState<UserProfile?>> =
        repository.observeProfile(currentUserId).toUiState("profil")

    val inventoryState: StateFlow<UiState<List<InventoryItem>>> =
        repository.observeInventory(currentUserId).toUiState("inventaire")

    val matchesState: StateFlow<UiState<List<MatchHistoryEntry>>> =
        repository.observeMatches(currentUserId).toUiState("historique")

    val friendsState: StateFlow<UiState<List<FriendEntry>>> =
        repository.observeFriends(currentUserId).toUiState("amis")

    val lobbiesState: StateFlow<UiState<List<MatchLobby>>> =
        repository.observeLobbies(currentUserId).toUiState("lobbies")

    val leaderboardState: StateFlow<UiState<List<LeaderboardEntry>>> =
        repository.observeLeaderboard(currentUserId).toUiState("classement")

    val lobbyMessagesState: StateFlow<UiState<List<LobbyMessage>>> =
        _activeLobbyId.flatMapLatest { lobbyId ->
            if (lobbyId.isNullOrBlank()) flowOf(emptyList())
            else repository.observeLobbyMessages(lobbyId, currentUserId)
        }.toUiState("chat")

    fun consumeToast() {
        _toastMessage.value = null
    }

    fun selectLobby(lobbyId: String?) {
        _activeLobbyId.value = lobbyId
    }

    fun updateGraphicsProfile(profile: GraphicsProfile) = viewModelScope.launch {
        repository.updateProfileSettings(graphicsProfile = profile)
            .onSuccess { _toastMessage.value = "Profil graphique applique : ${profile.label}" }
            .onFailure { _toastMessage.value = it.localizedMessage ?: "Erreur sauvegarde profil graphique." }
    }

    fun updateCallsign(callsign: String) = viewModelScope.launch {
        repository.updateProfileSettings(callsign = callsign)
            .onSuccess { _toastMessage.value = "Pseudo mis a jour." }
            .onFailure { _toastMessage.value = it.localizedMessage ?: "Erreur mise a jour pseudo." }
    }

    fun updateSensitivityAndAudio(sensitivity: Double, audioVolume: Double) = viewModelScope.launch {
        repository.updateProfileSettings(sensitivity = sensitivity, audioVolume = audioVolume)
            .onSuccess { _toastMessage.value = "Reglages controles & audio enregistres." }
            .onFailure { _toastMessage.value = it.localizedMessage ?: "Erreur sauvegarde reglages." }
    }

    fun updateHudLayout(layout: HudLayoutConfig) = viewModelScope.launch {
        repository.updateProfileSettings(hudLayout = layout)
            .onSuccess { _toastMessage.value = "Disposition HUD enregistree." }
            .onFailure { _toastMessage.value = it.localizedMessage ?: "Erreur sauvegarde HUD." }
    }

    fun equipOperator(driveFileId: String, name: String) = viewModelScope.launch {
        repository.updateProfileSettings(selectedOperatorId = driveFileId)
            .onSuccess { _toastMessage.value = "Operateur equipe : $name" }
            .onFailure { _toastMessage.value = it.localizedMessage ?: "Erreur equipement operateur." }
    }

    fun equipWeapon(driveFileId: String, name: String) = viewModelScope.launch {
        repository.updateProfileSettings(selectedWeaponId = driveFileId)
            .onSuccess { _toastMessage.value = "Arme equipee : $name" }
            .onFailure { _toastMessage.value = it.localizedMessage ?: "Erreur equipement arme." }
    }

    fun addAssetToInventory(driveId: String, name: String, category: String, rarity: ItemRarity) = viewModelScope.launch {
        repository.addInventoryItem(driveId, name, category, rarity)
            .onSuccess { _toastMessage.value = "Ajoute a l'inventaire : $name" }
            .onFailure { _toastMessage.value = it.localizedMessage ?: "Erreur ajout inventaire." }
    }

    fun toggleInventoryEquipped(itemId: String, equipped: Boolean) = viewModelScope.launch {
        repository.toggleInventoryEquipped(itemId, equipped)
            .onFailure { _toastMessage.value = it.localizedMessage ?: "Erreur mise a jour inventaire." }
    }

    fun removeInventoryItem(itemId: String) = viewModelScope.launch {
        repository.removeInventoryItem(itemId)
            .onSuccess { _toastMessage.value = "Objet retire de l'inventaire." }
            .onFailure { _toastMessage.value = it.localizedMessage ?: "Erreur suppression objet." }
    }

    fun createLobby(mode: GameMode, mapDriveFileId: String) = viewModelScope.launch {
        repository.createLobby(mode, mapDriveFileId)
            .onSuccess { id ->
                _activeLobbyId.value = id
                _toastMessage.value = "Lobby ${mode.label} cree."
            }
            .onFailure { _toastMessage.value = it.localizedMessage ?: "Erreur creation lobby." }
    }

    fun joinLobby(lobbyId: String) = viewModelScope.launch {
        repository.joinLobbyById(lobbyId)
            .onSuccess {
                _activeLobbyId.value = lobbyId
                _toastMessage.value = "Lobby rejoint."
            }
            .onFailure { _toastMessage.value = it.localizedMessage ?: "Impossible de rejoindre le lobby." }
    }

    fun updateLobbyStatus(lobbyId: String, status: LobbyStatus, zoneStage: Long = 0L) = viewModelScope.launch {
        repository.updateLobbyStatus(lobbyId, status, zoneStage)
            .onFailure { _toastMessage.value = it.localizedMessage ?: "Erreur mise a jour lobby." }
    }

    fun sendChat(lobby: MatchLobby, callsign: String, text: String) = viewModelScope.launch {
        repository.sendLobbyMessage(lobby, callsign, text)
            .onFailure { _toastMessage.value = it.localizedMessage ?: "Message non envoye." }
    }

    fun addFriend(callsign: String) = viewModelScope.launch {
        repository.addFriend(callsign)
            .onSuccess { _toastMessage.value = "Demande d'ami ajoutee : $callsign" }
            .onFailure { _toastMessage.value = it.localizedMessage ?: "Erreur ajout ami." }
    }

    fun submitReport(category: String, targetId: String, reason: String) = viewModelScope.launch {
        repository.submitAntiCheatReport(category, targetId, reason, "MEDIUM")
            .onSuccess { _toastMessage.value = "Signalement enregistre pour analyse anti-triche." }
            .onFailure { _toastMessage.value = it.localizedMessage ?: "Echec envoi signalement." }
    }

    fun recordMatch(
        mode: GameMode,
        placement: Int,
        eliminations: Int,
        damageDealt: Int,
        survivalSeconds: Int,
        peakSpeedMps: Float,
        mapFileName: String,
    ) = viewModelScope.launch {
        val profile = (profileState.value as? UiState.Success)?.data ?: return@launch
        repository.recordMatchResult(
            profile, mode, placement, eliminations, damageDealt, survivalSeconds, peakSpeedMps, mapFileName
        ).onSuccess { res ->
            _toastMessage.value = if (res.validated) {
                "Partie enregistree et validee (Top $placement)."
            } else {
                "Partie marquee suspecte : ${res.anomalies.joinToString()}"
            }
        }.onFailure {
            _toastMessage.value = it.localizedMessage ?: "Erreur sauvegarde resultat."
        }
    }

    fun buildProductionTracker(hasDriveScan: Boolean, hasMapLoaded: Boolean, audioCount: Int): List<ProductionPhaseRecord> = listOf(
        ProductionPhaseRecord(
            1, "Analyse Google Drive",
            if (hasDriveScan) PhaseStatus.VALIDATED else PhaseStatus.IN_PROGRESS,
            if (hasDriveScan) 100 else 50,
            "OAuth drive.readonly configure",
            if (hasDriveScan) "Aucune erreur de connexion" else "En attente du premier scan utilisateur",
            "Verifier les dependances signalees",
        ),
        ProductionPhaseRecord(
            2, "Moteur & Architecture", PhaseStatus.IMPLEMENTED, 90,
            "Compilation Kotlin + OpenGL ES 3.0", "Format propriétaire UE/Unity a exporter si present",
            "Valider 60 FPS sur appareil cible",
        ),
        ProductionPhaseRecord(
            3, "Controleur FPS", PhaseStatus.IMPLEMENTED, 85,
            "Marche, sprint, saut, accroupissement, glissade, parachute", "Aucune",
            "Tests terrain sur carte originale",
        ),
        ProductionPhaseRecord(
            4, "Combat & Armement", PhaseStatus.IMPLEMENTED, 75,
            "Tir raycast, recul, rechargement, switch arme", "Aucune arme de remplacement generee",
            "Lier animations/sons du Drive",
        ),
        ProductionPhaseRecord(
            5, "Personnages & Operateurs",
            if (hasDriveScan) PhaseStatus.IN_PROGRESS else PhaseStatus.BLOCKED,
            if (hasDriveScan) 50 else 20,
            "Catalogue et equipement Firestore", "Dependant des modeles du Drive",
            "Afficher les rigs compatibles",
        ),
        ProductionPhaseRecord(
            6, "Integration Carte Originale",
            if (hasMapLoaded) PhaseStatus.VALIDATED else PhaseStatus.IN_PROGRESS,
            if (hasMapLoaded) 90 else 40,
            "Parseur OBJ/MTL & glTF 2.0/GLB actif",
            if (hasMapLoaded) "Aucune" else "En attente du telechargement/export Drive",
            "Verifier collisions & textures",
        ),
        ProductionPhaseRecord(
            7, "Mode Battle Royale", PhaseStatus.IMPLEMENTED, 80,
            "Zone sure, degats zone, parachutage, fin de partie", "100 joueurs temps reel necessite serveur dedie",
            "Brancher serveur autoritaire",
        ),
        ProductionPhaseRecord(
            8, "Inventaire & Loot", PhaseStatus.IMPLEMENTED, 80,
            "Loot sur carte + inventaire Firestore", "Aucune",
            "Equilibrage tables de loot",
        ),
        ProductionPhaseRecord(
            9, "Multijoueur & Backend", PhaseStatus.IMPLEMENTED, 75,
            "Google Sign-In, Firestore rules, lobbies, chat, classement", "Physique 100 joueurs hors portee Firestore seul",
            "Tests charge & serveur dedie",
        ),
        ProductionPhaseRecord(
            10, "Interface & Editeur HUD", PhaseStatus.IMPLEMENTED, 90,
            "Tous ecrans tactiques + drag/scale HUD sauvegarde", "Aucune",
            "Polish tablettes / paysages",
        ),
        ProductionPhaseRecord(
            11, "Audio spatialise Drive",
            if (audioCount > 0) PhaseStatus.IMPLEMENTED else PhaseStatus.BLOCKED,
            if (audioCount > 0) 80 else 15,
            "SoundPool panoramique stereo actif",
            if (audioCount > 0) "Aucune" else "Aucun fichier audio telecharge du Drive",
            "Assigner SFX armes et pas",
        ),
        ProductionPhaseRecord(
            12, "Graphismes & 4 Profils", PhaseStatus.IMPLEMENTED, 85,
            "Faible/Moyen/Eleve/Ultra + fog + speculaire", "Ombres dynamiques completes prevues v2",
            "Profiling GPU mobile",
        ),
        ProductionPhaseRecord(
            13, "Optimisation Android", PhaseStatus.IN_PROGRESS, 65,
            "Texture mipmap, culling face, sans perms stockage", "Tests thermiques sur appareils reels requis",
            "Mesures RAM/batterie",
        ),
        ProductionPhaseRecord(
            14, "Securite & Anti-triche", PhaseStatus.IMPLEMENTED, 85,
            "Regles Firestore zero-trust + validation stats + signalements", "Validation serveur temps reel a ajouter",
            "Audit penetration serveur",
        ),
        ProductionPhaseRecord(
            15, "Tests & QA", PhaseStatus.IN_PROGRESS, 60,
            "Tests regles Firestore & tests JVM", "Tests physiques sur emulateur/device a effectuer",
            "Valider boucle E2E complete",
        ),
        ProductionPhaseRecord(
            16, "Production Android", PhaseStatus.IN_PROGRESS, 55,
            "Build APK debug + icones adaptatives", "Signer AAB release en production",
            "Livraison finale Play Store",
        ),
    )

    private fun <T> Flow<T>.toUiState(label: String): StateFlow<UiState<T>> =
        map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w("NexusVM", "Error observing $label", rootError)
                emit(UiState.Error(rootError.message ?: "Erreur lors du chargement ($label)."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = UiState.Loading,
            )
}
