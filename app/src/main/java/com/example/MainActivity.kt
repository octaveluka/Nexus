package com.example

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.auth.DriveAuthOutcome
import com.example.core.auth.DriveOAuthHelper
import com.example.core.auth.authStateFlow
import com.example.core.auth.findActivity
import com.example.core.auth.signOut
import com.example.core.drive.DriveRepository
import com.example.core.firebase.NexusRepository
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.MainHubScreen
import com.example.ui.theme.NexusFrontTheme
import com.example.ui.viewmodel.DriveAssetsViewModel
import com.example.ui.viewmodel.NexusViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NexusFrontTheme {
                NexusAppRoot()
            }
        }
    }
}

@Composable
private fun NexusAppRoot() {
    val auth = remember { Firebase.auth }
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            AuthenticatedNexusApp(
                currentUserId = user.uid,
                displayName = user.displayName,
            )
        }
    }
}

@Composable
private fun AuthenticatedNexusApp(
    currentUserId: String,
    displayName: String?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val nexusViewModel: NexusViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val dbId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(dbId)
                NexusViewModel(
                    repository = NexusRepository(db),
                    currentUserId = currentUserId,
                    initialDisplayName = displayName,
                )
            }
        },
    )

    val driveViewModel: DriveAssetsViewModel = viewModel(
        key = "drive_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                DriveAssetsViewModel(DriveRepository(app), app.assets)
            }
        },
    )

    val driveAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val activity = context.findActivity() ?: return@rememberLauncherForActivityResult
        if (result.resultCode == Activity.RESULT_OK) {
            when (val outcome = DriveOAuthHelper.extractTokenFromResolution(activity, result.data)) {
                is DriveAuthOutcome.Token -> driveViewModel.setAccessTokenAndScan(outcome.accessToken)
                is DriveAuthOutcome.Failure -> driveViewModel.notifyAuthError(outcome.message)
                is DriveAuthOutcome.NeedsResolution -> Unit
            }
        } else {
            driveViewModel.notifyAuthError("Autorisation Google Drive annulee par l'utilisateur.")
        }
    }

    val requestDriveAuthAndScan: () -> Unit = {
        val activity = context.findActivity()
        if (activity != null) {
            scope.launch {
                when (val outcome = DriveOAuthHelper.authorizeDriveReadOnly(activity)) {
                    is DriveAuthOutcome.Token -> driveViewModel.setAccessTokenAndScan(outcome.accessToken)
                    is DriveAuthOutcome.NeedsResolution -> {
                        driveAuthLauncher.launch(IntentSenderRequest.Builder(outcome.intentSender).build())
                    }
                    is DriveAuthOutcome.Failure -> driveViewModel.notifyAuthError(outcome.message)
                }
            }
        } else {
            driveViewModel.notifyAuthError("Contexte Activity introuvable pour l'autorisation Google Drive.")
        }
    }

    MainHubScreen(
        nexusViewModel = nexusViewModel,
        driveViewModel = driveViewModel,
        onRequestDriveAuthAndScan = requestDriveAuthAndScan,
        onSignOut = {
            signOut(credentialManager = credentialManager, scope = scope)
        },
    )
}
