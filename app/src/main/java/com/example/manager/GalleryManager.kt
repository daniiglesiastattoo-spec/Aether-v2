package com.example.manager

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import android.util.Size
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

enum class GalleryMediaType {
    IMAGE,
    VIDEO
}

enum class GallerySortField(val label: String) {
    FOLDER("Carpetas"),
    DATE("Fecha"),
    SIZE("Tamaño"),
    NAME("Nombre")
}

enum class GallerySortOrder(val label: String) {
    DESC("Descendente"),
    ASC("Ascendente")
}

data class GalleryItem(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val folderName: String,
    val relativePath: String,
    val sizeBytes: Long,
    val dateModifiedSec: Long,
    val mimeType: String,
    val mediaType: GalleryMediaType,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0L,
    val aiDescription: String? = null,
    val isPickedFallback: Boolean = false
)

data class GalleryFolderSummary(
    val folderName: String,
    val itemCount: Int,
    val totalSizeBytes: Long
)

sealed class GalleryDeleteResult {
    data class Deleted(val deletedCount: Int, val failedCount: Int = 0) : GalleryDeleteResult()
    data class NeedsConfirmation(val intentSender: IntentSender, val targetUris: List<Uri>) : GalleryDeleteResult()
    data class Error(val message: String) : GalleryDeleteResult()
}

object GalleryManager {

    private const val TAG = "AETHER_GalleryManager"

    fun requiredPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    fun hasGalleryPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val hasFullImages = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
            val hasFullVideos = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
            val hasUserSelected = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
            hasFullImages || hasFullVideos || hasUserSelected
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasImages = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
            val hasVideos = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
            hasImages || hasVideos
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    suspend fun scanGallery(
        context: Context,
        cachedDescriptions: Map<String, String> = emptyMap()
    ): List<GalleryItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<GalleryItem>()
        if (!hasGalleryPermission(context)) {
            return@withContext items
        }

        try {
            items.addAll(queryImages(context, cachedDescriptions))
        } catch (e: Exception) {
            Log.e(TAG, "Error querying MediaStore images: ${e.message}", e)
        }

        try {
            items.addAll(queryVideos(context, cachedDescriptions))
        } catch (e: Exception) {
            Log.e(TAG, "Error querying MediaStore videos: ${e.message}", e)
        }

        items
    }

    private fun queryImages(
        context: Context,
        cachedDescriptions: Map<String, String>
    ): List<GalleryItem> {
        val list = mutableListOf<GalleryItem>()
        val projection = mutableListOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.MIME_TYPE,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection.add(MediaStore.Images.Media.RELATIVE_PATH)
        }

        val sortOrder = "${MediaStore.Images.Media.DATE_MODIFIED} DESC"
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection.toTypedArray(),
            null,
            null,
            sortOrder
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameCol = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
            val bucketCol = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            val sizeCol = cursor.getColumnIndex(MediaStore.Images.Media.SIZE)
            val dateCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_MODIFIED)
            val mimeCol = cursor.getColumnIndex(MediaStore.Images.Media.MIME_TYPE)
            val widthCol = cursor.getColumnIndex(MediaStore.Images.Media.WIDTH)
            val heightCol = cursor.getColumnIndex(MediaStore.Images.Media.HEIGHT)
            val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
            } else -1

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "imagen_$id.jpg" else "imagen_$id.jpg"
                val relPath = if (relPathCol >= 0) cursor.getString(relPathCol) ?: "" else ""
                val rawBucket = if (bucketCol >= 0) cursor.getString(bucketCol) else null
                val folder = rawBucket?.takeIf { it.isNotBlank() }
                    ?: relPath.trimEnd('/').substringAfterLast('/').takeIf { it.isNotBlank() }
                    ?: "Raíz"
                val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                val dateMod = if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "image/*" else "image/*"
                val width = if (widthCol >= 0) cursor.getInt(widthCol) else 0
                val height = if (heightCol >= 0) cursor.getInt(heightCol) else 0

                list.add(
                    GalleryItem(
                        id = id,
                        uri = uri,
                        displayName = name,
                        folderName = folder,
                        relativePath = relPath,
                        sizeBytes = size,
                        dateModifiedSec = dateMod,
                        mimeType = mime,
                        mediaType = GalleryMediaType.IMAGE,
                        width = width,
                        height = height,
                        aiDescription = cachedDescriptions[uri.toString()]
                    )
                )
            }
        }
        return list
    }

    private fun queryVideos(
        context: Context,
        cachedDescriptions: Map<String, String>
    ): List<GalleryItem> {
        val list = mutableListOf<GalleryItem>()
        val projection = mutableListOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_MODIFIED,
            MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.DURATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection.add(MediaStore.Video.Media.RELATIVE_PATH)
        }

        val sortOrder = "${MediaStore.Video.Media.DATE_MODIFIED} DESC"
        context.contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection.toTypedArray(),
            null,
            null,
            sortOrder
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameCol = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
            val bucketCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
            val dateCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_MODIFIED)
            val mimeCol = cursor.getColumnIndex(MediaStore.Video.Media.MIME_TYPE)
            val widthCol = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH)
            val heightCol = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT)
            val durationCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
            val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
            } else -1

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "video_$id.mp4" else "video_$id.mp4"
                val relPath = if (relPathCol >= 0) cursor.getString(relPathCol) ?: "" else ""
                val rawBucket = if (bucketCol >= 0) cursor.getString(bucketCol) else null
                val folder = rawBucket?.takeIf { it.isNotBlank() }
                    ?: relPath.trimEnd('/').substringAfterLast('/').takeIf { it.isNotBlank() }
                    ?: "Videos"
                val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                val dateMod = if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "video/*" else "video/*"
                val width = if (widthCol >= 0) cursor.getInt(widthCol) else 0
                val height = if (heightCol >= 0) cursor.getInt(heightCol) else 0
                val duration = if (durationCol >= 0) cursor.getLong(durationCol) else 0L

                list.add(
                    GalleryItem(
                        id = id,
                        uri = uri,
                        displayName = name,
                        folderName = folder,
                        relativePath = relPath,
                        sizeBytes = size,
                        dateModifiedSec = dateMod,
                        mimeType = mime,
                        mediaType = GalleryMediaType.VIDEO,
                        width = width,
                        height = height,
                        durationMs = duration,
                        aiDescription = cachedDescriptions[uri.toString()]
                    )
                )
            }
        }
        return list
    }

    suspend fun loadItemsFromPickedUris(
        context: Context,
        uris: List<Uri>,
        cachedDescriptions: Map<String, String> = emptyMap()
    ): List<GalleryItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<GalleryItem>()
        val nowSec = System.currentTimeMillis() / 1000L

        uris.forEachIndexed { idx, uri ->
            try {
                val mime = context.contentResolver.getType(uri) ?: "image/*"
                val isVideo = mime.startsWith("video/")
                var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "archivo_${idx + 1}"
                var size = 0L

                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) {
                            cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                        }
                        if (sizeIdx >= 0) {
                            size = cursor.getLong(sizeIdx)
                        }
                    }
                }

                items.add(
                    GalleryItem(
                        id = (uri.toString().hashCode().toLong() and 0x7FFFFFFFL) + idx,
                        uri = uri,
                        displayName = displayName,
                        folderName = "Seleccionados",
                        relativePath = "PhotoPicker/",
                        sizeBytes = size,
                        dateModifiedSec = nowSec,
                        mimeType = mime,
                        mediaType = if (isVideo) GalleryMediaType.VIDEO else GalleryMediaType.IMAGE,
                        aiDescription = cachedDescriptions[uri.toString()],
                        isPickedFallback = true
                    )
                )
            } catch (e: Exception) {
                Log.w(TAG, "Failed to inspect picked URI $uri: ${e.message}")
            }
        }
        items
    }

    fun sortAndFilter(
        items: List<GalleryItem>,
        folderFilter: String?,
        sortField: GallerySortField,
        sortOrder: GallerySortOrder
    ): List<GalleryItem> {
        val filtered = if (folderFilter.isNullOrBlank() || folderFilter.equals("Todas", ignoreCase = true)) {
            items
        } else {
            items.filter { it.folderName.equals(folderFilter, ignoreCase = true) }
        }

        val comparator = when (sortField) {
            GallerySortField.FOLDER -> {
                if (sortOrder == GallerySortOrder.ASC) {
                    compareBy<GalleryItem> { it.folderName.lowercase(Locale.getDefault()) }
                        .thenByDescending { it.dateModifiedSec }
                } else {
                    compareByDescending<GalleryItem> { it.folderName.lowercase(Locale.getDefault()) }
                        .thenByDescending { it.dateModifiedSec }
                }
            }
            GallerySortField.DATE -> {
                if (sortOrder == GallerySortOrder.DESC) {
                    compareByDescending<GalleryItem> { it.dateModifiedSec }
                        .thenBy { it.displayName.lowercase(Locale.getDefault()) }
                } else {
                    compareBy<GalleryItem> { it.dateModifiedSec }
                        .thenBy { it.displayName.lowercase(Locale.getDefault()) }
                }
            }
            GallerySortField.SIZE -> {
                if (sortOrder == GallerySortOrder.DESC) {
                    compareByDescending<GalleryItem> { it.sizeBytes }
                        .thenByDescending { it.dateModifiedSec }
                } else {
                    compareBy<GalleryItem> { it.sizeBytes }
                        .thenByDescending { it.dateModifiedSec }
                }
            }
            GallerySortField.NAME -> {
                if (sortOrder == GallerySortOrder.ASC) {
                    compareBy<GalleryItem> { it.displayName.lowercase(Locale.getDefault()) }
                } else {
                    compareByDescending<GalleryItem> { it.displayName.lowercase(Locale.getDefault()) }
                }
            }
        }

        return filtered.sortedWith(comparator)
    }

    fun getFolderSummaries(items: List<GalleryItem>): List<GalleryFolderSummary> {
        return items.groupBy { it.folderName }
            .map { (folder, group) ->
                GalleryFolderSummary(
                    folderName = folder,
                    itemCount = group.size,
                    totalSizeBytes = group.sumOf { it.sizeBytes }
                )
            }
            .sortedWith(compareByDescending<GalleryFolderSummary> { it.itemCount }.thenBy { it.folderName.lowercase() })
    }

    suspend fun loadThumbnailBitmap(context: Context, item: GalleryItem): Bitmap? = withContext(Dispatchers.IO) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !item.isPickedFallback) {
                return@withContext context.contentResolver.loadThumbnail(item.uri, Size(256, 256), null)
            }
            loadPreviewBitmap(context, item, maxDim = 256)
        } catch (e: Exception) {
            loadPreviewBitmap(context, item, maxDim = 256)
        }
    }

    suspend fun loadPreviewBitmap(context: Context, item: GalleryItem, maxDim: Int = 1024): Bitmap? = withContext(Dispatchers.IO) {
        try {
            if (item.mediaType == GalleryMediaType.VIDEO) {
                val retriever = MediaMetadataRetriever()
                try {
                    context.contentResolver.openFileDescriptor(item.uri, "r")?.use { fd ->
                        retriever.setDataSource(fd.fileDescriptor)
                        val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        return@withContext frame?.let { scaleDownBitmap(it, maxDim) }
                    }
                } finally {
                    retriever.release()
                }
                return@withContext null
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, item.uri)
                val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val w = info.size.width
                    val h = info.size.height
                    if (w > maxDim || h > maxDim) {
                        val ratio = maxDim.toFloat() / max(w, h).toFloat()
                        decoder.setTargetSize(
                            max(1, (w * ratio).roundToInt()),
                            max(1, (h * ratio).roundToInt())
                        )
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                decoded.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                val optsBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(item.uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, optsBounds)
                }
                var sampleSize = 1
                while (optsBounds.outWidth / sampleSize > maxDim || optsBounds.outHeight / sampleSize > maxDim) {
                    sampleSize *= 2
                }
                val optsDecode = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                context.contentResolver.openInputStream(item.uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, optsDecode)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error loading bitmap for ${item.displayName}: ${e.message}", e)
            null
        }
    }

    private fun scaleDownBitmap(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / max(w, h).toFloat()
        val newW = max(1, (w * ratio).roundToInt())
        val newH = max(1, (h * ratio).roundToInt())
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }

    /**
     * Analiza telemetría visual local (iluminación, paleta de colores dominante,
     * orientación y metadatos EXIF) para enriquecer la descripción incluso 100% offline.
     */
    suspend fun analyzeVisualTelemetry(
        context: Context,
        bitmap: Bitmap,
        item: GalleryItem
    ): String = withContext(Dispatchers.Default) {
        val w = bitmap.width
        val h = bitmap.height
        val orientation = when {
            w > h * 1.1 -> "panorámica/horizontal (${w}x${h})"
            h > w * 1.1 -> "vertical/retrato (${w}x${h})"
            else -> "cuadrada (${w}x${h})"
        }

        // Sample grid of pixels for luminance & color profile
        val stepX = max(1, w / 24)
        val stepY = max(1, h / 24)
        var totalR = 0L
        var totalG = 0L
        var totalB = 0L
        var sampleCount = 0L

        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val pixel = bitmap.getPixel(x, y)
                totalR += Color.red(pixel)
                totalG += Color.green(pixel)
                totalB += Color.blue(pixel)
                sampleCount++
                x += stepX
            }
            y += stepY
        }

        val avgR = if (sampleCount > 0) (totalR / sampleCount).toInt() else 128
        val avgG = if (sampleCount > 0) (totalG / sampleCount).toInt() else 128
        val avgB = if (sampleCount > 0) (totalB / sampleCount).toInt() else 128
        val luminance = (0.299 * avgR + 0.587 * avgG + 0.114 * avgB)

        val lighting = when {
            luminance > 185 -> "escena muy luminosa / exterior diurno"
            luminance > 105 -> "iluminación equilibrada"
            luminance > 55 -> "ambiente tenue o interior"
            else -> "escena oscura o nocturna"
        }

        val colorTone = when {
            avgR - avgB > 28 && avgR - avgG > 10 -> "tonos cálidos predominantes (rojizos/ámbar)"
            avgB - avgR > 25 -> "tonos fríos predominantes (azulados/cian)"
            avgG > avgR + 15 && avgG > avgB + 15 -> "predominio de verdes/entorno natural"
            kotlin.math.abs(avgR - avgG) < 15 && kotlin.math.abs(avgG - avgB) < 15 -> "paleta neutra / monocromática o balanceada"
            else -> "cromatismo variado y equilibrado"
        }

        var cameraInfo = ""
        if (item.mediaType == GalleryMediaType.IMAGE) {
            try {
                context.contentResolver.openInputStream(item.uri)?.use { stream ->
                    val exif = ExifInterface(stream)
                    val model = exif.getAttribute(ExifInterface.TAG_MODEL)
                    val make = exif.getAttribute(ExifInterface.TAG_MAKE)
                    if (!model.isNullOrBlank()) {
                        cameraInfo = listOfNotNull(make?.trim(), model.trim()).distinct().joinToString(" ")
                    }
                }
            } catch (_: Exception) {
            }
        }

        buildString {
            append("Formato $orientation, $lighting con $colorTone.")
            if (cameraInfo.isNotBlank()) {
                append(" Capturada con $cameraInfo.")
            }
            if (item.mediaType == GalleryMediaType.VIDEO && item.durationMs > 0) {
                append(" Duración de vídeo: ${formatDuration(item.durationMs)}.")
            }
        }
    }

    suspend fun deleteGalleryItems(
        context: Context,
        items: List<GalleryItem>
    ): GalleryDeleteResult = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext GalleryDeleteResult.Error("No hay archivos seleccionados para eliminar.")

        val mediaStoreUris = items.filter { !it.isPickedFallback }.map { it.uri }
        val nonMediaUris = items.filter { it.isPickedFallback }.map { it.uri }

        // Handle Document URIs if any
        var docDeleted = 0
        var docFailed = 0
        nonMediaUris.forEach { uri ->
            try {
                val ok = DocumentsContract.deleteDocument(context.contentResolver, uri)
                if (ok) docDeleted++ else docFailed++
            } catch (_: Exception) {
                docFailed++
            }
        }

        if (mediaStoreUris.isEmpty()) {
            return@withContext if (docDeleted > 0) {
                GalleryDeleteResult.Deleted(docDeleted, docFailed)
            } else {
                GalleryDeleteResult.Error("Los archivos seleccionados desde Photo Picker deben eliminarse desde la app de Galería del sistema (no otorgan permiso de borrado directo).")
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val pendingIntent = MediaStore.createDeleteRequest(context.contentResolver, mediaStoreUris)
                return@withContext GalleryDeleteResult.NeedsConfirmation(
                    intentSender = pendingIntent.intentSender,
                    targetUris = mediaStoreUris
                )
            } catch (e: Exception) {
                Log.e(TAG, "createDeleteRequest failed: ${e.message}", e)
                return@withContext GalleryDeleteResult.Error("No se pudo iniciar la solicitud de borrado del sistema: ${e.message}")
            }
        }

        // Android 10 (API 29) & below
        var deletedCount = docDeleted
        var failedCount = docFailed
        for (uri in mediaStoreUris) {
            try {
                val rows = context.contentResolver.delete(uri, null, null)
                if (rows > 0) deletedCount++ else failedCount++
            } catch (e: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && e is RecoverableSecurityException) {
                    return@withContext GalleryDeleteResult.NeedsConfirmation(
                        intentSender = e.userAction.actionIntent.intentSender,
                        targetUris = listOf(uri)
                    )
                }
                failedCount++
            } catch (e: Exception) {
                Log.e(TAG, "Delete error for $uri: ${e.message}", e)
                failedCount++
            }
        }

        GalleryDeleteResult.Deleted(deletedCount, failedCount)
    }

    fun formatSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatDate(epochSec: Long): String {
        if (epochSec <= 0L) return "Fecha desconocida"
        val sdf = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
        return sdf.format(Date(epochSec * 1000L))
    }

    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return "00:00"
        val totalSec = durationMs / 1000L
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        val hours = mins / 60L
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins % 60L, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }
}
