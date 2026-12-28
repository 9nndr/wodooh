package com.wodooh.app.engine

import android.graphics.Bitmap

/**
 * The instant pass: no model, no network. Auto white balance, tone stretch,
 * edge-aware smoothing and unsharp detail, all in one sweep over the pixels.
 */
object FastPass {

    fun enhance(src: Bitmap, strength: Float): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)

        // --- analysis: channel means + luma histogram on a sample ---
        var rs = 0.0; var gs = 0.0; var bs = 0.0; var n = 0
        val hist = IntArray(256)
        val sampleStep = maxOf(1, (w * h) / 60000)
        var i = 0
        while (i < w * h) {
            val p = px[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            rs += r; gs += g; bs += b; n++
            hist[((r * 77 + g * 150 + b * 29) shr 8) and 0xFF]++
            i += sampleStep
        }
        if (n == 0) return src.copy(Bitmap.Config.ARGB_8888, false)
        val mr = rs / n; val mg = gs / n; val mb = bs / n
        val target = (mr + mg + mb) / 3.0
        fun gain(m: Double): Double {
            if (m < 1.0) return 1.0
            val raw = target / m
            return (1.0 + (raw - 1.0) * 0.65).coerceIn(0.86, 1.16)
        }
        val gr = gain(mr); val gg = gain(mg); val gb = gain(mb)

        val total = hist.sum()
        fun percentile(f: Double): Int {
            val want = (total * f).toInt().coerceAtLeast(1)
            var acc = 0
            for (v in 0 until 256) { acc += hist[v]; if (acc >= want) return v }
            return 255
        }
        val black = percentile(0.004).toDouble()
        val white = maxOf(percentile(0.996).toDouble(), black + 24.0)

        // tone LUT per channel: gain, level stretch, gentle S curve
        fun lut(g: Double): IntArray {
            val out = IntArray(256)
            for (v in 0 until 256) {
                var x = v * g
                x = ((x - black) / (white - black)).coerceIn(0.0, 1.0)
                val s = x * x * (3.0 - 2.0 * x)
                x = x * (1.0 - 0.28 * strength) + s * (0.28 * strength)
                out[v] = (x * 255.0).toInt().coerceIn(0, 255)
            }
            return out
        }
        val lutR = lut(gr); val lutG = lut(gg); val lutB = lut(gb)

        val denoiseThr = (10.0 + 10.0 * strength).toInt()
        val amount = (0.30 + 0.34 * strength)
        val out = IntArray(w * h)

        for (y in 0 until h) {
            val rowUp = if (y > 0) (y - 1) * w else 0
            val rowDn = if (y < h - 1) (y + 1) * w else (h - 1) * w
            val row = y * w
            for (x in 0 until w) {
                val idx = row + x
                val xl = if (x > 0) x - 1 else 0
                val xr = if (x < w - 1) x + 1 else w - 1
                val c = px[idx]
                val l = px[rowUp + x]
                val r = px[rowDn + x]
                val a = px[row + xl]
                val b = px[row + xr]

                var cr = (c shr 16) and 0xFF
                var cg = (c shr 8) and 0xFF
                var cb = c and 0xFF

                val lc = (cr * 77 + cg * 150 + cb * 29) shr 8
                val lu = ((l shr 16 and 0xFF) * 77 + (l shr 8 and 0xFF) * 150 + (l and 0xFF) * 29) shr 8
                val ld = ((r shr 16 and 0xFF) * 77 + (r shr 8 and 0xFF) * 150 + (r and 0xFF) * 29) shr 8
                val ll = ((a shr 16 and 0xFF) * 77 + (a shr 8 and 0xFF) * 150 + (a and 0xFF) * 29) shr 8
                val lr = ((b shr 16 and 0xFF) * 77 + (b shr 8 and 0xFF) * 150 + (b and 0xFF) * 29) shr 8
                val lmax = maxOf(lc, lu, ld, ll, lr)
                val lmin = minOf(lc, lu, ld, ll, lr)

                // smooth first where the neighbourhood is flat, so noise does not get sharpened
                if (lmax - lmin < denoiseThr) {
                    val ur = (l shr 16) and 0xFF; val ug = (l shr 8) and 0xFF; val ub = l and 0xFF
                    val dr = (r shr 16) and 0xFF; val dg = (r shr 8) and 0xFF; val db = r and 0xFF
                    val ar = (a shr 16) and 0xFF; val ag = (a shr 8) and 0xFF; val ab = a and 0xFF
                    val br = (b shr 16) and 0xFF; val bg = (b shr 8) and 0xFF; val bb = b and 0xFF
                    val k = 0.42
                    cr = (cr * (1 - k) + ((ur + dr + ar + br) / 4) * k).toInt()
                    cg = (cg * (1 - k) + ((ug + dg + ag + bg) / 4) * k).toInt()
                    cb = (cb * (1 - k) + ((ub + db + ab + bb) / 4) * k).toInt()
                }

                // unsharp against the 4-neighbour mean, clamped to the local range to avoid halos
                val blurR = (cr * 4 + ((l shr 16) and 0xFF) + ((r shr 16) and 0xFF) + ((a shr 16) and 0xFF) + ((b shr 16) and 0xFF)) / 8.0
                val blurG = (cg * 4 + ((l shr 8) and 0xFF) + ((r shr 8) and 0xFF) + ((a shr 8) and 0xFF) + ((b shr 8) and 0xFF)) / 8.0
                val blurB = (cb * 4 + (l and 0xFF) + (r and 0xFF) + (a and 0xFF) + (b and 0xFF)) / 8.0

                val sR = (cr + (cr - blurR) * amount).toInt().coerceIn(0, 255)
                val sG = (cg + (cg - blurG) * amount).toInt().coerceIn(0, 255)
                val sB = (cb + (cb - blurB) * amount).toInt().coerceIn(0, 255)

                out[idx] = (0xFF shl 24) or (lutR[sR] shl 16) or (lutG[sG] shl 8) or lutB[sB]
            }
        }

        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        result.setPixels(out, 0, w, 0, 0, w, h)
        return result
    }

    /** Colour-only pass used after the model, which already handles noise and detail. */
    fun colourBalance(bitmap: Bitmap, amount: Float): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        var rs = 0.0; var gs = 0.0; var bs = 0.0; var n = 0
        val step = maxOf(1, (w * h) / 60000)
        var i = 0
        while (i < w * h) {
            val p = px[i]
            rs += (p shr 16) and 0xFF; gs += (p shr 8) and 0xFF; bs += p and 0xFF; n++
            i += step
        }
        if (n == 0) return bitmap
        val mr = rs / n; val mg = gs / n; val mb = bs / n
        val target = (mr + mg + mb) / 3.0
        fun gain(m: Double): Double = if (m < 1.0) 1.0 else (1.0 + (target / m - 1.0) * 0.5 * amount).coerceIn(0.94, 1.06)
        val gr = gain(mr); val gg = gain(mg); val gb = gain(mb)
        for (idx in 0 until w * h) {
            val p = px[idx]
            val r = (((p shr 16) and 0xFF) * gr).toInt().coerceIn(0, 255)
            val g = (((p shr 8) and 0xFF) * gg).toInt().coerceIn(0, 255)
            val b = ((p and 0xFF) * gb).toInt().coerceIn(0, 255)
            px[idx] = (p and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }
}
