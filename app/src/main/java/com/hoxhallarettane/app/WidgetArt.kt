package com.hoxhallarettane.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import androidx.core.content.res.ResourcesCompat

/** the words of the widgets in the app's letters (Light + ExtraBold with a soft silver shine): Android widgets cannot load own fonts, so they are drawn */
object WidgetArt {
    private const val SILVER = 0xFFBFC4CC.toInt()
    private val STRONG = Regex("^[„“\"(«]*(Allah|Zot|Muhamed|Pejgamber|Аллах|Господар|Мухамед)")

    private fun face(ctx: Context, text: String, bold: Boolean): Typeface {
        val cy = text.any { it in '\u0400'..'\u04FF' }          // Poppins has no Macedonian letters
        val id = if (cy) (if (bold) R.font.montserrat_extrabold else R.font.montserrat_light) else if (bold) R.font.poppins_extrabold else R.font.poppins_light
        return try { ResourcesCompat.getFont(ctx, id) } catch (e: Exception) { null } ?: if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }
    private fun scale(ctx: Context) = ctx.resources.displayMetrics.density
    private fun paint(ctx: Context, text: String, bold: Boolean, px: Float, a: Int = 255) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = face(ctx, text, bold); textSize = px; color = 0xFFFFFFFF.toInt(); alpha = a; letterSpacing = -0.02f }
    private fun shine(p: Paint, top: Float, bottom: Float) { p.shader = LinearGradient(0f, top, 0f, bottom, intArrayOf(-1, -1, SILVER), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP) }

    /** one line of parts, each Light or ExtraBold */
    fun line(ctx: Context, dp: Float, vararg parts: Pair<String, Boolean>): Bitmap {
        val px = dp * scale(ctx); val all = parts.joinToString("") { it.first }
        val ps = parts.map { paint(ctx, all, it.second, px, if (it.second) 255 else 225) }
        val w = parts.indices.map { ps[it].measureText(parts[it].first) }
        val b = Bitmap.createBitmap((w.sum() + 2).toInt().coerceAtLeast(1), (px * 1.3f).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(b); var x = 0f
        parts.indices.forEach { if (parts[it].second) shine(ps[it], px * 0.3f, px * 1.05f); c.drawText(parts[it].first, x, px, ps[it]); x += w[it] }
        return b
    }
    /** "deri në Aksham": the last word strong */
    fun lastBold(ctx: Context, dp: Float, s: String): Bitmap { val i = s.lastIndexOf(' ') + 1; return line(ctx, dp, s.take(i) to false, s.drop(i) to true) }

    /** the six times: hour ExtraBold + minutes Light; the running time stands on a soft light tile */
    fun grid(ctx: Context, s: WidgetData.State, wDp: Float, hDp: Float): Bitmap {
        val d = scale(ctx); val w = wDp * d; val h = hDp * d
        val b = Bitmap.createBitmap(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888); val c = Canvas(b)
        val top = if (s.city.isEmpty() || hDp < 96) 0f else 19 * d
        if (top > 0) { val p = paint(ctx, s.city, false, 12 * d, 225); val cw = p.measureText(s.city); val k = (w * 0.96f / cw).coerceAtMost(1f); p.textSize *= k; c.drawText(s.city, w - 4 * d - cw * k, 12.5f * d, p) }
        val rh = (h - top) / 3; val cw = w / 2; val u = minOf(rh / 38f, cw / 72f).coerceAtMost(1.35f * d)
        for (k in 0..5) {
            val x = (k % 2) * cw; val y = top + (k / 2) * rh; val on = k == s.cur
            if (on) { val r = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x24FFFFFF }; c.drawRoundRect(x + d, y + d, x + cw - d, y + rh - d, 9 * d, 9 * d, r) }
            val hh = s.times[k].substringBefore(':'); val mm = ":" + s.times[k].substringAfter(':'); val y0 = y + rh / 2; val x0 = x + 8 * u
            val pb = paint(ctx, hh, true, 19 * u); shine(pb, y0 - 14 * u, y0 + 2 * u); c.drawText(hh, x0, y0 + 1 * u, pb)
            c.drawText(mm, x0 + pb.measureText(hh), y0 + 1 * u, paint(ctx, mm, on, 19 * u, if (on) 255 else 235))
            val pn = paint(ctx, s.names[k], on, 10.5f * u, if (on) 255 else 205); val nw = pn.measureText(s.names[k]); val mx = cw - 11 * u; if (nw > mx) pn.textSize *= mx / nw
            c.drawText(s.names[k], x0, y0 + 13 * u, pn)
        }
        return b
    }

    private class Bold(val f: Typeface) : MetricAffectingSpan() {
        override fun updateMeasureState(p: TextPaint) { p.typeface = f }
        override fun updateDrawState(p: TextPaint) { p.typeface = f; p.alpha = 255 }
    }
    private fun lines(s: CharSequence, p: TextPaint, w: Int, line: Float) = StaticLayout.Builder.obtain(s, 0, s.length, p, w).setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false)
        .setLineSpacing(0f, line * p.textSize / (p.fontMetrics.descent - p.fontMetrics.ascent)).setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED).setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE).build()

    /** the whole text always fits: biggest letters that have room, balanced close lines in the middle, the key words ExtraBold;
     *  an ayah has its Arabic (the Mushaf letters of res/font/ajete.ttf) above the translation */
    fun ayah(ctx: Context, text: String, wDp: Float, hDp: Float, ar: String = ""): Bitmap {
        val d = scale(ctx); val w = (wDp * d).toInt().coerceAtLeast(50); val h = (hDp * d).toInt().coerceAtLeast(20)
        val sp = SpannableString(text); val bold = face(ctx, text, true)
        val words = Regex("\\S+").findAll(text).toList(); val long = words.maxByOrNull { it.value.length }
        words.filter { it === long || STRONG.containsMatchIn(it.value) }.forEach { sp.setSpan(Bold(bold), it.range.first, it.range.last + 1, 0) }
        val q = if (ar.isEmpty()) null else try { ResourcesCompat.getFont(ctx, R.font.ajete) } catch (e: Exception) { null }
        var dp = if (q == null) 24f else 19f; var l: StaticLayout; var a: StaticLayout?; var gap: Float
        do {
            l = lines(sp, paint(ctx, text, false, dp * d, 240), w, 1.17f)
            a = q?.let { f -> lines(ar, TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = f; textSize = dp * AR * d; color = -1 }, w, 1.5f) }
            gap = if (a == null) 0f else dp * 0.35f * d
            dp -= 0.5f
        } while (l.height + gap + (a?.height ?: 0) > h && dp > 7f)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val ah = a?.height ?: 0
        c.translate(0f, ((h - l.height - gap - ah) / 2f).coerceAtLeast(0f))
        if (a != null) { a.draw(c); c.translate(0f, ah + gap) }
        l.draw(c); return b
    }
    private const val AR = 1.5f          // the Arabic is bigger than the translation
}
