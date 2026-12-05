package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.FileStorageHelper
import com.example.model.FileCategory
import org.junit.Assert.assertEquals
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
}
