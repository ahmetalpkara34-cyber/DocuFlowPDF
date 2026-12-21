package com.docuflow.pdf.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Finds a sheet of paper in a photo and straightens it.
 * A quad is 8 floats in 0..1 image coordinates: top-left, top-right, bottom-right, bottom-left (x, y each).
 */
object DocDetect {
    val FULL = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)

    fun isFull(q: FloatArray) = q.indices.all { abs(q[it] - FULL[it]) < 0.002f }

    /** Returns the page outline, or null when no clear page stands out from the background. */
    fun detect(src: Bitmap): FloatArray? {
        val scale = 320f / max(src.width, src.height)
        val w = max(8, (src.width * scale).roundToInt()); val h = max(8, (src.height * scale).roundToInt())
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        val px = IntArray(w * h); small.getPixels(px, 0, w, 0, 0, w, h)
        if (small != src) small.recycle()

        // Paper is bright and unsaturated: score each pixel by brightness minus saturation.
        val score = IntArray(w * h)
        for (i in px.indices) {
            val c = px[i]; val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
            val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
            score[i] = ((r * 299 + g * 587 + b * 114) / 1000 - (mx - mn) / 2).coerceIn(0, 255)
        }
        val blurred = boxBlur(score, w, h)
        val t = otsu(blurred)
        val mask = BooleanArray(w * h) { blurred[it] > t }
        open(mask, w, h)

        // Largest bright region.
        val label = IntArray(w * h); var best = 0; var bestSize = 0; var next = 1
        val stack = IntArray(w * h)
        for (s in mask.indices) {
            if (!mask[s] || label[s] != 0) continue
            var sp = 0; stack[sp++] = s; label[s] = next; var n = 0
            while (sp > 0) {
                val p = stack[--sp]; n++
                val x = p % w; val y = p / w
                if (x > 0 && mask[p - 1] && label[p - 1] == 0) { label[p - 1] = next; stack[sp++] = p - 1 }
                if (x < w - 1 && mask[p + 1] && label[p + 1] == 0) { label[p + 1] = next; stack[sp++] = p + 1 }
                if (y > 0 && mask[p - w] && label[p - w] == 0) { label[p - w] = next; stack[sp++] = p - w }
                if (y < h - 1 && mask[p + w] && label[p + w] == 0) { label[p + w] = next; stack[sp++] = p + w }
            }
            if (n > bestSize) { bestSize = n; best = next }
            next++
        }
        val area = w * h
        if (bestSize < area * 0.12 || bestSize > area * 0.985) return null

        // Corners are the extreme points along the two diagonals.
        var tl = 0; var br = 0; var tr = 0; var bl = 0
        var tlv = Int.MAX_VALUE; var brv = Int.MIN_VALUE; var trv = Int.MIN_VALUE; var blv = Int.MAX_VALUE
        for (p in label.indices) {
            if (label[p] != best) continue
            val x = p % w; val y = p / w
            if (x + y < tlv) { tlv = x + y; tl = p }
            if (x + y > brv) { brv = x + y; br = p }
            if (x - y > trv) { trv = x - y; tr = p }
            if (x - y < blv) { blv = x - y; bl = p }
        }
        val q = floatArrayOf(
            (tl % w) / (w - 1f), (tl / w) / (h - 1f), (tr % w) / (w - 1f), (tr / w) / (h - 1f),
            (br % w) / (w - 1f), (br / w) / (h - 1f), (bl % w) / (w - 1f), (bl / w) / (h - 1f)
        )
        // The outline must be a convex quad that covers the region well; otherwise the guess is unreliable.
        if (!convex(q)) return null
        val quadArea = polyArea(q) * area
        if (quadArea < bestSize * 0.85 || quadArea > bestSize * 1.35) return null
        return q
    }

    /** Cuts out [quad] from [src] and maps it onto an upright rectangle. */
    fun warp(src: Bitmap, quad: FloatArray): Bitmap {
        if (isFull(quad)) return src
        val p = FloatArray(8) { if (it % 2 == 0) quad[it] * src.width else quad[it] * src.height }
        fun d(a: Int, b: Int) = hypot(p[a * 2] - p[b * 2], p[a * 2 + 1] - p[b * 2 + 1])
        val outW = max(16f, (d(0, 1) + d(3, 2)) / 2).roundToInt()
        val outH = max(16f, (d(0, 3) + d(1, 2)) / 2).roundToInt()
        val dst = floatArrayOf(0f, 0f, outW.toFloat(), 0f, outW.toFloat(), outH.toFloat(), 0f, outH.toFloat())
        val m = Matrix(); if (!m.setPolyToPoly(p, 0, dst, 0, 4)) return src
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        Canvas(out).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)) }
        return out
    }

    /** The same quad after the image is turned 90° clockwise. */
    fun rotateCw(q: FloatArray): FloatArray {
        fun r(i: Int) = floatArrayOf(1 - q[i * 2 + 1], q[i * 2])
        return r(3) + r(0) + r(1) + r(2)
    }

    private fun polyArea(q: FloatArray): Float {
        var s = 0f
        for (i in 0 until 4) { val j = (i + 1) % 4; s += q[i * 2] * q[j * 2 + 1] - q[j * 2] * q[i * 2 + 1] }
        return abs(s) / 2
    }

    fun convex(q: FloatArray): Boolean {
        var sign = 0
        for (i in 0 until 4) {
            val a = i; val b = (i + 1) % 4; val c = (i + 2) % 4
            val cross = (q[b * 2] - q[a * 2]) * (q[c * 2 + 1] - q[b * 2 + 1]) - (q[b * 2 + 1] - q[a * 2 + 1]) * (q[c * 2] - q[b * 2])
            if (abs(cross) < 1e-6f) return false
            val s = if (cross > 0) 1 else -1
            if (sign == 0) sign = s else if (s != sign) return false
        }
        return true
    }

    private fun boxBlur(a: IntArray, w: Int, h: Int, r: Int = 2): IntArray {
        val tmp = IntArray(a.size); val out = IntArray(a.size)
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0; var n = 0
            for (k in -r..r) { val xx = x + k; if (xx in 0 until w) { s += a[y * w + xx]; n++ } }
            tmp[y * w + x] = s / n
        }
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0; var n = 0
            for (k in -r..r) { val yy = y + k; if (yy in 0 until h) { s += tmp[yy * w + x]; n++ } }
            out[y * w + x] = s / n
        }
        return out
    }

    private fun otsu(a: IntArray): Int {
        val hist = IntArray(256); a.forEach { hist[it]++ }
        val total = a.size; var sum = 0.0; for (i in 0..255) sum += i * hist[i].toDouble()
        var sumB = 0.0; var wB = 0; var best = 0.0; var t = 127
        for (i in 0..255) {
            wB += hist[i]; if (wB == 0) continue
            val wF = total - wB; if (wF == 0) break
            sumB += i * hist[i].toDouble()
            val mB = sumB / wB; val mF = (sum - sumB) / wF
            val between = wB.toDouble() * wF * (mB - mF) * (mB - mF)
            if (between > best) { best = between; t = i }
        }
        return t
    }

    /** Erode then dilate once, to drop thin bright bits that touch the page. */
    private fun open(m: BooleanArray, w: Int, h: Int) {
        fun pass(src: BooleanArray, keep: Boolean): BooleanArray = BooleanArray(src.size) { p ->
            val x = p % w; val y = p / w
            val nb = listOf(p, if (x > 0) p - 1 else p, if (x < w - 1) p + 1 else p, if (y > 0) p - w else p, if (y < h - 1) p + w else p)
            if (keep) nb.all { src[it] } else nb.any { src[it] }
        }
        val e = pass(m, true); val d = pass(e, false)
        d.copyInto(m)
    }
}
