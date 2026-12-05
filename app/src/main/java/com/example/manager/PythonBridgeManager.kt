package com.example.manager

import android.content.Context
import android.util.Log
import com.example.dynamic.AssetDynamicSeedSource
import com.example.dynamic.DynamicContractRequest
import com.example.dynamic.DynamicContractResponse
import com.example.dynamic.DynamicLayerManager
import com.example.dynamic.DynamicVerificationResult
import java.io.File

/**
 * Interfaz de puente entre la carcasa Kotlin inmutable y la capa dinámica Python en filesDir/dynamic.
 */
interface PythonBridgeManager {
    fun isPythonInitialized(): Boolean
    fun runPythonScript(scriptName: String, functionName: String, args: List<Any>): Any?
    fun startBackgroundModule(moduleName: String)
    fun verifyDynamicLayer(): DynamicVerificationResult
    fun dispatchDynamic(module: String, action: String, payload: Map<String, Any?>): DynamicContractResponse
    fun getDynamicStatusSummary(): String
}

/**
 * Implementación concreta del puente Kotlin<->Python bajo el contrato v1.0.
 * Siembra filesDir/dynamic desde assets/dynamic/, verifica el manifest.json SHA-256
 * y expone el compositor dinámico de prompts a PromptBuilder preservando fallback determinista.
 */
class PythonBridgeManagerImpl(private val context: Context) : PythonBridgeManager {
    private val TAG = "AETHER_PythonBridge"

    val dynamicLayerManager: DynamicLayerManager by lazy {
        DynamicLayerManager(
            dynamicRootDir = File(context.filesDir, "dynamic"),
            seedSource = AssetDynamicSeedSource(context)
        ).also { mgr ->
            mgr.ensureSeeded()
            PromptBuilder.registerDynamicComposer { payload ->
                val res = mgr.composePrompt(payload)
                if (res.ok) res.result["system_prompt"] as? String else null
            }
        }
    }

    override fun isPythonInitialized(): Boolean {
        val status = verifyDynamicLayer()
        Log.d(TAG, "Dynamic layer check: ${status.detail}")
        return status.valid
    }

    override fun verifyDynamicLayer(): DynamicVerificationResult {
        return dynamicLayerManager.verifyIntegrity()
    }

    override fun dispatchDynamic(
        module: String,
        action: String,
        payload: Map<String, Any?>
    ): DynamicContractResponse {
        return dynamicLayerManager.dispatch(
            DynamicContractRequest(
                requestId = dynamicLayerManager.nextRequestId(module),
                module = module,
                action = action,
                payload = payload
            )
        )
    }

    override fun runPythonScript(scriptName: String, functionName: String, args: List<Any>): Any? {
        Log.d(TAG, "Python Bridge: executing $scriptName.$functionName via contrato v1.0")
        return when {
            scriptName.contains("agent") -> {
                val msg = args.firstOrNull()?.toString().orEmpty()
                val resp = dynamicLayerManager.routeAgentTurn(mapOf("user_message" to msg))
                resp.result["reply_text"] ?: resp.result
            }
            scriptName.contains("prompt") -> {
                val resp = dynamicLayerManager.composePrompt(emptyMap())
                resp.result["system_prompt"] ?: resp.errorDetail
            }
            else -> {
                val resp = dynamicLayerManager.runHealthCheck()
                resp.result
            }
        }
    }

    override fun startBackgroundModule(moduleName: String) {
        val status = verifyDynamicLayer()
        Log.d(TAG, "Python Bridge: módulo dinámico '$moduleName' -> ${status.detail}")
    }

    override fun getDynamicStatusSummary(): String = verifyDynamicLayer().detail
}
