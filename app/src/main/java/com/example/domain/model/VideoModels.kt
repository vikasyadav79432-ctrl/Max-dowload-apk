package com.example.domain.model

enum class SourceProvider(val displayName: String) {
    DIRECT_MEDIA("Direct HTTPS Media"),
    INTERNET_ARCHIVE("Internet Archive"),
    HLS_STREAM("HLS Stream Playlist"),
    YOUTUBE_OFFICIAL("YouTube (Official)"),
    UNSUPPORTED("Restricted / Web Page")
}

data class VideoFormatOption(
    val id: String,
    val label: String,
    val resolutionLabel: String,
    val container: String,
    val mimeType: String,
    val downloadUrl: String,
    val fileSizeBytes: Long? = null,
    val isAudioOnly: Boolean = false,
    val supportsResume: Boolean = false,
    val isDirectDownloadable: Boolean = true,
    val note: String? = null
)

data class InspectedVideoInfo(
    val title: String,
    val sourceUrl: String,
    val host: String,
    val provider: SourceProvider,
    val thumbnailUrl: String? = null,
    val durationMillis: Long? = null,
    val authorOrChannel: String? = null,
    val formats: List<VideoFormatOption>
)

data class YouTubeVideoPreview(
    val videoId: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String?,
    val officialWatchUrl: String
)

sealed interface VideoInspectionResult {
    data object Idle : VideoInspectionResult
    data object Loading : VideoInspectionResult
    data class Downloadable(val info: InspectedVideoInfo) : VideoInspectionResult
    data class YouTubeOfficialOnly(val preview: YouTubeVideoPreview) : VideoInspectionResult
    data class UnsupportedSource(
        val url: String,
        val host: String,
        val title: String?,
        val thumbnailUrl: String?,
        val reasonTitle: String,
        val reasonDetail: String
    ) : VideoInspectionResult

    data class Error(
        val message: String,
        val isNetworkError: Boolean = false
    ) : VideoInspectionResult
}

data class SampleMediaLink(
    val label: String,
    val badge: String,
    val url: String
)

object AuthorizedSampleLinks {
    val samples = listOf(
        SampleMediaLink(
            label = "Big Buck Bunny (Direct MP4)",
            badge = "Direct HTTPS",
            url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4"
        ),
        SampleMediaLink(
            label = "Sintel Trailer (Direct MP4)",
            badge = "Direct HTTPS",
            url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/Sintel.mp4"
        ),
        SampleMediaLink(
            label = "NASA Apollo 11 (Archive.org)",
            badge = "Multi-Format",
            url = "https://archive.org/details/Apollo11Moonwalk1080p60fps"
        ),
        SampleMediaLink(
            label = "YouTube Official Link Demo",
            badge = "YouTube Policy",
            url = "https://www.youtube.com/watch?v=aqz-KE-bpKQ"
        )
    )
}
