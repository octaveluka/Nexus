package com.example.core.firebase

data class MatchValidationResult(
    val validated: Boolean,
    val anomalies: List<String>,
)

object AntiCheatValidator {
    private const val MAX_KILL_RATE_PER_MINUTE = 18.0
    private const val MAX_DAMAGE_PER_ELIMINATION = 600
    private const val MAX_SPEED_MPS = 16.5f
    private const val MAX_ELIMINATIONS = 99
    private const val MAX_DAMAGE = 25000
    private const val MAX_SURVIVAL_SECONDS = 7200

    fun validateMatchSummary(
        placement: Int,
        eliminations: Int,
        damageDealt: Int,
        survivalSeconds: Int,
        peakSpeedMps: Float,
    ): MatchValidationResult {
        val anomalies = mutableListOf<String>()
        if (placement !in 1..100) anomalies.add("Classement hors bornes ($placement)")
        if (eliminations !in 0..MAX_ELIMINATIONS) anomalies.add("Eliminations hors bornes ($eliminations)")
        if (damageDealt !in 0..MAX_DAMAGE) anomalies.add("Degats hors bornes ($damageDealt)")
        if (survivalSeconds !in 0..MAX_SURVIVAL_SECONDS) anomalies.add("Duree hors bornes ($survivalSeconds s)")
        if (peakSpeedMps > MAX_SPEED_MPS) anomalies.add("Vitesse anormale (${"%.1f".format(peakSpeedMps)} m/s)")
        val minutes = (survivalSeconds / 60.0).coerceAtLeast(0.5)
        if (eliminations / minutes > MAX_KILL_RATE_PER_MINUTE) {
            anomalies.add("Cadence d'eliminations anormale")
        }
        if (eliminations > 0 && damageDealt > eliminations * MAX_DAMAGE_PER_ELIMINATION + 1500) {
            anomalies.add("Ratio degats/eliminations suspect")
        }
        return MatchValidationResult(
            validated = anomalies.isEmpty(),
            anomalies = anomalies,
        )
    }

    fun sanitizeCallsign(raw: String): String =
        raw.trim()
            .replace(Regex("[^a-zA-Z0-9_\\- ]"), "")
            .take(24)
            .let { if (it.length < 2) "OP_${(100..999).random()}" else it }
}
