package com.danielagapov.spawn.core.network

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.danielagapov.spawn.BuildConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit

/** Where the access and refresh JWTs live. [TokenStore] keeps them on device; tests use an in-memory one. */
interface TokenStorage {
    var accessToken: String?
    var refreshToken: String?
    fun clear()
}

/** Access + refresh JWTs, kept in EncryptedSharedPreferences (Android's equivalent of the iOS Keychain). */
class TokenStore(context: Context) : TokenStorage {
    private val prefs: SharedPreferences = openPrefs(context)

    // commit(), not apply(): these are written on OkHttp threads, and a token the server just handed out
    // has to survive the process being killed right after.
    override var accessToken: String?
        get() = prefs.getString("accessToken", null)
        @SuppressLint("ApplySharedPref") set(value) { prefs.edit().putString("accessToken", value).commit() }

    override var refreshToken: String?
        get() = prefs.getString("refreshToken", null)
        @SuppressLint("ApplySharedPref") set(value) { prefs.edit().putString("refreshToken", value).commit() }

    /** The last signed-in account (AuthResponseDTO JSON), so a launch without a connection still opens the app. */
    var session: String?
        get() = prefs.getString("session", null)
        set(value) = prefs.edit().putString("session", value).apply()

    val hasTokens: Boolean get() = accessToken != null || refreshToken != null

    override fun clear() = prefs.edit().remove("accessToken").remove("refreshToken").remove("session").apply()

    private companion object {
        const val FILE = "spawn_secure_prefs"

        fun create(context: Context): SharedPreferences = EncryptedSharedPreferences.create(
            context,
            FILE,
            MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )

        fun openPrefs(context: Context): SharedPreferences {
            // The Keystore can fail for a moment (right after boot or an update). Wiping the file on the first
            // failure signs the person out, so try again before giving up on it.
            repeat(2) { attempt ->
                try {
                    return create(context)
                } catch (e: Exception) {
                    Log.w("TokenStore", "Encrypted prefs unavailable (attempt ${attempt + 1})", e)
                    Thread.sleep(250)
                }
            }
            // Still unreadable, e.g. restored from a backup without its Keystore key. Start fresh rather than crash.
            context.deleteSharedPreferences(FILE)
            return create(context)
        }
    }
}

private val UNAUTHENTICATED_PATHS = listOf(
    "auth/register/verification/send",
    "auth/register/oauth",
    "auth/sign-in",
    "auth/login",
    "auth/refresh-token",
    "contacts/cross-reference",
)

/** auth/change-password answers a wrong current password with a 401 carrying this message. */
private const val WRONG_CURRENT_PASSWORD = "Current password is incorrect"

/** Adds the bearer token to requests and saves any tokens the backend hands back in response headers. */
class AuthInterceptor(private val tokens: TokenStorage) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val path = req.url.encodedPath
        val builder = req.newBuilder()
        if (UNAUTHENTICATED_PATHS.none { path.endsWith(it) } && req.header("Authorization") == null) {
            tokens.accessToken?.let { builder.header("Authorization", "Bearer $it") }
        }
        val response = chain.proceed(builder.build())
        saveTokens(response, tokens)
        return response
    }
}

internal fun saveTokens(response: Response, tokens: TokenStorage) {
    response.header("Authorization")?.removePrefix("Bearer ")?.takeIf { it.isNotBlank() }?.let {
        tokens.accessToken = it
    }
    response.header("X-Refresh-Token")?.removePrefix("Bearer ")?.takeIf { it.isNotBlank() }?.let {
        tokens.refreshToken = it
    }
}

/**
 * On a 401, swaps the refresh token for a new access token (POST auth/refresh-token with the refresh
 * token as bearer, same as iOS) and retries once.
 *
 * The session only ends when the server rejects the refresh token itself (400/401), or the token is past
 * its expiry. Being offline, a timeout or a server error during the refresh says nothing about the session:
 * the call then fails with [SessionRefreshUnavailable] (an IOException, so it reads like any network error)
 * and the tokens stay, so the person is still signed in next time.
 */
class TokenAuthenticator(
    private val tokens: TokenStorage,
    private val baseUrl: String,
    private val onSessionExpired: () -> Unit,
    private val refreshClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
    private val now: () -> Long = System::currentTimeMillis,
) : Authenticator {

    override fun authenticate(route: Route?, response: Response): Request? {
        val path = response.request.url.encodedPath
        if (UNAUTHENTICATED_PATHS.any { path.endsWith(it) }) return null
        // That 401 is an answer, not an expired token: refreshing would resend the same password and get it again.
        if (path.endsWith("auth/change-password") &&
            runCatching { response.peekBody(4096).string() }.getOrDefault("").contains(WRONG_CURRENT_PASSWORD)
        ) return null
        if (responseCount(response) >= 2) return null
        val refresh = tokens.refreshToken ?: return null.also { endSession() }

        synchronized(this) {
            // Another request may already have refreshed while we waited.
            val current = tokens.accessToken
            val sent = response.request.header("Authorization")?.removePrefix("Bearer ")
            if (current != null && current != sent) {
                return response.request.newBuilder().header("Authorization", "Bearer $current").build()
            }
            // An expired refresh token can never work again (the backend answers those with a 500, not a 401).
            if (Jwt.isExpired(refresh, now())) return null.also { endSession() }

            val refreshReq = Request.Builder()
                .url(baseUrl + "auth/refresh-token")
                .post(ByteArray(0).toRequestBody(null))
                .header("Authorization", "Bearer $refresh")
                .build()
            val r = try {
                refreshClient.newCall(refreshReq).execute()
            } catch (e: IOException) {
                response.close()
                throw SessionRefreshUnavailable("Couldn't reach the server to refresh the session", e)
            }
            r.use {
                val newToken = r.header("Authorization")?.removePrefix("Bearer ")
                if (r.isSuccessful && !newToken.isNullOrBlank()) {
                    tokens.accessToken = newToken
                    r.header("X-Refresh-Token")?.removePrefix("Bearer ")?.takeIf { it.isNotBlank() }?.let { tokens.refreshToken = it }
                    return response.request.newBuilder().header("Authorization", "Bearer $newToken").build()
                }
                if (r.code in SESSION_REJECTED) return null.also { endSession() }
            }
            response.close()
            throw SessionRefreshUnavailable("Refreshing the session failed with ${r.code}", serverError = r.code >= 500)
        }
    }

    private fun endSession() {
        tokens.clear()
        onSessionExpired()
    }

    private fun responseCount(response: Response): Int {
        var r: Response? = response
        var count = 1
        while (r?.priorResponse != null) {
            count++; r = r.priorResponse
        }
        return count
    }

    private companion object {
        /** auth/refresh-token: 400 = no token sent, 401 = bad, expired or unknown-user token. */
        val SESSION_REJECTED = setOf(400, 401)
    }
}

/** The session couldn't be renewed right now (offline, timeout, server error). The tokens are kept. */
class SessionRefreshUnavailable(
    message: String,
    cause: Throwable? = null,
    val serverError: Boolean = false,
) : IOException(message, cause)

/** Reads a JWT's claims without verifying them: only to tell when a refresh token can no longer work. */
internal object Jwt {
    fun expiresAtMillis(token: String): Long? = runCatching {
        val payload = token.split('.').getOrNull(1) ?: return null
        val claims = SpawnJson.parseToJsonElement(String(Base64.getUrlDecoder().decode(payload))).jsonObject
        claims["exp"]?.jsonPrimitive?.longOrNull?.times(1000)
    }.getOrNull()

    /** Unreadable tokens count as not expired, so the server gets the final say. */
    fun isExpired(token: String, nowMillis: Long): Boolean = expiresAtMillis(token)?.let { it <= nowMillis } ?: false
}

val SpawnJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    isLenient = true
}

object NetworkModule {
    fun okHttp(tokens: TokenStorage, onSessionExpired: () -> Unit): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(AuthInterceptor(tokens))
            .authenticator(TokenAuthenticator(tokens, BuildConfig.API_BASE_URL, onSessionExpired))
            .apply {
                if (BuildConfig.DEBUG) {
                    addInterceptor(HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC })
                }
            }
            .build()

    fun api(client: OkHttpClient): SpawnApi = Retrofit.Builder()
        .baseUrl(BuildConfig.API_BASE_URL)
        .client(client)
        .addConverterFactory(SpawnJson.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(SpawnApi::class.java)
}

/** Thrown for non-2xx responses so view models can show something human. [body] is the raw error body, if any. */
class ApiException(val code: Int, message: String, val body: String? = null) : Exception(message)

/** Unwraps a Retrofit response or throws [ApiException] with a friendly message. */
fun <T> retrofit2.Response<T>.bodyOrThrow(): T {
    if (isSuccessful) {
        @Suppress("UNCHECKED_CAST")
        return body() ?: (Unit as T)
    }
    val raw = try { errorBody()?.string() } catch (_: Exception) { null }
    val serverMessage = raw?.let { Regex("\"(message|error)\"\\s*:\\s*\"([^\"]+)\"").find(it)?.groupValues?.get(2) }
    val msg = when (code()) {
        401 -> "Your session expired. Please sign in again."
        403 -> serverMessage ?: "You don't have permission to do that."
        404 -> serverMessage ?: "We couldn't find that."
        409 -> serverMessage ?: "That's already taken."
        429 -> "Too many attempts. Try again in a bit."
        in 500..599 -> "Something went wrong on our end. Try again."
        else -> serverMessage ?: "Request failed (${code()})."
    }
    throw ApiException(code(), msg, raw)
}

/** True when the request never reached the server (offline, DNS, timeout, or a session refresh that couldn't connect). */
fun Throwable.isNetworkFailure(): Boolean = when (this) {
    is SessionRefreshUnavailable -> !serverError
    is java.io.IOException -> true
    else -> false
}

fun Throwable.friendlyMessage(): String = when (this) {
    is ApiException -> message ?: "Something went wrong."
    is SessionRefreshUnavailable -> if (serverError) "Something went wrong on our end. Try again." else cause?.friendlyMessage() ?: "You're offline. Check your connection."
    is java.net.UnknownHostException, is java.net.ConnectException -> "You're offline. Check your connection."
    is java.net.SocketTimeoutException -> "That took too long. Try again."
    else -> message ?: "Something went wrong."
}
