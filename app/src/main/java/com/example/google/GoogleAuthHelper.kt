package com.example.google

import android.accounts.Account
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.MutableContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.util.Base64
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialCustomException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.viewmodel.MainViewModel
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.signin.GoogleSignInStatusCodes
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.coroutines.resume

private const val TAG = "MGGoogleAuth"

enum class GoogleAuthErrorCategory {
    USER_CANCELLED,
    DEVELOPER_CONFIG_ERROR,
    INVALID_OAUTH_CLIENT,
    NETWORK_ERROR,
    PLAY_SERVICES_MISSING,
    CREDENTIAL_MANAGER_FAILURE,
    PERMISSION_OR_AUTH_ERROR
}

data class GoogleAuthDiagnostic(
    val category: GoogleAuthErrorCategory,
    val statusCode: Int?,
    val exceptionClass: String,
    val diagnosticMessage: String,
    val userMessage: String
)

object GoogleAuthDiagnostics {

    fun validateWebClientId(rawClientId: String?): String? {
        val trimmed = rawClientId?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        if (!trimmed.endsWith(".apps.googleusercontent.com")) return null
        if (trimmed.startsWith("YOUR_", ignoreCase = true) || trimmed.contains("PLACEHOLDER", ignoreCase = true)) {
            return null
        }
        return trimmed
    }

    fun classifyApiException(stage: String, e: ApiException): GoogleAuthDiagnostic {
        val code = e.statusCode
        val statusName = CommonStatusCodes.getStatusCodeString(code)
        val rawMsg = e.statusMessage ?: e.localizedMessage.orEmpty()
        val lower = rawMsg.lowercase()

        val (category, userMsg) = when (code) {
            CommonStatusCodes.CANCELED,
            GoogleSignInStatusCodes.SIGN_IN_CANCELLED -> {
                if ("developer" in lower || "sha" in lower || "10:" in lower || "client" in lower) {
                    GoogleAuthErrorCategory.DEVELOPER_CONFIG_ERROR to
                        "Developer OAuth configuration error ($code: $statusName). Check package name & APK signing SHA-1 in Google Cloud Console."
                } else {
                    GoogleAuthErrorCategory.USER_CANCELLED to
                        "Google authorization was cancelled by user."
                }
            }

            CommonStatusCodes.DEVELOPER_ERROR -> GoogleAuthErrorCategory.DEVELOPER_CONFIG_ERROR to
                "Developer configuration error (10: DEVELOPER_ERROR). Verify package name, APK signing SHA-1 fingerprint, and Android OAuth Client ID in Google Cloud Console."

            GoogleSignInStatusCodes.SIGN_IN_FAILED -> GoogleAuthErrorCategory.INVALID_OAUTH_CLIENT to
                "Invalid OAuth Client ID or Consent Screen configuration (12500). Verify Web Client ID, OAuth Consent Screen, Test Users, and enabled APIs."

            CommonStatusCodes.NETWORK_ERROR -> GoogleAuthErrorCategory.NETWORK_ERROR to
                "Network error during Google authorization (7). Check internet connection and retry."

            ConnectionResult.SERVICE_MISSING,
            CommonStatusCodes.SERVICE_VERSION_UPDATE_REQUIRED,
            CommonStatusCodes.SERVICE_DISABLED,
            ConnectionResult.SERVICE_INVALID,
            CommonStatusCodes.API_NOT_CONNECTED,
            CommonStatusCodes.CONNECTION_SUSPENDED_DURING_CALL -> GoogleAuthErrorCategory.PLAY_SERVICES_MISSING to
                "Google Play Services missing, disabled, or outdated ($code: $statusName). Update Google Play Services and retry."

            CommonStatusCodes.SIGN_IN_REQUIRED,
            CommonStatusCodes.INVALID_ACCOUNT,
            CommonStatusCodes.TIMEOUT,
            GoogleSignInStatusCodes.SIGN_IN_CURRENTLY_IN_PROGRESS -> GoogleAuthErrorCategory.PERMISSION_OR_AUTH_ERROR to
                "Google authorization failed ($code: $statusName). ${rawMsg.ifBlank { "Please re-select your Google account and grant permissions." }}"

            else -> {
                if ("client" in lower || "oauth" in lower) {
                    GoogleAuthErrorCategory.INVALID_OAUTH_CLIENT to
                        "Invalid OAuth client configuration ($code: $statusName). ${rawMsg.take(140)}"
                } else {
                    GoogleAuthErrorCategory.PERMISSION_OR_AUTH_ERROR to
                        "Google authorization error ($code: $statusName). ${rawMsg.ifBlank { "Check OAuth scopes & Cloud Console settings." }}"
                }
            }
        }

        val diagMsg = "[$stage] ApiException code=$code ($statusName) raw=${rawMsg.take(200)}"
        Log.e(TAG, diagMsg)
        return GoogleAuthDiagnostic(
            category = category,
            statusCode = code,
            exceptionClass = e::class.java.simpleName,
            diagnosticMessage = diagMsg,
            userMessage = userMsg
        )
    }

    fun classifyCredentialException(stage: String, e: GetCredentialException): GoogleAuthDiagnostic {
        val rawMsg = e.errorMessage?.toString().orEmpty()
        val lower = rawMsg.lowercase()

        val (category, userMsg) = when (e) {
            is GetCredentialCancellationException -> {
                if ("developer" in lower || "10:" in lower || "client" in lower || "sha" in lower || "12500" in lower) {
                    GoogleAuthErrorCategory.DEVELOPER_CONFIG_ERROR to
                        "Developer configuration error during Google account selection: ${rawMsg.ifBlank { "Check OAuth Client ID and APK SHA-1 fingerprint." }}"
                } else {
                    GoogleAuthErrorCategory.USER_CANCELLED to
                        "Google account selection was cancelled by user."
                }
            }

            is NoCredentialException -> GoogleAuthErrorCategory.CREDENTIAL_MANAGER_FAILURE to
                "No Google account available in Credential Manager. Add a Google account on this device or check OAuth Test Users / Web Client ID."

            is GetCredentialProviderConfigurationException,
            is GetCredentialUnsupportedException -> GoogleAuthErrorCategory.PLAY_SERVICES_MISSING to
                "Google Play Services / Credential Manager provider unavailable (${e.type}). Update Google Play Services on this device."

            is GetCredentialInterruptedException -> GoogleAuthErrorCategory.NETWORK_ERROR to
                "Google sign-in was interrupted (${e.type}). Please retry."

            is GetCredentialCustomException -> {
                when {
                    "10" in lower || "developer" in lower || "sha" in lower || "package" in lower ->
                        GoogleAuthErrorCategory.DEVELOPER_CONFIG_ERROR to
                            "Developer OAuth error (${e.type}): Verify Android OAuth Client ID, package name, and APK SHA-1. $rawMsg"
                    "12500" in lower || "client" in lower || "server_client_id" in lower ->
                        GoogleAuthErrorCategory.INVALID_OAUTH_CLIENT to
                            "Invalid OAuth Web Client ID (${e.type}): Verify default_web_client_id and OAuth Consent Screen. $rawMsg"
                    "network" in lower || "timeout" in lower ->
                        GoogleAuthErrorCategory.NETWORK_ERROR to
                            "Network error during Google sign-in: ${rawMsg.ifBlank { "Check internet connection." }}"
                    else ->
                        GoogleAuthErrorCategory.CREDENTIAL_MANAGER_FAILURE to
                            "Credential Manager error (${e.type}): ${rawMsg.ifBlank { "Unable to select Google account." }}"
                }
            }

            else -> when {
                "network" in lower || "timeout" in lower ->
                    GoogleAuthErrorCategory.NETWORK_ERROR to
                        "Network error during Google sign-in: ${rawMsg.ifBlank { "Check internet connection." }}"
                "developer" in lower || "10" in lower ->
                    GoogleAuthErrorCategory.DEVELOPER_CONFIG_ERROR to
                        "Developer configuration error (${e.type}): $rawMsg"
                else ->
                    GoogleAuthErrorCategory.CREDENTIAL_MANAGER_FAILURE to
                        "Credential Manager failure (${e.type}): ${rawMsg.ifBlank { "Unable to open Google account selector." }}"
            }
        }

        val diagMsg = "[$stage] ${e::class.java.simpleName} type=${e.type} msg=${rawMsg.take(200)}"
        Log.e(TAG, diagMsg)
        return GoogleAuthDiagnostic(
            category = category,
            statusCode = null,
            exceptionClass = e::class.java.simpleName,
            diagnosticMessage = diagMsg,
            userMessage = userMsg
        )
    }

    fun classifyThrowable(stage: String, err: Throwable): GoogleAuthDiagnostic {
        return when (err) {
            is ApiException -> classifyApiException(stage, err)
            is GetCredentialException -> classifyCredentialException(stage, err)
            is GoogleIdTokenParsingException -> {
                val diagMsg = "[$stage] GoogleIdTokenParsingException: ${err.localizedMessage}"
                Log.e(TAG, diagMsg)
                GoogleAuthDiagnostic(
                    category = GoogleAuthErrorCategory.INVALID_OAUTH_CLIENT,
                    statusCode = null,
                    exceptionClass = err::class.java.simpleName,
                    diagnosticMessage = diagMsg,
                    userMessage = "Invalid Google ID credential returned. Verify Web Client ID configuration."
                )
            }
            else -> {
                val lower = err.localizedMessage.orEmpty().lowercase()
                val category = when {
                    "network" in lower || "timeout" in lower || "unknownhost" in lower -> GoogleAuthErrorCategory.NETWORK_ERROR
                    "play services" in lower -> GoogleAuthErrorCategory.PLAY_SERVICES_MISSING
                    else -> GoogleAuthErrorCategory.PERMISSION_OR_AUTH_ERROR
                }
                val diagMsg = "[$stage] ${err::class.java.simpleName}: ${err.localizedMessage}"
                Log.e(TAG, diagMsg)
                GoogleAuthDiagnostic(
                    category = category,
                    statusCode = null,
                    exceptionClass = err::class.java.simpleName,
                    diagnosticMessage = diagMsg,
                    userMessage = err.localizedMessage?.ifBlank { null }
                        ?: "Google authorization failed (${err::class.java.simpleName})."
                )
            }
        }
    }
}

object GoogleAuthRuntime {

    tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    fun resolveWebClientId(context: Context): String? {
        val raw = runCatching { context.getString(R.string.default_web_client_id) }.getOrNull()
        return GoogleAuthDiagnostics.validateWebClientId(raw)
    }

    fun generateSecureRandomNonce(byteLength: Int = 32): String {
        val randomBytes = ByteArray(byteLength)
        SecureRandom().nextBytes(randomBytes)
        return Base64.encodeToString(randomBytes, Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)
    }

    fun getAppSigningSha1(context: Context): String {
        return runCatching {
            val pm = context.packageManager
            val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = pkgInfo.signingInfo
                if (signingInfo != null) {
                    if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners else signingInfo.signingCertificateHistory
                } else emptyArray()
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures ?: emptyArray()
            }
            val certBytes = signatures.firstOrNull()?.toByteArray() ?: return "Unavailable"
            val digest = MessageDigest.getInstance("SHA-1").digest(certBytes)
            digest.joinToString(":") { "%02X".format(it) }
        }.getOrElse { "Unavailable" }
    }

    suspend fun clearCredentialState(context: Context) {
        runCatching {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
            Log.d(TAG, "Cleared CredentialManager state")
        }.onFailure { err ->
            Log.w(TAG, "Unable to clear CredentialManager state: ${err::class.java.simpleName}: ${err.localizedMessage}")
        }
    }

    suspend fun clearPlayServicesTokenBestEffort(context: Context, token: String?) {
        if (token.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                GoogleAuthUtil.clearToken(context, token)
                Log.d(TAG, "Cleared expired cached Google access token")
            }.onFailure { err ->
                Log.w(TAG, "clearToken failed: ${err::class.java.simpleName}: ${err.localizedMessage}")
            }
        }
    }

    /**
     * Attempts silent token refresh for a previously authorized service after HTTP 401 expiry.
     * Succeeds only if Google Play Services issues a fresh token without requiring interactive consent.
     */
    suspend fun trySilentTokenRefresh(
        context: Context,
        service: GoogleServiceType,
        expiredToken: String?,
        accountEmail: String?
    ): Result<String> {
        clearPlayServicesTokenBestEffort(context, expiredToken)
        val authClient = Identity.getAuthorizationClient(context)
        val request = GoogleWorkspaceService.buildAuthRequest(listOf(service), accountEmail)
        return suspendCancellableCoroutine { cont ->
            authClient.authorize(request)
                .addOnSuccessListener { result ->
                    val freshToken = result.accessToken
                    if (!result.hasResolution() && !freshToken.isNullOrBlank()) {
                        Log.i(TAG, "Silent token refresh succeeded for ${service.displayName}")
                        if (cont.isActive) cont.resume(Result.success(freshToken))
                    } else {
                        val msg = "${service.displayName} requires re-authorization. Tap Reconnect."
                        Log.w(TAG, "Silent token refresh needs interactive resolution for ${service.displayName}")
                        if (cont.isActive) cont.resume(Result.failure(IllegalStateException(msg)))
                    }
                }
                .addOnFailureListener { err ->
                    val diag = GoogleAuthDiagnostics.classifyThrowable("SilentRefresh:${service.name}", err)
                    if (cont.isActive) cont.resume(Result.failure(IllegalStateException(diag.userMessage)))
                }
        }
    }
}

@Composable
fun rememberGoogleOAuthLauncher(viewModel: MainViewModel): (List<GoogleServiceType>) -> Unit {
    val context = LocalContext.current
    val activity = remember(context) { with(GoogleAuthRuntime) { context.findActivity() } }
    val scope = rememberCoroutineScope()

    val authClient = remember(activity, context) {
        if (activity != null) Identity.getAuthorizationClient(activity)
        else Identity.getAuthorizationClient(context)
    }

    // Survive Activity lifecycle / configuration changes while Google consent UI is open
    var pendingServicesCsv by rememberSaveable {
        mutableStateOf(GoogleServiceType.entries.joinToString(",") { it.name })
    }
    var pendingAccountEmail by rememberSaveable { mutableStateOf("") }

    fun decodePendingServices(): List<GoogleServiceType> {
        val parsed = pendingServicesCsv.split(",")
            .mapNotNull { token -> runCatching { GoogleServiceType.valueOf(token.trim()) }.getOrNull() }
        return parsed.ifEmpty { GoogleServiceType.entries.toList() }
    }

    fun handleAuthorizedResult(
        requestedServices: List<GoogleServiceType>,
        authResult: AuthorizationResult,
        accountEmail: String
    ) {
        val token = authResult.accessToken
        if (token.isNullOrBlank()) {
            val msg = "Google authorization completed without an access token. Check OAuth consent screen & scopes."
            Log.e(TAG, msg)
            viewModel.reportServiceAuthError(requestedServices, msg)
            return
        }

        val grantedSet = authResult.grantedScopes.toSet()
        val grantedServices = if (grantedSet.isEmpty()) {
            requestedServices
        } else {
            requestedServices.filter { it.scope in grantedSet }
        }
        val deniedServices = requestedServices.filter { it !in grantedServices }

        val emailFromResult = authResult.toGoogleSignInAccount()?.email.orEmpty()
        val resolvedEmail = accountEmail.ifBlank { emailFromResult }

        if (grantedServices.isNotEmpty()) {
            Log.i(TAG, "Authorized Google services: ${grantedServices.joinToString { it.name }}")
            viewModel.onGoogleServicesAuthorized(
                services = grantedServices,
                accessToken = token,
                accountEmail = resolvedEmail.ifBlank { null }
            )
        }
        if (deniedServices.isNotEmpty()) {
            val msg = "Permission not granted for: ${deniedServices.joinToString { it.displayName }}. Grant required scopes to connect."
            Log.w(TAG, msg)
            viewModel.reportServiceAuthError(deniedServices, msg)
        }
    }

    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val targetServices = decodePendingServices()
        val data = result.data
        Log.d(TAG, "Consent launcher returned resultCode=${result.resultCode}, hasData=${data != null}")

        if (data != null) {
            try {
                val authResult = authClient.getAuthorizationResultFromIntent(data)
                handleAuthorizedResult(targetServices, authResult, pendingAccountEmail)
            } catch (e: ApiException) {
                val diag = GoogleAuthDiagnostics.classifyApiException("ConsentResult", e)
                if (diag.category == GoogleAuthErrorCategory.USER_CANCELLED) {
                    viewModel.reportStatusBanner(diag.userMessage)
                } else {
                    viewModel.reportServiceAuthError(targetServices, diag.userMessage)
                }
            } catch (e: Exception) {
                val diag = GoogleAuthDiagnostics.classifyThrowable("ConsentResult", e)
                viewModel.reportServiceAuthError(targetServices, diag.userMessage)
            }
        } else if (result.resultCode == Activity.RESULT_CANCELED) {
            val sha1 = GoogleAuthRuntime.getAppSigningSha1(context)
            Log.w(
                TAG,
                "Consent IntentSender returned RESULT_CANCELED with null data for services=${targetServices.map { it.name }}, package=${context.packageName}, sha1=$sha1"
            )
            viewModel.reportStatusBanner(
                "Google permission consent was cancelled. If no prompt appeared, verify OAuth Client SHA-1 ($sha1) & Test Users in Google Cloud Console."
            )
        } else {
            val msg = "Google authorization failed unexpectedly (resultCode=${result.resultCode})."
            Log.e(TAG, msg)
            viewModel.reportServiceAuthError(targetServices, msg)
        }
    }

    fun requestScopeAuthorization(
        target: List<GoogleServiceType>,
        accountEmail: String?
    ) {
        val request = GoogleWorkspaceService.buildAuthRequest(target, accountEmail)
        Log.d(TAG, "Requesting AuthorizationClient scopes for ${target.joinToString { it.name }}")
        authClient.authorize(request)
            .addOnSuccessListener { authResult ->
                val pendingIntent = authResult.pendingIntent
                if (authResult.hasResolution() && pendingIntent != null) {
                    runCatching {
                        consentLauncher.launch(
                            IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                        )
                    }.onFailure { err ->
                        val diag = GoogleAuthDiagnostics.classifyThrowable("LaunchConsentIntent", err)
                        viewModel.reportServiceAuthError(target, diag.userMessage)
                    }
                } else {
                    handleAuthorizedResult(target, authResult, accountEmail.orEmpty())
                }
            }
            .addOnFailureListener { err ->
                val diag = GoogleAuthDiagnostics.classifyThrowable("AuthorizationClient.authorize", err)
                if (diag.category == GoogleAuthErrorCategory.USER_CANCELLED) {
                    viewModel.reportStatusBanner(diag.userMessage)
                } else {
                    viewModel.reportServiceAuthError(target, diag.userMessage)
                }
            }
    }

    suspend fun selectGoogleAccountWithCredentialManager(
        fgActivity: Activity,
        webClientId: String
    ): Result<String?> {
        val credentialManager = CredentialManager.create(fgActivity)
        val activityContext = MutableContextWrapper(fgActivity)
        val nonce = GoogleAuthRuntime.generateSecureRandomNonce()

        // 1. Primary explicit Sign in with Google button option (opens Google Account Picker)
        val signInWithGoogleOption = GetSignInWithGoogleOption.Builder(webClientId)
            .setNonce(nonce)
            .build()
        val primaryRequest = GetCredentialRequest.Builder()
            .addCredentialOption(signInWithGoogleOption)
            .build()

        val firstAttempt = try {
            val resp = credentialManager.getCredential(request = primaryRequest, context = activityContext)
            Result.success(resp)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: GetCredentialException) {
            Result.failure(e)
        }

        val responseResult = if (firstAttempt.isSuccess) {
            firstAttempt
        } else {
            val firstErr = firstAttempt.exceptionOrNull() as? GetCredentialException
            // 2. Fallback to GetGoogleIdOption(filterByAuthorizedAccounts = false) when NoCredentialException occurs
            if (firstErr is NoCredentialException) {
                Log.w(TAG, "GetSignInWithGoogleOption returned NoCredentialException; trying GetGoogleIdOption fallback")
                val googleIdOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setAutoSelectEnabled(false)
                    .setServerClientId(webClientId)
                    .setNonce(GoogleAuthRuntime.generateSecureRandomNonce())
                    .build()
                val fallbackReq = GetCredentialRequest.Builder()
                    .addCredentialOption(googleIdOption)
                    .build()
                try {
                    Result.success(credentialManager.getCredential(request = fallbackReq, context = activityContext))
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: GetCredentialException) {
                    Result.failure(e)
                }
            } else {
                firstAttempt
            }
        }

        return responseResult.fold(
            onSuccess = { credResponse ->
                val cred = credResponse.credential
                if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    try {
                        val googleIdCred = GoogleIdTokenCredential.createFrom(cred.data)
                        val email = googleIdCred.id.trim()
                        Log.i(TAG, "Google account selected via CredentialManager")
                        Result.success(email)
                    } catch (parseErr: GoogleIdTokenParsingException) {
                        val diag = GoogleAuthDiagnostics.classifyThrowable("CredentialParse", parseErr)
                        Result.failure(IllegalStateException(diag.userMessage))
                    }
                } else {
                    val msg = "Unexpected credential type returned by Google Sign-In: ${cred.type}"
                    Log.e(TAG, msg)
                    Result.failure(IllegalStateException(msg))
                }
            },
            onFailure = { err ->
                if (err is GetCredentialUnsupportedException || err is GetCredentialProviderConfigurationException) {
                    GoogleAuthDiagnostics.classifyCredentialException("CredentialManagerUnsupported", err)
                    // Signal caller to fall back cleanly to AuthorizationClient directly if Play Services is present
                    Result.success(null)
                } else {
                    Result.failure(err)
                }
            }
        )
    }

    return remember(authClient, consentLauncher, viewModel, activity) {
        { services: List<GoogleServiceType> ->
            val target = services.ifEmpty { GoogleServiceType.entries.toList() }
            pendingServicesCsv = target.joinToString(",") { it.name }

            val fgActivity = activity
            if (fgActivity == null) {
                val msg = "Unable to start Google authorization: foreground Activity unavailable."
                Log.e(TAG, msg)
                viewModel.reportServiceAuthError(target, msg)
            } else {
                // 1. Check Google Play Services availability
                val availability = GoogleApiAvailability.getInstance()
                val gmsStatus = availability.isGooglePlayServicesAvailable(fgActivity)
                if (gmsStatus != ConnectionResult.SUCCESS) {
                    val errStr = availability.getErrorString(gmsStatus)
                    val msg = "Google Play Services unavailable ($gmsStatus: $errStr). Install/update Google Play Services to connect Google."
                    Log.e(TAG, "Play Services check failed: code=$gmsStatus ($errStr)")
                    if (availability.isUserResolvableError(gmsStatus)) {
                        runCatching { availability.getErrorDialog(fgActivity, gmsStatus, 9001)?.show() }
                    }
                    viewModel.reportServiceAuthError(target, msg)
                } else {
                    // 2. Validate Web Client ID from google-services.json
                    val webClientId = GoogleAuthRuntime.resolveWebClientId(fgActivity)
                    if (webClientId == null) {
                        val msg = "Invalid OAuth Client ID: default_web_client_id is missing or malformed in google-services.json."
                        Log.e(TAG, msg)
                        viewModel.reportServiceAuthError(target, msg)
                    } else {
                        val existingEmail = viewModel.connectedGoogleEmail.value.trim()
                        val shouldPickAccount = existingEmail.isBlank() || target.size == GoogleServiceType.entries.size
                        if (!shouldPickAccount) {
                            // Independent service connect using already-selected Google account
                            pendingAccountEmail = existingEmail
                            requestScopeAuthorization(target, existingEmail)
                        } else {
                            scope.launch {
                                val pickResult = selectGoogleAccountWithCredentialManager(fgActivity, webClientId)
                                pickResult.onSuccess { pickedEmail ->
                                    val resolved = pickedEmail?.ifBlank { null } ?: existingEmail.ifBlank { null }
                                    pendingAccountEmail = resolved.orEmpty()
                                    requestScopeAuthorization(target, resolved)
                                }.onFailure { err ->
                                    val diag = GoogleAuthDiagnostics.classifyThrowable("AccountSelection", err)
                                    if (diag.category == GoogleAuthErrorCategory.USER_CANCELLED) {
                                        viewModel.reportStatusBanner(diag.userMessage)
                                    } else {
                                        viewModel.reportServiceAuthError(target, diag.userMessage)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
