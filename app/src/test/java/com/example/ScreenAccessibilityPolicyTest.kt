package com.example

import com.example.accessibility.ScreenNodeSnapshot
import com.example.accessibility.ScreenReadPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ScreenAccessibilityPolicyTest {

    private fun resolveProjectFile(relativePath: String): File {
        val direct = File(relativePath)
        if (direct.exists()) return direct
        val parent = File("..", relativePath)
        if (parent.exists()) return parent
        error("No se encontró $relativePath desde ${File(".").absolutePath}")
    }

    @Test
    fun `extractSafeTextFromTree strictly ignores isPassword nodes and their subtrees`() {
        val tree = ScreenNodeSnapshot(
            text = null,
            contentDescription = null,
            className = "android.widget.FrameLayout",
            isPassword = false,
            children = listOf(
                ScreenNodeSnapshot(
                    text = "Iniciar sesión en Portal",
                    contentDescription = null,
                    className = "android.widget.TextView",
                    isPassword = false
                ),
                ScreenNodeSnapshot(
                    text = "usuario@ejemplo.com",
                    contentDescription = "Correo electrónico",
                    className = "android.widget.EditText",
                    isPassword = false
                ),
                ScreenNodeSnapshot(
                    text = "MiSecretoSuperPrivado123!",
                    contentDescription = "Campo de contraseña",
                    className = "android.widget.EditText",
                    isPassword = true,
                    children = listOf(
                        ScreenNodeSnapshot(
                            text = "HijoDePasswordSecreto",
                            contentDescription = null,
                            className = "android.widget.TextView",
                            isPassword = false
                        )
                    )
                )
            )
        )

        val result = ScreenReadPolicy.extractSafeTextFromTree(tree)

        assertTrue(result.extractedText.contains("Iniciar sesión en Portal"))
        assertTrue(result.extractedText.contains("usuario@ejemplo.com"))
        assertFalse(result.extractedText.contains("MiSecretoSuperPrivado123!"))
        assertFalse(result.extractedText.contains("HijoDePasswordSecreto"))
        assertFalse(result.extractedText.contains("Campo de contraseña"))
        assertEquals(1, result.passwordNodesSkipped)
    }

    @Test
    fun `shouldFallbackToScreenshot returns true for canvas or sparse text and false for text-rich screens`() {
        val gameCanvasTree = ScreenNodeSnapshot(
            text = null,
            contentDescription = null,
            className = "android.view.SurfaceView",
            isPassword = false,
            children = listOf(
                ScreenNodeSnapshot(
                    text = "Jugar",
                    contentDescription = null,
                    className = "android.widget.Button",
                    isPassword = false
                )
            )
        )
        val sparseExtraction = ScreenReadPolicy.extractSafeTextFromTree(gameCanvasTree)
        assertTrue(ScreenReadPolicy.shouldFallbackToScreenshot(sparseExtraction))

        val richArticleTree = ScreenNodeSnapshot(
            text = null,
            contentDescription = null,
            className = "android.widget.LinearLayout",
            isPassword = false,
            children = listOf(
                ScreenNodeSnapshot("Resumen financiero del trimestre actual", null, "TextView", false),
                ScreenNodeSnapshot("Ingresos totales registrados: 1.420 euros.", null, "TextView", false),
                ScreenNodeSnapshot("Pulsa aquí para ver el desglose completo por categoría.", null, "TextView", false)
            )
        )
        val richExtraction = ScreenReadPolicy.extractSafeTextFromTree(richArticleTree)
        assertFalse(ScreenReadPolicy.shouldFallbackToScreenshot(richExtraction))
    }

    @Test
    fun `blocked apps policy rejects banking, password managers, authenticators, and user-added packages`() {
        val blocked = ScreenReadPolicy.DEFAULT_BLOCKED_PACKAGES + "com.empresa.confidencial"

        assertTrue(ScreenReadPolicy.isPackageBlocked("com.x8bit.bitwarden", blocked))
        assertTrue(ScreenReadPolicy.isPackageBlocked("com.bbva.bbvacontigo", blocked))
        assertTrue(ScreenReadPolicy.isPackageBlocked("com.google.android.apps.authenticator2", blocked))
        assertTrue(ScreenReadPolicy.isPackageBlocked("com.nuevo.mybank.es", blocked))
        assertTrue(ScreenReadPolicy.isPackageBlocked("com.empresa.confidencial", blocked))

        assertFalse(ScreenReadPolicy.isPackageBlocked("com.android.chrome", blocked))
        assertFalse(ScreenReadPolicy.isPackageBlocked("com.whatsapp", blocked))
    }

    @Test
    fun `manifest and accessibility XML declare single on-demand screenshot service without isAccessibilityTool`() {
        val manifestText = resolveProjectFile("app/src/main/AndroidManifest.xml").readText()
        val xmlText = resolveProjectFile("app/src/main/res/xml/aether_accessibility_service.xml").readText()

        // Exactamente un AccessibilityService y con permiso BIND_ACCESSIBILITY_SERVICE
        val bindMatches = Regex("""BIND_ACCESSIBILITY_SERVICE""").findAll(manifestText).count()
        assertEquals(1, bindMatches)
        assertTrue(manifestText.contains(".accessibility.AetherScreenAccessibilityService"))
        assertTrue(manifestText.contains("@xml/aether_accessibility_service"))
        assertTrue(manifestText.contains("android:launchMode=\"singleTop\""))

        // Config XML: puede leer ventana y hacer takeScreenshot (API 30+), SIN isAccessibilityTool="true"
        assertTrue(xmlText.contains("android:canRetrieveWindowContent=\"true\""))
        assertTrue(xmlText.contains("android:canTakeScreenshot=\"true\""))
        assertFalse(xmlText.contains("isAccessibilityTool=\"true\""))
        assertFalse(xmlText.contains("isAccessibilityTool = \"true\""))
    }
}
