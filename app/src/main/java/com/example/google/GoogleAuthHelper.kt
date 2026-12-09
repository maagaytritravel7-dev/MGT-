package com.example.google

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.viewmodel.MainViewModel
import com.google.android.gms.auth.api.identity.Identity

@Composable
fun rememberGoogleOAuthLauncher(viewModel: MainViewModel): (List<GoogleServiceType>) -> Unit {
    val context = LocalContext.current
    val activity = context as? Activity
    val authClient = remember(context) {
        if (activity != null) Identity.getAuthorizationClient(activity)
        else Identity.getAuthorizationClient(context)
    }

    var pendingServices by remember { mutableStateOf(GoogleServiceType.entries.toList()) }

    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            runCatching {
                val authResult = authClient.getAuthorizationResultFromIntent(result.data)
                val token = authResult.accessToken
                if (!token.isNullOrBlank()) {
                    viewModel.onGoogleServicesAuthorized(pendingServices, token)
                } else {
                    viewModel.reportStatusBanner("Google authorization completed without an access token.")
                }
            }.onFailure { err ->
                viewModel.reportStatusBanner("Google OAuth failed: ${err.localizedMessage ?: "Cancelled"}")
            }
        } else {
            viewModel.reportStatusBanner("Google authorization cancelled.")
        }
    }

    return remember(authClient, consentLauncher, viewModel) {
        { services: List<GoogleServiceType> ->
            val target = services.ifEmpty { GoogleServiceType.entries.toList() }
            pendingServices = target
            authClient.authorize(GoogleWorkspaceService.buildAuthRequest(target))
                .addOnSuccessListener { authResult ->
                    val pendingIntent = authResult.pendingIntent
                    if (authResult.hasResolution() && pendingIntent != null) {
                        consentLauncher.launch(
                            IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                        )
                    } else {
                        val token = authResult.accessToken
                        if (!token.isNullOrBlank()) {
                            viewModel.onGoogleServicesAuthorized(target, token)
                        } else {
                            viewModel.reportStatusBanner("Unable to retrieve Google access token.")
                        }
                    }
                }
                .addOnFailureListener { err ->
                    viewModel.reportStatusBanner(
                        "Google OAuth unavailable: ${err.localizedMessage ?: "Check Google Play Services & OAuth config"}"
                    )
                }
        }
    }
}
