package com.example.data.network

import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.domain.model.InspectedVideoInfo
import com.example.domain.model.SourceProvider
import com.example.domain.model.VideoFormatOption
import com.example.domain.model.VideoInspectionResult
import com.example.domain.model.YouTubeVideoPreview
import com.example.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

class VideoSourceInspector(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) {

    companion object {
        private const val USER_AGENT = "VideoMaxDownloader/1.0 (Android; Authorized Media Inspector)"

        private val YOUTUBE_HOSTS = setOf(
            "youtube.com",
            "www.youtube.com",
            "m.youtube.com",
            "youtu.be",
            "music.youtube.com",
            "youtube-nocookie.com",
            "www.youtube-nocookie.com"
        )

        private val DRM_PROTECTED_HOSTS = listOf(
            "netflix.com",
            "disneyplus.com",
            "primevideo.com",
            "amazon.com",
            "hulu.com",
            "max.com",
            "hbomax.com",
            "spotify.com",
            "tv.apple.com",
            "hotstar.com",
            "jiocinema.com",
            "sonyliv.com",
            "zee5.com",
            "crunchyroll.com"
        )

        private val DIRECT_VIDEO_EXTENSIONS = setOf("mp4", "webm", "m4v", "mov", "mkv", "ogv", "3gp")
        private val DIRECT_AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "ogg", "wav", "flac", "opus")
    }

    suspend fun inspect(rawInput: String): VideoInspectionResult = withContext(Dispatchers.IO) {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) {
            return@withContext VideoInspectionResult.Error("Please enter or paste a video URL first.")
        }

        val parsedUri = runCatching { Uri.parse(trimmed) }.getOrNull()
        val scheme = parsedUri?.scheme?.lowercase(Locale.US)
        val host = parsedUri?.host?.lowercase(Locale.US)

        if (scheme == null || host.isNullOrBlank()) {
            return@withContext VideoInspectionResult.Error(
                "Invalid URL format. Enter a complete link starting with https://"
            )
        }

        if (scheme != "https") {
            return@withContext VideoInspectionResult.UnsupportedSource(
                url = trimmed,
                host = host,
                title = "Insecure Connection Blocked",
                thumbnailUrl = null,
                reasonTitle = "HTTPS Required",
                reasonDetail = "VideoMax Downloader enforces encrypted HTTPS connections to protect your security. Please use an https:// media link."
            )
        }

        // 1. Official YouTube Link Handling (NO stream extraction, NO bypass)
        if (host in YOUTUBE_HOSTS || host.endsWith(".youtube.com")) {
            return@withContext inspectOfficialYouTube(trimmed, parsedUri)
        }

        // 2. Known DRM / Subscription Protected Services
        if (DRM_PROTECTED_HOSTS.any { domain -> host == domain || host.endsWith(".$domain") }) {
            return@withContext VideoInspectionResult.UnsupportedSource(
                url = trimmed,
                host = host,
                title = host.uppercase(Locale.US),
                thumbnailUrl = null,
                reasonTitle = "DRM & Copyright Protected Platform",
                reasonDetail = "This streaming service uses DRM encryption and authentication controls. VideoMax Downloader does not bypass DRM, paywalls, or copyright protections."
            )
        }

        // 3. Internet Archive Official Open Metadata API (archive.org/details/<id>)
        if (host == "archive.org" || host == "www.archive.org") {
            val archiveId = extractArchiveIdentifier(parsedUri)
            if (archiveId != null) {
                return@withContext inspectInternetArchive(trimmed, archiveId)
            }
        }

        // 4. Inspect HTTPS Headers (Direct video/audio, HLS .m3u8, or Web page check)
        return@withContext inspectHttpsEndpoint(trimmed, host)
    }

    private fun inspectOfficialYouTube(
        originalUrl: String,
        uri: Uri
    ): VideoInspectionResult {
        val videoId = extractYouTubeVideoId(uri)
        val canonicalUrl = if (videoId != null) {
            "https://www.youtube.com/watch?v=$videoId"
        } else {
            originalUrl
        }

        val oEmbedUrl =
            "https://www.youtube.com/oembed?url=${URLEncoder.encode(canonicalUrl, "UTF-8")}&format=json"

        var title = "YouTube Video"
        var author = "YouTube"
        var thumbnail = videoId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }

        runCatching {
            val req = Request.Builder()
                .url(oEmbedUrl)
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string()
                    if (!body.isNullOrBlank()) {
                        val json = JSONObject(body)
                        title = json.optString("title").ifBlank { title }
                        author = json.optString("author_name").ifBlank { author }
                        val thumb = json.optString("thumbnail_url")
                        if (thumb.startsWith("https://")) {
                            thumbnail = thumb
                        }
                    }
                }
            }
        }

        return VideoInspectionResult.YouTubeOfficialOnly(
            YouTubeVideoPreview(
                videoId = videoId.orEmpty(),
                title = title,
                channelName = author,
                thumbnailUrl = thumbnail,
                officialWatchUrl = canonicalUrl
            )
        )
    }

    private fun extractYouTubeVideoId(uri: Uri): String? {
        val host = uri.host?.lowercase(Locale.US).orEmpty()
        if (host == "youtu.be") {
            return uri.pathSegments.firstOrNull()?.takeIf { it.length in 6..20 }
        }
        val queryV = uri.getQueryParameter("v")
        if (!queryV.isNullOrBlank()) return queryV

        val segments = uri.pathSegments
        if (segments.size >= 2 && segments[0] in setOf("shorts", "embed", "live", "v")) {
            return segments[1]
        }
        return null
    }

    private fun extractArchiveIdentifier(uri: Uri): String? {
        val segments = uri.pathSegments
        return if (segments.size >= 2 && segments[0].equals("details", ignoreCase = true)) {
            segments[1].takeIf { it.isNotBlank() }
        } else {
            null
        }
    }

    private fun inspectInternetArchive(
        originalUrl: String,
        identifier: String
    ): VideoInspectionResult {
        val metadataUrl = "https://archive.org/metadata/$identifier"
        return try {
            val request = Request.Builder()
                .url(metadataUrl)
                .header("User-Agent", USER_AGENT)
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return VideoInspectionResult.Error(
                        "Internet Archive returned HTTP ${response.code}. Verify the link is public."
                    )
                }

                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    return VideoInspectionResult.Error("Empty metadata response from Internet Archive.")
                }

                val root = JSONObject(body)
                val metadata = root.optJSONObject("metadata")
                val filesArray = root.optJSONArray("files")

                if (metadata == null || filesArray == null) {
                    return VideoInspectionResult.UnsupportedSource(
                        url = originalUrl,
                        host = "archive.org",
                        title = identifier,
                        thumbnailUrl = null,
                        reasonTitle = "No Downloadable Media Found",
                        reasonDetail = "This Internet Archive item does not list publicly downloadable video or audio files."
                    )
                }

                val itemTitle = metadata.optString("title").ifBlank { identifier }
                val creator = metadata.optString("creator").takeIf { it.isNotBlank() }
                val thumbnail = "https://archive.org/services/img/$identifier"

                var maxDurationMillis: Long? = null
                val formats = mutableListOf<VideoFormatOption>()
                val seenKeys = mutableSetOf<String>()

                for (i in 0 until filesArray.length()) {
                    val fileObj = filesArray.optJSONObject(i) ?: continue
                    val name = fileObj.optString("name")
                    if (name.isBlank()) continue

                    val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
                    val isVideo = ext in DIRECT_VIDEO_EXTENSIONS
                    val isAudio = ext in DIRECT_AUDIO_EXTENSIONS
                    if (!isVideo && !isAudio) continue

                    val sizeBytes = fileObj.optString("size").toLongOrNull()
                        ?: fileObj.optLong("size", -1L).takeIf { it > 0L }
                    val height = fileObj.optString("height").toIntOrNull()
                        ?: fileObj.optInt("height", 0)
                    val lengthSec = parseDurationSeconds(fileObj.optString("length"))
                    if (lengthSec != null && lengthSec > 0L) {
                        val ms = lengthSec * 1000L
                        if (maxDurationMillis == null || ms > maxDurationMillis) {
                            maxDurationMillis = ms
                        }
                    }

                    val encodedName = name.split("/").joinToString("/") { segment ->
                        URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
                    }
                    val fileUrl = "https://archive.org/download/$identifier/$encodedName"
                    val container = ext.uppercase(Locale.US)
                    val mimeType = mimeTypeForExtension(ext, isAudio)

                    val resolutionLabel = if (isAudio) {
                        "Audio"
                    } else if (height > 0) {
                        Formatters.inferResolutionBucket(height)
                    } else {
                        "Original"
                    }

                    val dedupeKey = "${resolutionLabel}_${container}_${sizeBytes ?: name}"
                    if (!seenKeys.add(dedupeKey)) continue

                    val label = if (isAudio) {
                        "Audio Only ($container)"
                    } else {
                        "$resolutionLabel $container"
                    }

                    formats.add(
                        VideoFormatOption(
                            id = "ia_$i",
                            label = label,
                            resolutionLabel = resolutionLabel,
                            container = container,
                            mimeType = mimeType,
                            downloadUrl = fileUrl,
                            fileSizeBytes = sizeBytes,
                            isAudioOnly = isAudio,
                            supportsResume = true,
                            isDirectDownloadable = true
                        )
                    )
                }

                if (formats.isEmpty()) {
                    return VideoInspectionResult.UnsupportedSource(
                        url = originalUrl,
                        host = "archive.org",
                        title = itemTitle,
                        thumbnailUrl = thumbnail,
                        reasonTitle = "No Video or Audio Formats Available",
                        reasonDetail = "This Internet Archive item does not contain direct MP4, WebM, or audio files authorized for download."
                    )
                }

                val sortedFormats = formats
                    .sortedWith(
                        compareBy<VideoFormatOption> { it.isAudioOnly }
                            .thenByDescending { resolutionSortRank(it.resolutionLabel) }
                            .thenByDescending { it.fileSizeBytes ?: 0L }
                    )
                    .take(10)

                VideoInspectionResult.Downloadable(
                    InspectedVideoInfo(
                        title = itemTitle,
                        sourceUrl = originalUrl,
                        host = "archive.org",
                        provider = SourceProvider.INTERNET_ARCHIVE,
                        thumbnailUrl = thumbnail,
                        durationMillis = maxDurationMillis,
                        authorOrChannel = creator,
                        formats = sortedFormats
                    )
                )
            }
        } catch (e: IOException) {
            VideoInspectionResult.Error(
                message = "Could not connect to Internet Archive: ${e.localizedMessage ?: "Network error"}",
                isNetworkError = true
            )
        } catch (e: Exception) {
            VideoInspectionResult.Error(
                message = "Failed to inspect Internet Archive metadata: ${e.localizedMessage ?: "Unknown error"}"
            )
        }
    }

    private suspend fun inspectHttpsEndpoint(
        url: String,
        host: String,
        allowHtmlProbe: Boolean = true
    ): VideoInspectionResult {
        return try {
            val headRequest = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .head()
                .build()

            var statusCode: Int
            var contentType: String
            var contentLength: Long?
            var acceptRanges: String
            var contentDisposition: String?
            var finalUrl: String

            httpClient.newCall(headRequest).execute().use { resp ->
                statusCode = resp.code
                contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                contentLength = resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
                acceptRanges = resp.header("Accept-Ranges").orEmpty().lowercase(Locale.US)
                contentDisposition = resp.header("Content-Disposition")
                finalUrl = resp.request.url.toString()
            }

            // Fallback to ranged GET if server blocks HEAD (405 / 403 / 501)
            if (statusCode == 405 || statusCode == 403 || statusCode == 501 || contentType.isBlank()) {
                val rangeReq = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Range", "bytes=0-0")
                    .get()
                    .build()

                httpClient.newCall(rangeReq).execute().use { resp ->
                    statusCode = resp.code
                    contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                    val contentRange = resp.header("Content-Range")
                    contentLength = parseTotalSizeFromContentRange(contentRange)
                        ?: resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
                    acceptRanges = if (resp.code == 206) {
                        "bytes"
                    } else {
                        resp.header("Accept-Ranges").orEmpty().lowercase(Locale.US)
                    }
                    contentDisposition = resp.header("Content-Disposition")
                    finalUrl = resp.request.url.toString()
                }
            }

            if (statusCode == 401 || statusCode == 403) {
                return VideoInspectionResult.UnsupportedSource(
                    url = url,
                    host = host,
                    title = "Authentication Required (HTTP $statusCode)",
                    thumbnailUrl = null,
                    reasonTitle = "Access Restricted by Server",
                    reasonDetail = "This resource requires login credentials or authorization that VideoMax Downloader does not bypass."
                )
            }

            if (statusCode !in 200..299) {
                return VideoInspectionResult.Error("Server returned HTTP $statusCode. Verify the URL is accessible.")
            }

            val cleanMime = contentType.substringBefore(';').trim()
            val extFromUrl = Uri.parse(finalUrl).lastPathSegment
                ?.substringAfterLast('.', "")
                ?.lowercase(Locale.US)
                .orEmpty()

            // Case A: HLS Master Playlist (.m3u8)
            if (extFromUrl == "m3u8" || cleanMime.contains("mpegurl")) {
                return inspectHlsPlaylist(finalUrl, host)
            }

            // Case B: Direct Video or Audio Media File
            val isDirectVideo = cleanMime.startsWith("video/") ||
                (cleanMime == "application/octet-stream" && extFromUrl in DIRECT_VIDEO_EXTENSIONS)
            val isDirectAudio = cleanMime.startsWith("audio/") ||
                (cleanMime == "application/octet-stream" && extFromUrl in DIRECT_AUDIO_EXTENSIONS)

            if (isDirectVideo || isDirectAudio) {
                return buildDirectMediaResult(
                    finalUrl = finalUrl,
                    host = host,
                    mimeType = cleanMime,
                    extFromUrl = extFromUrl,
                    contentLength = contentLength,
                    supportsResume = acceptRanges.contains("bytes"),
                    contentDisposition = contentDisposition,
                    isAudioOnly = isDirectAudio
                )
            }

            // Case C: HTML Page — safely check for public non-DRM direct <video> / og:video
            if (allowHtmlProbe && cleanMime.contains("text/html")) {
                return inspectHtmlForPublicDirectMedia(finalUrl, host)
            }

            VideoInspectionResult.UnsupportedSource(
                url = finalUrl,
                host = host,
                title = cleanMime.ifBlank { "Unsupported Content" },
                thumbnailUrl = null,
                reasonTitle = "Not a Downloadable Media File",
                reasonDetail = "The server responded with \"$cleanMime\" instead of a direct downloadable video or audio file."
            )
        } catch (e: IOException) {
            VideoInspectionResult.Error(
                message = "Network error while checking URL: ${e.localizedMessage ?: "Please check your connection."}",
                isNetworkError = true
            )
        } catch (e: Exception) {
            VideoInspectionResult.Error(
                message = "Unable to inspect URL: ${e.localizedMessage ?: "Unexpected error"}"
            )
        }
    }

    private suspend fun buildDirectMediaResult(
        finalUrl: String,
        host: String,
        mimeType: String,
        extFromUrl: String,
        contentLength: Long?,
        supportsResume: Boolean,
        contentDisposition: String?,
        isAudioOnly: Boolean
    ): VideoInspectionResult {
        val rawFileName = extractFilenameFromDisposition(contentDisposition)
            ?: Uri.parse(finalUrl).lastPathSegment?.substringBefore('?')
            ?: "media_file"

        val ext = extFromUrl.ifBlank {
            extensionFromMime(mimeType, isAudioOnly)
        }
        val cleanTitle = rawFileName
            .substringBeforeLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .ifBlank { "Direct ${if (isAudioOnly) "Audio" else "Video"} ($host)" }

        var probedDurationMs: Long? = null
        var probedHeight: Int? = null

        // Real metadata probe using Android MediaMetadataRetriever (safe timeout)
        withTimeoutOrNull(5_000L) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(finalUrl, mapOf("User-Agent" to USER_AGENT))
                probedDurationMs = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()
                if (!isAudioOnly) {
                    probedHeight = retriever
                        .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                        ?.toIntOrNull()
                }
            } catch (_: Exception) {
                // Non-fatal: some servers disallow random seeking for metadata retrieval
            } finally {
                runCatching { retriever.release() }
            }
        }

        val container = ext.uppercase(Locale.US)
        val resolutionLabel = when {
            isAudioOnly -> "Audio"
            probedHeight != null && probedHeight!! > 0 -> Formatters.inferResolutionBucket(probedHeight!!)
            else -> "Original"
        }

        val formatLabel = if (isAudioOnly) {
            "Audio Only ($container)"
        } else {
            "$resolutionLabel $container"
        }

        val effectiveMime = if (mimeType.isBlank() || mimeType == "application/octet-stream") {
            mimeTypeForExtension(ext, isAudioOnly)
        } else {
            mimeType
        }

        val format = VideoFormatOption(
            id = "direct_0",
            label = formatLabel,
            resolutionLabel = resolutionLabel,
            container = container,
            mimeType = effectiveMime,
            downloadUrl = finalUrl,
            fileSizeBytes = contentLength,
            isAudioOnly = isAudioOnly,
            supportsResume = supportsResume,
            isDirectDownloadable = true
        )

        return VideoInspectionResult.Downloadable(
            InspectedVideoInfo(
                title = cleanTitle,
                sourceUrl = finalUrl,
                host = host,
                provider = SourceProvider.DIRECT_MEDIA,
                thumbnailUrl = null,
                durationMillis = probedDurationMs,
                authorOrChannel = host,
                formats = listOf(format)
            )
        )
    }

    private fun inspectHlsPlaylist(playlistUrl: String, host: String): VideoInspectionResult {
        val req = Request.Builder()
            .url(playlistUrl)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                return VideoInspectionResult.Error("Unable to read HLS playlist (HTTP ${resp.code}).")
            }
            val text = resp.body?.string().orEmpty().take(65_536)
            if (text.contains("EXT-X-KEY", ignoreCase = true) && !text.contains("METHOD=NONE", ignoreCase = true)) {
                return VideoInspectionResult.UnsupportedSource(
                    url = playlistUrl,
                    host = host,
                    title = "Encrypted HLS Stream",
                    thumbnailUrl = null,
                    reasonTitle = "Encrypted / Protected Stream",
                    reasonDetail = "This HLS stream uses encryption keys (#EXT-X-KEY). VideoMax Downloader does not bypass stream encryption or DRM."
                )
            }

            val regex = Regex("""RESOLUTION=\d+x(\d+)""")
            val heights = regex.findAll(text)
                .mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }
                .distinct()
                .sortedDescending()
                .toList()

            val detail = if (heights.isNotEmpty()) {
                val resList = heights.joinToString(", ") { Formatters.inferResolutionBucket(it) }
                "Detected HLS adaptive stream variants ($resList). Segmented .m3u8 streams cannot be saved as a single direct MP4 file via Android DownloadManager."
            } else {
                "Detected an HLS segmented stream playlist (.m3u8). Only single-file direct video/audio URLs or authorized multi-file providers can be downloaded."
            }

            return VideoInspectionResult.UnsupportedSource(
                url = playlistUrl,
                host = host,
                title = Uri.parse(playlistUrl).lastPathSegment ?: "HLS Stream",
                thumbnailUrl = null,
                reasonTitle = "Streaming Playlist Only",
                reasonDetail = detail
            )
        }
    }

    private suspend fun inspectHtmlForPublicDirectMedia(pageUrl: String, host: String): VideoInspectionResult {
        val req = Request.Builder()
            .url(pageUrl)
            .header("User-Agent", USER_AGENT)
            .header("Range", "bytes=0-65535")
            .get()
            .build()

        var html = ""
        httpClient.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) {
                html = resp.body?.string().orEmpty().take(65_536)
            }
        }

        val ogTitle = extractMetaContent(html, "og:title")
            ?: Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(html)?.groupValues?.getOrNull(1)?.trim()
        val ogImage = extractMetaContent(html, "og:image")?.takeIf { it.startsWith("https://") }
        val ogVideo = extractMetaContent(html, "og:video:secure_url")
            ?: extractMetaContent(html, "og:video:url")
            ?: extractMetaContent(html, "og:video")

        val directVideoMatch = Regex(
            """https://[^\s"'<>]+\.(?:mp4|webm|m4v|mov|mp3|m4a)(?:\?[^\s"'<>]*)?""",
            RegexOption.IGNORE_CASE
        ).find(ogVideo ?: html)?.value

        if (directVideoMatch != null) {
            val resolvedHost = Uri.parse(directVideoMatch).host?.lowercase(Locale.US) ?: host
            val directResult = inspectHttpsEndpoint(directVideoMatch, resolvedHost, allowHtmlProbe = false)
            if (directResult is VideoInspectionResult.Downloadable) {
                return directResult.copy(
                    info = directResult.info.copy(
                        title = ogTitle?.takeIf { it.isNotBlank() } ?: directResult.info.title,
                        sourceUrl = pageUrl,
                        thumbnailUrl = ogImage ?: directResult.info.thumbnailUrl
                    )
                )
            }
        }

        return VideoInspectionResult.UnsupportedSource(
            url = pageUrl,
            host = host,
            title = ogTitle?.takeIf { it.isNotBlank() } ?: host,
            thumbnailUrl = ogImage,
            reasonTitle = "No Authorized Direct Video Found",
            reasonDetail = "This web page does not expose an unrestricted direct HTTPS video file. VideoMax Downloader only downloads from direct authorized media links and open-media providers."
        )
    }

    private fun extractMetaContent(html: String, property: String): String? {
        val escaped = Regex.escape(property)
        val pattern1 = Regex(
            """<meta[^>]+(?:property|name)=["']$escaped["'][^>]+content=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        val pattern2 = Regex(
            """<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["']$escaped["']""",
            RegexOption.IGNORE_CASE
        )
        return pattern1.find(html)?.groupValues?.getOrNull(1)
            ?: pattern2.find(html)?.groupValues?.getOrNull(1)
    }

    private fun parseTotalSizeFromContentRange(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val totalPart = header.substringAfter('/', "").trim()
        return totalPart.toLongOrNull()?.takeIf { it > 0L }
    }

    private fun extractFilenameFromDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val match = Regex("""filename\*?=(?:UTF-8''|")?([^";\r\n]+)""", RegexOption.IGNORE_CASE)
            .find(header)
        return match?.groupValues?.getOrNull(1)?.trim('"', ' ')
    }

    private fun parseDurationSeconds(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        raw.toDoubleOrNull()?.let { return it.toLong() }
        val parts = raw.split(":").mapNotNull { it.toDoubleOrNull() }
        return when (parts.size) {
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]).toLong()
            2 -> (parts[0] * 60 + parts[1]).toLong()
            else -> null
        }
    }

    private fun resolutionSortRank(label: String): Int {
        return when (label.lowercase(Locale.US)) {
            "2160p" -> 2160
            "1440p" -> 1440
            "1080p" -> 1080
            "720p" -> 720
            "480p" -> 480
            "360p" -> 360
            "original" -> 500
            "audio" -> 1
            else -> label.removeSuffix("p").toIntOrNull() ?: 100
        }
    }

    private fun extensionFromMime(mimeType: String, isAudio: Boolean): String {
        return when {
            mimeType.contains("mp4") -> "mp4"
            mimeType.contains("webm") -> "webm"
            mimeType.contains("quicktime") -> "mov"
            mimeType.contains("matroska") -> "mkv"
            mimeType.contains("mpeg") && isAudio -> "mp3"
            mimeType.contains("mp4a") || mimeType.contains("aac") -> "m4a"
            mimeType.contains("ogg") -> if (isAudio) "ogg" else "ogv"
            mimeType.contains("wav") -> "wav"
            else -> if (isAudio) "m4a" else "mp4"
        }
    }

    private fun mimeTypeForExtension(ext: String, isAudio: Boolean): String {
        return when (ext.lowercase(Locale.US)) {
            "mp4", "m4v" -> "video/mp4"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "mkv" -> "video/x-matroska"
            "ogv" -> "video/ogg"
            "3gp" -> "video/3gpp"
            "mp3" -> "audio/mpeg"
            "m4a", "aac" -> "audio/mp4"
            "ogg", "opus" -> "audio/ogg"
            "wav" -> "audio/wav"
            "flac" -> "audio/flac"
            else -> if (isAudio) "audio/mp4" else "video/mp4"
        }
    }
}
