package com.droxm.utilities

import android.graphics.*
import android.graphics.drawable.Drawable

/** Íconos propios del explorador: carpeta (con símbolo o ícono de app), subir y archivo. */
class FileIcon(
    private val folder: Boolean,
    private val label: String = "",
    private val color: Int = 0xFF78909C.toInt(),
    private val badge: Drawable? = null,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(c: Canvas) {
        val b = bounds
        val u = b.width() / 48f
        c.save()
        c.translate(b.left.toFloat(), b.top.toFloat())
        fun rect(l: Float, t: Float, r: Float, bt: Float, col: Int) {
            paint.color = col
            c.drawRoundRect(l * u, t * u, r * u, bt * u, 2 * u, 2 * u, paint)
        }
        if (folder) {
            rect(2f, 6f, 22f, 20f, 0xFFEF6C00.toInt())
            rect(2f, 12f, 46f, 42f, 0xFFFFA726.toInt())
        } else {
            rect(9f, 3f, 39f, 45f, color)
        }
        if (badge != null) {
            badge.setBounds((22 * u).toInt(), (20 * u).toInt(), (42 * u).toInt(), (40 * u).toInt())
            badge.draw(c)
        } else if (label.isNotEmpty()) {
            paint.color = Color.WHITE
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textSize = (if (label.length > 2) 10 else 17) * u
            c.drawText(label, (if (folder) 32 else 24) * u, (if (folder) 33 else 30) * u, paint)
        }
        c.restore()
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
