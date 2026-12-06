package com.example.manager

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class OpticalDetectionTag(
    val labelEs: String,
    val rawLabel: String,
    val score: Float
)

data class OpticalEngineStatus(
    val detectorReady: Boolean,
    val classifierReady: Boolean,
    val lastError: String? = null
) {
    val anyModelReady: Boolean get() = detectorReady || classifierReady
}

data class OpticalAnalysisResult(
    val objects: List<OpticalDetectionTag>,
    val classifications: List<OpticalDetectionTag>,
    val telemetrySummary: String,
    val compactTags: String,
    val naturalDescription: String,
    val engineStatus: OpticalEngineStatus
)

class LocalVisionEngine(private val context: Context) {
    private val TAG = "AETHER_LocalVision"

    @Volatile
    private var objectDetector: ObjectDetector? = null

    @Volatile
    private var imageClassifier: ImageClassifier? = null

    @Volatile
    private var lastInitError: String? = null

    private val initMutex = Mutex()
    private val inferenceMutex = Mutex()
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    companion object {
        private const val DETECTOR_ASSET = "efficientdet_lite0.tflite"
        private const val CLASSIFIER_ASSET = "efficientnet_lite0.tflite"
        private const val DETECTOR_FALLBACK_URL =
            "https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite0/int8/1/efficientdet_lite0.tflite"
        private const val CLASSIFIER_FALLBACK_URL =
            "https://storage.googleapis.com/mediapipe-models/image_classifier/efficientnet_lite0/int8/1/efficientnet_lite0.tflite"

        private val LABEL_ES_MAP = mapOf(
            "person" to "persona",
            "man" to "hombre",
            "woman" to "mujer",
            "face" to "rostro",
            "hand" to "mano",
            "laptop" to "portátil",
            "notebook" to "portátil / cuaderno",
            "computer" to "ordenador",
            "desktop computer" to "ordenador de sobremesa",
            "monitor" to "monitor",
            "screen" to "pantalla",
            "television" to "televisor",
            "tv" to "televisor",
            "keyboard" to "teclado",
            "computer keyboard" to "teclado",
            "mouse" to "ratón",
            "cell phone" to "teléfono móvil",
            "cellular telephone" to "teléfono móvil",
            "mobile phone" to "teléfono móvil",
            "smartphone" to "smartphone",
            "cup" to "taza / vaso",
            "coffee mug" to "taza de café",
            "mug" to "taza",
            "bottle" to "botella",
            "water bottle" to "botella de agua",
            "wine glass" to "copa",
            "glass" to "vaso / cristal",
            "chair" to "silla",
            "couch" to "sofá",
            "sofa" to "sofá",
            "bed" to "cama",
            "dining table" to "mesa",
            "table" to "mesa",
            "desk" to "escritorio",
            "book" to "libro",
            "paper" to "papel / documento",
            "pen" to "bolígrafo",
            "pencil" to "lápiz",
            "backpack" to "mochila",
            "handbag" to "bolso",
            "glasses" to "gafas",
            "sunglasses" to "gafas de sol",
            "clock" to "reloj",
            "watch" to "reloj de pulsera",
            "lamp" to "lámpara",
            "table lamp" to "lámpara de mesa",
            "window" to "ventana",
            "door" to "puerta",
            "potted plant" to "planta en maceta",
            "plant" to "planta",
            "flower" to "flor",
            "tree" to "árbol",
            "dog" to "perro",
            "cat" to "gato",
            "bird" to "pájaro",
            "car" to "coche",
            "automobile" to "automóvil",
            "bicycle" to "bicicleta",
            "motorcycle" to "motocicleta",
            "bus" to "autobús",
            "train" to "tren",
            "bowl" to "bol / cuenco",
            "plate" to "plato",
            "spoon" to "cuchara",
            "fork" to "tenedor",
            "knife" to "cuchillo",
            "pizza" to "pizza",
            "sandwich" to "sándwich",
            "apple" to "manzana",
            "banana" to "plátano",
            "orange" to "naranja",
            "bread" to "pan",
            "cake" to "tarta",
            "shoe" to "zapato",
            "sneaker" to "zapatilla",
            "shirt" to "camisa / camiseta",
            "remote" to "mando a distancia",
            "remote control" to "mando a distancia",
            "scissors" to "tijeras",
            "headphones" to "auriculares",
            "microphone" to "micrófono",
            "camera" to "cámara",
            "mirror" to "espejo",
            "refrigerator" to "frigorífico",
            "microwave" to "microondas",
            "oven" to "horno",
            "sink" to "fregadero / lavabo",
            "toilet" to "inodoro",
            "toothbrush" to "cepillo de dientes",
            "umbrella" to "paraguas",
            "suitcase" to "maleta",
            "guitar" to "guitarra",
            "piano" to "piano",
            "sky" to "cielo",
            "outdoor" to "exterior",
            "indoor" to "interior",
            "room" to "habitación",
            "street" to "calle",
            "building" to "edificio",
            "wall" to "pared"
        )

        fun translateLabelToSpanish(rawLabel: String): String {
            val clean = rawLabel.trim()
            if (clean.isEmpty()) return clean
            val key = clean.lowercase(Locale.ROOT).replace('_', ' ')
            return LABEL_ES_MAP[key] ?: clean.replace('_', ' ')
        }

        /**
         * Prepara un Bitmap seguro en software ARGB_8888 y dentro del tamaño máximo indicado.
         * Devuelve (bitmapListo, debeReciclarse). Nunca recicla el bitmap original del llamante.
         */
        fun prepareSoftwareBitmap(source: Bitmap, maxDim: Int): Pair<Bitmap, Boolean> {
            val w = source.width.coerceAtLeast(1)
            val h = source.height.coerceAtLeast(1)
            val needsScale = w > maxDim || h > maxDim
            val needsFormat = source.config != Bitmap.Config.ARGB_8888

            if (!needsScale && !needsFormat) {
                return source to false
            }

            val ratio = if (needsScale) maxDim.toFloat() / max(w, h).toFloat() else 1f
            val targetW = max(1, (w * ratio).roundToInt())
            val targetH = max(1, (h * ratio).roundToInt())

            val argbSource: Bitmap
            val createdIntermediate: Boolean
            if (needsFormat) {
                argbSource = source.copy(Bitmap.Config.ARGB_8888, false)
                    ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                createdIntermediate = true
            } else {
                argbSource = source
                createdIntermediate = false
            }

            if (!needsScale) {
                return argbSource to createdIntermediate
            }

            val scaled = Bitmap.createScaledBitmap(argbSource, targetW, targetH, true)
            if (createdIntermediate && scaled !== argbSource) {
                argbSource.recycle()
            }
            return scaled to true
        }

        /**
         * Calcula telemetría óptica determinista (iluminación, cromatismo, contraste, nitidez y encuadre).
         * Funciona 100% offline sobre cualquier Bitmap.
         */
        fun computeOpticalTelemetry(bitmap: Bitmap): String {
            val w = bitmap.width.coerceAtLeast(1)
            val h = bitmap.height.coerceAtLeast(1)
            val orientation = when {
                w > h * 1.12 -> "formato horizontal (${w}x${h})"
                h > w * 1.12 -> "formato vertical (${w}x${h})"
                else -> "formato cuadrado (${w}x${h})"
            }

            val stepX = max(1, w / 28)
            val stepY = max(1, h / 28)
            var totalR = 0L
            var totalG = 0L
            var totalB = 0L
            var sumLum = 0.0
            var sumLumSq = 0.0
            var edgeAccum = 0.0
            var edgeSamples = 0L
            var sampleCount = 0L
            var prevLum = -1.0

            var y = 0
            while (y < h) {
                prevLum = -1.0
                var x = 0
                while (x < w) {
                    val pixel = bitmap.getPixel(x, y)
                    val r = Color.red(pixel)
                    val g = Color.green(pixel)
                    val b = Color.blue(pixel)
                    val lum = 0.299 * r + 0.587 * g + 0.114 * b

                    totalR += r
                    totalG += g
                    totalB += b
                    sumLum += lum
                    sumLumSq += lum * lum
                    sampleCount++

                    if (prevLum >= 0.0) {
                        edgeAccum += abs(lum - prevLum)
                        edgeSamples++
                    }
                    prevLum = lum
                    x += stepX
                }
                y += stepY
            }

            val count = sampleCount.coerceAtLeast(1L)
            val avgR = (totalR / count).toInt()
            val avgG = (totalG / count).toInt()
            val avgB = (totalB / count).toInt()
            val meanLum = sumLum / count
            val variance = ((sumLumSq / count) - (meanLum * meanLum)).coerceAtLeast(0.0)
            val stdDev = sqrt(variance)
            val avgEdge = if (edgeSamples > 0) edgeAccum / edgeSamples else 0.0

            return formatOpticalTelemetry(
                width = w,
                height = h,
                avgR = avgR,
                avgG = avgG,
                avgB = avgB,
                meanLum = meanLum,
                stdDev = stdDev,
                avgEdge = avgEdge
            )
        }

        fun formatOpticalTelemetry(
            width: Int,
            height: Int,
            avgR: Int,
            avgG: Int,
            avgB: Int,
            meanLum: Double,
            stdDev: Double,
            avgEdge: Double
        ): String {
            val orientation = when {
                width > height * 1.12 -> "formato horizontal (${width}x${height})"
                height > width * 1.12 -> "formato vertical (${width}x${height})"
                else -> "formato cuadrado (${width}x${height})"
            }

            val lighting = when {
                meanLum > 188 -> "escena muy luminosa"
                meanLum > 110 -> "iluminación equilibrada"
                meanLum > 55 -> "ambiente tenue o interior"
                else -> "escena oscura o con poca luz"
            }

            val contrast = when {
                stdDev > 62 -> "contraste alto"
                stdDev > 30 -> "contraste moderado"
                else -> "contraste suave / uniforme"
            }

            val sharpness = when {
                avgEdge > 22 -> "alto nivel de detalle y bordes definidos"
                avgEdge > 10 -> "detalle medio"
                else -> "superficie uniforme o enfoque suave"
            }

            val colorTone = when {
                avgR - avgB > 28 && avgR - avgG > 10 -> "tonos cálidos predominantes (rojizos/ámbar)"
                avgB - avgR > 25 -> "tonos fríos predominantes (azulados/cian)"
                avgG > avgR + 15 && avgG > avgB + 15 -> "predominio de tonos verdes"
                abs(avgR - avgG) < 15 && abs(avgG - avgB) < 15 -> "paleta neutra / balanceada"
                else -> "cromatismo variado"
            }

            return "$orientation, $lighting ($contrast), $colorTone y $sharpness."
        }
    }

    init {
        engineScope.launch {
            ensureInitialized()
        }
    }

    fun getEngineStatus(): OpticalEngineStatus {
        return OpticalEngineStatus(
            detectorReady = objectDetector != null,
            classifierReady = imageClassifier != null,
            lastError = lastInitError
        )
    }

    private fun isNetworkAvailable(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    private fun isValidTfliteFlatbuffer(bytes: ByteArray): Boolean {
        if (bytes.size < 1024) return false
        val magic = String(bytes, 4, 4, Charsets.US_ASCII)
        if (magic != "TFL3") return false
        val rootOffset = ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
        return rootOffset in 8 until (bytes.size - 8)
    }

    private fun decodeOrExtractModelBytes(assetName: String, fallbackUrl: String): ByteArray? {
        val cacheDir = File(context.filesDir, "vision_models")
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val cachedFile = File(cacheDir, assetName)

        // 1. Archivo binario en caché interna
        if (cachedFile.exists() && cachedFile.length() > 100_000L) {
            try {
                val cachedBytes = cachedFile.readBytes()
                if (isValidTfliteFlatbuffer(cachedBytes)) {
                    return cachedBytes
                } else {
                    cachedFile.delete()
                }
            } catch (_: Exception) {
                cachedFile.delete()
            }
        }

        // 2. Cargar desde assets del APK (binario o Base64 ASCII)
        try {
            val assetBytes = context.assets.open(assetName).use { it.readBytes() }
            val candidateBytes = if (isValidTfliteFlatbuffer(assetBytes)) {
                assetBytes
            } else {
                try {
                    Base64.decode(assetBytes, Base64.DEFAULT)
                } catch (_: IllegalArgumentException) {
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

        // 3. Descarga de respaldo solo si hay red activa
        if (!isNetworkAvailable()) {
            return null
        }

        return try {
            val connection = (URL(fallbackUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 8_000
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
        if (objectDetector != null && imageClassifier != null) return
        initMutex.withLock {
            if (objectDetector != null && imageClassifier != null) return
            withContext(Dispatchers.IO) {
                try {
                    if (objectDetector == null) {
                        val detBytes = decodeOrExtractModelBytes(DETECTOR_ASSET, DETECTOR_FALLBACK_URL)
                        if (detBytes != null) {
                            val detBuffer = toDirectByteBuffer(detBytes)
                            val baseOptionsDet = BaseOptions.builder()
                                .setModelAssetBuffer(detBuffer)
                                .build()
                            val optionsDet = ObjectDetector.ObjectDetectorOptions.builder()
                                .setBaseOptions(baseOptionsDet)
                                .setMaxResults(6)
                                .setScoreThreshold(0.25f)
                                .build()
                            objectDetector = ObjectDetector.createFromOptions(context, optionsDet)
                        }
                    }

                    if (imageClassifier == null) {
                        val clsBytes = decodeOrExtractModelBytes(CLASSIFIER_ASSET, CLASSIFIER_FALLBACK_URL)
                        if (clsBytes != null) {
                            val clsBuffer = toDirectByteBuffer(clsBytes)
                            val baseOptionsCls = BaseOptions.builder()
                                .setModelAssetBuffer(clsBuffer)
                                .build()
                            val optionsCls = ImageClassifier.ImageClassifierOptions.builder()
                                .setBaseOptions(baseOptionsCls)
                                .setMaxResults(5)
                                .setScoreThreshold(0.20f)
                                .build()
                            imageClassifier = ImageClassifier.createFromOptions(context, optionsCls)
                        }
                    }

                    lastInitError = if (objectDetector == null && imageClassifier == null) {
                        "Modelos TFLite locales no inicializados en este entorno."
                    } else {
                        null
                    }
                    Log.i(
                        TAG,
                        "LocalVisionEngine init (detector=${objectDetector != null}, classifier=${imageClassifier != null})"
                    )
                } catch (e: Throwable) {
                    lastInitError = e.message ?: "Error iniciando motor óptico local"
                    Log.w(TAG, "LocalVisionEngine fallback mode: $lastInitError")
                }
            }
        }
    }

    suspend fun analyzeDetailed(bitmap: Bitmap): OpticalAnalysisResult = withContext(Dispatchers.Default) {
        val (prepared, shouldRecycle) = prepareSoftwareBitmap(bitmap, maxDim = 640)
        try {
            ensureInitialized()
            val telemetry = computeOpticalTelemetry(prepared)

            val detectedTags = mutableListOf<OpticalDetectionTag>()
            val classifiedTags = mutableListOf<OpticalDetectionTag>()

            try {
                inferenceMutex.withLock {
                    val mpImage = BitmapImageBuilder(prepared).build()
                    objectDetector?.detect(mpImage)?.detections()?.forEach { detection ->
                        detection.categories().firstOrNull()?.let { cat ->
                            val raw = cat.categoryName().trim()
                            if (raw.isNotEmpty()) {
                                detectedTags.add(
                                    OpticalDetectionTag(
                                        labelEs = translateLabelToSpanish(raw),
                                        rawLabel = raw,
                                        score = cat.score()
                                    )
                                )
                            }
                        }
                    }

                    imageClassifier?.classify(mpImage)?.classificationResult()
                        ?.classifications()?.firstOrNull()?.categories()?.forEach { cat ->
                            val raw = cat.categoryName().trim()
                            if (raw.isNotEmpty()) {
                                classifiedTags.add(
                                    OpticalDetectionTag(
                                        labelEs = translateLabelToSpanish(raw),
                                        rawLabel = raw,
                                        score = cat.score()
                                    )
                                )
                            }
                        }
                }
            } catch (e: Throwable) {
                lastInitError = e.message
                Log.w(TAG, "MediaPipe inference fallback to telemetry: ${e.message}")
            }

            val dedupObjects = detectedTags
                .sortedByDescending { it.score }
                .distinctBy { it.labelEs.lowercase(Locale.ROOT) }
                .take(5)

            val objectKeys = dedupObjects.map { it.labelEs.lowercase(Locale.ROOT) }.toSet()
            val dedupClasses = classifiedTags
                .sortedByDescending { it.score }
                .distinctBy { it.labelEs.lowercase(Locale.ROOT) }
                .filterNot { it.labelEs.lowercase(Locale.ROOT) in objectKeys }
                .take(4)

            val compactTags = buildString {
                val allLabels = (dedupObjects + dedupClasses).map { tag ->
                    val pct = (tag.score * 100f).roundToInt().coerceIn(1, 100)
                    "${tag.labelEs} ($pct%)"
                }
                if (allLabels.isNotEmpty()) {
                    append(allLabels.joinToString(", "))
                } else {
                    append("sin objetos de alta confianza sobre umbral")
                }
                append(" | Óptica: ").append(telemetry)
            }

            val naturalDescription = buildString {
                if (dedupObjects.isNotEmpty()) {
                    val objDesc = dedupObjects.joinToString(", ") {
                        "${it.labelEs} (${(it.score * 100f).roundToInt()}%)"
                    }
                    append("Elementos principales detectados: $objDesc. ")
                }
                if (dedupClasses.isNotEmpty()) {
                    val clsDesc = dedupClasses.joinToString(", ") {
                        "${it.labelEs} (${(it.score * 100f).roundToInt()}%)"
                    }
                    append("Categorías visuales asociadas: $clsDesc. ")
                }
                if (dedupObjects.isEmpty() && dedupClasses.isEmpty()) {
                    append("No se distinguen objetos concretos con confianza suficiente en el encuadre local. ")
                }
                append("Telemetría óptica: $telemetry")
            }.trim()

            OpticalAnalysisResult(
                objects = dedupObjects,
                classifications = dedupClasses,
                telemetrySummary = telemetry,
                compactTags = compactTags,
                naturalDescription = naturalDescription,
                engineStatus = getEngineStatus()
            )
        } finally {
            if (shouldRecycle && !prepared.isRecycled) {
                prepared.recycle()
            }
        }
    }

    suspend fun analyze(bitmap: Bitmap): String {
        return analyzeDetailed(bitmap).compactTags
    }
}
