package dev.pycode.app

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import kotlin.math.*
import kotlin.random.Random

/** A quiet, realistic night sky: Milky Way, fine stars and sunlit planets on slow orbits. */
class SpaceView(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var sky: Bitmap? = null
    // orbit (share of width), radius (dp), speed, light color, dark color
    private class Planet(val o: Float, val r: Float, val v: Float, val light: Int, val dark: Int)
    private val planets = listOf(
        Planet(.08f, 2f, 1.6f, 0xFFC9C2BA.toInt(), 0xFF3A3532.toInt()), Planet(.12f, 3f, 1.2f, 0xFFF1D9A7.toInt(), 0xFF5A4322.toInt()),
        Planet(.17f, 3.4f, 1f, 0xFF7FB4FF.toInt(), 0xFF0B1E4A.toInt()), Planet(.22f, 2.6f, .8f, 0xFFE58A62.toInt(), 0xFF46180C.toInt()),
        Planet(.30f, 8f, .45f, 0xFFEBD3B4.toInt(), 0xFF4A3424.toInt()), Planet(.39f, 6.5f, .32f, 0xFFEFDDAE.toInt(), 0xFF4C4025.toInt()),
        Planet(.46f, 4.6f, .22f, 0xFFBDEFF2.toInt(), 0xFF17444E.toInt()), Planet(.53f, 4.4f, .17f, 0xFF7C93F5.toInt(), 0xFF101A52.toInt()))

    private fun glow(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        p.shader = RadialGradient(x, y, r, color, color and 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, p); p.shader = null
    }

    /** Drawn once: nebula clouds and thousands of stars, denser along the Milky Way. */
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w == 0 || h == 0) return
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val rnd = java.util.Random(7)
        c.drawColor(0xFF020308.toInt())
        fun band(k: Float, spread: Float) = Pair(k * w + rnd.nextGaussian().toFloat() * spread, h * (.85f - .65f * k) + rnd.nextGaussian().toFloat() * spread)
        val clouds = intArrayOf(0x122F4A8A, 0x0E6A4A8C, 0x0C8A6A55, 0x0E3A6C86)
        repeat(90) { val (x, y) = band(rnd.nextFloat(), w * .08f); glow(c, x, y, w * (.05f + .14f * rnd.nextFloat()), clouds[rnd.nextInt(4)]) }
        val tints = intArrayOf(0xFFFFFF, 0xCFE0FF, 0xFFF0D8, 0xFFD2B0)
        fun star(x: Float, y: Float) {
            val size = rnd.nextFloat()
            p.color = tints[rnd.nextInt(4)] or ((60 + rnd.nextInt(150)) shl 24)
            c.drawCircle(x, y, (.25f + size * size * size * .9f) * d, p)
        }
        repeat(1400) { val (x, y) = band(rnd.nextFloat(), w * .12f); star(x, y) }
        repeat(600) { star(rnd.nextFloat() * w, rnd.nextFloat() * h) }
        repeat(9) { val x = rnd.nextFloat() * w; val y = rnd.nextFloat() * h; glow(c, x, y, 5 * d, 0x66BFD4FF); p.color = Color.WHITE; c.drawCircle(x, y, 1.1f * d, p) }
        sky = b
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val t = SystemClock.uptimeMillis() / 1000f
        sky?.let { c.drawBitmap(it, 0f, 0f, null) }
        val cx = w * .72f; val cy = h * .15f
        c.save(); c.rotate(-18f, cx, cy)
        glow(c, cx, cy, 55 * d, 0x66FF9A20); glow(c, cx, cy, 24 * d, 0xEEFFC850.toInt())
        p.shader = RadialGradient(cx, cy, 10 * d, intArrayOf(Color.WHITE, 0xFFFFE9A0.toInt(), 0xFFFF9D25.toInt()), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, 10 * d, p); p.shader = null
        planets.forEachIndexed { i, q ->
            val o = q.o * w
            p.style = Paint.Style.STROKE; p.strokeWidth = d * .5f; p.color = 0x18FFFFFF
            c.drawOval(cx - o, cy - o * .4f, cx + o, cy + o * .4f, p); p.style = Paint.Style.FILL
            val a = t * q.v * .12f + i * 2.1f
            val x = cx + o * cos(a); val y = cy + o * .4f * sin(a); val r = q.r * d
            // the side facing the sun is lit
            val len = hypot(cx - x, cy - y).coerceAtLeast(1f)
            p.color = Color.BLACK
            p.shader = RadialGradient(x + (cx - x) / len * r * .7f, y + (cy - y) / len * r * .7f, r * 1.8f, q.light, q.dark, Shader.TileMode.CLAMP)
            c.drawCircle(x, y, r, p); p.shader = null
            if (i == 4) { // Jupiter's bands
                p.style = Paint.Style.STROKE; p.strokeWidth = r * .16f; p.color = 0x55804A2A
                for (k in floatArrayOf(-.4f, .05f, .45f)) { val half = r * sqrt(1 - k * k) * .92f; c.drawLine(x - half, y + r * k, x + half, y + r * k, p) }
                p.style = Paint.Style.FILL
            }
            if (i == 5) { // Saturn's rings
                p.style = Paint.Style.STROKE
                for (k in 0..2) { p.strokeWidth = d * 1.1f; p.color = intArrayOf(0x99D8C69A.toInt(), 0x66BFA77A, 0x44E8DCC0)[k]; val rx = r * (1.45f + k * .22f); c.drawOval(x - rx, y - rx * .32f, x + rx, y + rx * .32f, p) }
                p.style = Paint.Style.FILL
            }
        }
        c.restore()
        postInvalidateDelayed(33)
    }
}
