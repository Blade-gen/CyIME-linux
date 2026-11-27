package com.kingzcheung.xime.ui.render

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.ui.keyboard.CandidateItem
import com.kingzcheung.xime.ui.keyboard.LocalLearnedMarkPen
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 学过的词的标记（用户 11-19：不要影响正常候选间的宽度；11-27：不要跟这个词重叠，笔／点自己选）：
 * 标记在字的右边外面、空出一点，不往字里挪；候选右边的留白不够才加宽，点最多加 2dp。
 * 设了 CYIME_RENDER_OUT=<目录> 时出图 candidate-learned-mark.png（上一行点，下一行笔）。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w600dp-h400dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CandidateLearnedMarkTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun markStaysOutsideTheTextAndInsideTheCandidate() {
        rule.setContent {
            Column(Modifier.background(Color.White).padding(8.dp).testTag("strip")) {
                for (pen in listOf(false, true)) {
                    val p = if (pen) "pen" else "dot"
                    CompositionLocalProvider(LocalLearnedMarkPen provides pen) {
                        Row {
                            CandidateItem("测试", if (pen) 10 else 0, {}, Color.Black, learned = true, fontSize = 20.sp, modifier = Modifier.testTag("learned-$p"))
                            Spacer(Modifier.width(4.dp))
                            CandidateItem("测试", 1, {}, Color.Black, fontSize = 20.sp, modifier = Modifier.testTag("plain-$p"))
                            Spacer(Modifier.width(4.dp))
                            CandidateItem("你好", if (pen) 12 else 2, {}, Color.Black, comment = "hello", learned = true, fontSize = 20.sp, modifier = Modifier.testTag("comment-$p"))
                            Spacer(Modifier.width(4.dp))
                            CandidateItem("你好", 3, {}, Color.Black, comment = "hello", fontSize = 20.sp, modifier = Modifier.testTag("comment-plain-$p"))
                        }
                    }
                }
            }
        }
        val px = rule.activity.resources.displayMetrics.density
        for ((pen, i) in listOf(false to 0, true to 10)) {
            val p = if (pen) "pen" else "dot"
            val learned = rule.onNodeWithTag("learned-$p").fetchSemanticsNode().boundsInRoot
            val plain = rule.onNodeWithTag("plain-$p").fetchSemanticsNode().boundsInRoot
            val mark = rule.onNodeWithTag("candidate-learned:$i", true).fetchSemanticsNode().boundsInRoot
            // 两个候选字一样：有标记的那个，字的右边 = 左边 + 没标记那个的宽 − 右留白 4dp。
            val textRight = learned.left + plain.width - 4 * px
            // 笔的图标框左边有 1/8 是空的（看得见的笔从这之后开始）。
            val inset = if (pen) mark.width / 8f else 0f
            assertTrue("$p 不压字：$mark / 字右边 $textRight", mark.left + inset >= textRight + 1.5f * px - 0.5f)
            assertTrue("$p 在候选范围里：$mark / $learned", mark.right - inset <= learned.right + 0.5f)
            assertTrue("$p 在上半截", mark.bottom <= learned.center.y)
            if (!pen) assertTrue("点最多加宽 2dp：${learned.width} / ${plain.width}", learned.width - plain.width <= 2 * px + 0.5f)
            // 后面跟拼音时整个让出来：比没标记的同一个候选宽出标记那么多，拼音不压标记。
            val withComment = rule.onNodeWithTag("comment-$p").fetchSemanticsNode().boundsInRoot
            val commentPlain = rule.onNodeWithTag("comment-plain-$p").fetchSemanticsNode().boundsInRoot
            val markWithComment = rule.onNodeWithTag("candidate-learned:${i + 2}", true).fetchSemanticsNode().boundsInRoot
            assertTrue("$p 拼音让出标记", withComment.width - commentPlain.width >= markWithComment.width - 2 * inset - 0.5f)
        }
        System.getenv("CYIME_RENDER_OUT")?.let { out ->
            val root = rule.activity.window.decorView
            val full = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            rule.runOnIdle { root.draw(Canvas(full)) }
            val box = rule.onNodeWithTag("strip").fetchSemanticsNode().boundsInWindow
            val bmp = Bitmap.createBitmap(full, box.left.toInt(), box.top.toInt(), box.width.toInt(), box.height.toInt())
            File(out, "candidate-learned-mark.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
