// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (c) ZionHuang and InnerTune contributors (https://github.com/z-huang/InnerTune, dev @ bfba5ecb)
// Vendored in Mixtape under GPL-3.0 (see innertune/LICENSE-InnerTune-GPL3).
// Mixtape modifications: ported HTTP stack to Ktor 3.x, removed Brotli encoder, added InnerTubeNetwork.kt.

package com.zionhuang.innertube

import com.zionhuang.innertube.models.Context
import com.zionhuang.innertube.models.YouTubeClient
import com.zionhuang.innertube.models.YouTubeLocale
import com.zionhuang.innertube.models.body.*
import com.zionhuang.innertube.utils.parseCookieString
import com.zionhuang.innertube.utils.sha1
import io.ktor.client.*
import io.ktor.client.engine.okhttp.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.compression.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.util.encodeBase64
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import java.net.Proxy
import java.util.*

/**
 * Provide access to InnerTube endpoints.
 * For making HTTP requests, not parsing response.
 */
class InnerTube {
    private var httpClient = createClient()

    var locale = YouTubeLocale(
        gl = Locale.getDefault().country,
        hl = Locale.getDefault().toLanguageTag()
    )
    var visitorData: String = "CgtsZG1ySnZiQWtSbyiMjuGSBg%3D%3D"
    var cookie: String? = null
        set(value) {
            field = value
            cookieMap = if (value == null) emptyMap() else parseCookieString(value)
        }
    private var cookieMap = emptyMap<String, String>()

    var proxy: Proxy? = null
        set(value) {
            field = value
            httpClient.close()
            httpClient = createClient()
        }

    var useLoginForBrowse: Boolean = false

    @OptIn(ExperimentalSerializationApi::class)
    private fun createClient() = HttpClient(OkHttp) {
        expectSuccess = true

        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                explicitNulls = false
                encodeDefaults = true
            })
        }

        install(ContentEncoding) {
            gzip(0.9F)
            deflate(0.8F)
        }

        engine {
            InnerTubeNetwork.client?.let { preconfigured = it }
            this@InnerTube.proxy?.let { proxy = it }
        }

        defaultRequest {
            url("https://music.youtube.com/youtubei/v1/")
        }
    }

    private fun HeadersBuilder.loginHeaders() {
        cookie?.let { cookie ->
            append("cookie", cookie)
            if ("SAPISID" !in cookieMap) return@let
            val currentTime = System.currentTimeMillis() / 1000
            val sapisidHash = sha1("$currentTime ${cookieMap["SAPISID"]} https://music.youtube.com")
            append("Authorization", "SAPISIDHASH ${currentTime}_${sapisidHash}")
        }
    }

    private fun HttpRequestBuilder.ytClient(client: YouTubeClient, setLogin: Boolean = false) {
        contentType(ContentType.Application.Json)
        headers {
            append("X-Goog-Api-Format-Version", "1")
            append("X-YouTube-Client-Name", client.clientName)
            append("X-YouTube-Client-Version", client.clientVersion)
            append("x-origin", "https://music.youtube.com")
            if (client.referer != null) {
                append("Referer", client.referer)
            }
            if (setLogin) loginHeaders()
        }
        userAgent(client.userAgent)
        parameter("key", client.api_key)
        parameter("prettyPrint", false)
    }

    suspend fun search(
        client: YouTubeClient,
        query: String? = null,
        params: String? = null,
        continuation: String? = null,
    ) = httpClient.post("search") {
        ytClient(client, setLogin = useLoginForBrowse)
        setBody(
            SearchBody(
                context = client.toContext(locale, visitorData),
                query = query,
                params = params
            )
        )
        parameter("continuation", continuation)
        parameter("ctoken", continuation)
    }

    suspend fun player(
        client: YouTubeClient,
        videoId: String,
        playlistId: String?,
    ) = httpClient.post("player") {
        ytClient(client, setLogin = true)
        setBody(
            PlayerBody(
                context = client.toContext(locale, visitorData).let {
                    if (client == YouTubeClient.TVHTML5) {
                        it.copy(
                            thirdParty = Context.ThirdParty(
                                embedUrl = "https://www.youtube.com/watch?v=${videoId}"
                            )
                        )
                    } else it
                },
                videoId = videoId,
                playlistId = playlistId
            )
        )
    }

    suspend fun pipedStreams(videoId: String, instanceBase: String = "https://pipedapi.kavin.rocks") =
        httpClient.get("$instanceBase/streams/$videoId") {
            contentType(ContentType.Application.Json)
        }

    suspend fun browse(
        client: YouTubeClient,
        browseId: String? = null,
        params: String? = null,
        continuation: String? = null,
        setLogin: Boolean = false,
    ) = httpClient.post("browse") {
        ytClient(client, setLogin = setLogin || useLoginForBrowse)
        setBody(
            BrowseBody(
                context = client.toContext(locale, visitorData),
                browseId = browseId,
                params = params
            )
        )
        parameter("continuation", continuation)
        parameter("ctoken", continuation)
        if (continuation != null) {
            parameter("type", "next")
        }
    }

    suspend fun next(
        client: YouTubeClient,
        videoId: String?,
        playlistId: String?,
        playlistSetVideoId: String?,
        index: Int?,
        params: String?,
        continuation: String? = null,
    ) = httpClient.post("next") {
        ytClient(client, setLogin = true)
        setBody(
            NextBody(
                context = client.toContext(locale, visitorData),
                videoId = videoId,
                playlistId = playlistId,
                playlistSetVideoId = playlistSetVideoId,
                index = index,
                params = params,
                continuation = continuation
            )
        )
    }

    suspend fun getSearchSuggestions(
        client: YouTubeClient,
        input: String,
    ) = httpClient.post("music/get_search_suggestions") {
        ytClient(client)
        setBody(
            GetSearchSuggestionsBody(
                context = client.toContext(locale, visitorData),
                input = input
            )
        )
    }

    suspend fun getQueue(
        client: YouTubeClient,
        videoIds: List<String>?,
        playlistId: String?,
    ) = httpClient.post("music/get_queue") {
        ytClient(client)
        setBody(
            GetQueueBody(
                context = client.toContext(locale, visitorData),
                videoIds = videoIds,
                playlistId = playlistId
            )
        )
    }

    suspend fun getTranscript(
        client: YouTubeClient,
        videoId: String,
    ) = httpClient.post("https://music.youtube.com/youtubei/v1/get_transcript") {
        parameter("key", "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX3")
        headers {
            append("Content-Type", "application/json")
        }
        setBody(
            GetTranscriptBody(
                context = client.toContext(locale, null),
                params = "\n${11.toChar()}$videoId".encodeBase64()
            )
        )
    }

    suspend fun getSwJsData() = httpClient.get("https://music.youtube.com/sw.js_data")

    suspend fun accountMenu(client: YouTubeClient) = httpClient.post("account/account_menu") {
        ytClient(client, setLogin = true)
        setBody(AccountMenuBody(client.toContext(locale, visitorData)))
    }

    suspend fun like(client: YouTubeClient, videoId: String, liked: Boolean) =
        httpClient.post(if (liked) "like/like" else "like/removelike") {
            ytClient(client, setLogin = true)
            setBody(LikeBody(client.toContext(locale, visitorData), LikeBody.Target(videoId)))
        }

    suspend fun createPlaylist(client: YouTubeClient, title: String) = httpClient.post("playlist/create") {
        ytClient(client, setLogin = true)
        setBody(PlaylistCreateBody(client.toContext(locale, visitorData), title))
    }

    suspend fun deletePlaylist(client: YouTubeClient, playlistId: String) = httpClient.post("playlist/delete") {
        ytClient(client, setLogin = true)
        setBody(PlaylistDeleteBody(client.toContext(locale, visitorData), playlistId))
    }

    suspend fun editPlaylist(client: YouTubeClient, playlistId: String, actions: List<PlaylistEditBody.Action>) =
        httpClient.post("browse/edit_playlist") {
            ytClient(client, setLogin = true)
            setBody(PlaylistEditBody(client.toContext(locale, visitorData), playlistId, actions))
        }

    /** Registers one listen: GETs the tracking URL taken from an authenticated player response. Cookies only go to youtube.com. */
    suspend fun markListened(baseUrl: String, cpn: String) {
        val target = Url(baseUrl)
        require(target.protocol == URLProtocol.HTTPS && (target.host == "youtube.com" || target.host.endsWith(".youtube.com"))) {
            "Unexpected tracking host"
        }
        httpClient.get(target) {
            parameter("ver", "2")
            parameter("c", "WEB_REMIX")
            parameter("cpn", cpn)
            userAgent(YouTubeClient.WEB_REMIX.userAgent)
            headers {
                append("x-origin", "https://music.youtube.com")
                append("Referer", "https://music.youtube.com/")
                loginHeaders()
            }
        }
    }
}
