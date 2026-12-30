package com.phoneuse.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.phoneuse.agent.MarkLayout
import com.phoneuse.agent.ScreenMark

/** Draws Set-of-Mark labels (see [MarkLayout]) onto a screenshot, in place. */
object MarkPainter {
    /** Outline and tag colours, cycled by element number so neighbours differ. */
    private val COLORS = intArrayOf(
        Color.rgb(230, 25, 75), Color.rgb(0, 130, 200), Color.rgb(60, 160, 60), Color.rgb(245, 130, 48),
        Color.rgb(145, 30, 180), Color.rgb(0, 128, 128), Color.rgb(170, 110, 40), Color.rgb(128, 0, 0),
    )

    /**
     * Ticks with their screen pixels along the top and left edges. The picture is smaller than the screen it shows, so a
     * point read off the picture alone lands somewhere else.
     */
    fun ruler(bitmap: Bitmap, scale: Float) {
        if (!bitmap.isMutable || scale <= 0f) return
        val canvas = Canvas(bitmap)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = MarkLayout.textSize(bitmap.width, bitmap.height) * 0.72f
        }
        val back = Paint().apply { color = Color.argb(150, 0, 0, 0) }
        val h = text.textSize * 1.2f
        for (at in MarkLayout.ruler((bitmap.width / scale).toInt())) {
            val x = at * scale
            val w = text.measureText(at.toString())
            canvas.drawRect(x, 0f, x + w + 5f, h, back)
            canvas.drawRect(x, 0f, x + 1.5f, h * 1.6f, text)
            canvas.drawText(at.toString(), x + 3f, h * 0.85f, text)
        }
        for (at in MarkLayout.ruler((bitmap.height / scale).toInt())) {
            val y = at * scale
            val w = text.measureText(at.toString())
            canvas.drawRect(0f, y, w + 5f, y + h, back)
            canvas.drawRect(0f, y, w + 9f, y + 1.5f, text)
            canvas.drawText(at.toString(), 2f, y + h * 0.9f, text)
        }
    }

    fun closeUps(picture: Bitmap, marks: List<ScreenMark>, scale: Float): List<MarkLayout.CloseUp> {
        val text = Paint().apply {
            textSize = MarkLayout.textSize(picture.width, picture.height)
            isFakeBoldText = true
        }
        return MarkLayout.closeUps(marks, scale, picture.width, picture.height) { text.measureText(it) }
    }

    /** [picture] with [icons], cut from the full-size [screen], beside it. */
    fun beside(picture: Bitmap, screen: Bitmap, icons: List<MarkLayout.CloseUp>): Bitmap {
        val size = MarkLayout.textSize(picture.width, picture.height)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size
            isFakeBoldText = true
        }
        val heading = Paint(text).apply { textSize = size * 0.72f }
        val right = maxOf(icons.maxOf { it.icon.right }, picture.width + size + heading.measureText(HEADING)) + size / 2
        val out = Bitmap.createBitmap(right.toInt(), picture.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.rgb(40, 40, 40))
        canvas.drawBitmap(picture, 0f, 0f, null)
        canvas.drawText(HEADING, picture.width + size / 2, size * 1.4f, heading)
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
        for (i in icons) {
            canvas.drawText(i.index.toString(), i.textX, (i.icon.top + i.icon.bottom) / 2 + size / 3, text)
            canvas.drawBitmap(
                screen, Rect(i.from.left, i.from.top, i.from.right, i.from.bottom),
                RectF(i.icon.left, i.icon.top, i.icon.right, i.icon.bottom), smooth,
            )
        }
        return out
    }

    private const val HEADING = "enlarged"

    /** [scale]: bitmap pixels per display pixel (the shot may have been scaled down). */
    fun paint(bitmap: Bitmap, marks: List<ScreenMark>, scale: Float, untagged: Set<Int> = emptySet()) {
        if (!bitmap.isMutable) return
        val canvas = Canvas(bitmap)
        val textSize = MarkLayout.textSize(bitmap.width, bitmap.height)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.textSize = textSize
            isFakeBoldText = true
        }
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = maxOf(1.5f, textSize / 9)
        }
        val fill = Paint().apply { style = Paint.Style.FILL }
        val tags = MarkLayout.place(marks, scale, bitmap.width, bitmap.height) { text.measureText(it) }
        for (t in tags) {
            val c = COLORS[t.index % COLORS.size]
            outline.color = c
            canvas.drawRect(RectF(t.box.left, t.box.top, t.box.right, t.box.bottom), outline)
        }
        // Tags after all outlines, so no outline crosses a number.
        for (t in tags) {
            if (t.index in untagged) continue
            fill.color = COLORS[t.index % COLORS.size]
            canvas.drawRect(RectF(t.tag.left, t.tag.top, t.tag.right, t.tag.bottom), fill)
            canvas.drawText(t.label, t.tag.left + t.pad, t.tag.bottom - t.pad - text.descent() / 2, text)
        }
    }
}
