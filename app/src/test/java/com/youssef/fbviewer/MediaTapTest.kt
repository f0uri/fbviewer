package com.youssef.fbviewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The network recorder: what the page asked for, and which address wins. */
class MediaTapTest {

    @Test
    fun nothingRecordedMeansNothingToOffer() {
        Facebook.MediaTap.clear()
        assertNull(Facebook.MediaTap.best())
    }

    @Test
    fun aWholeMp4BeatsAByteRangeSegment() {
        Facebook.MediaTap.clear()
        Facebook.MediaTap.record("https://video.fbcdn.net/v/t42/a.m4s?bytestart=100")
        Facebook.MediaTap.record("https://video.fbcdn.net/v/t39/b.mp4?oh=1")
        Facebook.MediaTap.record("https://video.fbcdn.net/v/t42/c.m4s?bytestart=900")
        assertEquals("https://video.fbcdn.net/v/t39/b.mp4?oh=1", Facebook.MediaTap.best())
    }

    @Test
    fun withoutAWholeFileTheMostRecentWins() {
        Facebook.MediaTap.clear()
        Facebook.MediaTap.record("https://video.fbcdn.net/v/t42/a.m4s?bytestart=100")
        Facebook.MediaTap.record("https://video.fbcdn.net/v/t42/b.m4s?bytestart=200")
        assertEquals("https://video.fbcdn.net/v/t42/b.m4s?bytestart=200", Facebook.MediaTap.best())
    }
}
