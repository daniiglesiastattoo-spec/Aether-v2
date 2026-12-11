package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class CiManifestAndReleaseAcceptanceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun resolveProjectRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        repeat(4) {
            if (dir != null && File(dir, ".github/immutable_core_manifest.sha256").exists()) {
                return dir!!
            }
            dir = dir?.parentFile
        }
        error("No se encontró la raíz del proyecto con .github/immutable_core_manifest.sha256")
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
        return digest.joinToString("") { "%02x".format(it) }
    }

    @Test
    fun criterion6_realCoreManifestMatchesDisk_andTamperFailsCiUnlessApproved() {
        val root = resolveProjectRoot()
        val script = File(root, ".github/scripts/verify_immutable_core.py")
        val manifest = File(root, ".github/immutable_core_manifest.sha256")
        assertTrue(script.exists())
        assertTrue(manifest.exists())

        // 1. Verificar repositorio real actual sin alteraciones
        val realProc = ProcessBuilder(
            "python3",
            script.absolutePath,
            "--repo-root",
            root.absolutePath,
            "--manifest",
            manifest.absolutePath,
            "--core-approved",
            "false"
        ).redirectErrorStream(true).start()
        val realOut = realProc.inputStream.bufferedReader().readText()
        assertEquals("El manifiesto real debe coincidir con disco: $realOut", 0, realProc.waitFor())
        assertTrue(realOut.contains("OK:"))

        // 2. Clonar mini-copia del núcleo en directorio temporal y simular un PR que altera ApprovalManager sin etiqueta
        val simRoot = tempFolder.newFolder("sim_repo")
        val manifestLines = manifest.readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertTrue("El manifiesto debe proteger al menos 10 archivos", manifestLines.size >= 10)
        manifestLines.forEach { line ->
            val parts = line.trim().split(Regex("\\s+"), limit = 2)
            val src = File(root, parts[1])
            val dst = File(simRoot, parts[1])
            dst.parentFile?.mkdirs()
            dst.writeBytes(src.readBytes())
            assertEquals(parts[0], sha256(dst))
        }
        val simManifest = File(simRoot, ".github/immutable_core_manifest.sha256")
        simManifest.parentFile?.mkdirs()
        simManifest.writeText(manifest.readText())

        // Alterar un archivo del núcleo inmutable sin autorización
        val coreFile = File(simRoot, "app/src/main/java/com/example/evolution/SelfEditPipeline.kt")
        coreFile.appendText("\n// unauthorized bypass\n")

        val unapprovedProc = ProcessBuilder(
            "python3",
            script.absolutePath,
            "--repo-root",
            simRoot.absolutePath,
            "--manifest",
            simManifest.absolutePath,
            "--core-approved",
            "false"
        ).redirectErrorStream(true).start()
        val unapprovedOut = unapprovedProc.inputStream.bufferedReader().readText()
        assertNotEquals("Alteración sin etiqueta debe fallar CI (exit != 0)", 0, unapprovedProc.waitFor())
        assertTrue(unapprovedOut.contains("BLOQUEO CI"))

        // Con etiqueta humana 'core-change-approved' -> pasa el gate del script (sujeto a revisión CODEOWNERS en GitHub)
        val approvedProc = ProcessBuilder(
            "python3",
            script.absolutePath,
            "--repo-root",
            simRoot.absolutePath,
            "--manifest",
            simManifest.absolutePath,
            "--core-approved",
            "true"
        ).redirectErrorStream(true).start()
        val approvedOut = approvedProc.inputStream.bufferedReader().readText()
        assertEquals("Con autorización explícita humana debe permitir continuar: $approvedOut", 0, approvedProc.waitFor())
        assertTrue(approvedOut.contains("AUTORIZADO"))
    }

    @Test
    fun criterion7_releaseWorkflowEnforcesMonotonicVersionCodeAndFixedSigningConfig() {
        val root = resolveProjectRoot()
        val buildGradle = File(root, "app/build.gradle.kts").readText()
        val workflow = File(root, ".github/workflows/aether-ci-cd.yml").readText()
        val codeowners = File(root, ".github/CODEOWNERS").readText()

        // applicationId fijo y firma release con variables de entorno del keystore fijo
        assertTrue(buildGradle.contains("applicationId = \"com.daniiglesias.aether.app\""))
        assertTrue(buildGradle.contains("keyAlias = \"upload\""))
        assertTrue(buildGradle.contains("providers.gradleProperty(\"versionCode\")"))
        assertTrue(buildGradle.contains("maxOf(181, ciVersionCode ?: 181)"))

        // Monotonía en workflow: BASE_FLOOR + GITHUB_RUN_NUMBER crece estrictamente por ejecución
        assertTrue(workflow.contains("BASE_FLOOR=181"))
        assertTrue(workflow.contains("MONO_CODE=\$((BASE_FLOOR + GITHUB_RUN_NUMBER))"))
        assertTrue(workflow.contains("jarsigner -verify -strict"))
        assertTrue(workflow.contains("r0adkll/upload-google-play@v1"))
        assertTrue(workflow.contains("track: internal"))
        assertFalse(workflow.contains("pulls/merge"))

        // CODEOWNERS protege núcleo inmutable, .github y firma
        assertTrue(codeowners.contains("/.github/ @DaniIglesias"))
        assertTrue(codeowners.contains("/app/build.gradle.kts @DaniIglesias"))
        assertTrue(codeowners.contains("/app/src/main/java/com/example/evolution/GitHubPrPublisher.kt @DaniIglesias"))
    }
}
