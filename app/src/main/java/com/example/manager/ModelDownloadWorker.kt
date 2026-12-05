package com.example.manager

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

object ModelDownloadState {
    const val MODEL_FILENAME = "Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048.task"
    const val PRIMARY_DOWNLOAD_URL = "https://huggingface.co/ved9104/Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048/resolve/main/Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048.task"
    const val OFFICIAL_HF_URL = "https://huggingface.co/litert-community/Gemma3-1B-IT"

    val progress = MutableStateFlow(0f)
    val status = MutableStateFlow("IDLE") // IDLE, DOWNLOADING, VERIFYING, SUCCESS, FAILED
    val downloadedBytes = MutableStateFlow(0L)
    val totalBytes = MutableStateFlow(554_661_246L)
    val errorMessage = MutableStateFlow<String?>(null)
}

class ModelDownloadWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    private val TAG = "AETHER_ModelDownload"

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val modelsDir = File(applicationContext.filesDir, "models")
        if (!modelsDir.exists()) modelsDir.mkdirs()

        val finalModelFile = File(modelsDir, ModelDownloadState.MODEL_FILENAME)
        val tempModelFile = File(modelsDir, "${ModelDownloadState.MODEL_FILENAME}.download")

        if (finalModelFile.exists() && finalModelFile.length() > 500_000_000L) {
            ModelDownloadState.status.value = "SUCCESS"
            ModelDownloadState.progress.value = 100f
            ModelDownloadState.downloadedBytes.value = finalModelFile.length()
            ModelDownloadState.totalBytes.value = finalModelFile.length()
            LocalLlmEngine.checkModelState(applicationContext)
            return@withContext Result.success()
        }

        ModelDownloadState.status.value = "DOWNLOADING"
        ModelDownloadState.errorMessage.value = null

        val client = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        var currentDownloaded = if (tempModelFile.exists()) tempModelFile.length() else 0L

        val urlsToTry = listOf(
            ModelDownloadState.PRIMARY_DOWNLOAD_URL,
            "https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/main/Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048.task"
        )

        var downloadSuccess = false

        for (url in urlsToTry) {
            try {
                Log.i(TAG, "Starting download from: $url (current bytes: $currentDownloaded)")
                val requestBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Android; AETHER Cognitive Assistant)")

                if (currentDownloaded > 0L) {
                    requestBuilder.header("Range", "bytes=$currentDownloaded-")
                }

                val response = client.newCall(requestBuilder.build()).execute()
                val isRangeResume = response.code == 206
                val isFullDownload = response.code == 200

                if (response.code == 416) {
                    // Range not satisfiable: temp file might already be complete
                    if (tempModelFile.length() > 500_000_000L) {
                        tempModelFile.renameTo(finalModelFile)
                        downloadSuccess = true
                        break
                    } else {
                        // Reset corrupted temp file and retry
                        tempModelFile.delete()
                        currentDownloaded = 0L
                        continue
                    }
                }

                if (!isRangeResume && !isFullDownload) {
                    Log.w(TAG, "URL $url returned status code: ${response.code}")
                    response.close()
                    continue
                }

                val body = response.body ?: throw Exception("Empty response body from $url")
                val streamContentLength = body.contentLength()
                val targetTotal = if (isRangeResume) currentDownloaded + streamContentLength else streamContentLength
                if (targetTotal > 0L) {
                    ModelDownloadState.totalBytes.value = targetTotal
                }

                val inputStream: InputStream = body.byteStream()
                val outputStream = FileOutputStream(tempModelFile, isRangeResume)

                val buffer = ByteArray(32 * 1024)
                var bytesRead: Int

                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    if (isStopped) {
                        outputStream.flush()
                        outputStream.close()
                        inputStream.close()
                        ModelDownloadState.status.value = "IDLE"
                        return@withContext Result.failure()
                    }

                    outputStream.write(buffer, 0, bytesRead)
                    currentDownloaded += bytesRead
                    ModelDownloadState.downloadedBytes.value = currentDownloaded

                    val tot = ModelDownloadState.totalBytes.value
                    if (tot > 0L) {
                        val pct = (currentDownloaded.toFloat() / tot.toFloat()) * 100f
                        ModelDownloadState.progress.value = pct.coerceIn(0f, 100f)
                    }
                }

                outputStream.flush()
                outputStream.close()
                inputStream.close()

                if (tempModelFile.length() > 500_000_000L) {
                    if (finalModelFile.exists()) finalModelFile.delete()
                    val renamed = tempModelFile.renameTo(finalModelFile)
                    if (renamed || finalModelFile.exists()) {
                        downloadSuccess = true
                        break
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error downloading from $url: ${e.message}", e)
                ModelDownloadState.errorMessage.value = e.message
            }
        }

        if (downloadSuccess && finalModelFile.exists() && finalModelFile.length() > 500_000_000L) {
            ModelDownloadState.status.value = "SUCCESS"
            ModelDownloadState.progress.value = 100f
            ModelDownloadState.downloadedBytes.value = finalModelFile.length()
            ModelDownloadState.totalBytes.value = finalModelFile.length()
            LocalLlmEngine.checkModelState(applicationContext)
            Log.i(TAG, "Gemma 3 downloaded and verified successfully (${finalModelFile.length()} bytes)")
            Result.success()
        } else {
            ModelDownloadState.status.value = "FAILED"
            if (ModelDownloadState.errorMessage.value == null) {
                ModelDownloadState.errorMessage.value = "Fallo en la descarga de Gemma 3. Verifica la conexión o descarga el archivo manualmente."
            }
            Result.failure()
        }
    }
}
