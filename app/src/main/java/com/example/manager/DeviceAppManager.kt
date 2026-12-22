package com.example.manager

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import com.example.LocalKnowledgeLibrary
import com.example.core.AetherCoreService
import com.example.db.AppDatabase
import com.example.model.DeviceApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Normalizer

object DeviceAppManager {
    private const val TAG = "AETHER_DeviceAppManager"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _installedApps = MutableStateFlow<List<DeviceApp>>(emptyList())
    val installedApps: StateFlow<List<DeviceApp>> = _installedApps.asStateFlow()

    data class LaunchResult(
        val success: Boolean,
        val appName: String,
        val packageName: String,
        val message: String
    )

    // Common aliases in Spanish & English mapped to known package candidates
    private val knownAppAliases: Map<String, List<String>> = mapOf(
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "wasap" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "instagram" to listOf("com.instagram.android", "com.instagram.lite"),
        "insta" to listOf("com.instagram.android"),
        "facebook" to listOf("com.facebook.katana", "com.facebook.lite"),
        "messenger" to listOf("com.facebook.orca"),
        "tiktok" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        "youtube" to listOf("com.google.android.youtube", "app.revanced.android.youtube"),
        "yt" to listOf("com.google.android.youtube"),
        "youtube music" to listOf("com.google.android.apps.youtube.music"),
        "gmail" to listOf("com.google.android.gm"),
        "correo" to listOf("com.google.android.gm", "com.microsoft.office.outlook", "com.android.email"),
        "email" to listOf("com.google.android.gm", "com.microsoft.office.outlook"),
        "outlook" to listOf("com.microsoft.office.outlook"),
        "telegram" to listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram"),
        "spotify" to listOf("com.spotify.music", "com.spotify.lite"),
        "netflix" to listOf("com.netflix.mediaclient"),
        "chrome" to listOf("com.android.chrome", "com.chrome.beta", "com.chrome.dev"),
        "navegador" to listOf("com.android.chrome", "org.mozilla.firefox", "com.brave.browser", "com.sec.android.app.sbrowser"),
        "browser" to listOf("com.android.chrome", "org.mozilla.firefox", "com.brave.browser"),
        "firefox" to listOf("org.mozilla.firefox"),
        "brave" to listOf("com.brave.browser"),
        "maps" to listOf("com.google.android.apps.maps"),
        "google maps" to listOf("com.google.android.apps.maps"),
        "mapas" to listOf("com.google.android.apps.maps"),
        "drive" to listOf("com.google.android.apps.docs"),
        "google drive" to listOf("com.google.android.apps.docs"),
        "fotos" to listOf("com.google.android.apps.photos", "com.sec.android.gallery3d", "com.miui.gallery", "com.android.gallery3d"),
        "galeria" to listOf("com.sec.android.gallery3d", "com.google.android.apps.photos", "com.miui.gallery", "com.android.gallery3d"),
        "google photos" to listOf("com.google.android.apps.photos"),
        "play store" to listOf("com.android.vending"),
        "tienda" to listOf("com.android.vending"),
        "google play" to listOf("com.android.vending"),
        "calculadora" to listOf("com.google.android.calculator", "com.sec.android.app.popupcalculator", "com.android.calculator2", "com.miui.calculator"),
        "calculator" to listOf("com.google.android.calculator", "com.android.calculator2"),
        "calendario" to listOf("com.google.android.calendar", "com.samsung.android.calendar", "com.android.calendar"),
        "agenda" to listOf("com.google.android.calendar", "com.samsung.android.calendar", "com.android.calendar"),
        "reloj" to listOf("com.google.android.deskclock", "com.sec.android.app.clockpackage", "com.android.deskclock"),
        "alarma" to listOf("com.google.android.deskclock", "com.sec.android.app.clockpackage", "com.android.deskclock"),
        "ajustes" to listOf("com.android.settings"),
        "configuracion" to listOf("com.android.settings"),
        "settings" to listOf("com.android.settings"),
        "camara" to listOf("com.android.camera", "com.android.camera2", "com.google.android.GoogleCamera", "com.sec.android.app.camera"),
        "telefono" to listOf("com.google.android.dialer", "com.samsung.android.dialer", "com.android.dialer", "com.android.contacts"),
        "llamadas" to listOf("com.google.android.dialer", "com.samsung.android.dialer", "com.android.dialer"),
        "contactos" to listOf("com.google.android.contacts", "com.samsung.android.app.contacts", "com.android.contacts"),
        "mensajes" to listOf("com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms"),
        "sms" to listOf("com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms"),
        "archivos" to listOf("com.google.android.documentsui", "com.android.documentsui", "com.google.android.apps.nbu.files", "com.sec.android.app.myfiles"),
        "files" to listOf("com.google.android.apps.nbu.files", "com.google.android.documentsui", "com.android.documentsui"),
        "notas" to listOf("com.google.android.keep", "com.samsung.android.app.notes", "com.miui.notes"),
        "keep" to listOf("com.google.android.keep"),
        "termux" to listOf("com.termux"),
        "twitter" to listOf("com.twitter.android"),
        "x" to listOf("com.twitter.android"),
        "discord" to listOf("com.discord"),
        "twitch" to listOf("tv.twitch.android.app"),
        "linkedin" to listOf("com.linkedin.android"),
        "amazon" to listOf("com.amazon.mShop.android.shopping"),
        "uber" to listOf("com.ubercab"),
        "chatgpt" to listOf("com.openai.chatgpt"),
        "gemini" to listOf("com.google.android.apps.bard")
    )

    fun normalizeText(input: String): String {
        val decomposed = Normalizer.normalize(input.trim().lowercase(), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9._\\s-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    suspend fun syncAllDeviceApps(context: Context): List<DeviceApp> = withContext(Dispatchers.IO) {
        try {
            val pm = context.packageManager
            val now = System.currentTimeMillis()

            // 1. Collect all packages with a launcher activity
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val launcherActivities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(mainIntent, 0)
            }
            val launchablePackages = launcherActivities.mapNotNull { it.activityInfo?.packageName }.toSet()

            // 2. Collect all installed applications on the device
            val installedApplications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(PackageManager.GET_META_DATA)
            }

            val existingAppsMap = try {
                AppDatabase.getDatabase(context).deviceAppDao().getAllApps().associateBy { it.packageName }
            } catch (e: Exception) {
                emptyMap()
            }

            val syncedList = mutableListOf<DeviceApp>()
            val seenPackages = mutableSetOf<String>()

            for (appInfo in installedApplications) {
                val pkg = appInfo.packageName ?: continue
                if (!seenPackages.add(pkg)) continue

                val rawLabel = try {
                    pm.getApplicationLabel(appInfo).toString().trim()
                } catch (e: Exception) {
                    pkg.substringAfterLast('.')
                }
                val label = if (rawLabel.isNotBlank()) rawLabel else pkg.substringAfterLast('.')
                val isLaunchable = launchablePackages.contains(pkg) || pm.getLaunchIntentForPackage(pkg) != null
                val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                        (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0

                val categoryStr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ApplicationInfo.getCategoryTitle(context, appInfo.category)?.toString() ?: if (isSystem) "Sistema" else "Usuario"
                } else {
                    if (isSystem) "Sistema" else "Usuario"
                }

                val versionStr = try {
                    val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getPackageInfo(pkg, 0)
                    }
                    pkgInfo.versionName ?: "1.0"
                } catch (e: Exception) {
                    "1.0"
                }

                val prevLaunchCount = existingAppsMap[pkg]?.launchCount ?: 0

                syncedList.add(
                    DeviceApp(
                        packageName = pkg,
                        appName = label,
                        normalizedName = normalizeText(label),
                        category = categoryStr,
                        isSystemApp = isSystem,
                        isLaunchable = isLaunchable,
                        versionName = versionStr,
                        lastSyncedAt = now,
                        launchCount = prevLaunchCount
                    )
                )
            }

            // Sort with launchable apps first, then alphabetically
            val sortedApps = syncedList.sortedWith(
                compareByDescending<DeviceApp> { it.isLaunchable }
                    .thenBy { it.isSystemApp }
                    .thenBy { it.appName.lowercase() }
            )

            _installedApps.value = sortedApps

            // 3. Persist into Room AppDatabase (v7)
            try {
                AppDatabase.getDatabase(context).deviceAppDao().insertAll(sortedApps)
            } catch (e: Exception) {
                Log.w(TAG, "Error saving apps to Room DB: ${e.message}")
            }

            // 4. Sync summary into LocalKnowledgeLibrary so VERITAS & LLM know every installed app
            val launchableNames = sortedApps.filter { it.isLaunchable }.map { "${it.appName} (${it.packageName})" }
            val userAppNames = sortedApps.filter { it.isLaunchable && !it.isSystemApp }.map { it.appName }
            val summaryText = buildString {
                append("Acceso total al catálogo de aplicaciones del dispositivo activo (${sortedApps.size} paquetes totales detectados, ${launchableNames.size} aplicaciones ejecutables con interfaz). ")
                if (userAppNames.isNotEmpty()) {
                    append("Aplicaciones principales de usuario: ${userAppNames.take(40).joinToString(", ")}. ")
                }
                append("Aplicaciones del sistema y utilidades disponibles: ${sortedApps.filter { it.isLaunchable }.take(35).joinToString(", ") { it.appName }}.")
            }
            LocalKnowledgeLibrary.addKnowledge("aplicaciones instaladas", summaryText)
            LocalKnowledgeLibrary.addKnowledge("apps del dispositivo", summaryText)
            LocalKnowledgeLibrary.addKnowledge("catalogo de aplicaciones", summaryText)

            // 5. Update AetherCoreService telemetry count
            AetherCoreService.actualizarCatalogoApps(sortedApps.size, launchableNames.size)

            Log.i(TAG, "Synced ${sortedApps.size} total packages (${launchableNames.size} launchable) into databases.")
            sortedApps
        } catch (e: Exception) {
            Log.e(TAG, "Error syncing device apps: ${e.message}", e)
            emptyList()
        }
    }

    fun getPromptAppsSummary(): String {
        val apps = _installedApps.value
        if (apps.isEmpty()) return "Acceso a aplicaciones ejecutables declaradas mediante <queries> (intent LAUNCHER, compatible con Google Play)."
        val launchable = apps.filter { it.isLaunchable }
        val names = launchable.take(50).joinToString(", ") { it.appName }
        return "APLICACIONES INSTALADAS EN EL DISPOSITIVO (${launchable.size} ejecutables de ${apps.size} paquetes visibles): $names."
    }

    fun findBestMatchingApp(context: Context, rawQuery: String): String? {
        val pm = context.packageManager
        val cleanedQuery = normalizeText(
            rawQuery.replace(
                Regex("(?i)^(la\\s+app\\s+|la\\s+aplicacion\\s+|la\\s+aplicación\\s+|el\\s+programa\\s+|aplicacion\\s+|aplicación\\s+|app\\s+|de\\s+|a\\s+|en\\s+)+"),
                ""
            )
        )
        if (cleanedQuery.isBlank()) return null

        val aliasCandidates = knownAppAliases[cleanedQuery]
            ?: knownAppAliases.entries.firstOrNull { (k, _) ->
                cleanedQuery == k || cleanedQuery.startsWith("$k ") || cleanedQuery.endsWith(" $k")
            }?.value
        if (aliasCandidates != null && aliasCandidates.any { resolveBestLaunchIntent(pm, it) != null }) {
            return cleanedQuery.replaceFirstChar { it.uppercase() }
        }

        val currentCatalog = _installedApps.value.ifEmpty { queryInstalledAppsSync(context) }
        val matchedApp = currentCatalog.firstOrNull {
            it.isLaunchable && (
                it.normalizedName == cleanedQuery ||
                    it.packageName.lowercase() == cleanedQuery ||
                    it.normalizedName.startsWith(cleanedQuery) ||
                    (cleanedQuery.startsWith(it.normalizedName) && it.normalizedName.length >= 3) ||
                    it.normalizedName.split(" ").contains(cleanedQuery) ||
                    it.normalizedName.contains(cleanedQuery)
                )
        }
        if (matchedApp != null && resolveBestLaunchIntent(pm, matchedApp.packageName) != null) {
            return matchedApp.appName
        }
        if (resolveSystemActionFallback(cleanedQuery) != null) {
            return rawQuery.replaceFirstChar { it.uppercase() }
        }
        return null
    }

    fun launchApp(context: Context, rawQuery: String): LaunchResult {
        val pm = context.packageManager
        val cleanedQuery = normalizeText(
            rawQuery.replace(
                Regex("(?i)^(la\\s+app\\s+|la\\s+aplicacion\\s+|la\\s+aplicación\\s+|el\\s+programa\\s+|aplicacion\\s+|aplicación\\s+|app\\s+|de\\s+|a\\s+|en\\s+)+"),
                ""
            )
        )

        if (cleanedQuery.isBlank()) {
            return LaunchResult(false, rawQuery, "", "Nombre de aplicación vacío.")
        }

        // 1. Check direct alias package candidates first
        val aliasCandidates = knownAppAliases[cleanedQuery]
            ?: knownAppAliases.entries.firstOrNull { (k, _) ->
                cleanedQuery == k || cleanedQuery.startsWith("$k ") || cleanedQuery.endsWith(" $k")
            }?.value

        if (aliasCandidates != null) {
            for (pkg in aliasCandidates) {
                val intent = resolveBestLaunchIntent(pm, pkg)
                if (intent != null) {
                    return startResolvedIntent(context, intent, cleanedQuery.replaceFirstChar { it.uppercase() }, pkg)
                }
            }
        }

        // 2. Search across all indexed / installed applications on the device
        val currentCatalog = _installedApps.value.ifEmpty {
            // Immediate synchronous query if catalog not yet populated
            queryInstalledAppsSync(context)
        }

        // Stage A: Exact match on normalized appName or packageName
        var matchedApp = currentCatalog.firstOrNull {
            it.isLaunchable && (it.normalizedName == cleanedQuery || it.packageName.lowercase() == cleanedQuery)
        }

        // Stage B: Exact word or prefix match on launchable apps
        if (matchedApp == null) {
            matchedApp = currentCatalog.firstOrNull {
                it.isLaunchable && (
                    it.normalizedName.startsWith(cleanedQuery) ||
                    cleanedQuery.startsWith(it.normalizedName) && it.normalizedName.length >= 3 ||
                    it.normalizedName.split(" ").contains(cleanedQuery)
                )
            }
        }

        // Stage C: Substring match on launchable apps
        if (matchedApp == null) {
            matchedApp = currentCatalog.firstOrNull {
                it.isLaunchable && (
                    it.normalizedName.contains(cleanedQuery) ||
                    it.packageName.lowercase().contains(cleanedQuery)
                )
            }
        }

        // Stage D: Match across all packages (even non-standard launcher apps)
        if (matchedApp == null) {
            matchedApp = currentCatalog.firstOrNull {
                it.normalizedName == cleanedQuery ||
                it.normalizedName.contains(cleanedQuery) ||
                it.packageName.lowercase().contains(cleanedQuery)
            }
        }

        if (matchedApp != null) {
            val intent = resolveBestLaunchIntent(pm, matchedApp.packageName)
            if (intent != null) {
                scope.launch {
                    try {
                        AppDatabase.getDatabase(context).deviceAppDao().incrementLaunchCount(matchedApp.packageName)
                    } catch (_: Exception) {}
                }
                return startResolvedIntent(context, intent, matchedApp.appName, matchedApp.packageName)
            }
        }

        // 3. System Intent Fallbacks for universal device utilities (Settings, Clock/Alarm, Camera, Dialer, Contacts, Browser, Gallery, Files, Calendar)
        val systemFallbackIntent = resolveSystemActionFallback(cleanedQuery)
        if (systemFallbackIntent != null) {
            return startResolvedIntent(context, systemFallbackIntent, rawQuery.replaceFirstChar { it.uppercase() }, "android.system")
        }

        return LaunchResult(
            success = false,
            appName = rawQuery,
            packageName = "",
            message = "No se encontró una aplicación instalada que coincida con '$rawQuery'."
        )
    }

    private fun resolveBestLaunchIntent(pm: PackageManager, packageName: String): Intent? {
        // 1. Standard launch intent
        pm.getLaunchIntentForPackage(packageName)?.let { return it }

        // 2. Leanback launch intent
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            pm.getLeanbackLaunchIntentForPackage(packageName)?.let { return it }
        }

        // 3. Query any MAIN activity inside the package
        val mainIntent = Intent(Intent.ACTION_MAIN).apply {
            `package` = packageName
        }
        val resolves = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }
        val firstActivity = resolves.firstOrNull()?.activityInfo
        if (firstActivity != null) {
            return Intent(Intent.ACTION_MAIN).apply {
                component = ComponentName(firstActivity.packageName, firstActivity.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return null
    }

    private fun resolveSystemActionFallback(query: String): Intent? {
        return when {
            query.contains("ajuste") || query.contains("configuracion") || query.contains("setting") ->
                Intent(Settings.ACTION_SETTINGS)
            query.contains("wifi") || query.contains("red") ->
                Intent(Settings.ACTION_WIFI_SETTINGS)
            query.contains("bluetooth") ->
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            query.contains("alarma") || query.contains("reloj") || query.contains("despertador") ->
                Intent(AlarmClock.ACTION_SHOW_ALARMS)
            query.contains("camara") || query.contains("foto") ->
                Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            query.contains("telefono") || query.contains("llamada") || query.contains("marcar") ->
                Intent(Intent.ACTION_DIAL)
            query.contains("contacto") || query.contains("agenda telefonica") ->
                Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI)
            query.contains("calendario") || query.contains("agenda") ->
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR)
            query.contains("calculadora") ->
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR)
            query.contains("galeria") || query.contains("imagenes") ->
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY)
            query.contains("mensaje") || query.contains("sms") ->
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)
            query.contains("correo") || query.contains("email") || query.contains("mail") ->
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL)
            query.contains("mapa") || query.contains("maps") ->
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q="))
            query.contains("navegador") || query.contains("chrome") || query.contains("internet") || query.contains("web") ->
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
            query.contains("musica") || query.contains("reproductor") ->
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC)
            query.contains("archivo") || query.contains("files") || query.contains("descarga") ->
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
            else -> null
        }
    }

    private fun startResolvedIntent(context: Context, intent: Intent, appName: String, packageName: String): LaunchResult {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            LaunchResult(
                success = true,
                appName = appName,
                packageName = packageName,
                message = "Aplicación '$appName' ($packageName) iniciada correctamente."
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error starting activity for $appName ($packageName): ${e.message}")
            LaunchResult(
                success = false,
                appName = appName,
                packageName = packageName,
                message = "Error al abrir '$appName': ${e.message}"
            )
        }
    }

    private fun queryInstalledAppsSync(context: Context): List<DeviceApp> {
        return try {
            val pm = context.packageManager
            val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            apps.mapNotNull { info ->
                val pkg = info.packageName ?: return@mapNotNull null
                val label = try {
                    pm.getApplicationLabel(info).toString()
                } catch (e: Exception) {
                    pkg
                }
                val isLaunchable = pm.getLaunchIntentForPackage(pkg) != null
                DeviceApp(
                    packageName = pkg,
                    appName = label,
                    normalizedName = normalizeText(label),
                    isSystemApp = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    isLaunchable = isLaunchable
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
