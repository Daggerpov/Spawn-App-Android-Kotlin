package com.danielagapov.spawn.core.network

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.Base64

/**
 * A signed-in person must stay signed in until the server rejects their refresh token. Being offline or the
 * server having a bad moment while the access token is renewed must not clear the session (Android feedback:
 * "Friend was logged out of account (Google) on Android").
 */
class TokenAuthenticatorTest {
    private class MemoryTokens(override var accessToken: String?, override var refreshToken: String?) : TokenStorage {
        override fun clear() { accessToken = null; refreshToken = null }
    }

    private val server = MockWebServer()
    private var refreshAnswer: () -> MockResponse = { MockResponse().setResponseCode(200).setHeader("Authorization", "Bearer new") }
    private var sessionEnded = 0

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/api/v1/auth/refresh-token" -> refreshAnswer()
                // Any API call: only the renewed access token is accepted.
                else -> if (request.getHeader("Authorization") == "Bearer new") MockResponse().setBody("{}")
                else MockResponse().setResponseCode(401).setBody("""{"error":"Authentication required"}""")
            }
        }
        server.start()
    }

    @After
    fun stop() = server.shutdown()

    private fun jwt(expiresAtSeconds: Long): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        val header = enc.encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray())
        val claims = enc.encodeToString("""{"type":"REFRESH","sub":"demo","exp":$expiresAtSeconds}""".toByteArray())
        return "$header.$claims.signature"
    }

    private val liveRefresh = jwt(System.currentTimeMillis() / 1000 + 60 * 60 * 24 * 30)

    private fun callFeed(tokens: TokenStorage): Int {
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(tokens))
            .authenticator(TokenAuthenticator(tokens, server.url("/api/v1/").toString(), onSessionExpired = { sessionEnded++ }))
            .build()
        return client.newCall(Request.Builder().url(server.url("/api/v1/activities/feed-activities/me")).build()).execute().use { it.code }
    }

    private fun refreshCalls() = (1..server.requestCount).count { server.takeRequest().path == "/api/v1/auth/refresh-token" }

    @Test
    fun expiredAccessTokenIsRenewedAndTheCallRetried() {
        val tokens = MemoryTokens("old", liveRefresh)
        assertEquals(200, callFeed(tokens))
        assertEquals("new", tokens.accessToken)
        assertEquals(liveRefresh, tokens.refreshToken)
        assertEquals(0, sessionEnded)
    }

    @Test
    fun rejectedRefreshTokenEndsTheSession() {
        refreshAnswer = { MockResponse().setResponseCode(401).setBody("Bad or expired token") }
        val tokens = MemoryTokens("old", liveRefresh)
        assertEquals(401, callFeed(tokens))
        assertNull(tokens.accessToken)
        assertNull(tokens.refreshToken)
        assertEquals(1, sessionEnded)
    }

    @Test
    fun serverErrorWhileRefreshingKeepsTheSession() {
        for (code in listOf(500, 502, 503, 429, 404)) {
            refreshAnswer = { MockResponse().setResponseCode(code) }
            val tokens = MemoryTokens("old", liveRefresh)
            try {
                callFeed(tokens)
                fail("expected the call to fail like a network error for $code")
            } catch (e: SessionRefreshUnavailable) {
                assertEquals(code >= 500, e.serverError)
            }
            assertEquals("old", tokens.accessToken)
            assertEquals(liveRefresh, tokens.refreshToken)
        }
        assertEquals(0, sessionEnded)
    }

    @Test
    fun offlineWhileRefreshingKeepsTheSession() {
        refreshAnswer = { MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START) }
        val tokens = MemoryTokens("old", liveRefresh)
        try {
            callFeed(tokens)
            fail("expected the call to fail like a network error")
        } catch (e: SessionRefreshUnavailable) {
            assertFalse(e.serverError)
        }
        assertEquals("old", tokens.accessToken)
        assertEquals(liveRefresh, tokens.refreshToken)
        assertEquals(0, sessionEnded)
    }

    @Test
    fun expiredRefreshTokenEndsTheSessionWithoutAskingTheServer() {
        // The backend answers an expired refresh token with a 500, which would otherwise look temporary.
        val tokens = MemoryTokens("old", jwt(System.currentTimeMillis() / 1000 - 60))
        assertEquals(401, callFeed(tokens))
        assertNull(tokens.refreshToken)
        assertEquals(1, sessionEnded)
        assertEquals(0, refreshCalls())
    }

    @Test
    fun unreadableRefreshTokenIsLeftToTheServer() {
        assertFalse(Jwt.isExpired("not-a-jwt", System.currentTimeMillis()))
        assertTrue(Jwt.isExpired(jwt(1), System.currentTimeMillis()))
    }

    @Test
    fun refreshFailuresReadLikeNetworkErrors() {
        assertEquals(
            "Something went wrong on our end. Try again.",
            SessionRefreshUnavailable("503", serverError = true).friendlyMessage(),
        )
        assertEquals(
            "You're offline. Check your connection.",
            SessionRefreshUnavailable("offline", java.net.UnknownHostException("no network")).friendlyMessage(),
        )
    }
}
