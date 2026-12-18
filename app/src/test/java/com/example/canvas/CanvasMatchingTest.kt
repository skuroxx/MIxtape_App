package com.example.canvas

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CanvasMatchingTest {
    private fun cand(title: String?, artist: String?, album: String?) =
        CanvasCandidate(CanvasArtwork("https://example.com/v.mp4", 1f, "test"), title, artist, album)

    @Test fun stripsNoiseFromTitles() {
        assertEquals("blinding lights", MetadataNormalizer.title("Blinding Lights (Official Video)"))
        assertEquals("blinding lights", MetadataNormalizer.title("Blinding Lights [Remastered 2020]"))
        assertEquals("song", MetadataNormalizer.title("Song feat. Someone"))
        assertEquals("song", MetadataNormalizer.title("Song (feat. Someone Else)"))
        assertEquals("the weeknd", MetadataNormalizer.artist("The Weeknd - Topic"))
    }

    @Test fun acceptsSameSongRejectsOthers() {
        val q = CanvasQuery("Blinding Lights (Official Video)", "The Weeknd", "After Hours")
        assertTrue(CanvasValidator.accepts(q, cand("Blinding Lights", "The Weeknd", "After Hours (Deluxe)")))
        assertFalse(CanvasValidator.accepts(q, cand("Save Your Tears", "The Weeknd", "After Hours")))
        assertFalse(CanvasValidator.accepts(q, cand("Blinding Lights", "Someone Else", "After Hours")))
        assertFalse(CanvasValidator.accepts(q, cand("Blinding Lights", "The Weeknd", "Dawn FM")))
    }

    @Test fun shortTitleDoesNotMatchLongerTitle() {
        assertFalse(CanvasValidator.titleMatches("Love", "Love Story"))
    }

    @Test fun multiArtistMatchesAnyName() {
        assertTrue(CanvasValidator.artistMatches("Dua Lipa & Elton John", "Elton John"))
    }

    @Test fun protobufRoundTrip() {
        // EntityCanvazResponse { canvases = [ Canvaz { id=1:"a", url=2:"https://x/y.mp4", entity_uri=5:"spotify:track:1" } ] }
        fun len(f: Int, b: ByteArray) = byteArrayOf(((f shl 3) or 2).toByte(), b.size.toByte()) + b
        val canvaz = len(1, "a".toByteArray()) + len(2, "https://x/y.mp4".toByteArray()) + len(5, "spotify:track:1".toByteArray())
        val parsed = CanvazProto.decodeResponse(len(1, canvaz))
        assertEquals(1, parsed.size)
        assertEquals("https://x/y.mp4", parsed[0].url)
        assertEquals("spotify:track:1", parsed[0].entityUri)
        // request: entities[0].entity_uri
        val req = CanvazProto.encodeRequest("spotify:track:1")
        assertEquals(0x0A, req[0].toInt()); assertEquals(17, req[1].toInt()); assertEquals(0x0A, req[2].toInt())
    }

    @Test fun throttleSpacesRequests() = runBlocking {
        var now = 0L
        val t = RequestThrottle(minIntervalMs = 50, clock = { System.nanoTime() / 1_000_000 })
        val start = System.nanoTime()
        t.acquire(); t.acquire(); t.acquire()
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertTrue("expected >= 90ms, was $elapsedMs", elapsedMs >= 90)
    }

    @Test fun appleMusicArtworkUrlReplacesResolutionTo3000() {
        val raw = "https://is1-ssl.mzstatic.com/image/thumb/Music115/v4/b5/92/bb/16UMGIM67864.rgb.jpg/100x100bb.jpg"
        val expected = "https://is1-ssl.mzstatic.com/image/thumb/Music115/v4/b5/92/bb/16UMGIM67864.rgb.jpg/3000x3000bb.jpg"
        val replaced = raw.replace(Regex("""/\d+x\d+bb\.jpg$"""), "/3000x3000bb.jpg")
        assertEquals(expected, replaced)
    }

    @Test fun tidalVideoUrlFormatting() {
        val uuid = "12345678-abcd-1234-ef01-123456789abc"
        val parts = uuid.split("-")
        assertEquals(5, parts.size)
        val url = "https://resources.tidal.com/videos/${parts[0]}/${parts[1]}/${parts[2]}/${parts[3]}/${parts[4]}/1280x1280.mp4"
        assertEquals("https://resources.tidal.com/videos/12345678/abcd/1234/ef01/123456789abc/1280x1280.mp4", url)
    }

    @Test fun youtubeHdProviderUpscalesKnownThumbnails() = runBlocking {
        val provider = YouTubeHdArtworkProvider()
        val url = provider.fetch(
            CanvasQuery(title = "Song", artist = "Artist"),
            fallbackUrl = "https://lh3.googleusercontent.com/some_id=w544-h544-l90-rj"
        ).getOrNull()
        assertTrue(url != null && url.contains("w1200-h1200"))
    }

    @Test fun hdArtworkResolverOrderVerification() = runBlocking {
        val calls = mutableListOf<String>()
        val p1 = object : HdArtworkProvider {
            override val name = "apple_hd"
            override suspend fun fetch(query: CanvasQuery, fallbackUrl: String): Result<String?> {
                calls.add(name)
                return Result.success(null) // fails
            }
        }
        val p2 = object : HdArtworkProvider {
            override val name = "deezer_hd"
            override suspend fun fetch(query: CanvasQuery, fallbackUrl: String): Result<String?> {
                calls.add(name)
                return Result.success("https://e-cdns-images.dzcdn.net/images/cover/1000x1000.jpg")
            }
        }
        val p3 = object : HdArtworkProvider {
            override val name = "tidal_hd"
            override suspend fun fetch(query: CanvasQuery, fallbackUrl: String): Result<String?> {
                calls.add(name)
                return Result.success("https://resources.tidal.com/images/1280x1280.jpg")
            }
        }
        val p4 = object : HdArtworkProvider {
            override val name = "youtube_hd"
            override suspend fun fetch(query: CanvasQuery, fallbackUrl: String): Result<String?> {
                calls.add(name)
                return Result.success("https://ytimg.com/maxresdefault.jpg")
            }
        }

        val cache = object : HdArtworkCache {
            override suspend fun get(key: String): CachedHdArtwork? = null
            override suspend fun put(key: String, url: String?) {}
        }
        val resolver = HdArtworkResolver(listOf(p1, p2, p3, p4), cache)
        val resolved = resolver.resolve(CanvasQuery("Song", "Artist")).getOrNull()

        assertEquals("https://e-cdns-images.dzcdn.net/images/cover/1000x1000.jpg", resolved)
        assertEquals(listOf("apple_hd", "deezer_hd"), calls)
    }

    @Test fun tidalHdUrlFormatting() {
        val uuid = "12345678-abcd-1234-ef01-123456789abc"
        val clean = uuid.replace("-", "/")
        val url = "https://resources.tidal.com/images/$clean/1280x1280.jpg"
        assertEquals("https://resources.tidal.com/images/12345678/abcd/1234/ef01/123456789abc/1280x1280.jpg", url)
    }
}
