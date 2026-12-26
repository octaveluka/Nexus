package com.example.core.firebase

import android.content.Context
import com.example.R
import com.example.core.model.AntiCheatReport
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
import com.example.core.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot.ServerTimestampBehavior
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlin.random.Random

class NexusRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("Connexion Google requise avant d'acceder a Firestore.")

    private fun <T> Flow<T>.logFirestoreErrors(
        uid: String,
        operationType: OperationType,
        path: String,
    ): Flow<T> = catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
        throw error
    }

    fun observeProfile(userId: String): Flow<UserProfile?> = flow {
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(UserProfile::class.java, ServerTimestampBehavior.ESTIMATE)
                }
                .logFirestoreErrors(userId, OperationType.GET, path)
        )
    }

    suspend fun ensureUserProfile(defaultDisplayName: String?): Result<Unit> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Utilisateur non authentifie."))
        val path = "users/$uid"
        return try {
            val docRef = db.collection("users").document(uid)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val safeCallsign = AntiCheatValidator.sanitizeCallsign(
                    defaultDisplayName ?: "OPERATEUR_${uid.take(4)}"
                )
                val payload = mapOf(
                    "userId" to uid,
                    "callsign" to safeCallsign,
                    "selectedOperatorId" to "",
                    "selectedWeaponId" to "",
                    "graphicsProfile" to GraphicsProfile.HIGH.name,
                    "sensitivity" to 1.4,
                    "audioVolume" to 0.8,
                    "hudLayout" to HudLayoutConfig().toFirestoreMap(),
                    "level" to 1L,
                    "xp" to 0L,
                    "matchesPlayed" to 0L,
                    "wins" to 0L,
                    "eliminations" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.set(payload).await()
                upsertLeaderboard(uid, safeCallsign, 0L, 0L, 0L)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateProfileSettings(
        callsign: String? = null,
        selectedOperatorId: String? = null,
        selectedWeaponId: String? = null,
        graphicsProfile: GraphicsProfile? = null,
        sensitivity: Double? = null,
        audioVolume: Double? = null,
        hudLayout: HudLayoutConfig? = null,
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            docPath = "users/$uid"
            val updates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
            if (callsign != null) {
                val clean = AntiCheatValidator.sanitizeCallsign(callsign)
                require(clean.length in 2..24) { "Le pseudo doit contenir entre 2 et 24 caracteres." }
                updates["callsign"] = clean
            }
            if (selectedOperatorId != null) updates["selectedOperatorId"] = selectedOperatorId.take(128)
            if (selectedWeaponId != null) updates["selectedWeaponId"] = selectedWeaponId.take(128)
            if (graphicsProfile != null) updates["graphicsProfile"] = graphicsProfile.name
            if (sensitivity != null) updates["sensitivity"] = sensitivity.coerceIn(0.2, 5.0)
            if (audioVolume != null) updates["audioVolume"] = audioVolume.coerceIn(0.0, 1.0)
            if (hudLayout != null) updates["hudLayout"] = hudLayout.toFirestoreMap()
            db.collection("users").document(uid).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    fun observeInventory(userId: String): Flow<List<InventoryItem>> = flow {
        val path = "users/$userId/inventory"
        emitAll(
            db.collection("users").document(userId).collection("inventory")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(InventoryItem::class.java, ServerTimestampBehavior.ESTIMATE)
                }
                .logFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    suspend fun addInventoryItem(
        assetDriveId: String,
        name: String,
        category: String,
        rarity: ItemRarity = ItemRarity.COMMON,
        quantity: Long = 1L,
    ): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/inventory"
        return try {
            val uid = requireUserId()
            require(assetDriveId.isNotBlank() && assetDriveId.length <= 128)
            val safeName = name.trim().take(80).ifEmpty { "Objet" }
            val safeCategory = category.trim().take(40).ifEmpty { "OTHER" }
            val docRef = db.collection("users").document(uid).collection("inventory").document()
            path = docRef.path
            val payload = mapOf(
                "assetDriveId" to assetDriveId,
                "name" to safeName,
                "category" to safeCategory,
                "quantity" to quantity.coerceIn(1L, 999L),
                "equipped" to false,
                "rarity" to rarity.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleInventoryEquipped(itemId: String, equipped: Boolean): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/inventory/$itemId"
        return try {
            val uid = requireUserId()
            require(itemId.isNotBlank())
            path = "users/$uid/inventory/$itemId"
            db.document(path).update(
                mapOf("equipped" to equipped, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun removeInventoryItem(itemId: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/inventory/$itemId"
        return try {
            val uid = requireUserId()
            require(itemId.isNotBlank())
            path = "users/$uid/inventory/$itemId"
            db.document(path).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeMatches(userId: String): Flow<List<MatchHistoryEntry>> = flow {
        val path = "users/$userId/matches"
        emitAll(
            db.collection("users").document(userId).collection("matches")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(30)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(MatchHistoryEntry::class.java, ServerTimestampBehavior.ESTIMATE)
                }
                .logFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    suspend fun recordMatchResult(
        profile: UserProfile,
        mode: GameMode,
        placement: Int,
        eliminations: Int,
        damageDealt: Int,
        survivalSeconds: Int,
        peakSpeedMps: Float,
        mapFileName: String,
    ): Result<MatchValidationResult> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/matches"
        return try {
            val uid = requireUserId()
            val validation = AntiCheatValidator.validateMatchSummary(
                placement = placement,
                eliminations = eliminations,
                damageDealt = damageDealt,
                survivalSeconds = survivalSeconds,
                peakSpeedMps = peakSpeedMps,
            )
            val safeMapName = mapFileName.trim().take(160).ifEmpty { "Carte_Drive_Inconnue" }
            val matchRef = db.collection("users").document(uid).collection("matches").document()
            path = matchRef.path
            matchRef.set(
                mapOf(
                    "mode" to mode.name,
                    "placement" to placement.coerceIn(1, 100).toLong(),
                    "eliminations" to eliminations.coerceIn(0, 99).toLong(),
                    "damageDealt" to damageDealt.coerceIn(0, 25000).toLong(),
                    "survivalSeconds" to survivalSeconds.coerceIn(0, 7200).toLong(),
                    "mapFileName" to safeMapName,
                    "validated" to validation.validated,
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            ).await()

            if (validation.validated) {
                val newMatches = (profile.matchesPlayed + 1L).coerceAtMost(100000L)
                val newWins = (profile.wins + if (placement == 1) 1L else 0L).coerceAtMost(100000L)
                val newElims = (profile.eliminations + eliminations.toLong()).coerceAtMost(1000000L)
                val xpGain = 120L + eliminations * 50L + (if (placement == 1) 300L else (100 - placement).coerceAtLeast(0).toLong())
                val newXp = (profile.xp + xpGain).coerceAtMost(10000000L)
                val newLevel = (1L + newXp / 1000L).coerceIn(1L, 500L)
                db.collection("users").document(uid).update(
                    mapOf(
                        "matchesPlayed" to newMatches,
                        "wins" to newWins,
                        "eliminations" to newElims,
                        "xp" to newXp,
                        "level" to newLevel,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
                upsertLeaderboard(uid, profile.callsign, newWins, newElims, newMatches)
            }
            Result.success(validation)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    private suspend fun upsertLeaderboard(
        uid: String,
        callsign: String,
        wins: Long,
        eliminations: Long,
        matchesPlayed: Long,
    ) {
        val score = (wins * 500L + eliminations * 75L + matchesPlayed * 10L).coerceIn(0L, 10000000L)
        val payload = mapOf(
            "userId" to uid,
            "callsign" to AntiCheatValidator.sanitizeCallsign(callsign),
            "wins" to wins,
            "eliminations" to eliminations,
            "matchesPlayed" to matchesPlayed,
            "score" to score,
            "updatedAt" to FieldValue.serverTimestamp(),
        )
        db.collection("leaderboard").document(uid).set(payload).await()
    }

    fun observeLeaderboard(userId: String): Flow<List<LeaderboardEntry>> = flow {
        val path = "leaderboard"
        emitAll(
            db.collection(path)
                .whereGreaterThanOrEqualTo("score", 0L)
                .orderBy("score", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(LeaderboardEntry::class.java, ServerTimestampBehavior.ESTIMATE)
                }
                .logFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    fun observeFriends(userId: String): Flow<List<FriendEntry>> = flow {
        val path = "users/$userId/friends"
        emitAll(
            db.collection("users").document(userId).collection("friends")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(FriendEntry::class.java, ServerTimestampBehavior.ESTIMATE)
                }
                .logFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    suspend fun addFriend(callsign: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/friends"
        return try {
            val uid = requireUserId()
            val clean = AntiCheatValidator.sanitizeCallsign(callsign)
            require(clean.length in 2..24) { "Pseudo invalide (2-24 caracteres)." }
            val docRef = db.collection("users").document(uid).collection("friends").document()
            path = docRef.path
            docRef.set(
                mapOf(
                    "friendCallsign" to clean,
                    "status" to "PENDING",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    fun observeLobbies(userId: String): Flow<List<MatchLobby>> = flow {
        val path = "lobbies"
        emitAll(
            db.collection(path)
                .whereArrayContains("memberUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(MatchLobby::class.java, ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .logFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    suspend fun createLobby(mode: GameMode, mapDriveFileId: String): Result<String> {
        var path = "lobbies"
        return try {
            val uid = requireUserId()
            val code = buildString {
                val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
                repeat(6) { append(chars[Random.nextInt(chars.length)]) }
            }
            val docRef = db.collection("lobbies").document()
            path = docRef.path
            docRef.set(
                mapOf(
                    "hostUserId" to uid,
                    "code" to code,
                    "mode" to mode.name,
                    "status" to LobbyStatus.WAITING.name,
                    "mapDriveFileId" to mapDriveFileId.take(128),
                    "memberUids" to listOf(uid),
                    "maxPlayers" to mode.maxPlayers.toLong(),
                    "zoneStage" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun joinLobbyById(lobbyId: String): Result<Unit> {
        val safeId = lobbyId.trim()
        val path = "lobbies/$safeId"
        return try {
            val uid = requireUserId()
            require(safeId.matches(Regex("^[a-zA-Z0-9_\\-]+$"))) { "ID de lobby invalide." }
            val docRef = db.collection("lobbies").document(safeId)
            val snap = docRef.get().await()
            val lobby = snap.toObject(MatchLobby::class.java, ServerTimestampBehavior.ESTIMATE)
                ?: return Result.failure(IllegalStateException("Lobby introuvable."))
            if (lobby.status != LobbyStatus.WAITING.name) {
                return Result.failure(IllegalStateException("La partie a deja commence."))
            }
            val updatedMembers = (lobby.memberUids + uid).distinct().take(4)
            docRef.update(
                mapOf("memberUids" to updatedMembers, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateLobbyStatus(lobbyId: String, status: LobbyStatus, zoneStage: Long = 0L): Result<Unit> {
        val path = "lobbies/$lobbyId"
        return try {
            requireUserId()
            db.document(path).update(
                mapOf(
                    "status" to status.name,
                    "zoneStage" to zoneStage.coerceIn(0L, 10L),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeLobbyMessages(lobbyId: String, userId: String): Flow<List<LobbyMessage>> = flow {
        val path = "lobbies/$lobbyId/messages"
        emitAll(
            db.collection("lobbies").document(lobbyId).collection("messages")
                .whereArrayContains("memberUids", userId)
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .limit(50)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(LobbyMessage::class.java, ServerTimestampBehavior.ESTIMATE)
                }
                .logFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    suspend fun sendLobbyMessage(
        lobby: MatchLobby,
        senderCallsign: String,
        text: String,
    ): Result<Unit> {
        val path = "lobbies/${lobby.id}/messages"
        return try {
            val uid = requireUserId()
            val cleanText = text.trim().take(400)
            require(cleanText.isNotEmpty()) { "Message vide." }
            val memberUids = (lobby.memberUids + uid).distinct().take(4)
            db.collection("lobbies").document(lobby.id).collection("messages").document().set(
                mapOf(
                    "senderId" to uid,
                    "senderCallsign" to AntiCheatValidator.sanitizeCallsign(senderCallsign),
                    "text" to cleanText,
                    "memberUids" to memberUids,
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun submitAntiCheatReport(
        category: String,
        targetId: String,
        reason: String,
        severity: String = "MEDIUM",
    ): Result<Unit> {
        var path = "reports"
        return try {
            val uid = requireUserId()
            val allowedCats = setOf("AIMBOT", "SPEEDHACK", "WALLHACK", "EXPLOIT", "HARASSMENT", "OTHER")
            val safeCat = if (category in allowedCats) category else "OTHER"
            val allowedSev = setOf("LOW", "MEDIUM", "HIGH")
            val safeSev = if (severity in allowedSev) severity else "MEDIUM"
            val safeTarget = targetId.trim().take(128).ifEmpty { "inconnu" }
            val safeReason = reason.trim().take(500)
            require(safeReason.length >= 3) { "Veuillez decrire le probleme (3 caracteres min)." }
            val docRef = db.collection("reports").document()
            path = docRef.path
            docRef.set(
                mapOf(
                    "reporterId" to uid,
                    "category" to safeCat,
                    "targetId" to safeTarget,
                    "reason" to safeReason,
                    "severity" to safeSev,
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }
}
