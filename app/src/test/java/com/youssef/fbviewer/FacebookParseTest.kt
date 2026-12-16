package com.youssef.fbviewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The page contract: which keys carry the stream, in which order, and how they are unescaped. */
class FacebookParseTest {

    @Test
    fun parseStreamsReadsTheContractKeysInOrder() {
        val html = """
            {"playable_url":"https:\/\/video.fbcdn.net\/v\/low.mp4?oh=1",
             "browser_native_hd_url":"https:\/\/video.fbcdn.net\/v\/hd.mp4?oh=2",
             "browser_native_sd_url":"https:\/\/video.fbcdn.net\/v\/sd.mp4?oh=3"}
        """.trimIndent()
        val streams = Facebook.parseStreams(html)
        assertEquals(3, streams.size)
        assertEquals("https://video.fbcdn.net/v/sd.mp4?oh=3", streams[0])
        assertEquals("https://video.fbcdn.net/v/hd.mp4?oh=2", streams[1])
        assertEquals("https://video.fbcdn.net/v/low.mp4?oh=1", streams[2])
    }

    @Test
    fun parseStreamsUnescapesTheValue() {
        val html = """{"sd_src":"https:\/\/x.fbcdn.net\/a.mp4\u0025A\u003D1\u0026B\u003F2&amp;amp;amp;c=3"}"""
        val streams = Facebook.parseStreams(html)
        assertEquals(listOf("https://x.fbcdn.net/a.mp4%A=1&B?2&c=3"), streams)
    }

    @Test
    fun parseStreamsFallsBackToScanningForMediaAddresses() {
        val html = "<video src=\"https://scontent.xx.fbcdn.net/o1/v/a.mp4\"></video>"
        assertEquals(listOf("https://scontent.xx.fbcdn.net/o1/v/a.mp4"), Facebook.parseStreams(html))
    }

    @Test
    fun parseStreamsReturnsNothingForAPageWithNoMedia() {
        assertTrue(Facebook.parseStreams("<html><body>nothing</body></html>").isEmpty())
    }

    @Test
    fun aLiteDeepLinkIsTurnedBackIntoItsPage() {
        val deep = "fbblite://litewebview/?uri=https%3A%2F%2Fwww.facebook.com%2Flogin.php%3Fnext%3Dx"
        assertEquals("https://www.facebook.com/login.php?next=x", Facebook.recoverFromDeepLink(deep))
        assertEquals("https://www.facebook.com/", Facebook.recoverFromDeepLink("fbblite://x/?uri=https://www.facebook.com/"))
    }

    @Test
    fun aDeepLinkWithoutAPageIsDropped() {
        assertNull(Facebook.recoverFromDeepLink("intent://scan/#Intent;scheme=zxing;end"))
        assertNull(Facebook.recoverFromDeepLink("fbblite://litewebview/?uri=snaptu%3A%2F%2Fvideo"))
        assertNull(Facebook.recoverFromDeepLink("tel:+212600000000"))
        assertNull(Facebook.recoverFromDeepLink(""))
    }

    @Test
    fun onlyWebSchemesLoadInTheWebView() {
        assertTrue(Facebook.isWebScheme("https://www.facebook.com/"))
        assertTrue(Facebook.isWebScheme("http://m.facebook.com/"))
        assertFalse(Facebook.isWebScheme("fbblite://litewebview/?uri=https://x"))
        assertFalse(Facebook.isWebScheme("market://details?id=com.facebook.katana"))
    }

    @Test
    fun aCandidateIsPreferredWhenItIsAnMp4() {
        assertTrue(Facebook.isBetterStream("https://video.fbcdn.net/v/a.mp4", null))
        assertTrue(Facebook.isBetterStream("https://video.fbcdn.net/v/a.mp4", "https://video.fbcdn.net/v/b.m4s"))
        assertFalse(Facebook.isBetterStream("https://video.fbcdn.net/v/b.m4s", "https://video.fbcdn.net/v/a.mp4"))
        assertFalse(Facebook.isBetterStream("https://video.fbcdn.net/v/b.mp4", "https://video.fbcdn.net/v/a.mp4"))
    }

    @Test
    fun streamCandidatesCoverVideoPathsNotOnlyMp4() {
        assertTrue(Facebook.isStreamCandidate("https://video.fbcdn.net/v/t42/a.m4s?bytestart=1"))
        assertTrue(Facebook.isStreamCandidate("https://video-iad3-1.xx.fbcdn.net/v/t39/x.mp4"))
        assertFalse(Facebook.isStreamCandidate("https://scontent.xx.fbcdn.net/v/t1/photo.jpg"))
    }

    @Test
    fun theReelIdIsReadFromEveryAddressShape() {
        assertEquals("123456", Facebook.reelId("https://www.facebook.com/reel/123456"))
        assertEquals("123456", Facebook.reelId("https://m.facebook.com/reels/123456/?ref=x"))
        assertEquals("123456", Facebook.reelId("https://www.facebook.com/videos/123456"))
        assertEquals("98765", Facebook.reelId("https://www.facebook.com/watch/?v=98765"))
        assertNull(Facebook.reelId("https://www.facebook.com/"))
        assertNull(Facebook.reelId("https://www.facebook.com/reel/abc"))
    }

    @Test
    fun reelsAreRecognisedByTheirAddress() {
        assertTrue(Facebook.isReel("https://www.facebook.com/reel/123456"))
        assertTrue(Facebook.isReel("https://www.facebook.com/share/r/abc/"))
        assertTrue(Facebook.isReel("https://fb.watch/rAbC/"))
        assertFalse(Facebook.isReel("https://www.facebook.com/watch/?v=1"))
    }

    @Test
    fun theEmbedAddressCarriesThePageUrlEncoded() {
        val embed = Facebook.embedUrl("https://www.facebook.com/reel/1?a=b&c=d")
        assertTrue(embed.startsWith("https://www.facebook.com/plugins/video.php?href="))
        assertTrue(embed.contains("show_text=false"))
        assertTrue(embed.contains("autoplay=1"))
        assertFalse(embed.contains("a=b&c=d&show_text"))
    }
}
