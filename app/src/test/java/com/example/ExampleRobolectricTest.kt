package com.example

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.FileStorageHelper
import com.example.model.FileCategory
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
}
