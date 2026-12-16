package com.youssef.fbviewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The link rules, tested without a device. */
class FacebookTest {

    @Test
    fun dataSavingMovesVideoHostToTheBundledOne() {
        val url = "https://video.fbcdn.net/v/t39.25447-2/1234_5678_n.mp4?_nc_cat=1&oe=67A0"
        assertEquals(
            "https://z-m-video.fbcdn.net/v/t39.25447-2/1234_5678_n.mp4?_nc_cat=1&oe=67A0",
            Facebook.dataSaving(url)
        )
    }

    @Test
    fun dataSavingHandlesTheDashedEdgeHost() {
        val url = "https://video-iad3-1.xx.fbcdn.net/v/t42.1790-2/abc.mp4?efg=abc"
        assertEquals(
            "https://z-m-video-iad3-1.xx.fbcdn.net/v/t42.1790-2/abc.mp4?efg=abc",
            Facebook.dataSaving(url)
        )
    }

    @Test
    fun dataSavingLeavesOtherHostsAlone() {
        assertNull(Facebook.dataSaving("https://scontent.xx.fbcdn.net/v/t39/abc.mp4"))
        assertNull(Facebook.dataSaving("https://example.com/video.mp4"))
        assertNull(Facebook.dataSaving("not a url"))
        assertNull(Facebook.dataSaving(""))
    }

    @Test
    fun dataSavingIgnoresAVideoPathThatIsNotAHost() {
        assertNull(Facebook.dataSaving("https://example.com/video-fbcdn.net/a.mp4"))
    }

    @Test
    fun unquoteTurnsTheJavascriptAnswerIntoAUrl() {
        assertEquals("", Facebook.unquote(""))
        assertEquals("", Facebook.unquote("\"\""))
        assertEquals("https://x/a.mp4", Facebook.unquote("\"https://x/a.mp4\""))
        assertEquals("https://x/a.mp4?a=1&b=2", Facebook.unquote("\"https://x/a.mp4?a=1&b=2\""))
        assertEquals("null", Facebook.unquote("null"))
    }

    @Test
    fun unquoteUnescapesQuotesAndSlashes() {
        assertEquals("https://x/a.mp4", Facebook.unquote("\"https:\\/\\/x\\/a.mp4\""))
    }

    @Test
    fun isFacebookKnowsThePagesAndTheStreams() {
        assertTrue(Facebook.isFacebook("https://m.facebook.com/reels/"))
        assertTrue(Facebook.isFacebook("https://www.facebook.com/watch/?v=1"))
        assertTrue(Facebook.isFacebook("https://fb.watch/abc/"))
        assertTrue(Facebook.isFacebook("https://video.fbcdn.net/a.mp4"))
        assertFalse(Facebook.isFacebook("https://example.com/facebook.com"))
        assertFalse(Facebook.isFacebook(""))
    }

    @Test
    fun dataSavingPhotoMovesScontentToTheBundledHost() {
        assertEquals(
            "https://z-m-scontent-iad3-1.xx.fbcdn.net/v/t39/photo.jpg?_nc_cat=1",
            Facebook.dataSavingPhoto("https://scontent-iad3-1.xx.fbcdn.net/v/t39/photo.jpg?_nc_cat=1")
        )
        assertEquals(
            "https://z-m-scontent.xx.fbcdn.net/v/t1/a.png",
            Facebook.dataSavingPhoto("https://scontent.xx.fbcdn.net/v/t1/a.png")
        )
        assertNull(Facebook.dataSavingPhoto("https://video.fbcdn.net/v/t39/a.mp4"))
        assertNull(Facebook.dataSavingPhoto("https://example.com/scontent.xx.fbcdn.net/a.jpg"))
        assertNull(Facebook.dataSavingPhoto(""))
    }

    @Test
    fun isPhotoCandidateIsOnlyTheScontentHosts() {
        assertTrue(Facebook.isPhotoCandidate("https://scontent-iad3-1.xx.fbcdn.net/v/t39/a.jpg"))
        assertFalse(Facebook.isPhotoCandidate("https://video.fbcdn.net/v/t39/a.mp4"))
        assertFalse(Facebook.isPhotoCandidate("https://m.facebook.com/"))
    }

    @Test
    fun isStreamCandidateWantsPlainMp4OnAVideoHost() {
        assertTrue(Facebook.isStreamCandidate("https://video.fbcdn.net/v/t39/abc_n.mp4?_nc_cat=1"))
        assertTrue(Facebook.isStreamCandidate("https://z-m-video-iad3-1.xx.fbcdn.net/v/t42/a.mp4"))
        // A manifest under /v/ is remembered as a candidate; the mp4 preference decides which one
        // the player is actually handed, so this never wins over a playable stream.
        assertTrue(Facebook.isStreamCandidate("https://video.fbcdn.net/v/t39/manifest.mpd"))
        assertFalse(Facebook.isStreamCandidate("https://scontent.xx.fbcdn.net/v/t1/photo.jpg"))
        assertFalse(Facebook.isStreamCandidate("https://example.com/a.mp4"))
        assertFalse(Facebook.isStreamCandidate(""))
    }

    @Test
    fun titleOfFallsBackToTheAddress() {
        assertEquals("Facebook", Facebook.titleOf("  Facebook  ", "https://m.facebook.com/"))
        assertEquals(
            "m.facebook.com/reel/123",
            Facebook.titleOf(null, "https://m.facebook.com/reel/123?ref=1")
        )
    }
}
