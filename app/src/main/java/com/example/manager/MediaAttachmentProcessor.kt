package com.example.manager

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

enum class AttachedMediaKind(val labelEs: String) {
    IMAGE("imagen"),
    VIDEO("vídeo"),
    PDF("documento PDF"),
    OTHER("archivo")
}

data class ExtractedVideoKeyframe(
    val timestampMs: Long,
    val label: String,
    val bitmap: Bitmap
)

data class ExtractedVideoPayload(
    val durationMs: Long,
    val widthPx: Int,
    val heightPx: Int,
    val keyframes: List<ExtractedVideoKeyframe>
)

object MediaAttachmentProcessor {

    private val IMAGE_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "webp", "heic", "heif", "bmp", "gif", "avif"
    )
    private val VIDEO_EXTENSIONS = setOf(
        "mp4", "mkv", "mov", "avi", "webm", "3gp", "m4v", "ts", "mpeg", "mpg"
    )

    fun classifyAttachment(mimeType: String?, fileName: String): AttachedMediaKind {
        val mime = mimeType?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val ext = fileName.substringAfterLast('.', "").trim().lowercase(Locale.ROOT)
        return when {
            mime.startsWith("image/") -> AttachedMediaKind.IMAGE
            mime.startsWith("video/") -> AttachedMediaKind.VIDEO
            mime == "application/pdf" || mime.contains("pdf") -> AttachedMediaKind.PDF
            ext in IMAGE_EXTENSIONS -> AttachedMediaKind.IMAGE
            ext in VIDEO_EXTENSIONS -> AttachedMediaKind.VIDEO
            ext == "pdf" -> AttachedMediaKind.PDF
            else -> AttachedMediaKind.OTHER
        }
    }

    fun isVideoUriOrName(context: Context, uriString: String?, fallbackText: String = ""): Boolean {
        if (uriString.isNullOrBlank()) return false
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val pathName = uri.lastPathSegment.orEmpty()
        if (classifyAttachment(mime, pathName) == AttachedMediaKind.VIDEO) return true
        return fallbackText.contains("vídeo", ignoreCase = true) || fallbackText.contains("video", ignoreCase = true)
    }

    fun resolveDisplayName(context: Context, uri: Uri): String {
        var fileName = "archivo_adjunto"
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx != -1) {
                            cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { fileName = it }
                        }
                    }
                }
            }
        }
        if (fileName == "archivo_adjunto") {
            fileName = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "archivo"
        }
        return fileName
    }

    fun computeVideoSampleTimestampsUs(durationMs: Long, maxFrames: Int = 5): List<Long> {
        val cappedFrames = maxFrames.coerceIn(1, 6)
        if (durationMs <= 0L) {
            return listOf(0L)
        }
        if (durationMs <= 1_500L) {
            val midMs = (durationMs / 2L).coerceAtLeast(100L)
            return listOf(0L, midMs * 1_000L).distinct().take(cappedFrames)
        }
        val fractions = when (cappedFrames) {
            1 -> listOf(0.15)
            2 -> listOf(0.10, 0.80)
            3 -> listOf(0.08, 0.50, 0.88)
            4 -> listOf(0.05, 0.33, 0.65, 0.90)
            else -> listOf(0.05, 0.27, 0.50, 0.73, 0.92)
        }
        return fractions
            .map { frac -> ((durationMs * frac).roundToInt().toLong().coerceIn(0L, max(0L, durationMs - 120L))) * 1_000L }
            .distinct()
            .sorted()
    }

    fun formatTimestampMmSs(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }

    fun decodeSafeImageBitmap(context: Context, uri: Uri, maxDim: Int = 1280): Bitmap? {
        return try {
            val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width.coerceAtLeast(1)
                    val h = info.size.height.coerceAtLeast(1)
                    if (w > maxDim || h > maxDim) {
                        val scale = maxDim.toFloat() / max(w, h).toFloat()
                        decoder.setTargetSize(
                            max(1, (w * scale).roundToInt()),
                            max(1, (h * scale).roundToInt())
                        )
                    }
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                var sampleSize = 1
                val w = bounds.outWidth
                val h = bounds.outHeight
                if (w > maxDim || h > maxDim) {
                    var halfW = w / 2
                    var halfH = h / 2
                    while ((halfW / sampleSize) >= maxDim || (halfH / sampleSize) >= maxDim) {
                        sampleSize *= 2
                    }
                }
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            } ?: return null

            val (prepared, shouldRecycle) = LocalVisionEngine.prepareSoftwareBitmap(raw, maxDim = maxDim)
            if (shouldRecycle && prepared !== raw && !raw.isRecycled) {
                raw.recycle()
            }
            prepared
        } catch (_: Exception) {
            null
        }
    }

    fun extractFirstVideoThumbnail(context: Context, uri: Uri, maxDim: Int = 480): Bitmap? {
        val payload = extractVideoKeyframes(context, uri, maxFrames = 1, maxFrameDim = maxDim)
        return payload?.keyframes?.firstOrNull()?.bitmap
    }

    fun extractVideoKeyframes(
        context: Context,
        uri: Uri,
        maxFrames: Int = 5,
        maxFrameDim: Int = 768
    ): ExtractedVideoPayload? {
        val retriever = MediaMetadataRetriever()
        return try {
            var sourceSet = false
            try {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
                    retriever.setDataSource(fd.fileDescriptor)
                    sourceSet = true
                }
            } catch (_: Exception) {
            }
            if (!sourceSet) {
                retriever.setDataSource(context, uri)
            }

            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(0L) ?: 0L
            val widthPx = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val heightPx = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0

            val timestampsUs = computeVideoSampleTimestampsUs(durationMs, maxFrames = maxFrames)
            val frames = mutableListOf<ExtractedVideoKeyframe>()

            for (tsUs in timestampsUs) {
                val rawFrame = retriever.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: if (frames.isEmpty()) retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) else null

                if (rawFrame != null) {
                    val (scaled, shouldRecycle) = LocalVisionEngine.prepareSoftwareBitmap(rawFrame, maxDim = maxFrameDim)
                    if (shouldRecycle && scaled !== rawFrame && !rawFrame.isRecycled) {
                        rawFrame.recycle()
                    }
                    val tsMs = tsUs / 1_000L
                    frames.add(
                        ExtractedVideoKeyframe(
                            timestampMs = tsMs,
                            label = formatTimestampMmSs(tsMs),
                            bitmap = scaled
                        )
                    )
                }
            }

            if (frames.isEmpty()) return null
            ExtractedVideoPayload(
                durationMs = durationMs,
                widthPx = widthPx,
                heightPx = heightPx,
                keyframes = frames
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun buildOfflineVideoSummary(
        fileName: String,
        durationMs: Long,
        widthPx: Int,
        heightPx: Int,
        frameAnalyses: List<Pair<String, OpticalAnalysisResult>>,
        fallbackReason: String? = null
    ): String {
        val allObjects = frameAnalyses
            .flatMap { (_, res) -> res.objects }
            .sortedByDescending { it.score }
            .distinctBy { it.labelEs.lowercase(Locale.ROOT) }
            .take(8)
        val allClasses = frameAnalyses
            .flatMap { (_, res) -> res.classifications }
            .sortedByDescending { it.score }
            .distinctBy { it.labelEs.lowercase(Locale.ROOT) }
            .filterNot { cls -> allObjects.any { it.labelEs.equals(cls.labelEs, ignoreCase = true) } }
            .take(5)

        return buildString {
            if (fallbackReason != null) {
                append("Análisis de vídeo con Motor Óptico Local (respaldo automático): ")
            } else {
                append("Análisis de vídeo con Motor Óptico Local (modo offline): ")
            }
            append("'$fileName'")
            val metaParts = mutableListOf<String>()
            if (durationMs > 0L) metaParts.add("duración ${formatTimestampMmSs(durationMs)}")
            if (widthPx > 0 && heightPx > 0) metaParts.add("resolución ${widthPx}×${heightPx}")
            metaParts.add("${frameAnalyses.size} fotogramas analizados")
            append(" (${metaParts.joinToString(", ")}).")

            if (allObjects.isNotEmpty()) {
                append("\n• Elementos detectados: ")
                append(allObjects.joinToString(", ") { "${it.labelEs} (${(it.score * 100f).roundToInt()}%)" })
            }
            if (allClasses.isNotEmpty()) {
                append("\n• Categorías de escena: ")
                append(allClasses.joinToString(", ") { "${it.labelEs} (${(it.score * 100f).roundToInt()}%)" })
            }
            frameAnalyses.forEach { (tsLabel, res) ->
                val labels = (res.objects + res.classifications)
                    .distinctBy { it.labelEs.lowercase(Locale.ROOT) }
                    .take(3)
                    .joinToString(", ") { it.labelEs }
                val sceneText = if (labels.isNotBlank()) "$labels · ${res.telemetrySummary}" else res.telemetrySummary
                append("\n• [$tsLabel] $sceneText")
            }
            if (fallbackReason != null) {
                append("\n($fallbackReason)")
            }
        }
    }
}
