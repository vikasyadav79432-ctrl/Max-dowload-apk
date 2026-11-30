package com.example

import com.example.util.Formatters
import org.junit.Assert.assertEquals
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun formatBytesHandlesUnitsProperly() {
        assertEquals("512 B", Formatters.formatBytes(512L))
        assertEquals("1 KB", Formatters.formatBytes(1024L))
        assertEquals("1.0 MB", Formatters.formatBytes(1024L * 1024L))
        assertEquals("Unknown size", Formatters.formatBytes(null))
    }

    @Test
    fun formatDurationHandlesMinutesAndHours() {
        assertEquals("02:05", Formatters.formatDuration(125_000L))
        assertEquals("1:01:01", Formatters.formatDuration(3_661_000L))
        assertEquals(null, Formatters.formatDuration(0L))
    }

    @Test
    fun resolutionBucketsMapAccurately() {
        assertEquals("1080p", Formatters.inferResolutionBucket(1080))
        assertEquals("720p", Formatters.inferResolutionBucket(720))
        assertEquals("480p", Formatters.inferResolutionBucket(480))
        assertEquals("360p", Formatters.inferResolutionBucket(360))
    }

    @Test
    fun sanitizeFileNameRemovesUnsafeCharacters() {
        val sanitized = Formatters.sanitizeFileName("My Video: Test / 2026?", "MP4")
        assertEquals("My_Video__Test___2026_.mp4", sanitized)
    }
}
