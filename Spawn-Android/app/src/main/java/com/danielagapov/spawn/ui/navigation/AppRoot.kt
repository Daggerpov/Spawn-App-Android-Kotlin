package com.danielagapov.spawn.ui.navigation

import com.danielagapov.spawn.ui.components.InAppBanners
import android.Manifest
import kotlinx.coroutines.flow.filterNotNull
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.danielagapov.spawn.core.model.BaseUserDTO
import com.danielagapov.spawn.core.model.FullFeedActivityDTO
import com.danielagapov.spawn.core.model.ParticipationStatus
import com.danielagapov.spawn.core.model.UserStatus
import com.danielagapov.spawn.core.session.AuthState
import com.danielagapov.spawn.core.session.DeepLink
import com.danielagapov.spawn.core.network.ApiException
import com.danielagapov.spawn.core.network.bodyOrThrow
import com.danielagapov.spawn.core.network.isNetworkFailure
import com.danielagapov.spawn.core.session.Spawn
import com.danielagapov.spawn.core.util.ActivityStatus
import com.danielagapov.spawn.core.util.UserLocation
import com.danielagapov.spawn.ui.map.MapTab
import com.danielagapov.spawn.ui.create.CreateActivityFlow
import com.danielagapov.spawn.ui.create.CreateActivityViewModel
import com.danielagapov.spawn.ui.activity.ActivityDetailSheet
import com.danielagapov.spawn.ui.auth.*
import com.danielagapov.spawn.ui.home.HomeScreen
import com.danielagapov.spawn.ui.home.HomeViewModel
import com.danielagapov.spawn.ui.friends.FriendsTab
import com.danielagapov.spawn.ui.friends.FriendsViewModel
import com.danielagapov.spawn.ui.profile.MyProfileTab
import com.danielagapov.spawn.ui.profile.UserProfileScreen
import com.danielagapov.spawn.ui.components.EmptyState
import com.danielagapov.spawn.ui.components.PrimaryButton
import com.danielagapov.spawn.ui.theme.SpawnTheme
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

@Composable
fun AppRoot() {
    val auth by Spawn.auth.collectAsState()
    val signedInViewModels: SignedInViewModels = viewModel()
    if (auth !is AuthState.SignedIn) SideEffect { signedInViewModels.clearSession() }
    Box(Modifier.fillMaxSize().background(SpawnTheme.colors.background)) {
        when (val s = auth) {
            AuthState.Loading -> Unit // system splash stays up
            AuthState.SignedOut -> AuthFlow()
            AuthState.Unreachable -> UnreachableScreen()
            // Google sign-up responses leave user.provider empty, so go by how they signed in, not the provider field.
            is AuthState.Onboarding -> OnboardingFlow(s.status, isOAuthUser = Spawn.isOAuthUser)
            is AuthState.SignedIn -> key(s.user.id) {
                val owner = remember(s.user.id) { signedInViewModels.forUser(s.user.id) }
                val tabBar = remember(s.user.id) { TabBarVisibility() }
                CompositionLocalProvider(LocalViewModelStoreOwner provides owner, LocalTabBarVisibility provides tabBar) {
                    MainScaffold(s.user)
                }
            }
        }
    }
}

/** Launched offline (or while the server is down) before this device saved the account: still signed in, just waiting. */
@Composable
private fun UnreachableScreen() {
    val scope = rememberCoroutineScope()
    var retrying by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().systemBarsPadding(), contentAlignment = Alignment.Center) {
        EmptyState("📡", "Can't reach Spawn", "You're still signed in. Check your connection and try again.") {
            PrimaryButton("Try Again", {
                retrying = true
                scope.launch { Spawn.restoreSession(); retrying = false }
            }, loading = retrying)
        }
    }
}

/** Keep signed-in screen state across recreation, and discard it when the account session ends. */
internal class SignedInViewModels : ViewModel() {
    private class Session(val userId: String) : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }

    private var session: Session? = null

    fun forUser(userId: String): ViewModelStoreOwner {
        session?.takeIf { it.userId == userId }?.let { return it }
        clearSession()
        return Session(userId).also { session = it }
    }

    fun clearSession() {
        val previous = session
        session = null
        previous?.viewModelStore?.clear()
    }

    override fun onCleared() = clearSession()
}

@Composable
private fun AuthFlow() {
    val nav = rememberNavController()
    val vm: AuthViewModel = viewModel()
    // Backing out of account setup lands on "Let's Get You In", not the welcome and intro pages again.
    val start = remember { if (Spawn.consumeReturnToGetIn()) "getin" else "welcome" }
    NavHost(nav, startDestination = start) {
        composable("welcome") { WelcomeScreen(onGetStarted = { nav.navigate("intro") }) }
        composable("intro") { IntroScreen(onBack = { nav.popBackStack() }, onDone = { nav.navigate("getin") }) }
        composable("getin") { GetInScreen(onCreateAccount = { vm.clearError(); nav.navigate("signup") }, onLogin = { vm.clearError(); nav.navigate("login") }) }
        composable("login") { LoginScreen(vm, onBack = { nav.popBackStack() }) }
        composable("signup") { SignupEmailScreen(vm, onBack = { nav.popBackStack() }, onCodeSent = { nav.navigate("verify") }) }
        composable("verify") { VerifyCodeScreen(vm, onBack = { nav.popBackStack() }) }
    }
}

/** Resumes onboarding at the step the backend says the account is on. */
@Composable
private fun OnboardingFlow(status: UserStatus?, isOAuthUser: Boolean) {
    val nav = rememberNavController()
    val vm: AuthViewModel = viewModel()
    val start = when (status) {
        UserStatus.EMAIL_VERIFIED, null -> "details"
        UserStatus.USERNAME_AND_PHONE_NUMBER -> "name"
        UserStatus.NAME_AND_PHOTO -> "contacts"
        UserStatus.CONTACT_IMPORT -> "terms"
        UserStatus.ACTIVE -> "terms"
    }
    NavHost(nav, startDestination = start) {
        // The server can't undo a finished step, so only the first one has a way back (to sign in again later).
        composable("details") { AccountDetailsScreen(vm, isOAuthUser, onBack = { Spawn.cancelOnboarding() }) { nav.navigate("name") { popUpTo("details") { inclusive = true } } } }
        composable("name") { ProfileSetupScreen(vm) { nav.navigate("contacts") { popUpTo("name") { inclusive = true } } } }
        composable("contacts") { ContactImportScreen(onDone = { ids -> vm.pendingFriendIds = ids; nav.navigate("terms") { popUpTo("contacts") { inclusive = true } } }) }
        composable("terms") { TermsScreen(vm) }
    }
}

/**
 * What to tell the user when a share or push link can't be opened: gone, offline, or something else.
 * An activity that was deleted or has ended answers 404 (older backends sent 200 with `[]`, which fails to decode).
 */
internal fun linkFailureMessage(link: DeepLink, error: Throwable): String {
    val gone = (error is ApiException && (error.code == 404 || error.code == 410)) ||
        (error is SerializationException && link !is DeepLink.Profile)
    // The server can also fail to load one particular activity (a 5xx for that id): say so in plain words, not "try again".
    val unloadable = error is ApiException && error.code >= 500 && (link is DeepLink.PushActivity || link is DeepLink.Activity)
    return when {
        unloadable -> "Couldn't load this activity. It may have been deleted or has ended."
        gone -> if (link is DeepLink.Profile) "This profile is no longer available" else "This activity was deleted or has ended"
        error.isNetworkFailure() -> "Couldn't open that link. Check your connection and try again."
        else -> "Couldn't open that link. Try again in a bit."
    }
}

@Composable
private fun MainScaffold(user: BaseUserDTO) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    var openActivity by remember { mutableStateOf<FullFeedActivityDTO?>(null) }
    /** Activity id whose drawer should start in its chatroom (a tapped new-message push). */
    var openChatFor by remember { mutableStateOf<String?>(null) }
    val homeVm: HomeViewModel = viewModel()
    val createVm: CreateActivityViewModel = viewModel()
    val friendsVm: FriendsViewModel = viewModel()
    var profileTarget by remember { mutableStateOf<BaseUserDTO?>(null) }
    /** Profiles left behind by opening someone's profile from another profile (a mutual friend), so Back returns to them. */
    var profileBackStack by remember { mutableStateOf<List<BaseUserDTO>>(emptyList()) }
    LaunchedEffect(profileTarget) { if (profileTarget == null) profileBackStack = emptyList() }
    /** Set by a tapped "feedback resolved" push; the Profile tab opens Your feedback and clears it. */
    var openFeedbackHistory by remember { mutableStateOf(false) }
    val tabBar = LocalTabBarVisibility.current

    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        UserLocation.refresh(context)
    }
    LaunchedEffect(Unit) {
        if (UserLocation.hasPermission(context)) UserLocation.refresh(context)
        else locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    val openProfile: (BaseUserDTO) -> Unit = { u ->
        openActivity = null
        profileBackStack = emptyList()
        if (u.id == user.id) { profileTarget = null; tab = Tab.Profile }
        else profileTarget = u
    }
    val openProfileFromProfile: (BaseUserDTO) -> Unit = { u ->
        val current = profileTarget
        if (u.id == user.id || current == null) openProfile(u)
        else { profileBackStack = profileBackStack + current; profileTarget = u }
    }

    // Open getspawn.com links (activity drawer or profile), resolving share codes like iOS does
    LaunchedEffect(Unit) {
        Spawn.pendingLink.filterNotNull().collect { l ->
        Spawn.consumeLink()
        runCatching {
            when (l) {
                is DeepLink.Activity -> {
                    val id = if (DeepLink.isUuid(l.key)) l.key else Spawn.api.resolveActivityShareCode(l.key).bodyOrThrow().id
                    profileTarget = null
                    openChatFor = null
                    val a = Spawn.api.activity(id, user.id).bodyOrThrow()
                    // Opening a live activity's link joins it, but never an ended one, your own, or one you're already in
                    val joins = ActivityStatus.of(a) != ActivityStatus.Past && a.creatorUser.id != user.id &&
                        a.isSelfOwned != true && a.participationStatus != ParticipationStatus.PARTICIPATING
                    openActivity = if (joins) runCatching { Spawn.api.activity(id, user.id, autoJoin = true).bodyOrThrow() }.getOrDefault(a) else a
                    if (joins) Spawn.feedChanged()
                }
                // A tapped push goes straight to its activity (the chatroom for a new message), without joining it
                is DeepLink.PushActivity -> {
                    val a = Spawn.api.activity(l.key, user.id).bodyOrThrow()
                    profileTarget = null
                    openChatFor = if (l.chat) a.id else null
                    openActivity = a
                }
                DeepLink.PushFriends -> { profileTarget = null; openActivity = null; tab = Tab.Friends; friendsVm.load() }
                DeepLink.PushFeedback -> { profileTarget = null; openActivity = null; openFeedbackHistory = true; tab = Tab.Profile }
                is DeepLink.Profile -> {
                    val id = if (DeepLink.isUuid(l.key)) l.key else Spawn.api.resolveProfileShareCode(l.key).bodyOrThrow().id
                    openActivity = null
                    if (id == user.id) { profileTarget = null; tab = Tab.Profile }
                    else { tab = Tab.Friends; profileTarget = Spawn.api.getUser(id, user.id).bodyOrThrow() }
                }
            }
        }.onFailure { InAppBanners.error(linkFailureMessage(l, it)) }
        }
    }

    // Back on another tab returns Home before leaving the app (pages inside tabs register their own handlers later, so they win).
    BackHandler(enabled = tab != Tab.Home && profileTarget == null) { tab = Tab.Home }

    Box(Modifier.fillMaxSize()) {
        // The tab bar floats above the system navigation bar, so content has to clear both.
        val bottomPad = TabBarHeight + 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        when (tab) {
            Tab.Home -> HomeScreen(
                user = user, vm = homeVm,
                onOpenActivity = { openActivity = it },
                onQuickCreate = { type ->
                    createVm.reset()
                    if (type != null) createVm.pickType(type)
                    tab = Tab.Activities
                },
                onSeeAllActivities = { tab = Tab.Map },
                bottomPadding = bottomPad,
            )
            Tab.Map -> MapTab(homeVm.activities, onOpenActivity = { openActivity = it }, bottomPadding = bottomPad, selectedId = openActivity?.id)
            Tab.Activities -> CreateActivityFlow(createVm, onDone = { tab = Tab.Home }, bottomPadding = bottomPad)
            Tab.Friends -> FriendsTab(friendsVm, onOpenProfile = openProfile, bottomPadding = bottomPad)
            Tab.Profile -> MyProfileTab(
                user, onOpenActivity = { openActivity = it }, bottomPadding = bottomPad,
                openFeedbackHistory = openFeedbackHistory, onFeedbackHistoryOpened = { openFeedbackHistory = false },
            )
        }
        profileTarget?.let { p ->
            key(p.id) {
                UserProfileScreen(
                    p,
                    onBack = {
                        val previous = profileBackStack.lastOrNull()
                        profileBackStack = profileBackStack.dropLast(1)
                        profileTarget = previous
                        friendsVm.load()
                    },
                    onOpenActivity = { openActivity = it },
                    bottomPadding = bottomPad,
                    onOpenProfile = openProfileFromProfile,
                )
            }
        }
        if (tabBar.visible) SpawnTabBar(
            tab, { profileTarget = null; tab = it }, Modifier.align(Alignment.BottomCenter),
            badges = mapOf(Tab.Friends to friendsVm.incoming.size).filterValues { it > 0 },
        )
    }

    openActivity?.let { a ->
        key(a.id, openChatFor == a.id) {
            ActivityDetailSheet(
                a, onDismiss = { openActivity = null; openChatFor = null }, onOpenProfile = openProfile,
                startInChat = openChatFor == a.id, fromMap = tab == Tab.Map && profileTarget == null,
            )
        }
    }
}

