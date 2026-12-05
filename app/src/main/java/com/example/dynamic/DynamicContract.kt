package com.example.dynamic

import com.example.evolution.StrictJsonObjectParser

object DynamicContract {
    const val CONTRACT_VERSION = "1.0"

    val REQUIRED_FILES = listOf(
        "bridge_entry.py",
        "agents/__init__.py",
        "agents/local_tools.py",
        "agents/agent_router.py",
        "prompts/__init__.py",
        "prompts/templates.json",
        "prompts/prompt_composer.py"
    )

    val REQUIRED_MODULES = listOf(
        "agents.agent_router",
        "agents.local_tools",
        "prompts.prompt_composer"
    )
}

enum class DynamicErrorCode {
    NONE,
    CONTRACT_MISMATCH,
    INVALID_JSON,
    UNKNOWN_ACTION,
    VALIDATION_ERROR,
    RUNTIME_EXCEPTION,
    TIMEOUT,
    MANIFEST_INVALID
}

data class DynamicFileEntry(
    val sha256: String,
    val sizeBytes: Long
)

data class DynamicManifest(
    val contractVersion: String,
    val bundleVersion: Int,
    val generatedAtMs: Long,
    val activeModules: List<String>,
    val files: Map<String, DynamicFileEntry>
)

data class DynamicVerificationResult(
    val valid: Boolean,
    val contractVersion: String,
    val bundleVersion: Int,
    val verifiedFilesCount: Int,
    val engineLabel: String,
    val detail: String,
    val mismatches: List<String> = emptyList()
)

data class DynamicContractRequest(
    val requestId: String,
    val module: String,
    val action: String,
    val payload: Map<String, Any?> = emptyMap(),
    val contractVersion: String = DynamicContract.CONTRACT_VERSION
)

data class DynamicContractResponse(
    val contractVersion: String,
    val requestId: String,
    val ok: Boolean,
    val errorCode: DynamicErrorCode,
    val errorDetail: String?,
    val result: Map<String, Any?>,
    val durationMs: Long,
    val executionBackend: String
)

object DynamicJsonCodec {

    fun escapeString(value: String): String {
        val sb = StringBuilder(value.length + 8)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u%04x".format(ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    fun toJsonValue(value: Any?): String = when (value) {
        null -> "null"
        is Boolean -> value.toString()
        is Int, is Long, is Float, is Double -> value.toString()
        is String -> escapeString(value)
        is Map<*, *> -> {
            value.entries.joinToString(prefix = "{", postfix = "}") { (k, v) ->
                "${escapeString(k.toString())}:${toJsonValue(v)}"
            }
        }
        is Iterable<*> -> {
            value.joinToString(prefix = "[", postfix = "]") { item -> toJsonValue(item) }
        }
        else -> escapeString(value.toString())
    }

    fun encodeRequest(request: DynamicContractRequest): String {
        val root = linkedMapOf<String, Any?>(
            "contract_version" to request.contractVersion,
            "request_id" to request.requestId,
            "module" to request.module,
            "action" to request.action,
            "payload" to request.payload
        )
        return toJsonValue(root)
    }

    @Suppress("UNCHECKED_CAST")
    fun decodeManifest(rawJson: String): DynamicManifest {
        val obj = StrictJsonObjectParser.parseObject(rawJson)
        val contractVer = (obj["contract_version"] as? String).orEmpty()
        val bundleVer = (obj["bundle_version"] as? Number)?.toInt() ?: 0
        val generatedAt = (obj["generated_at_ms"] as? Number)?.toLong() ?: 0L
        val modules = (obj["active_modules"] as? List<*>)
            ?.mapNotNull { it as? String }
            ?: emptyList()
        val filesRaw = (obj["files"] as? Map<String, Any?>).orEmpty()
        val filesMap = linkedMapOf<String, DynamicFileEntry>()
        filesRaw.forEach { (path, meta) ->
            val metaObj = meta as? Map<String, Any?> ?: return@forEach
            val sha = (metaObj["sha256"] as? String).orEmpty()
            val size = (metaObj["size_bytes"] as? Number)?.toLong() ?: -1L
            filesMap[path] = DynamicFileEntry(sha256 = sha, sizeBytes = size)
        }
        return DynamicManifest(
            contractVersion = contractVer,
            bundleVersion = bundleVer,
            generatedAtMs = generatedAt,
            activeModules = modules,
            files = filesMap
        )
    }

    fun encodeManifest(manifest: DynamicManifest): String {
        val filesOut = linkedMapOf<String, Any?>()
        manifest.files.forEach { (path, entry) ->
            filesOut[path] = linkedMapOf(
                "sha256" to entry.sha256,
                "size_bytes" to entry.sizeBytes
            )
        }
        val root = linkedMapOf<String, Any?>(
            "contract_version" to manifest.contractVersion,
            "bundle_version" to manifest.bundleVersion,
            "generated_at_ms" to manifest.generatedAtMs,
            "active_modules" to manifest.activeModules,
            "files" to filesOut
        )
        return toJsonValue(root)
    }

    @Suppress("UNCHECKED_CAST")
    fun decodeResponse(rawJson: String, backendLabel: String): DynamicContractResponse {
        val obj = StrictJsonObjectParser.parseObject(rawJson)
        val version = (obj["contract_version"] as? String).orEmpty()
        val requestId = (obj["request_id"] as? String).orEmpty()
        val ok = (obj["ok"] as? Boolean) ?: false
        val errName = (obj["error_code"] as? String).orEmpty()
        val errorCode = if (errName.isBlank()) {
            DynamicErrorCode.NONE
        } else {
            DynamicErrorCode.entries.firstOrNull { it.name == errName } ?: DynamicErrorCode.RUNTIME_EXCEPTION
        }
        val errDetail = obj["error_detail"] as? String
        val resultMap = (obj["result"] as? Map<String, Any?>).orEmpty()
        val metricsMap = (obj["metrics"] as? Map<String, Any?>).orEmpty()
        val duration = (metricsMap["duration_ms"] as? Number)?.toLong() ?: 0L
        return DynamicContractResponse(
            contractVersion = version,
            requestId = requestId,
            ok = ok && version == DynamicContract.CONTRACT_VERSION,
            errorCode = if (version != DynamicContract.CONTRACT_VERSION && errName.isBlank()) {
                DynamicErrorCode.CONTRACT_MISMATCH
            } else {
                errorCode
            },
            errorDetail = errDetail,
            result = resultMap,
            durationMs = duration,
            executionBackend = backendLabel
        )
    }
}
