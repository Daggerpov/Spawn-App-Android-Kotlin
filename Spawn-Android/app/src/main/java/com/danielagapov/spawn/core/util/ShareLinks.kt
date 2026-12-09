package com.danielagapov.spawn.core.util

import android.content.Context
import android.content.Intent
import com.danielagapov.spawn.BuildConfig
import com.danielagapov.spawn.core.model.ShareCodeDTO
import com.danielagapov.spawn.core.network.bodyOrThrow
import com.danielagapov.spawn.core.session.Spawn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import retrofit2.Response

/**
 * Share links like iOS: ask the backend for the short share code and share getspawn.com/activity/{code} or
 * /profile/{code}, falling back to the raw-UUID URL when that call fails so sharing always works.
 */
object ShareLinks {
    /** Outlives any screen, so a chooser still opens if the sheet that asked closes while the code loads. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The share sheet shouldn't hang on a slow connection; past this the UUID link is used. */
    private const val CODE_TIMEOUT_MS = 4_000L

    const val APP_INVITE_TEXT = "I'm using Spawn to make spontaneous plans with friends. Get it here: https://getspawn.com"

    fun url(kind: String, key: String) = "${BuildConfig.SHARE_BASE_URL}/$kind/$key"

    fun activityText(title: String?, url: String) =
        if (title.isNullOrBlank()) "Join me on Spawn! $url" else "Join me for ${title.trim()} on Spawn! $url"

    fun profileText(displayName: String, handle: String, url: String) = "Check out $displayName ($handle) on Spawn! $url"

    private suspend fun resolve(kind: String, id: String, create: suspend () -> Response<ShareCodeDTO>): String {
        val code = withTimeoutOrNull(CODE_TIMEOUT_MS) {
            runCatching { create().bodyOrThrow().shareCode }.getOrNull()
        }?.takeIf { it.isNotBlank() }
        return url(kind, code ?: id)
    }

    suspend fun activityUrl(id: String) = resolve("activity", id) { Spawn.api.createActivityShareLink(id) }

    suspend fun profileUrl(id: String) = resolve("profile", id) { Spawn.api.createProfileShareLink(id) }

    /** Runs [block] with the link once it's resolved, off the caller's composition. */
    fun launch(block: suspend () -> Unit) {
        scope.launch { block() }
    }

    fun sendText(context: Context, text: String, chooserTitle: String) {
        runCatching {
            context.startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) },
                    chooserTitle,
                ).apply { if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) },
            )
        }
    }
}
