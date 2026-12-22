package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Base64
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.MainActivity
import com.example.manager.LocalVisionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * Servicio de accesibilidad bajo demanda para leer la app visible ANTES de abrir AETHER.
 * - NO marca isAccessibilityTool=true.
 * - Botón flotante TYPE_ACCESSIBILITY_OVERLAY sin captura continua.
 * - Ignora nodos isPassword, respeta la lista de apps bloqueadas y detecta ventanas protegidas (FLAG_SECURE).
 * - Si el texto de rootInActiveWindow es insuficiente, oculta el botón flotante y usa takeScreenshot() (API 30+).
 */
class AetherScreenAccessibilityService : AccessibilityService() {

    companion object {
        const val EXTRA_OPEN_SCREEN_ANALYSIS = "aether_open_screen_analysis"
        private const val MAX_TREE_DEPTH = 40
        private const val MAX_NODES = 1200
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var floatingButtonView: View? = null
    private var floatingButtonParams: WindowManager.LayoutParams? = null
    private var questionPanelView: View? = null
    private var lastExternalPackageName: String = ""
    private var isCapturingNow = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        ScreenCaptureBridge.init(applicationContext)
        ScreenCaptureBridge.setServiceConnected(true)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager

        serviceScope.launch {
            ScreenCaptureBridge.isOverlayEnabled.collectLatest { enabled ->
                if (enabled) {
                    showFloatingButtonIfNeeded()
                } else {
                    removeFloatingButton()
                    removeQuestionPanel()
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Solo recuerda el último paquete distinto de AETHER; NUNCA captura texto ni pantalla en segundo plano.
        val pkg = event?.packageName?.toString()?.trim().orEmpty()
        if (pkg.isNotBlank() && pkg != packageName && !isSystemUiNoise(pkg)) {
            lastExternalPackageName = pkg
        }
    }

    override fun onInterrupt() {
        // Sin estado continuo que interrumpir
    }

    override fun onUnbind(intent: Intent?): Boolean {
        ScreenCaptureBridge.setServiceConnected(false)
        removeFloatingButton()
        removeQuestionPanel()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        ScreenCaptureBridge.setServiceConnected(false)
        removeFloatingButton()
        removeQuestionPanel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun isSystemUiNoise(pkg: String): Boolean {
        return pkg == "com.android.systemui" && lastExternalPackageName.isNotBlank()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    @SuppressLint("ClickableViewAccessibility")
    private fun showFloatingButtonIfNeeded() {
        if (floatingButtonView != null || windowManager == null) return

        val button = TextView(this).apply {
            text = "AE • Leer"
            setTextColor(Color.parseColor("#081018"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            minWidth = dp(48)
            minHeight = dp(48)
            gravity = Gravity.CENTER
            contentDescription = "Capturar pantalla actual con AETHER"
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Color.parseColor("#00E5FF"))
                setStroke(dp(1), Color.parseColor("#B2F7FF"))
            }
            elevation = dp(8).toFloat()
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(12)
            y = dp(180)
        }

        var initialX = 0
        var initialY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        var moved = false

        button.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (touchStartX - event.rawX).toInt()
                    val dy = (event.rawY - touchStartY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                        moved = true
                        params.x = (initialX + dx).coerceAtLeast(0)
                        params.y = (initialY + dy).coerceAtLeast(dp(32))
                        runCatching { windowManager?.updateViewLayout(button, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        onFloatingButtonClicked()
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            windowManager?.addView(button, params)
            floatingButtonView = button
            floatingButtonParams = params
        }
    }

    private fun removeFloatingButton() {
        floatingButtonView?.let { view ->
            runCatching { windowManager?.removeViewImmediate(view) }
        }
        floatingButtonView = null
        floatingButtonParams = null
    }

    private fun removeQuestionPanel() {
        questionPanelView?.let { view ->
            runCatching { windowManager?.removeViewImmediate(view) }
        }
        questionPanelView = null
    }

    private fun onFloatingButtonClicked() {
        if (isCapturingNow) return
        isCapturingNow = true

        serviceScope.launch {
            try {
                val snapshot = captureScreenOnDemand()
                showOverlayQuestionPanel(snapshot)
            } finally {
                isCapturingNow = false
            }
        }
    }

    private suspend fun captureScreenOnDemand(): ScreenCaptureSnapshot {
        ScreenCaptureBridge.init(applicationContext)
        val blockedSet = ScreenCaptureBridge.blockedPackages.value

        val activeRoot = runCatching { rootInActiveWindow }.getOrNull()
        val activeWindowPkg = resolveActiveAppPackage(activeRoot)

        // 1. Verificar si la app está bloqueada (banca, gestores de contraseñas, autenticadores)
        if (ScreenReadPolicy.isPackageBlocked(activeWindowPkg, blockedSet)) {
            val label = resolveAppLabel(activeWindowPkg)
            return ScreenCaptureSnapshot(
                captureId = UUID.randomUUID().toString(),
                capturedAtMs = System.currentTimeMillis(),
                packageName = activeWindowPkg,
                appLabel = label,
                status = ScreenCaptureStatus.BLOCKED_APP,
                untrustedContent = null,
                errorDetail = "Aplicación bloqueada por seguridad ($label / $activeWindowPkg). AETHER no lee pantallas de banca, contraseñas ni autenticadores."
            )
        }

        // 2. Primero extraer texto del árbol de accesibilidad (ignorando nodos isPassword)
        val treeSnapshot = activeRoot?.let { convertNodeToSnapshot(it, depth = 0, counter = intArrayOf(0)) }
        val extraction = ScreenReadPolicy.extractSafeTextFromTree(treeSnapshot)
        val appLabel = resolveAppLabel(activeWindowPkg)

        val needScreenshot = ScreenReadPolicy.shouldFallbackToScreenshot(extraction)
        if (!needScreenshot) {
            val untrusted = ScreenReadPolicy.buildUntrustedScreenContent(
                appLabel = appLabel,
                packageName = activeWindowPkg,
                extractedText = extraction.extractedText
            )
            return ScreenCaptureSnapshot(
                captureId = UUID.randomUUID().toString(),
                capturedAtMs = System.currentTimeMillis(),
                packageName = activeWindowPkg,
                appLabel = appLabel,
                status = ScreenCaptureStatus.SUCCESS,
                untrustedContent = untrusted,
                passwordNodesSkipped = extraction.passwordNodesSkipped,
                usedScreenshotFallback = false
            )
        }

        // 3. Texto insuficiente (imágenes, juegos, canvas o ventana protegida): intentar takeScreenshot() (API 30+)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            if (extraction.extractedText.isBlank()) {
                return ScreenCaptureSnapshot(
                    captureId = UUID.randomUUID().toString(),
                    capturedAtMs = System.currentTimeMillis(),
                    packageName = activeWindowPkg,
                    appLabel = appLabel,
                    status = ScreenCaptureStatus.CAPTURE_FAILED,
                    untrustedContent = null,
                    passwordNodesSkipped = extraction.passwordNodesSkipped,
                    errorDetail = "No se pudo extraer texto de la ventana y la captura visual takeScreenshot() requiere Android 11 (API 30+) o superior."
                )
            }
            val untrusted = ScreenReadPolicy.buildUntrustedScreenContent(
                appLabel = appLabel,
                packageName = activeWindowPkg,
                extractedText = extraction.extractedText
            )
            return ScreenCaptureSnapshot(
                captureId = UUID.randomUUID().toString(),
                capturedAtMs = System.currentTimeMillis(),
                packageName = activeWindowPkg,
                appLabel = appLabel,
                status = ScreenCaptureStatus.SUCCESS,
                untrustedContent = untrusted,
                passwordNodesSkipped = extraction.passwordNodesSkipped,
                usedScreenshotFallback = false
            )
        }

        // Ocultar el botón flotante ANTES de llamar a takeScreenshot() y restaurarlo inmediatamente después
        setFloatingButtonVisibility(View.INVISIBLE)
        delay(120)
        val screenshotOutcome = try {
            takeScreenshotSuspending()
        } finally {
            setFloatingButtonVisibility(View.VISIBLE)
        }

        return when (screenshotOutcome) {
            is ScreenshotOutcome.SecureWindow -> {
                ScreenCaptureSnapshot(
                    captureId = UUID.randomUUID().toString(),
                    capturedAtMs = System.currentTimeMillis(),
                    packageName = activeWindowPkg,
                    appLabel = appLabel,
                    status = ScreenCaptureStatus.PROTECTED_WINDOW,
                    untrustedContent = null,
                    passwordNodesSkipped = extraction.passwordNodesSkipped,
                    errorDetail = "Ventana protegida (FLAG_SECURE). El sistema bloqueó la lectura y captura de esta pantalla; AETHER no inventará su contenido."
                )
            }
            is ScreenshotOutcome.Failed -> {
                if (extraction.extractedText.isNotBlank()) {
                    val untrusted = ScreenReadPolicy.buildUntrustedScreenContent(
                        appLabel = appLabel,
                        packageName = activeWindowPkg,
                        extractedText = extraction.extractedText
                    )
                    ScreenCaptureSnapshot(
                        captureId = UUID.randomUUID().toString(),
                        capturedAtMs = System.currentTimeMillis(),
                        packageName = activeWindowPkg,
                        appLabel = appLabel,
                        status = ScreenCaptureStatus.SUCCESS,
                        untrustedContent = untrusted,
                        passwordNodesSkipped = extraction.passwordNodesSkipped,
                        usedScreenshotFallback = false,
                        errorDetail = screenshotOutcome.reason
                    )
                } else {
                    ScreenCaptureSnapshot(
                        captureId = UUID.randomUUID().toString(),
                        capturedAtMs = System.currentTimeMillis(),
                        packageName = activeWindowPkg,
                        appLabel = appLabel,
                        status = ScreenCaptureStatus.CAPTURE_FAILED,
                        untrustedContent = null,
                        passwordNodesSkipped = extraction.passwordNodesSkipped,
                        errorDetail = screenshotOutcome.reason
                    )
                }
            }
            is ScreenshotOutcome.Success -> {
                val bitmap = screenshotOutcome.bitmap
                val (opticalDesc, base64Jpeg) = withContext(Dispatchers.Default) {
                    val optical = runCatching {
                        LocalVisionEngine(applicationContext).analyzeDetailed(bitmap).naturalDescription
                    }.getOrNull()
                    val encoded = encodeBitmapBase64(bitmap)
                    optical to encoded
                }
                if (!bitmap.isRecycled) {
                    bitmap.recycle()
                }
                val untrusted = ScreenReadPolicy.buildUntrustedScreenContent(
                    appLabel = appLabel,
                    packageName = activeWindowPkg,
                    extractedText = extraction.extractedText,
                    opticalSummary = opticalDesc
                )
                ScreenCaptureSnapshot(
                    captureId = UUID.randomUUID().toString(),
                    capturedAtMs = System.currentTimeMillis(),
                    packageName = activeWindowPkg,
                    appLabel = appLabel,
                    status = ScreenCaptureStatus.SUCCESS,
                    untrustedContent = untrusted,
                    passwordNodesSkipped = extraction.passwordNodesSkipped,
                    usedScreenshotFallback = true,
                    screenshotBase64 = base64Jpeg,
                    opticalSummary = opticalDesc
                )
            }
        }
    }

    private fun setFloatingButtonVisibility(visibility: Int) {
        mainHandler.post {
            floatingButtonView?.visibility = visibility
        }
    }

    private fun resolveActiveAppPackage(root: AccessibilityNodeInfo?): String {
        val rootPkg = root?.packageName?.toString()?.trim().orEmpty()
        if (rootPkg.isNotBlank() && rootPkg != packageName) {
            return rootPkg
        }
        val windowList = runCatching { windows }.getOrNull().orEmpty()
        val topAppPkg = windowList
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .firstNotNullOfOrNull { win ->
                val p = win.root?.packageName?.toString()?.trim()
                if (!p.isNullOrBlank() && p != packageName) p else null
            }
        if (!topAppPkg.isNullOrBlank()) return topAppPkg
        if (lastExternalPackageName.isNotBlank()) return lastExternalPackageName
        return rootPkg.ifBlank { packageName }
    }

    private fun resolveAppLabel(pkg: String): String {
        return runCatching {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(pkg)
    }

    private fun convertNodeToSnapshot(
        node: AccessibilityNodeInfo,
        depth: Int,
        counter: IntArray
    ): ScreenNodeSnapshot? {
        if (depth > MAX_TREE_DEPTH || counter[0] >= MAX_NODES) return null
        counter[0]++

        val isPwd = node.isPassword
        if (isPwd) {
            // Nunca leer ni copiar el texto ni los hijos de nodos isPassword
            return ScreenNodeSnapshot(
                text = null,
                contentDescription = null,
                className = node.className?.toString(),
                isPassword = true,
                isVisibleToUser = node.isVisibleToUser,
                children = emptyList()
            )
        }

        val childSnapshots = mutableListOf<ScreenNodeSnapshot>()
        val childCount = node.childCount
        for (i in 0 until childCount) {
            val child = node.getChild(i) ?: continue
            convertNodeToSnapshot(child, depth + 1, counter)?.let { childSnapshots.add(it) }
        }

        return ScreenNodeSnapshot(
            text = node.text?.toString(),
            contentDescription = node.contentDescription?.toString(),
            className = node.className?.toString(),
            isPassword = false,
            isVisibleToUser = node.isVisibleToUser,
            children = childSnapshots
        )
    }

    private sealed class ScreenshotOutcome {
        data class Success(val bitmap: Bitmap) : ScreenshotOutcome()
        object SecureWindow : ScreenshotOutcome()
        data class Failed(val reason: String) : ScreenshotOutcome()
    }

    private suspend fun takeScreenshotSuspending(): ScreenshotOutcome {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return ScreenshotOutcome.Failed("Android 11 (API 30) requerido para takeScreenshot().")
        }
        return suspendCancellableCoroutine { cont ->
            try {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            try {
                                val buffer = screenshot.hardwareBuffer
                                val colorSpace = screenshot.colorSpace
                                val hwBitmap = Bitmap.wrapHardwareBuffer(buffer, colorSpace)
                                buffer.close()
                                if (hwBitmap == null) {
                                    if (cont.isActive) cont.resume(ScreenshotOutcome.Failed("No se pudo convertir el HardwareBuffer en Bitmap."))
                                    return
                                }
                                val scaled = ScreenReadPolicy.scaleDownBitmap(hwBitmap, maxDim = 1024)
                                hwBitmap.recycle()
                                if (cont.isActive) cont.resume(ScreenshotOutcome.Success(scaled))
                            } catch (e: Exception) {
                                if (cont.isActive) cont.resume(ScreenshotOutcome.Failed("Error procesando captura: ${e.message}"))
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            val outcome = when (errorCode) {
                                ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> ScreenshotOutcome.SecureWindow
                                ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT ->
                                    ScreenshotOutcome.Failed("Espera un segundo antes de volver a capturar la pantalla.")
                                ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS ->
                                    ScreenshotOutcome.Failed("El servicio de accesibilidad no tiene acceso a captura.")
                                else ->
                                    ScreenshotOutcome.Failed("No se pudo capturar la pantalla (código Android $errorCode).")
                            }
                            if (cont.isActive) cont.resume(outcome)
                        }
                    }
                )
            } catch (e: Exception) {
                if (cont.isActive) {
                    cont.resume(ScreenshotOutcome.Failed("Error lanzando takeScreenshot: ${e.message}"))
                }
            }
        }
    }

    private fun encodeBitmapBase64(bitmap: Bitmap): String? {
        return runCatching {
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 76, stream)
            Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
        }.getOrNull()
    }

    private fun showOverlayQuestionPanel(snapshot: ScreenCaptureSnapshot) {
        removeQuestionPanel()
        val wm = windowManager ?: return

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#0E1522"))
                setStroke(dp(1), Color.parseColor("#00E5FF"))
            }
            elevation = dp(12).toFloat()
        }

        val titleView = TextView(this).apply {
            text = when (snapshot.status) {
                ScreenCaptureStatus.BLOCKED_APP -> "AETHER • App bloqueada"
                ScreenCaptureStatus.PROTECTED_WINDOW -> "AETHER • Ventana protegida"
                ScreenCaptureStatus.CAPTURE_FAILED -> "AETHER • Error de captura"
                ScreenCaptureStatus.SUCCESS -> "AETHER • Pantalla capturada (${snapshot.appLabel})"
            }
            setTextColor(Color.parseColor("#00E5FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(0, 0, 0, dp(6))
        }
        container.addView(titleView)

        val statusSummary = when (snapshot.status) {
            ScreenCaptureStatus.BLOCKED_APP,
            ScreenCaptureStatus.PROTECTED_WINDOW,
            ScreenCaptureStatus.CAPTURE_FAILED -> snapshot.errorDetail.orEmpty()
            ScreenCaptureStatus.SUCCESS -> {
                val content = snapshot.untrustedContent
                val preview = content?.redactedText?.replace("\n", " • ")?.take(220).orEmpty()
                val method = if (snapshot.usedScreenshotFallback) "Árbol + Captura visual local" else "Solo texto de ventana"
                val pwdNote = if (snapshot.passwordNodesSkipped > 0) " | ${snapshot.passwordNodesSkipped} campo(s) de contraseña ignorados" else ""
                "$method$pwdNote\nVista previa ocultada de códigos/tarjetas:\n${preview.ifBlank { "(Solo imagen / canvas)" }}"
            }
        }

        val previewScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(96)
            )
        }
        val statusTextView = TextView(this).apply {
            text = statusSummary
            setTextColor(Color.parseColor("#DCE6F2"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        }
        previewScroll.addView(statusTextView)
        container.addView(previewScroll)

        if (snapshot.status == ScreenCaptureStatus.SUCCESS) {
            val promptLabel = TextView(this).apply {
                text = "¿Qué quieres saber sobre esta pantalla?"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setPadding(0, dp(10), 0, dp(6))
            }
            container.addView(promptLabel)

            val questionInput = EditText(this).apply {
                hint = "Ej. Resume esto, ¿qué botones hay?, traduce..."
                setTextColor(Color.WHITE)
                setHintTextColor(Color.parseColor("#8CA0B3"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                minHeight = dp(48)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(10).toFloat()
                    setColor(Color.parseColor("#162133"))
                    setStroke(dp(1), Color.parseColor("#35506E"))
                }
            }
            container.addView(questionInput)

            val buttonRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(12), 0, 0)
            }

            val closeBtn = Button(this).apply {
                text = "Cerrar"
                minHeight = dp(48)
                setOnClickListener {
                    removeQuestionPanel()
                }
            }
            val askBtn = Button(this).apply {
                text = "Analizar (Local)"
                minHeight = dp(48)
                setOnClickListener {
                    val question = questionInput.text?.toString().orEmpty()
                    removeQuestionPanel()
                    ScreenCaptureBridge.submitScreenQuestionSession(snapshot, question)
                    openAetherChatForScreenAnalysis()
                }
            }
            buttonRow.addView(closeBtn)
            buttonRow.addView(askBtn)
            container.addView(buttonRow)
        } else {
            val buttonRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(12), 0, 0)
            }
            val openChatNoteBtn = Button(this).apply {
                text = "Enviar aviso a AETHER"
                minHeight = dp(48)
                setOnClickListener {
                    removeQuestionPanel()
                    ScreenCaptureBridge.submitScreenQuestionSession(snapshot, "Estado de pantalla capturada")
                    openAetherChatForScreenAnalysis()
                }
            }
            val closeBtn = Button(this).apply {
                text = "Cerrar"
                minHeight = dp(48)
                setOnClickListener {
                    removeQuestionPanel()
                }
            }
            buttonRow.addView(closeBtn)
            buttonRow.addView(openChatNoteBtn)
            container.addView(buttonRow)
        }

        val panelParams = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.92f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_DIM_BEHIND,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            dimAmount = 0.5f
            @Suppress("DEPRECATION")
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        runCatching {
            wm.addView(container, panelParams)
            questionPanelView = container
        }
    }

    private fun openAetherChatForScreenAnalysis() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_OPEN_SCREEN_ANALYSIS, true)
        }
        startActivity(intent)
    }
}
