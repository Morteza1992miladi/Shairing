package com.example

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppPreferencesRepository
import com.example.data.FileStorageHelper
import com.example.model.FileCategory
import com.example.model.SelectedFileItem
import com.example.transfer.TransferCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("SimpleShare", appName)
    }

    @Test
    fun `categorize files accurately by mime and extension`() {
        assertEquals(FileCategory.VIDEO, FileStorageHelper.categorize("video/mp4", "movie.mp4"))
        assertEquals(FileCategory.IMAGE, FileStorageHelper.categorize("image/jpeg", "photo.jpg"))
        assertEquals(FileCategory.ARCHIVE, FileStorageHelper.categorize("application/octet-stream", "backup.zip"))
        assertEquals(FileCategory.DOCUMENT, FileStorageHelper.categorize("application/pdf", "invoice.pdf"))
    }

    @Test
    fun `format bytes and speed cleanly`() {
        assertEquals("1.5 MB", FileStorageHelper.formatBytes(1_572_864L))
        assertEquals("45.0 MB/s", FileStorageHelper.formatSpeed(45.0 * 1024 * 1024))
    }

    @Test
    fun `manifest resolves MainActivity for system share send and send_multiple`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager

        val singleImageIntent = Intent(Intent.ACTION_SEND).apply { type = "image/jpeg" }
        val singleVideoIntent = Intent(Intent.ACTION_SEND).apply { type = "video/mp4" }
        val multipleAnyIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply { type = "*/*" }

        assertTrue(pm.queryIntentActivities(singleImageIntent, 0).any { it.activityInfo.name.endsWith("MainActivity") })
        assertTrue(pm.queryIntentActivities(singleVideoIntent, 0).any { it.activityInfo.name.endsWith("MainActivity") })
        assertTrue(pm.queryIntentActivities(multipleAnyIntent, 0).any { it.activityInfo.name.endsWith("MainActivity") })
    }

    @Test
    fun `extractSharedUris handles single, multiple, and clipData deduplication`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uri1 = Uri.parse("content://media/external/images/media/101")
        val uri2 = Uri.parse("content://media/external/video/media/202")

        val singleIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, uri1)
            clipData = ClipData.newRawUri("photo", uri1)
        }
        assertEquals(listOf(uri1), FileStorageHelper.extractSharedUris(context, singleIntent))

        val multiIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(uri1, uri2))
        }
        assertEquals(listOf(uri1, uri2), FileStorageHelper.extractSharedUris(context, multiIntent))
    }

    @Test
    fun `coordinator enqueueFiles supports adding, deduplicating, and removing items`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val coordinator = TransferCoordinator(context, AppPreferencesRepository(context))
        try {
            val item1 = SelectedFileItem(
                id = "1",
                uri = Uri.parse("content://test/1"),
                name = "clip1.mp4",
                sizeBytes = 1024L,
                mimeType = "video/mp4",
                category = FileCategory.VIDEO
            )
            val item2 = SelectedFileItem(
                id = "2",
                uri = Uri.parse("content://test/2"),
                name = "photo.jpg",
                sizeBytes = 512L,
                mimeType = "image/jpeg",
                category = FileCategory.IMAGE
            )

            val extraItems = (3..12).map { idx ->
                SelectedFileItem(
                    id = idx.toString(),
                    uri = Uri.parse("content://test/$idx"),
                    name = "file_$idx.pdf",
                    sizeBytes = idx * 256L,
                    mimeType = "application/pdf",
                    category = FileCategory.DOCUMENT
                )
            }

            coordinator.enqueueFiles(listOf(item1))
            coordinator.enqueueFiles(listOf(item1, item2))
            coordinator.enqueueFiles(extraItems)
            assertEquals(12, coordinator.queuedFiles.value.size)

            coordinator.removeQueuedFile("1")
            assertEquals(11, coordinator.queuedFiles.value.size)

            coordinator.clearQueuedFiles()
            assertTrue(coordinator.queuedFiles.value.isEmpty())
        } finally {
            coordinator.release()
        }
    }
}
