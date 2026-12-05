package com.example

import android.net.Uri
import com.example.manager.GalleryItem
import com.example.manager.GalleryManager
import com.example.manager.GalleryMediaType
import com.example.manager.GallerySortField
import com.example.manager.GallerySortOrder
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GalleryManagerTest {

    private fun sampleItems(): List<GalleryItem> = listOf(
        GalleryItem(
            id = 1L,
            uri = Uri.parse("content://media/external/images/media/1"),
            displayName = "zeta.jpg",
            folderName = "Screenshots",
            relativePath = "Pictures/Screenshots/",
            sizeBytes = 500_000L,
            dateModifiedSec = 1_700_000_100L,
            mimeType = "image/jpeg",
            mediaType = GalleryMediaType.IMAGE
        ),
        GalleryItem(
            id = 2L,
            uri = Uri.parse("content://media/external/images/media/2"),
            displayName = "alpha.jpg",
            folderName = "Camera",
            relativePath = "DCIM/Camera/",
            sizeBytes = 4_500_000L,
            dateModifiedSec = 1_700_000_300L,
            mimeType = "image/jpeg",
            mediaType = GalleryMediaType.IMAGE
        ),
        GalleryItem(
            id = 3L,
            uri = Uri.parse("content://media/external/video/media/3"),
            displayName = "beta.mp4",
            folderName = "Camera",
            relativePath = "DCIM/Camera/",
            sizeBytes = 12_000_000L,
            dateModifiedSec = 1_700_000_200L,
            mimeType = "video/mp4",
            mediaType = GalleryMediaType.VIDEO,
            durationMs = 65_000L
        )
    )

    @Test
    fun sortAndFilter_sortsByFolderDateSizeAndName() {
        val items = sampleItems()

        val byFolderAsc = GalleryManager.sortAndFilter(items, null, GallerySortField.FOLDER, GallerySortOrder.ASC)
        assertEquals(listOf("Camera", "Camera", "Screenshots"), byFolderAsc.map { it.folderName })

        val byDateDesc = GalleryManager.sortAndFilter(items, null, GallerySortField.DATE, GallerySortOrder.DESC)
        assertEquals(listOf(2L, 3L, 1L), byDateDesc.map { it.id })

        val bySizeDesc = GalleryManager.sortAndFilter(items, null, GallerySortField.SIZE, GallerySortOrder.DESC)
        assertEquals(listOf(3L, 2L, 1L), bySizeDesc.map { it.id })

        val byNameAsc = GalleryManager.sortAndFilter(items, null, GallerySortField.NAME, GallerySortOrder.ASC)
        assertEquals(listOf("alpha.jpg", "beta.mp4", "zeta.jpg"), byNameAsc.map { it.displayName })

        val cameraOnly = GalleryManager.sortAndFilter(items, "Camera", GallerySortField.SIZE, GallerySortOrder.ASC)
        assertEquals(listOf(2L, 3L), cameraOnly.map { it.id })
    }

    @Test
    fun getFolderSummaries_andFormatHelpers_workCorrectly() {
        val summaries = GalleryManager.getFolderSummaries(sampleItems())
        assertEquals(2, summaries.size)
        assertEquals("Camera", summaries[0].folderName)
        assertEquals(2, summaries[0].itemCount)
        assertEquals(16_500_000L, summaries[0].totalSizeBytes)

        assertEquals("512 B", GalleryManager.formatSize(512L))
        assertEquals("01:05", GalleryManager.formatDuration(65_000L))
    }
}
