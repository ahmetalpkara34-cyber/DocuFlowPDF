package com.docuflow.pdf.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import java.io.File

enum class ScanFilter { ORIGINAL, ENHANCED, GRAYSCALE, BW }

object ImageUtils {
    fun applyExifRotation(f: File, bmp: Bitmap): Bitmap {
        val deg = runCatching {
            when (ExifInterface(f.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        }.getOrDefault(0)
        return rotate(bmp, deg)
    }

    fun rotate(bmp: Bitmap, deg: Int): Bitmap {
        if (deg % 360 == 0) return bmp
        val m = Matrix().apply { postRotate(deg.toFloat()) }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }

    /** Document-scan style filters. */
    fun filter(src: Bitmap, f: ScanFilter): Bitmap {
        if (f == ScanFilter.ORIGINAL) return src
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val cm = ColorMatrix()
        when (f) {
            ScanFilter.GRAYSCALE -> cm.setSaturation(0f)
            ScanFilter.ENHANCED -> {
                val c = 1.35f; val b = -30f
                cm.set(floatArrayOf(c, 0f, 0f, 0f, b, 0f, c, 0f, 0f, b, 0f, 0f, c, 0f, b, 0f, 0f, 0f, 1f, 0f))
                cm.postConcat(ColorMatrix().apply { setSaturation(1.2f) })
            }
            ScanFilter.BW -> {
                cm.setSaturation(0f)
                val c = 2.6f; val b = -200f
                cm.postConcat(ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, b, 0f, c, 0f, 0f, b, 0f, 0f, c, 0f, b, 0f, 0f, 0f, 1f, 0f)))
            }
            else -> {}
        }
        Canvas(out).drawBitmap(src, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(cm) })
        return out
    }

    /** Crops by relative rectangle (0..1). */
    fun crop(src: Bitmap, l: Float, t: Float, r: Float, b: Float): Bitmap {
        val x = (l * src.width).toInt().coerceIn(0, src.width - 1)
        val y = (t * src.height).toInt().coerceIn(0, src.height - 1)
        val w = ((r - l) * src.width).toInt().coerceIn(1, src.width - x)
        val h = ((b - t) * src.height).toInt().coerceIn(1, src.height - y)
        return Bitmap.createBitmap(src, x, y, w, h)
    }
}
