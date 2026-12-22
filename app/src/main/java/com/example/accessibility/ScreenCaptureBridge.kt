package com.example.accessibility

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PendingScreenQuestionSession(
    val snapshot: ScreenCaptureSnapshot,
    val userQuestion: String
)

/**
 * Puente en memoria entre AetherScreenAccessibilityService y la UI/ViewModel.
 * No persiste capturas ni textos de pantalla en Room ni en archivos de disco.
 */
object ScreenCaptureBridge {

    private const val PREFS_NAME = "aether_screen_read_prefs"
    private const val KEY_OVERLAY_ENABLED = "overlay_button_enabled"
    private const val KEY_BLOCKED_PACKAGES = "blocked_packages_set"

    private val _isServiceConnected = MutableStateFlow(false)
    val isServiceConnected: StateFlow<Boolean> = _isServiceConnected.asStateFlow()

    private val _isOverlayEnabled = MutableStateFlow(true)
    val isOverlayEnabled: StateFlow<Boolean> = _isOverlayEnabled.asStateFlow()

    private val _blockedPackages = MutableStateFlow(ScreenReadPolicy.DEFAULT_BLOCKED_PACKAGES)
    val blockedPackages: StateFlow<Set<String>> = _blockedPackages.asStateFlow()

    private val _pendingSession = MutableStateFlow<PendingScreenQuestionSession?>(null)
    val pendingSession: StateFlow<PendingScreenQuestionSession?> = _pendingSession.asStateFlow()

    @Volatile
    private var prefsInitialized = false

    fun init(context: Context) {
        if (prefsInitialized) return
        synchronized(this) {
            if (prefsInitialized) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _isOverlayEnabled.value = prefs.getBoolean(KEY_OVERLAY_ENABLED, true)
            val savedSet = prefs.getStringSet(KEY_BLOCKED_PACKAGES, null)
            _blockedPackages.value = if (savedSet != null) {
                savedSet.map { ScreenReadPolicy.normalizePackagePattern(it) }.filter { it.isNotBlank() }.toSortedSet()
            } else {
                ScreenReadPolicy.DEFAULT_BLOCKED_PACKAGES.toSortedSet()
            }
            prefsInitialized = true
        }
    }

    fun setServiceConnected(connected: Boolean) {
        _isServiceConnected.value = connected
    }

    fun isAccessibilityEnabledInSystem(context: Context): Boolean {
        val expected = ComponentName(context, AetherScreenAccessibilityService::class.java).flattenToString()
        val expectedShort = ComponentName(context, AetherScreenAccessibilityService::class.java).flattenToShortString()
        val enabledServices = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        }.getOrNull().orEmpty()
        return enabledServices.split(':')
            .any { it.equals(expected, ignoreCase = true) || it.equals(expectedShort, ignoreCase = true) }
    }

    fun setOverlayEnabled(context: Context, enabled: Boolean) {
        init(context)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_OVERLAY_ENABLED, enabled)
            .apply()
        _isOverlayEnabled.value = enabled
    }

    fun addBlockedPackage(context: Context, pkgPattern: String): Boolean {
        init(context)
        val norm = ScreenReadPolicy.normalizePackagePattern(pkgPattern)
        if (norm.isBlank()) return false
        val updated = (_blockedPackages.value + norm).toSortedSet()
        saveBlockedSet(context, updated)
        return true
    }

    fun removeBlockedPackage(context: Context, pkgPattern: String) {
        init(context)
        val norm = ScreenReadPolicy.normalizePackagePattern(pkgPattern)
        val updated = _blockedPackages.value.filterNot { it == norm }.toSortedSet()
        saveBlockedSet(context, updated)
    }

    fun resetBlockedPackagesToDefaults(context: Context) {
        init(context)
        saveBlockedSet(context, ScreenReadPolicy.DEFAULT_BLOCKED_PACKAGES.toSortedSet())
    }

    private fun saveBlockedSet(context: Context, set: Set<String>) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_BLOCKED_PACKAGES, set)
            .apply()
        _blockedPackages.value = set
    }

    fun submitScreenQuestionSession(snapshot: ScreenCaptureSnapshot, question: String) {
        _pendingSession.value = PendingScreenQuestionSession(
            snapshot = snapshot,
            userQuestion = question.trim().ifBlank { "Resume y explica qué hay en esta pantalla." }
        )
    }

    fun consumePendingSession(): PendingScreenQuestionSession? {
        val current = _pendingSession.value
        _pendingSession.value = null
        return current
    }
}
