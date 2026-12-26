package com.senidu.cinematicscroll.render

import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import androidx.core.content.res.ResourcesCompat
import com.senidu.cinematicscroll.Block
import com.senidu.cinematicscroll.DESIGN_WIDTH
import com.senidu.cinematicscroll.Look
import com.senidu.cinematicscroll.Rich
import com.senidu.cinematicscroll.Story
import com.senidu.cinematicscroll.Style
import java.io.File

/**
 * The laid out story, always in design pixels. The preview and the video both draw this,
 * so line breaks are the same in both.
 */
class StoryArt private constructor(
    private val items: List<Item>, val height: Float, val look: Look, private val pictures: List<File>,
) {
    private class Item(val y: Float, val height: Float, val draw: (Canvas) -> Unit)

    /** Draws the story without its background, with [top] at the canvas's top edge. */
    fun draw(canvas: Canvas, top: Float, visibleHeight: Float) {
        for (item in items) {
            // Sinhala vowel signs can reach outside the line box, so keep a margin.
            if (item.y + item.height < top - MARGIN || item.y > top + visibleHeight + MARGIN) continue
            canvas.save()
            canvas.translate((DESIGN_WIDTH - WIDTH) / 2f, item.y - top)
            item.draw(canvas)
            canvas.restore()
        }
    }

    /** Reads pictures from storage early, so that scrolling does not wait for them. */
    fun warmUp() = pictures.forEach { Pictures.load(it) }

    /** A still picture for cards: the start of the story in a 3:4 frame. The canvas uses design pixels. */
    fun drawPoster(canvas: Canvas) {
        val room = POSTER_HEIGHT - height
        draw(canvas, if (room > 160f) -room / 2 else -80f, POSTER_HEIGHT)
    }

    /** Fonts without their own bold file are thickened by Android. */
    private class BoldSpan(private val face: Typeface, private val thicken: Boolean) : MetricAffectingSpan() {
        override fun updateMeasureState(paint: TextPaint) = updateDrawState(paint)
        override fun updateDrawState(paint: TextPaint) {
            paint.typeface = face
            paint.isFakeBoldText = thicken
        }
    }

    private class SlantSpan : MetricAffectingSpan() {
        override fun updateMeasureState(paint: TextPaint) = updateDrawState(paint)
        override fun updateDrawState(paint: TextPaint) {
            paint.textSkewX = -0.2f
        }
    }

    companion object {
        const val POSTER_HEIGHT = DESIGN_WIDTH * 4f / 3f
        private const val MARGIN = 100f
        private const val WIDTH = (DESIGN_WIDTH * 0.88f).toInt()

        /** [folder] holds the story's pictures. */
        fun create(context: Context, story: Story, folder: File): StoryArt {
            val regular = ResourcesCompat.getFont(context, story.font.regular) ?: Typeface.DEFAULT
            val bold = ResourcesCompat.getFont(context, story.font.bold) ?: Typeface.DEFAULT_BOLD
            val noBoldFile = story.font.bold == story.font.regular
            val items = mutableListOf<Item>()
            val pictures = mutableListOf<File>()
            var y = 0f

            fun addText(rich: Rich, face: Typeface, size: Float, color: Int, spacing: Float, after: Float) {
                val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG or TextPaint.SUBPIXEL_TEXT_FLAG)
                paint.typeface = face
                paint.textSize = size
                paint.color = color
                val text = SpannableString(rich.text)
                for (span in rich.spans) {
                    val look = when (span.style) {
                        Style.Bold -> BoldSpan(bold, noBoldFile)
                        Style.Italic -> SlantSpan()
                        Style.Heading -> continue
                    }
                    text.setSpan(look, span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, WIDTH)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setLineSpacing(0f, spacing)
                    .setIncludePad(true)
                    .build()
                items += Item(y, layout.height.toFloat(), layout::draw)
                y += layout.height + after
            }

            fun addPicture(picture: Block.Picture) {
                val file = File(folder, picture.file)
                val height = WIDTH * picture.height / picture.width.toFloat()
                pictures += file
                y += 20f
                items += Item(y, height) { canvas ->
                    Pictures.load(file)?.let { bitmap ->
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                        paint.shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                            setLocalMatrix(Matrix().apply { setScale(WIDTH / bitmap.width.toFloat(), height / bitmap.height) })
                        }
                        canvas.drawRoundRect(0f, 0f, WIDTH.toFloat(), height, 24f, 24f, paint)
                    }
                }
                y += height + 46f
            }

            if (story.title.isNotBlank()) addText(Rich(story.title.trim()), bold, 84f, story.look.title, 1.1f, 56f)
            for (block in story.blocks) when (block) {
                is Block.Picture -> addPicture(block)
                is Block.Text -> if (block.rich.text.isNotBlank()) for (paragraph in block.rich.paragraphs()) {
                    val line = paragraph.trimmed()
                    if (line.text.isEmpty()) y += 28f
                    else if (line.spans.any { it.style == Style.Heading }) {
                        y += 24f
                        addText(line, bold, 62f, story.look.title, 1.15f, 30f)
                    } else addText(line, regular, 46f, story.look.text, 1.25f, 26f)
                }
            }
            return StoryArt(items, y, story.look, pictures)
        }
    }
}
