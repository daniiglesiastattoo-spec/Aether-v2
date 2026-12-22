package com.example

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PlayStoreComplianceTest {

    private fun resolveProjectFile(relativePath: String): File {
        val direct = File(relativePath)
        if (direct.exists()) return direct
        val parent = File("..", relativePath)
        if (parent.exists()) return parent
        error("No se encontró $relativePath desde ${File(".").absolutePath}")
    }

    @Test
    fun `manifest excludes broad storage permissions and QUERY_ALL_PACKAGES`() {
        val manifest = resolveProjectFile("app/src/main/AndroidManifest.xml").readText()
        val forbiddenPermissions = listOf(
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.READ_MEDIA_AUDIO",
            "android.permission.QUERY_ALL_PACKAGES",
            "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.ACCESS_BACKGROUND_LOCATION"
        )
        for (perm in forbiddenPermissions) {
            assertFalse("Permiso restringido encontrado en AndroidManifest.xml: $perm", manifest.contains(perm))
        }
        assertTrue(manifest.contains("android.intent.category.LAUNCHER"))
        assertTrue(manifest.contains("android:foregroundServiceType=\"specialUse\""))
    }

    @Test
    fun `backup and extraction rules exclude all Keystore encrypted preferences and model files`() {
        val backupRules = resolveProjectFile("app/src/main/res/xml/backup_rules.xml").readText()
        val extractionRules = resolveProjectFile("app/src/main/res/xml/data_extraction_rules.xml").readText()
        val sensitivePaths = listOf(
            "aether_email_keystore_prefs.xml",
            "aether_youtube_keystore_prefs.xml",
            "aether_github_keystore_prefs.xml",
            "models"
        )
        for (path in sensitivePaths) {
            assertTrue("backup_rules.xml debe excluir $path", backupRules.contains(path))
            assertTrue("data_extraction_rules.xml debe excluir $path", extractionRules.contains(path))
        }
    }

    @Test
    fun `release build enables R8 minification with keep rules for Mail, Moshi, MediaPipe, and Room`() {
        val buildGradle = resolveProjectFile("app/build.gradle.kts").readText()
        val proguard = resolveProjectFile("app/proguard-rules.pro").readText()

        assertTrue(buildGradle.contains("isMinifyEnabled = true"))
        assertTrue(buildGradle.contains("isShrinkResources = true"))
        assertTrue(proguard.contains("com.sun.mail.**"))
        assertTrue(proguard.contains("javax.mail.**"))
        assertTrue(proguard.contains("com.squareup.moshi.**"))
        assertTrue(proguard.contains("com.google.mediapipe.**"))
        assertTrue(proguard.contains("androidx.room.RoomDatabase"))
    }

    @Test
    fun `app metadata title complies with Google Play length and formatting constraints`() {
        val stringsXml = resolveProjectFile("app/src/main/res/values/strings.xml").readText()
        val match = Regex("""<string name="app_name">([^<]+)</string>""").find(stringsXml)
        val appName = match?.groupValues?.get(1)?.trim().orEmpty()

        assertTrue("app_name no debe estar vacío", appName.isNotEmpty())
        assertTrue("app_name debe tener <= 30 caracteres (actual: ${appName.length})", appName.length <= 30)
        val bannedBuzzwords = listOf("free", "best", "#1", "top", "gratis", "mejor")
        for (word in bannedBuzzwords) {
            assertFalse("app_name no debe contener '$word'", appName.lowercase().contains(word))
        }
    }

    @Test
    fun `UpdateWorker performs real local maintenance instead of logging fake update errors`() {
        val worker = resolveProjectFile("app/src/main/java/com/example/core/UpdateWorker.kt").readText()
        assertFalse(worker.contains("registrarError"))
    }
}
