package com.kingzcheung.xime.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.AnimationDrawable
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.settings.BackgroundConfig
import com.kingzcheung.xime.settings.SchemaManager
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Base64

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyboardGifTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dir get() = File(SchemaManager.getRimeDir(context), "themes")
    private val picked get() = File(context.cacheDir, "picked.bin")
    // 两帧，红、蓝各 100 ms。相册没有给扩展名。
    private val gif = Base64.getDecoder().decode(
        "R0lGODlhAQABAIAAAP8AAAAA/yH/C05FVFNDQVBFMi4wAwEAAAAh+QQACgAAACwAAAAAAQABAAACAkQBACH5BAAKAAAALAAAAAABAAEAAAICTAEAOw==")

    @After fun clear() {
        picked.delete()
        CustomImageTheme.clearSlides(context)
        CustomImageTheme.delete(context)
    }

    @Test fun mainAndPromotedSlideKeepBothFrames() {
        picked.writeBytes(gif)
        val src = CustomImageTheme.importImage(context, Uri.fromFile(picked))
        assertTrue(src.endsWith(".gif"))
        assertArrayEquals(gif, themeImageFile(context, src)!!.readBytes())
        CustomImageTheme.commit(context, src, "mint_green", ThemeImagePlacement.DEFAULT)
        assertEquals(1, CustomImageTheme.addSlides(context, listOf(Uri.fromFile(picked))))
        assertTrue(CustomImageTheme.promoteNextSlide(context))
        val promoted = CustomImageTheme.imageSource(context)!!
        assertTrue(promoted.endsWith(".gif"))
        assertArrayEquals(gif, themeImageFile(context, promoted)!!.readBytes())
        assertNull(themeImageFile(context, src))
        assertEquals(1, dir.listFiles()!!.count { it.name.startsWith("custom-keyboard-bg-") })
    }

    @Test fun failedGifImportLeavesExistingJpegIntact() {
        val photo = Bitmap.createBitmap(12, 8, Bitmap.Config.ARGB_8888)
        picked.outputStream().use { photo.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val src = CustomImageTheme.importImage(context, Uri.fromFile(picked))
        assertTrue(src.endsWith(".jpg"))
        assertArrayEquals(byteArrayOf(0xff.toByte(), 0xd8.toByte()), themeImageFile(context, src)!!.readBytes().copyOf(2))
        CustomImageTheme.commit(context, src, "mint_green", ThemeImagePlacement.DEFAULT)
        picked.writeBytes(gif.copyOf(10))
        assertTrue(runCatching { CustomImageTheme.importImage(context, Uri.fromFile(picked)) }.isFailure)
        assertEquals(src, CustomImageTheme.imageSource(context))
        assertFalse(dir.listFiles()!!.any { it.extension == "gif" })
    }

    @Test fun drawFramesWithPlacementAndDetachCallbacksWhenHidden() {
        // 固定选帧，避免本地软件画布依赖 Android RenderThread 的播放时钟。
        val drawable = AnimationDrawable().apply {
            addFrame(ColorDrawable(Color.Red.toArgb()), 100)
            addFrame(ColorDrawable(Color.Blue.toArgb()), 100)
        }
        val player = KeyboardGif("test.gif", drawable)
        val bg = BackgroundConfig(type = "image", src = player.src, fit = "contain", alignX = 1f)
        val bitmap = Bitmap.createBitmap(240, 120, Bitmap.Config.ARGB_8888)
        player.start()
        assertTrue(drawable.isRunning)
        listOf(Color.Red, Color.Blue).forEachIndexed { index, colour ->
            drawable.selectDrawable(index)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), Size(240f, 120f)) {
                player.draw(this, bg, Color.Black, size.width, size.height)
            }
            assertEquals(Color.Black.toArgb(), bitmap.getPixel(10, 60))
            assertEquals(colour.toArgb(), bitmap.getPixel(180, 60))
            System.getenv("CYIME_RENDER_OUT")?.takeIf { it.isNotBlank() }?.let { out ->
                File(out, "keyboard-gif-frame-$index.png").apply { parentFile!!.mkdirs() }
                    .outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        player.stop()
        assertFalse(drawable.isRunning)
        assertNull(drawable.callback)
        player.start()
        assertTrue(drawable.isRunning)
        player.stop()
    }
}
