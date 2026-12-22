package com.example

import com.example.manager.AttachedMediaKind
import com.example.manager.MediaAttachmentProcessor
import com.example.manager.OpticalAnalysisResult
import com.example.manager.OpticalDetectionTag
import com.example.manager.OpticalEngineStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaAttachmentProcessorTest {

    @Test
    fun classifyAttachmentHandlesMimeAndOctetStreamFallbacks() {
        assertEquals(
            AttachedMediaKind.IMAGE,
            MediaAttachmentProcessor.classifyAttachment("image/jpeg", "sin_extension")
        )
        assertEquals(
            AttachedMediaKind.VIDEO,
            MediaAttachmentProcessor.classifyAttachment("video/mp4", "clip")
        )
        assertEquals(
            AttachedMediaKind.PDF,
            MediaAttachmentProcessor.classifyAttachment("application/pdf", "manual")
        )

        // Android document providers often return null or application/octet-stream
        assertEquals(
            AttachedMediaKind.IMAGE,
            MediaAttachmentProcessor.classifyAttachment(null, "foto_vacaciones.HEIC")
        )
        assertEquals(
            AttachedMediaKind.IMAGE,
            MediaAttachmentProcessor.classifyAttachment("application/octet-stream", "captura.webp")
        )
        assertEquals(
            AttachedMediaKind.VIDEO,
            MediaAttachmentProcessor.classifyAttachment(null, "grabacion_camara.MP4")
        )
        assertEquals(
            AttachedMediaKind.VIDEO,
            MediaAttachmentProcessor.classifyAttachment("application/octet-stream", "escena.mov")
        )
        assertEquals(
            AttachedMediaKind.PDF,
            MediaAttachmentProcessor.classifyAttachment(null, "informe.pdf")
        )
        assertEquals(
            AttachedMediaKind.OTHER,
            MediaAttachmentProcessor.classifyAttachment("text/plain", "notas.txt")
        )
    }

    @Test
    fun computeVideoSampleTimestampsDistributesKeyframesAcrossDuration() {
        val unknownDuration = MediaAttachmentProcessor.computeVideoSampleTimestampsUs(0L, maxFrames = 5)
        assertEquals(listOf(0L), unknownDuration)

        val shortClip = MediaAttachmentProcessor.computeVideoSampleTimestampsUs(1_000L, maxFrames = 5)
        assertEquals(listOf(0L, 500_000L), shortClip)

        val normalClip = MediaAttachmentProcessor.computeVideoSampleTimestampsUs(20_000L, maxFrames = 5)
        assertEquals(5, normalClip.size)
        assertEquals(normalClip.sorted(), normalClip)
        assertEquals(normalClip.distinct().size, normalClip.size)
        assertTrue(normalClip.first() > 0L)
        assertTrue(normalClip.last() < 20_000_000L)
    }

    @Test
    fun formatTimestampMmSsFormatsMinutesAndSecondsZeroPadded() {
        assertEquals("00:00", MediaAttachmentProcessor.formatTimestampMmSs(0L))
        assertEquals("00:09", MediaAttachmentProcessor.formatTimestampMmSs(9_400L))
        assertEquals("01:05", MediaAttachmentProcessor.formatTimestampMmSs(65_000L))
        assertEquals("12:34", MediaAttachmentProcessor.formatTimestampMmSs(754_000L))
    }

    @Test
    fun buildOfflineVideoSummaryCombinesObjectsScenesAndFallbackReason() {
        val status = OpticalEngineStatus(detectorReady = true, classifierReady = true)
        val frame1 = "00:01" to OpticalAnalysisResult(
            objects = listOf(
                OpticalDetectionTag("persona", "person", 0.91f),
                OpticalDetectionTag("perro", "dog", 0.84f)
            ),
            classifications = listOf(
                OpticalDetectionTag("parque", "park", 0.78f),
                OpticalDetectionTag("persona", "person", 0.70f)
            ),
            telemetrySummary = "iluminación natural equilibrada",
            compactTags = "persona, perro",
            naturalDescription = "",
            engineStatus = status
        )
        val frame2 = "00:14" to OpticalAnalysisResult(
            objects = listOf(
                OpticalDetectionTag("pelota", "sports ball", 0.88f),
                OpticalDetectionTag("perro", "dog", 0.89f)
            ),
            classifications = listOf(
                OpticalDetectionTag("aire libre", "outdoors", 0.81f)
            ),
            telemetrySummary = "escena luminosa exterior",
            compactTags = "pelota, perro",
            naturalDescription = "",
            engineStatus = status
        )

        val offlineSummary = MediaAttachmentProcessor.buildOfflineVideoSummary(
            fileName = "paseo_parque.mp4",
            durationMs = 18_000L,
            widthPx = 1920,
            heightPx = 1080,
            frameAnalyses = listOf(frame1, frame2),
            fallbackReason = null
        )

        assertTrue(offlineSummary.contains("modo offline"))
        assertTrue(offlineSummary.contains("paseo_parque.mp4"))
        assertTrue(offlineSummary.contains("duración 00:18"))
        assertTrue(offlineSummary.contains("resolución 1920×1080"))
        assertTrue(offlineSummary.contains("2 fotogramas analizados"))
        assertTrue(offlineSummary.contains("persona (91%)"))
        assertTrue(offlineSummary.contains("perro (89%)"))
        assertTrue(offlineSummary.contains("pelota (88%)"))
        assertTrue(offlineSummary.contains("[00:01]"))
        assertTrue(offlineSummary.contains("[00:14]"))
        assertFalse(offlineSummary.contains("respaldo automático"))

        val rateLimitedSummary = MediaAttachmentProcessor.buildOfflineVideoSummary(
            fileName = "paseo_parque.mp4",
            durationMs = 18_000L,
            widthPx = 1280,
            heightPx = 720,
            frameAnalyses = listOf(frame1),
            fallbackReason = "Gemini saturado (429), se usó análisis óptico local."
        )
        assertTrue(rateLimitedSummary.contains("respaldo automático"))
        assertTrue(rateLimitedSummary.contains("Gemini saturado (429)"))
    }
}
