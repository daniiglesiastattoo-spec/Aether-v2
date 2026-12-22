package com.example.core

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.manager.DeviceAppManager
import com.example.manager.LocalLlmEngine

/**
 * Tarea periódica de mantenimiento local (sincronización del catálogo de apps visibles y
 * verificación del estado del modelo Gemma 3). Las actualizaciones de la aplicación se
 * gestionan exclusivamente a través de Google Play Store.
 */
class UpdateWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            Log.i("UpdateWorker", "Ejecutando mantenimiento local periódico de AETHER.")
            LocalLlmEngine.checkModelState(applicationContext)
            DeviceAppManager.syncAllDeviceApps(applicationContext)
            Result.success()
        } catch (e: Exception) {
            Log.w("UpdateWorker", "Fallo en mantenimiento local: ${e.message}")
            Result.retry()
        }
    }
}
