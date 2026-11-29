package com.kingzcheung.xime.clipboard

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** 存储空间「剪贴板历史」写着不含固定和分组的：只剩分组里的图片时，这一行不该还有大小（平板 11-29）。 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class ClipboardUnkeptImagesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun fixedAndGroupedImagesAreNotCountedAsHistory() {
        val dir = File(context.filesDir, "clipboard_images").apply { mkdirs() }
        listOf("fixed.png", "grouped.png", "history.png").forEach { File(dir, it).writeText("x") }
        val uri = { name: String -> "image:content://${context.packageName}.fileprovider/clipboard_images/$name" }
        context.getSharedPreferences("clipboard_board", Context.MODE_PRIVATE).edit()
            .putStringSet("pins", setOf(uri("fixed.png")))
            .putStringSet("group_members", setOf("g1\t${uri("grouped.png")}", "g1\ttext:12"))
            .commit()
        assertEquals(listOf("history.png"), ClipboardImages.unkeptFiles(context).map { it.name })
    }
}
