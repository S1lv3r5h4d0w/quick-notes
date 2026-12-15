package com.manninghouse.notes

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/** color = null means "Auto" (follows your Material You / dark mode colours). */
data class Style(val color: Int?, val opacity: Int, val textMode: Int, val hasPhoto: Boolean)

/** Per-widget look: background colour, transparency, photo and text colour. */
object WidgetStyle {
    const val TEXT_AUTO = 0
    const val TEXT_LIGHT = 1
    const val TEXT_DARK = 2

    private const val PREFS = "style"
    private const val MAX_PHOTO_SIDE = 640 // keeps the widget update small enough for Android

    private fun prefs(c: Context): SharedPreferences =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun photoFile(c: Context, id: Int) = File(c.filesDir, "bg_$id.jpg")

    fun load(c: Context, id: Int): Style {
        val p = prefs(c)
        val color = if (p.contains("color_$id")) p.getInt("color_$id", 0) else null
        return Style(
            color,
            p.getInt("opacity_$id", 100),
            p.getInt("text_$id", TEXT_AUTO),
            photoFile(c, id).exists()
        )
    }

    fun setColor(c: Context, id: Int, color: Int?) {
        val e = prefs(c).edit()
        if (color == null) e.remove("color_$id") else e.putInt("color_$id", color)
        e.commit()
    }

    fun setOpacity(c: Context, id: Int, opacity: Int) {
        prefs(c).edit().putInt("opacity_$id", opacity.coerceIn(0, 100)).commit()
    }

    fun setTextMode(c: Context, id: Int, mode: Int) {
        prefs(c).edit().putInt("text_$id", mode).commit()
    }

    /** Copies a scaled-down version of the picked photo into the app's private storage. */
    fun savePhoto(c: Context, id: Int, uri: Uri): Boolean {
        return try {
            val source = ImageDecoder.createSource(c.contentResolver, uri)
            val bmp = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val scale = min(1f, MAX_PHOTO_SIDE / max(w, h).toFloat())
                decoder.setTargetSize(max(1, (w * scale).toInt()), max(1, (h * scale).toInt()))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            val tmp = File(c.filesDir, "bg_$id.tmp")
            FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            bmp.recycle()
            tmp.renameTo(photoFile(c, id))
        } catch (e: Exception) {
            false
        }
    }

    fun loadPhoto(c: Context, id: Int): Bitmap? {
        val f = photoFile(c, id)
        if (!f.exists()) return null
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        return BitmapFactory.decodeFile(f.path, opts)
    }

    fun removePhoto(c: Context, id: Int) {
        photoFile(c, id).delete()
    }

    /** Called when a widget is removed from the home screen. */
    fun clear(c: Context, id: Int) {
        prefs(c).edit()
            .remove("color_$id")
            .remove("opacity_$id")
            .remove("text_$id")
            .commit()
        removePhoto(c, id)
    }

    /** true = light text, false = dark text, null = follow system colours. */
    fun lightText(style: Style): Boolean? {
        if (style.textMode == TEXT_LIGHT) return true
        if (style.textMode == TEXT_DARK) return false
        if (style.hasPhoto && style.opacity < 50) return true
        val color = style.color ?: return null
        return Color.luminance(color) < 0.5f
    }
}
