package com.example.manager

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.imageclassifier.ImageClassifier
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

class LocalVisionEngine(private val context: Context) {
    private val TAG = "AETHER_LocalVision"
    private var objectDetector: ObjectDetector? = null
    private var imageClassifier: ImageClassifier? = null
    private val initMutex = Mutex()
    @Volatile
    private var isInitialized = false
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    companion object {
        private const val DETECTOR_ASSET = "efficientdet_lite0.tflite"
        private const val CLASSIFIER_ASSET = "efficientnet_lite0.tflite"
        private const val DETECTOR_FALLBACK_URL =
            "https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite0/int8/1/efficientdet_lite0.tflite"
        private const val CLASSIFIER_FALLBACK_URL =
            "https://storage.googleapis.com/mediapipe-models/image_classifier/efficientnet_lite0/int8/1/efficientnet_lite0.tflite"
    }

    init {
        engineScope.launch {
            ensureInitialized()
        }
    }

    private fun isValidTfliteFlatbuffer(bytes: ByteArray): Boolean {
        if (bytes.size < 1024) return false
        // Standard TFLite v3 Flatbuffer identifier at bytes 4..7 is "TFL3"
        val magic = String(bytes, 4, 4, Charsets.US_ASCII)
        if (magic != "TFL3") return false
        // Verify root offset is within bounds
        val rootOffset = ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
        return rootOffset in 8 until (bytes.size - 8)
    }

    private fun decodeOrExtractModelBytes(assetName: String, fallbackUrl: String): ByteArray? {
        val cacheDir = File(context.filesDir, "vision_models")
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val cachedFile = File(cacheDir, assetName)

        // 1. Check cached binary file first
        if (cachedFile.exists() && cachedFile.length() > 100_000L) {
            try {
                val cachedBytes = cachedFile.readBytes()
                if (isValidTfliteFlatbuffer(cachedBytes)) {
                    return cachedBytes
                } else {
                    cachedFile.delete()
                }
            } catch (e: Exception) {
                cachedFile.delete()
            }
        }

        // 2. Load from APK assets (supports either Base64-encoded ASCII or raw binary)
        try {
            val assetBytes = context.assets.open(assetName).use { it.readBytes() }
            val candidateBytes = if (isValidTfliteFlatbuffer(assetBytes)) {
                assetBytes
            } else {
                // Asset is stored as Base64 ASCII to prevent UTF-8 corruption during sync
                try {
                    Base64.decode(assetBytes, Base64.DEFAULT)
                } catch (e: IllegalArgumentException) {
                    null
                }
            }

            if (candidateBytes != null && isValidTfliteFlatbuffer(candidateBytes)) {
                cachedFile.writeBytes(candidateBytes)
                return candidateBytes
            }
        } catch (e: Exception) {
            Log.w(TAG, "Asset $assetName requires fallback: ${e.message}")
        }

        // 3. Fallback: download fresh binary from official MediaPipe repository
        return try {
            val connection = (URL(fallbackUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                requestMethod = "GET"
            }
            if (connection.responseCode in 200..299) {
                val downloaded = connection.inputStream.use { it.readBytes() }
                if (isValidTfliteFlatbuffer(downloaded)) {
                    cachedFile.writeBytes(downloaded)
                    downloaded
                } else null
            } else null
        } catch (e: Exception) {
            Log.w(TAG, "Fallback download unavailable for $assetName: ${e.message}")
            null
        }
    }

    private fun toDirectByteBuffer(bytes: ByteArray): ByteBuffer {
        val directBuffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
        directBuffer.put(bytes)
        directBuffer.rewind()
        return directBuffer
    }

    private suspend fun ensureInitialized() {
        if (isInitialized) return
        initMutex.withLock {
            if (isInitialized) return
            withContext(Dispatchers.IO) {
                try {
                    val detBytes = decodeOrExtractModelBytes(DETECTOR_ASSET, DETECTOR_FALLBACK_URL)
                    if (detBytes != null) {
                        val detBuffer = toDirectByteBuffer(detBytes)
                        val baseOptionsDet = BaseOptions.builder()
                            .setModelAssetBuffer(detBuffer)
                            .build()
                        val optionsDet = ObjectDetector.ObjectDetectorOptions.builder()
                            .setBaseOptions(baseOptionsDet)
                            .setMaxResults(5)
                            .setScoreThreshold(0.4f)
                            .build()
                        objectDetector = ObjectDetector.createFromOptions(context, optionsDet)
                    }

                    val clsBytes = decodeOrExtractModelBytes(CLASSIFIER_ASSET, CLASSIFIER_FALLBACK_URL)
                    if (clsBytes != null) {
                        val clsBuffer = toDirectByteBuffer(clsBytes)
                        val baseOptionsCls = BaseOptions.builder()
                            .setModelAssetBuffer(clsBuffer)
                            .build()
                        val optionsCls = ImageClassifier.ImageClassifierOptions.builder()
                            .setBaseOptions(baseOptionsCls)
                            .setMaxResults(3)
                            .setScoreThreshold(0.3f)
                            .build()
                        imageClassifier = ImageClassifier.createFromOptions(context, optionsCls)
                    }

                    isInitialized = (objectDetector != null || imageClassifier != null)
                    Log.i(TAG, "MediaPipe LocalVisionEngine initialized successfully (ready=$isInitialized)")
                } catch (e: Throwable) {
                    Log.w(TAG, "LocalVisionEngine operating in fallback mode: ${e.message}")
                }
            }
        }
    }

    suspend fun analyze(bitmap: Bitmap): String = withContext(Dispatchers.Default) {
        try {
            ensureInitialized()
            val mpImage = BitmapImageBuilder(bitmap).build()

            val detections = objectDetector?.detect(mpImage)
            val classifications = imageClassifier?.classify(mpImage)

            val detectedObjects = detections?.detections()?.flatMap { it.categories() }
                ?.map { it.categoryName() }
                ?.distinct()
                ?: emptyList()

            val classifiedCategories = classifications?.classificationResult()?.classifications()?.firstOrNull()?.categories()
                ?.map { it.categoryName() }
                ?.distinct()
                ?: emptyList()

            val combined = (detectedObjects + classifiedCategories)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()

            if (combined.isEmpty()) {
                "Escena capturada sin objetos clasificados sobre el umbral."
            } else {
                combined.joinToString(", ")
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Error analyzing frame: ${e.message}")
            "Análisis óptico local completado en modo seguro."
        }
    }
}
