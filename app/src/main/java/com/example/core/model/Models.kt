package com.example.core.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class GraphicsProfile(
    val label: String,
    val resolutionScale: Float,
    val shadowQuality: Int,
    val drawDistance: Float,
    val maxParticles: Int,
    val targetFps: Int,
) {
    LOW("Faible", 0.65f, 0, 140f, 32, 60),
    MEDIUM("Moyen", 0.80f, 1, 220f, 64, 60),
    HIGH("Eleve", 0.92f, 2, 340f, 128, 60),
    ULTRA("Ultra", 1.00f, 3, 520f, 256, 60);

    companion object {
        fun fromRaw(raw: String?): GraphicsProfile =
            entries.firstOrNull { it.name == raw } ?: HIGH
    }
}

enum class GameMode(val label: String, val teamSize: Int, val maxPlayers: Int) {
    SOLO("Solo", 1, 100),
    DUO("Duo", 2, 100),
    SQUAD("Escouade", 4, 100);

    companion object {
        fun fromRaw(raw: String?): GameMode =
            entries.firstOrNull { it.name == raw } ?: SOLO
    }
}

enum class LobbyStatus(val label: String) {
    WAITING("En attente"),
    COUNTDOWN("Compte a rebours"),
    AIRDROP("Deploiement aerien"),
    ACTIVE("Combat en cours"),
    FINISHED("Terminee");

    companion object {
        fun fromRaw(raw: String?): LobbyStatus =
            entries.firstOrNull { it.name == raw } ?: WAITING
    }
}

enum class ItemRarity(val label: String) {
    COMMON("Commun"),
    RARE("Rare"),
    EPIC("Epique"),
    LEGENDARY("Legendaire");

    companion object {
        fun fromRaw(raw: String?): ItemRarity =
            entries.firstOrNull { it.name == raw } ?: COMMON
    }
}

enum class WeaponCategory(val label: String) {
    ASSAULT_RIFLE("Fusils d'assaut"),
    SNIPER("Fusils de precision"),
    SMG("Mitraillettes"),
    SHOTGUN("Fusils a pompe"),
    PISTOL("Pistolets"),
    LMG("Mitrailleuses"),
    SECONDARY("Armes secondaires"),
    TACTICAL("Grenades & Tactique"),
}

enum class PhaseStatus(val label: String) {
    NOT_STARTED("Non commence"),
    IN_PROGRESS("En cours"),
    IMPLEMENTED("Implémente"),
    TESTING("En test"),
    VALIDATED("Valide"),
    BLOCKED("Bloque"),
}

data class HudLayoutConfig(
    val globalScale: Double = 1.0,
    val globalOpacity: Double = 0.90,
    val joystickX: Double = 0.21,
    val joystickY: Double = 0.70,
    val fireX: Double = 0.82,
    val fireY: Double = 0.65,
    val adsX: Double = 0.62,
    val adsY: Double = 0.58,
    val jumpX: Double = 0.85,
    val jumpY: Double = 0.51,
    val crouchX: Double = 0.83,
    val crouchY: Double = 0.77,
    val slideX: Double = 0.63,
    val slideY: Double = 0.74,
    val reloadX: Double = 0.86,
    val reloadY: Double = 0.39,
    val swapX: Double = 0.16,
    val swapY: Double = 0.53,
) {
    fun toFirestoreMap(): Map<String, Double> = mapOf(
        "globalScale" to globalScale.coerceIn(0.7, 1.5),
        "globalOpacity" to globalOpacity.coerceIn(0.3, 1.0),
        "joystickX" to joystickX.coerceIn(0.0, 1.0),
        "joystickY" to joystickY.coerceIn(0.0, 1.0),
        "fireX" to fireX.coerceIn(0.0, 1.0),
        "fireY" to fireY.coerceIn(0.0, 1.0),
        "adsX" to adsX.coerceIn(0.0, 1.0),
        "adsY" to adsY.coerceIn(0.0, 1.0),
        "jumpX" to jumpX.coerceIn(0.0, 1.0),
        "jumpY" to jumpY.coerceIn(0.0, 1.0),
        "crouchX" to crouchX.coerceIn(0.0, 1.0),
        "crouchY" to crouchY.coerceIn(0.0, 1.0),
        "slideX" to slideX.coerceIn(0.0, 1.0),
        "slideY" to slideY.coerceIn(0.0, 1.0),
        "reloadX" to reloadX.coerceIn(0.0, 1.0),
        "reloadY" to reloadY.coerceIn(0.0, 1.0),
        "swapX" to swapX.coerceIn(0.0, 1.0),
        "swapY" to swapY.coerceIn(0.0, 1.0),
    )

    companion object {
        fun fromMap(raw: Map<String, Any>?): HudLayoutConfig {
            if (raw == null) return HudLayoutConfig()
            fun d(key: String, def: Double): Double =
                ((raw[key] as? Number)?.toDouble() ?: def).coerceIn(
                    if (key == "globalScale") 0.7 else if (key == "globalOpacity") 0.3 else 0.0,
                    if (key == "globalScale") 1.5 else 1.0
                )
            return HudLayoutConfig(
                globalScale = d("globalScale", 1.0),
                globalOpacity = d("globalOpacity", 0.90),
                joystickX = d("joystickX", 0.21),
                joystickY = d("joystickY", 0.70),
                fireX = d("fireX", 0.82),
                fireY = d("fireY", 0.65),
                adsX = d("adsX", 0.62),
                adsY = d("adsY", 0.58),
                jumpX = d("jumpX", 0.85),
                jumpY = d("jumpY", 0.51),
                crouchX = d("crouchX", 0.83),
                crouchY = d("crouchY", 0.77),
                slideX = d("slideX", 0.63),
                slideY = d("slideY", 0.74),
                reloadX = d("reloadX", 0.86),
                reloadY = d("reloadY", 0.39),
                swapX = d("swapX", 0.16),
                swapY = d("swapY", 0.53),
            )
        }
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val callsign: String = "OPERATEUR",
    val selectedOperatorId: String = "",
    val selectedWeaponId: String = "",
    val graphicsProfile: String = GraphicsProfile.HIGH.name,
    val sensitivity: Double = 1.4,
    val audioVolume: Double = 0.8,
    val hudLayout: Map<String, Any> = emptyMap(),
    val level: Long = 1L,
    val xp: Long = 0L,
    val matchesPlayed: Long = 0L,
    val wins: Long = 0L,
    val eliminations: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class InventoryItem(
    @DocumentId val id: String = "",
    val assetDriveId: String = "",
    val name: String = "",
    val category: String = "",
    val quantity: Long = 1L,
    val equipped: Boolean = false,
    val rarity: String = ItemRarity.COMMON.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class MatchHistoryEntry(
    @DocumentId val id: String = "",
    val mode: String = GameMode.SOLO.name,
    val placement: Long = 100L,
    val eliminations: Long = 0L,
    val damageDealt: Long = 0L,
    val survivalSeconds: Long = 0L,
    val mapFileName: String = "",
    val validated: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class FriendEntry(
    @DocumentId val id: String = "",
    val friendCallsign: String = "",
    val status: String = "PENDING",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class MatchLobby(
    @DocumentId val id: String = "",
    val hostUserId: String = "",
    val code: String = "",
    val mode: String = GameMode.SOLO.name,
    val status: String = LobbyStatus.WAITING.name,
    val mapDriveFileId: String = "",
    val memberUids: List<String> = emptyList(),
    val maxPlayers: Long = 100L,
    val zoneStage: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class LobbyMessage(
    @DocumentId val id: String = "",
    val senderId: String = "",
    val senderCallsign: String = "",
    val text: String = "",
    val memberUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class LeaderboardEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val callsign: String = "",
    val wins: Long = 0L,
    val eliminations: Long = 0L,
    val matchesPlayed: Long = 0L,
    val score: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class AntiCheatReport(
    @DocumentId val id: String = "",
    val reporterId: String = "",
    val category: String = "OTHER",
    val targetId: String = "",
    val reason: String = "",
    val severity: String = "LOW",
    @ServerTimestamp val createdAt: Timestamp? = null,
)

data class ProductionPhaseRecord(
    val number: Int,
    val title: String,
    val status: PhaseStatus,
    val progressPercent: Int,
    val testsDone: String,
    val issuesDetected: String,
    val nextTask: String,
)
