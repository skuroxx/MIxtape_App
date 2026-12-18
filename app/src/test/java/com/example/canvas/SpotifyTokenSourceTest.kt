package com.example.canvas

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** The Spotify token step against a fake HTTP layer: no network, no real cookie. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SpotifyTokenSourceTest {
    private class MemoryStore(var json: String? = null) : TotpSecretStore {
        override fun load() = json
        override fun save(json: String) { this.json = json }
    }

    private val goodToken =
        """{"accessToken":"tok","isAnonymous":false,"clientId":"cid","accessTokenExpirationTimestampMs":4102444800000}"""
    private val anonymousToken =
        """{"accessToken":"guest","isAnonymous":true,"clientId":"cid","accessTokenExpirationTimestampMs":4102444800000}"""

    private fun dictJson(): String = JSONObject().also { o ->
        SpotifyTotp.FALLBACK_SECRETS.forEach { (version, bytes) -> o.put(version.toString(), JSONArray(bytes)) }
    }.toString()

    private fun fakeHttp(tokenRequests: MutableList<Request>, secretsReply: Pair<Int, String>, tokenBody: String) =
        OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            val (code, body) = when {
                req.url.host == "secrets.test" -> secretsReply
                req.url.encodedPath == "/api/server-time" -> 200 to """{"serverTime":1765000020}"""
                req.url.encodedPath == "/api/token" -> { tokenRequests += req; 200 to tokenBody }
                else -> 404 to ""
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("fake")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()

    private fun source(store: TotpSecretStore = MemoryStore()) =
        SpotifySessionTokenSource("https://secrets.test/dict.json", store)

    @Test fun guestRequestSendsNoCookieAndAcceptsAnAnonymousToken() = runBlocking {
        val sent = mutableListOf<Request>()
        val access = source().fetch(fakeHttp(sent, 200 to dictJson(), anonymousToken), "")
        assertEquals("guest", access.token)
        assertTrue(sent.all { it.header("Cookie") == null })
    }

    @Test fun sendsTheReferenceCodeMadeFromTheNewestLiveSecret() = runBlocking {
        val sent = mutableListOf<Request>()
        val access = source().fetch(fakeHttp(sent, 200 to dictJson(), goodToken), "cookie")
        assertEquals("tok", access.token)
        val first = sent.first()
        assertEquals("61", first.url.queryParameter("totpVer"))
        assertEquals("285097", first.url.queryParameter("totp"))   // pyotp: v61 at server time 1765000020
        assertEquals("sp_dc=cookie", first.header("Cookie"))
    }

    @Test fun rememberedTheDownloadedListOnDisk() = runBlocking {
        val store = MemoryStore()
        source(store).fetch(fakeHttp(mutableListOf(), 200 to dictJson(), goodToken), "cookie")
        assertEquals(dictJson(), store.json)
    }

    @Test fun usesTheSavedListWhenTheDownloadFails() = runBlocking {
        val sent = mutableListOf<Request>()
        val store = MemoryStore("""{"99":[1,2,3,4,5,6,7,8]}""")
        source(store).fetch(fakeHttp(sent, 500 to "", goodToken), "cookie")
        assertEquals("99", sent.first().url.queryParameter("totpVer"))
    }

    @Test fun anonymousTokenFromTheLiveListMeansTheCookieIsRejected() = runBlocking {
        try {
            source().fetch(fakeHttp(mutableListOf(), 200 to dictJson(), anonymousToken), "cookie")
            fail("expected the cookie to be reported as rejected")
        } catch (e: SpotifyAuthRejected) {
            assertTrue(e.fromTokenExchange)
        }
    }

    @Test fun anonymousTokenFromABuiltInListIsNotBlamedOnTheCookie() = runBlocking {
        try {
            source().fetch(fakeHttp(mutableListOf(), 500 to "", anonymousToken), "cookie")
            fail("expected a failure")
        } catch (e: IOException) {
            assertFalse("a failed secret download must not count as a dead cookie", e is SpotifyAuthRejected)
        }
    }

    @Test fun parsesNewestFirstAndSkipsBrokenEntries() {
        val parsed = parseSecretDict("""{"59":[1,2],"61":[3,4],"x":[9],"60":"nope","58":[]}""")!!
        assertEquals(listOf(61, 59), parsed.map { it.first })
        assertEquals(listOf(3, 4), parsed.first().second)
    }

    @Test fun parseReturnsNullForNonJson() {
        assertEquals(null, parseSecretDict("<html>rate limited</html>"))
    }
}
