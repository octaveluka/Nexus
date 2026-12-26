package com.example.core.auth

import android.app.Activity
import android.content.Intent
import android.content.IntentSender
import android.util.Log
import com.example.core.model.NexusDriveConfig
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

sealed interface DriveAuthOutcome {
    data class Token(val accessToken: String) : DriveAuthOutcome
    data class NeedsResolution(val intentSender: IntentSender) : DriveAuthOutcome
    data class Failure(val message: String) : DriveAuthOutcome
}

object DriveOAuthHelper {
    private const val TAG = "DriveOAuth"

    suspend fun authorizeDriveReadOnly(activity: Activity): DriveAuthOutcome {
        return try {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope(NexusDriveConfig.DRIVE_READONLY_SCOPE)))
                .build()
            val result = Identity.getAuthorizationClient(activity).authorize(request).await()
            val pendingIntent = result.pendingIntent
            if (result.hasResolution() && pendingIntent != null) {
                DriveAuthOutcome.NeedsResolution(pendingIntent.intentSender)
            } else {
                val token = result.accessToken
                if (!token.isNullOrBlank()) {
                    DriveAuthOutcome.Token(token)
                } else {
                    DriveAuthOutcome.Failure("Aucun jeton d'acces Google Drive retourne.")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Drive authorization request failed", e)
            DriveAuthOutcome.Failure(
                e.localizedMessage ?: "Autorisation Google Drive refusee ou indisponible."
            )
        }
    }

    fun extractTokenFromResolution(activity: Activity, data: Intent?): DriveAuthOutcome {
        return try {
            val result = Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (!token.isNullOrBlank()) {
                DriveAuthOutcome.Token(token)
            } else {
                DriveAuthOutcome.Failure("Autorisation Google Drive incomplete : jeton absent.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse Drive authorization result", e)
            DriveAuthOutcome.Failure(
                e.localizedMessage ?: "Impossible de valider l'autorisation Google Drive."
            )
        }
    }
}
