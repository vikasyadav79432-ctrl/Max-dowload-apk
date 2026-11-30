package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.network.VideoSourceInspector
import com.example.domain.model.VideoInspectionResult
import com.example.util.Formatters
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun appNameMatchesVideoMaxDownloader() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("VideoMax Downloader", appName)
    }

    @Test
    fun insecureHttpUrlsAreBlocked() = runTest {
        val inspector = VideoSourceInspector()
        val result = inspector.inspect("http://example.com/sample.mp4")
        assertTrue(result is VideoInspectionResult.UnsupportedSource)
        assertEquals("HTTPS Required", (result as VideoInspectionResult.UnsupportedSource).reasonTitle)
    }

    @Test
    fun drmProtectedHostsAreBlocked() = runTest {
        val inspector = VideoSourceInspector()
        val result = inspector.inspect("https://www.netflix.com/watch/123456")
        assertTrue(result is VideoInspectionResult.UnsupportedSource)
        assertEquals(
            "DRM & Copyright Protected Platform",
            (result as VideoInspectionResult.UnsupportedSource).reasonTitle
        )
    }

    @Test
    fun formattersRenderBytesAndDurationsAccurately() {
        assertEquals("1.0 MB", Formatters.formatBytes(1024L * 1024L))
        assertEquals("02:05", Formatters.formatDuration(125_000L))
        assertEquals("1080p", Formatters.inferResolutionBucket(1080))
        assertEquals("720p", Formatters.inferResolutionBucket(720))
        assertEquals("480p", Formatters.inferResolutionBucket(480))
        assertEquals("360p", Formatters.inferResolutionBucket(360))
    }
}
