package com.danielagapov.spawn.core.session

import android.content.Context
import com.danielagapov.spawn.core.model.AuthResponseDTO
import com.danielagapov.spawn.core.model.BaseUserDTO
import com.danielagapov.spawn.core.model.UserStatus
import android.util.Log
import com.danielagapov.spawn.core.network.NetworkModule
import com.danielagapov.spawn.core.network.SpawnApi
import com.danielagapov.spawn.core.network.SpawnJson
import com.danielagapov.spawn.core.network.TokenStore
import com.danielagapov.spawn.core.network.bodyOrThrow
import com.danielagapov.spawn.core.util.ActivityColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface AuthState {
    /** Splash: checking stored tokens with quick-sign-in. */
    data object Loading : AuthState
    data object SignedOut : AuthState
    /** Has a saved session but couldn't check it (offline or server trouble) and has no saved account to show yet. */
    data object Unreachable : AuthState
    /** Signed in but onboarding isn't finished (status != ACTIVE). */
    data class Onboarding(val user: BaseUserDTO, val status: UserStatus?) : AuthState
    data class SignedIn(val user: BaseUserDTO) : AuthState
}

/**
 * App-wide singletons (no DI framework — the app is small enough).
 * Mirrors the iOS UserAuthViewModel.shared + APIService pairing.
 */
object Spawn {
    lateinit var tokens: TokenStore
        private set
    lateinit var api: SpawnApi
        private set
    lateinit var colors: ActivityColors
        private set

    private val _auth = MutableStateFlow<AuthState>(AuthState.Loading)
    val auth: StateFlow<AuthState> = _auth.asStateFlow()

    /** Bumped whenever something the feed shows changes (activity created/joined/deleted). */
    private val _feedVersion = MutableStateFlow(0)
    val feedVersion: StateFlow<Int> = _feedVersion.asStateFlow()
    private val _deletedActivities = MutableSharedFlow<String>()
    val deletedActivities = _deletedActivities.asSharedFlow()

    val currentUser: BaseUserDTO?
        get() = when (val s = _auth.value) {
            is AuthState.SignedIn -> s.user
            is AuthState.Onboarding -> s.user
            else -> null
        }

    val userId: String get() = currentUser?.id ?: ""

    fun init(context: Context) {
        tokens = TokenStore(context)
        colors = ActivityColors(context)
        api = NetworkModule.api(NetworkModule.okHttp(tokens) { signOutLocally() })
    }

    /**
     * Launch: check the saved tokens with quick-sign-in. Only a definitive "no" from the server signs the
     * person out (TokenAuthenticator clears the tokens when the refresh token is rejected). Offline, timeouts
     * and server errors keep the session and open the app with the saved account instead.
     */
    suspend fun restoreSession() {
        if (!tokens.hasTokens) {
            _auth.value = AuthState.SignedOut
            return
        }
        try {
            val r = api.quickSignIn().bodyOrThrow()
            isOAuthUser = r.isOAuthUser ?: (r.user.provider != null && r.user.provider != "email")
            saveSession(r)
            _auth.value = stateFor(r)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Spawn", "quick-sign-in failed", e)
            if (!tokens.hasTokens) {
                _auth.value = AuthState.SignedOut
                return
            }
            val saved = savedSession()
            if (saved != null) isOAuthUser = saved.isOAuthUser ?: false
            _auth.value = saved?.let(::stateFor) ?: AuthState.Unreachable
        }
    }

    private fun saveSession(r: AuthResponseDTO) {
        tokens.session = SpawnJson.encodeToString(AuthResponseDTO.serializer(), r.copy(isOAuthUser = isOAuthUser))
    }

    private fun savedSession(): AuthResponseDTO? =
        tokens.session?.let { runCatching { SpawnJson.decodeFromString(AuthResponseDTO.serializer(), it) }.getOrNull() }

    /**
     * True for Google accounts, which have no Spawn password, so Settings hides Change Password
     * (iOS shows it for email sign-ins only). Login responses leave isOAuthUser out, so callers say how they signed in.
     */
    var isOAuthUser = false
        private set

    fun onAuthenticated(response: AuthResponseDTO, viaOAuth: Boolean) {
        isOAuthUser = response.isOAuthUser ?: viaOAuth
        saveSession(response)
        _auth.value = stateFor(response)
    }

    fun updateUser(user: BaseUserDTO) {
        _auth.value = when (val s = _auth.value) {
            is AuthState.SignedIn -> s.copy(user = user).also { saveSession(AuthResponseDTO(user, UserStatus.ACTIVE)) }
            is AuthState.Onboarding -> s.copy(user = user).also { saveSession(AuthResponseDTO(user, s.status)) }
            else -> s
        }
    }

    fun completeOnboarding(user: BaseUserDTO) {
        saveSession(AuthResponseDTO(user, UserStatus.ACTIVE))
        _auth.value = AuthState.SignedIn(user)
    }

    fun feedChanged() {
        _feedVersion.value = _feedVersion.value + 1
    }

    suspend fun activityDeleted(id: String) {
        _deletedActivities.emit(id)
        feedChanged()
    }

    /** A getspawn.com link the app was opened with; MainScaffold opens it once you're signed in. */
    private val _pendingLink = MutableStateFlow<DeepLink?>(null)
    val pendingLink: StateFlow<DeepLink?> = _pendingLink.asStateFlow()

    fun handleLink(uri: android.net.Uri?) {
        DeepLink.parse(uri)?.let { _pendingLink.value = it }
    }

    fun handleLink(link: DeepLink?) {
        if (link != null) _pendingLink.value = link
    }

    fun consumeLink() { _pendingLink.value = null }

    private var returnToGetIn = false

    /** Back out of account setup: sign out here (the account stays and resumes at this step next sign-in). */
    fun cancelOnboarding() {
        returnToGetIn = true
        signOutLocally()
    }

    fun consumeReturnToGetIn(): Boolean = returnToGetIn.also { returnToGetIn = false }

    fun signOutLocally() {
        tokens.clear()
        isOAuthUser = false
        _auth.value = AuthState.SignedOut
    }

    private fun stateFor(r: AuthResponseDTO): AuthState =
        if (r.status == null || r.status == UserStatus.ACTIVE || r.user.hasCompletedOnboarding == true) {
            AuthState.SignedIn(r.user)
        } else {
            AuthState.Onboarding(r.user, r.status)
        }
}

/** https://getspawn.com/activity/{id or share code} and /profile/{id or share code}, or spawn://activity/... (iOS DeepLinkManager). */
sealed interface DeepLink {
    val key: String

    data class Activity(override val key: String) : DeepLink
    data class Profile(override val key: String) : DeepLink

    /** Tap on a push about an activity: opens it (its chatroom for new messages) without joining it. */
    data class PushActivity(override val key: String, val chat: Boolean) : DeepLink

    /** Tap on a friend request / accepted push: opens the Friends tab. */
    data object PushFriends : DeepLink {
        override val key = "friends"
    }

    /** Tap on a "your feedback was resolved" push: opens Settings > Your feedback. */
    data object PushFeedback : DeepLink {
        override val key = "feedback"
    }

    companion object {
        private val uuid = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
        fun isUuid(s: String) = uuid.matches(s)

        /**
         * The screen a push opens, from the data the backend attaches ("type", "activityId"), like iOS's
         * NotificationService.handleNotificationResponse. [data] reads one key, so it works for an FCM
         * RemoteMessage's data map and for the launcher intent's extras alike.
         */
        fun fromPush(data: (String) -> String?): DeepLink? {
            val type = data("type")?.trim()?.lowercase() ?: return null
            if (type.startsWith("friend")) return PushFriends
            if (type == "feedback_resolved") return PushFeedback
            val activityId = data("activityId")?.trim()?.takeIf(::isUuid) ?: return null
            return when (type) {
                "new_comment", "chat" -> PushActivity(activityId, chat = true)
                "activity_invite", "activity_update", "activity_participation", "activity_participation_revoked" ->
                    PushActivity(activityId, chat = false)
                else -> null
            }
        }

        fun parse(uri: android.net.Uri?): DeepLink? =
            if (uri == null) null else parse(uri.scheme, uri.host, uri.pathSegments.orEmpty())

        /**
         * https://getspawn.com/activity/x (or the /a/x alias) and spawn://activity/x, where the host is the kind
         * and the first path segment the key. Profiles are /profile/ and /p/ the same way.
         */
        fun parse(scheme: String?, host: String?, pathSegments: List<String>): DeepLink? {
            val segs = pathSegments.filter { it.isNotBlank() }
            val (kind, key) = if (scheme.equals("spawn", ignoreCase = true)) {
                host to segs.getOrNull(0)
            } else {
                segs.getOrNull(0) to segs.getOrNull(1)
            }
            if (key.isNullOrBlank()) return null
            return when (kind?.lowercase()) {
                "activity", "a" -> Activity(key)
                "profile", "p" -> Profile(key)
                else -> null
            }
        }
    }
}
