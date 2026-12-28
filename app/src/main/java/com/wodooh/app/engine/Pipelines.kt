package com.wodooh.app.engine

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Tools that do not need a network or a model file: they are real image algorithms
 * (white balance, tone curves, local contrast, dark-channel dehazing) run over the
 * full resolution on the CPU.
 */
object Pipelines {

    fun colour(src: Bitmap, strength: Float): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)

        var rs = 0.0; var gs = 0.0; var bs = 0.0; var n = 0
        val step = max(1, (w * h) / 80000)
        var i = 0
        while (i < w * h) {
            val p = px[i]
            rs += (p shr 16) and 0xFF; gs += (p shr 8) and 0xFF; bs += p and 0xFF; n++
            i += step
        }
        if (n == 0) return src.copy(Bitmap.Config.ARGB_8888, false)
        val mr = rs / n; val mg = gs / n; val mb = bs / n
        val target = (mr + mg + mb) / 3.0
        fun gain(m: Double): Double = if (m < 1.0) 1.0 else (1.0 + (target / m - 1.0) * 0.75 * strength).coerceIn(0.8, 1.2)
        val gr = gain(mr); val gg = gain(mg); val gb = gain(mb)

        // tone LUT: gentle S curve, no clipping of highlights
        val lut = IntArray(256)
        for (v in 0 until 256) {
            val x = v / 255.0
            val s = x + (x * x * (3.0 - 2.0 * x) - x) * 0.35 * strength
            lut[v] = (s * 255.0).toInt().coerceIn(0, 255)
        }

        val vib = 0.45 * strength
        val out = IntArray(w * h)
        for (idx in 0 until w * h) {
            val p = px[idx]
            var r = (((p shr 16) and 0xFF) * gr).toInt().coerceIn(0, 255)
            var g = (((p shr 8) and 0xFF) * gg).toInt().coerceIn(0, 255)
            var b = ((p and 0xFF) * gb).toInt().coerceIn(0, 255)
            r = lut[r]; g = lut[g]; b = lut[b]
            // vibrance: push the least saturated channel away from grey, more for muted colours
            val avg = (r + g + b) / 3.0
            val sat = (max(r, max(g, b)) - min(r, min(g, b))) / 255.0
            val k = vib * (1.0 - sat * 0.7)
            r = (avg + (r - avg) * (1.0 + k)).toInt().coerceIn(0, 255)
            g = (avg + (g - avg) * (1.0 + k)).toInt().coerceIn(0, 255)
            b = (avg + (b - avg) * (1.0 + k)).toInt().coerceIn(0, 255)
            out[idx] = (p and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
        }
        return bitmapOf(out, w, h)
    }

    fun contrast(src: Bitmap, strength: Float): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)

        // local mean at a large radius, built by shrinking and growing back: cheap and smooth
        val smallW = max(8, w / 16)
        val smallH = max(8, h / 16)
        val small = Bitmap.createScaledBitmap(src, smallW, smallH, true)
        val smallPx = IntArray(smallW * smallH)
        small.getPixels(smallPx, 0, smallW, 0, 0, smallW, smallH)
        val blur = Bitmap.createScaledBitmap(Bitmap.createBitmap(smallPx, smallW, smallH, Bitmap.Config.ARGB_8888), w, h, true)
        val blurPx = IntArray(w * h)
        blur.getPixels(blurPx, 0, w, 0, 0, w, h)
        if (small !== src) small.recycle()

        val amount = 0.55 * strength
        val curve = 0.30 * strength
        val out = IntArray(w * h)
        for (idx in 0 until w * h) {
            val p = px[idx]
            val q = blurPx[idx]
            var r = (p shr 16) and 0xFF
            var g = (p shr 8) and 0xFF
            var b = p and 0xFF
            val lr = (q shr 16) and 0xFF
            val lg = (q shr 8) and 0xFF
            val lb = q and 0xFF
            r = (r + (r - lr) * amount).toInt().coerceIn(0, 255)
            g = (g + (g - lg) * amount).toInt().coerceIn(0, 255)
            b = (b + (b - lb) * amount).toInt().coerceIn(0, 255)
            val xr = r / 255.0; val xg = g / 255.0; val xb = b / 255.0
            r = ((xr + (xr * xr * (3.0 - 2.0 * xr) - xr) * curve) * 255.0).toInt().coerceIn(0, 255)
            g = ((xg + (xg * xg * (3.0 - 2.0 * xg) - xg) * curve) * 255.0).toInt().coerceIn(0, 255)
            b = ((xb + (xb * xb * (3.0 - 2.0 * xb) - xb) * curve) * 255.0).toInt().coerceIn(0, 255)
            out[idx] = (p and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
        }
        blur.recycle()
        return bitmapOf(out, w, h)
    }

    /**
     * Dark-channel-prior dehazing (He et al.), the standard non-learning method:
     * estimate the atmospheric light, build the transmission map from the dark channel,
     * then invert the haze model. No model file, runs on the full photo.
     */
    fun dehaze(src: Bitmap, strength: Float): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val radius = max(7, min(w, h) / 40)

        // per-pixel minimum across channels, then a separable min filter
        val dark = IntArray(w * h)
        for (i in 0 until w * h) {
            val p = px[i]
            dark[i] = min((p shr 16) and 0xFF, min((p shr 8) and 0xFF, p and 0xFF))
        }
        val tmp = IntArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var m = 255
                val x0 = max(0, x - radius)
                val x1 = min(w - 1, x + radius)
                var xx = x0
                while (xx <= x1) { if (dark[row + xx] < m) m = dark[row + xx]; xx++ }
                tmp[row + x] = m
            }
        }
        val minCh = IntArray(w * h)
        for (x in 0 until w) {
            for (y in 0 until h) {
                var m = 255
                val y0 = max(0, y - radius)
                val y1 = min(h - 1, y + radius)
                var yy = y0
                while (yy <= y1) { val v = tmp[yy * w + x]; if (v < m) m = v; yy++ }
                minCh[y * w + x] = m
            }
        }

        // atmospheric light: average of the brightest 0.1% of the dark channel
        val hist = IntArray(256)
        for (v in minCh) hist[v]++
        val want = max(1, (w * h) / 1000)
        var acc = 0
        var threshold = 255
        for (v in 255 downTo 0) { acc += hist[v]; if (acc >= want) { threshold = v; break } }
        var ar = 0.0; var ag = 0.0; var ab = 0.0; var an = 0
        for (i in 0 until w * h) {
            if (minCh[i] >= threshold) {
                val p = px[i]
                ar += (p shr 16) and 0xFF; ag += (p shr 8) and 0xFF; ab += p and 0xFF; an++
            }
        }
        if (an == 0) an = 1
        val air = (ar / an).coerceAtLeast(1.0)
        val aig = (ag / an).coerceAtLeast(1.0)
        val aib = (ab / an).coerceAtLeast(1.0)

        val omega = 0.85 * strength.coerceIn(0.3f, 1f)
        val t0 = 0.28
        val out = IntArray(w * h)
        for (i in 0 until w * h) {
            val p = px[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val norm = min(min(r / air, g / aig), b / aib)
            var t = 1.0 - omega * norm
            if (t < t0) t = t0
            val nr = ((r - air) / t + air).toInt().coerceIn(0, 255)
            val ng = ((g - aig) / t + aig).toInt().coerceIn(0, 255)
            val nb = ((b - aib) / t + aib).toInt().coerceIn(0, 255)
            out[i] = (p and 0xFF000000.toInt()) or (nr shl 16) or (ng shl 8) or nb
        }
        return bitmapOf(out, w, h)
    }

    /**
     * The measured look of a punchy "AI" enhancement: shadows deepened, midtones lifted,
     * highlights rolled off, saturation pulled back about 10%. It is a named look the user
     * picks, never the default.
     */
    fun cinematic(src: Bitmap, strength: Float): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)

        // control points measured from a reference pair, in 0..1
        val xs = floatArrayOf(0f, 0.12f, 0.25f, 0.45f, 0.70f, 0.88f, 1f)
        val ys = floatArrayOf(0f, 0.05f, 0.16f, 0.52f, 0.82f, 0.90f, 0.94f)
        val lut = IntArray(256)
        for (v in 0 until 256) {
            val x = v / 255f
            var i = 0
            while (i < xs.size - 2 && x > xs[i + 1]) i++
            val t = ((x - xs[i]) / (xs[i + 1] - xs[i])).coerceIn(0f, 1f)
            val smooth = t * t * (3f - 2f * t)
            val y = ys[i] + (ys[i + 1] - ys[i]) * smooth
            val mixed = x + (y - x) * strength
            lut[v] = (mixed * 255f).toInt().coerceIn(0, 255)
        }

        val desat = 0.10f * strength
        val out = IntArray(w * h)
        for (i in 0 until w * h) {
            val p = px[i]
            val r0 = lut[(p shr 16) and 0xFF]
            val g0 = lut[(p shr 8) and 0xFF]
            val b0 = lut[p and 0xFF]
            val luma = (r0 * 77 + g0 * 150 + b0 * 29) shr 8
            val r = (r0 + (luma - r0) * desat).toInt().coerceIn(0, 255)
            val g = (g0 + (luma - g0) * desat).toInt().coerceIn(0, 255)
            val b = (b0 + (luma - b0) * desat).toInt().coerceIn(0, 255)
            out[i] = (p and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
        }
        return bitmapOf(out, w, h)
    }

    private fun bitmapOf(px: IntArray, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(px, 0, w, 0, 0, w, h)
        return bmp
    }
}
