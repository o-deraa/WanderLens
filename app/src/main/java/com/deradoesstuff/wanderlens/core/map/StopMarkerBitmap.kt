package com.deradoesstuff.wanderlens.core.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface

/**
 * Creates round numbered marker bitmaps for itinerary stops on MapLibre.
 *
 * Drawing the numbered dot on an Android [Canvas] ensures the number is always sharp,
 * bold, and centered, without relying on MapLibre font server glyph downloads.
 */
object StopMarkerBitmap {

    fun create(
        number: Int,
        sizePx: Int = 88,
        fillColor: Int = 0xFF222222.toInt(),
        strokeColor: Int = 0xFFFFFFFF.toInt(),
        textColor: Int = 0xFFFFFFFF.toInt(),
    ): Bitmap {
        val size = sizePx.coerceAtLeast(24)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val center = size / 2f
        val strokeWidth = size * 0.08f
        val radius = center - strokeWidth / 2f - 1f

        // Solid circle fill
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.FILL
        }
        canvas.drawCircle(center, center, radius, bgPaint)

        // Outer stroke
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = strokeColor
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
        }
        canvas.drawCircle(center, center, radius, strokePaint)

        // Centered bold number text
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = size * 0.46f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val textY = center - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(number.toString(), center, textY, textPaint)

        return bitmap
    }
}
