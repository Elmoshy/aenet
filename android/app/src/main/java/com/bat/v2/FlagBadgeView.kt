package com.bat.v2

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import androidx.core.content.res.ResourcesCompat
import com.bat.v2.core.FlagSpecs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The country badge on a server card: a small flag drawn programmatically
 * (see FlagSpecs) with the two-letter code over it, sized and rounded like
 * the Windows badge (38x24dp, 7dp corners).
 *
 * This deliberately does not use flag emoji — on devices whose font lacks
 * them the emoji degrades to the bare letters "DE", which is the bug this
 * view exists to fix. Codes with no drawn flag fall back to the previous
 * look: the code alone on a dark pill.
 */
class FlagBadgeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
        strokeJoin = Paint.Join.MITER
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.app_value) ?: Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        textSize = 10.5f * density
        letterSpacing = 0.02f
    }
    private val clipPath = Path()
    private val tmpPath = Path()
    private val tmpRect = RectF()

    private var code: String? = null
    private var spec: FlagSpecs.Spec? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    /** Two-letter country code to show, or null to clear. Sets the contentDescription. */
    fun setCountryCode(newCode: String?) {
        val normalized = newCode?.trim()?.uppercase()
        if (normalized == code) return
        code = normalized
        spec = FlagSpecs.specFor(normalized)
        contentDescription = normalized?.let { FlagSpecs.displayName(it) }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredW = (38f * density).toInt()
        val desiredH = (24f * density).toInt()
        setMeasuredDimension(
            resolveSize(desiredW, widthMeasureSpec),
            resolveSize(desiredH, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val shown = code ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val radius = 7f * density

        clipPath.reset()
        clipPath.addRoundRect(0f, 0f, w, h, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPath)
        val flag = spec
        if (flag != null) drawFlag(canvas, flag, w, h) else drawFallback(canvas, w, h)
        canvas.restore()

        // hairline edge so pale flags (JP, PL, FI...) still read as a badge on the black card
        stroke.color = if (flag != null) 0x40FFFFFF else 0xFF2E2E2E.toInt()
        stroke.strokeWidth = 1f * density
        tmpRect.set(stroke.strokeWidth / 2, stroke.strokeWidth / 2,
            w - stroke.strokeWidth / 2, h - stroke.strokeWidth / 2)
        canvas.drawRoundRect(tmpRect, radius, radius, stroke)

        val lightText = flag == null || FlagSpecs.useLightText(flag)
        textPaint.color = if (lightText) 0xFFFFFFFF.toInt() else 0xFF141414.toInt()
        textPaint.setShadowLayer(
            1.8f * density, 0f, 0.7f * density,
            if (lightText) 0xB3000000.toInt() else 0xB3FFFFFF.toInt()
        )
        val baseline = h / 2 - (textPaint.descent() + textPaint.ascent()) / 2
        canvas.drawText(shown, w / 2, baseline, textPaint)
    }

    private fun drawFallback(canvas: Canvas, w: Float, h: Float) {
        fill.color = 0xFF161616.toInt()
        canvas.drawRect(0f, 0f, w, h, fill)
    }

    private fun drawFlag(canvas: Canvas, spec: FlagSpecs.Spec, w: Float, h: Float) {
        // base: solid field or stripes (each stripe overdrawn 1px to avoid hairline gaps)
        val base = spec.base
        if (base.colors.size == 1) {
            fill.color = base.colors[0]
            canvas.drawRect(0f, 0f, w, h, fill)
        } else {
            val total = base.weights.sum()
            var acc = 0f
            for (i in base.colors.indices) {
                val start = acc / total
                acc += base.weights[i]
                val end = acc / total
                fill.color = base.colors[i]
                if (base.horizontal)
                    canvas.drawRect(0f, start * h, w, min(h, end * h + 1f), fill)
                else
                    canvas.drawRect(start * w, 0f, min(w, end * w + 1f), h, fill)
            }
        }
        for (layer in spec.layers) drawLayer(canvas, layer, w, h)
    }

    private fun drawLayer(canvas: Canvas, layer: FlagSpecs.Layer, w: Float, h: Float) {
        fill.color = layer.color
        stroke.color = layer.color
        when (layer.kind) {
            FlagSpecs.Kind.NORDIC -> {
                val inner = layer.color2 != 0
                val tOuter = (if (inner) 0.22f else 0.16f) * h
                nordicBars(canvas, w, h, tOuter)
                if (inner) {
                    fill.color = layer.color2
                    nordicBars(canvas, w, h, 0.12f * h)
                }
            }
            FlagSpecs.Kind.CROSS -> {
                val t = 0.20f * layer.a * h
                canvas.drawRect(w / 2 - t / 2, 0f, w / 2 + t / 2, h, fill)
                canvas.drawRect(0f, h / 2 - t / 2, w, h / 2 + t / 2, fill)
            }
            FlagSpecs.Kind.PLUS -> plus(canvas, layer.a * w, layer.b * h, layer.c * h)
            FlagSpecs.Kind.SALTIRE -> {
                stroke.strokeWidth = 0.15f * layer.a * h
                canvas.drawLine(0f, 0f, w, h, stroke)
                canvas.drawLine(0f, h, w, 0f, stroke)
            }
            FlagSpecs.Kind.DIAG_DOWN -> {
                stroke.strokeWidth = 0.24f * layer.a * h
                canvas.drawLine(0f, 0f, w, h, stroke)
            }
            FlagSpecs.Kind.DIAG_UP -> {
                stroke.strokeWidth = 0.24f * layer.a * h
                canvas.drawLine(0f, h, w, 0f, stroke)
            }
            FlagSpecs.Kind.CHEVRON -> {
                stroke.strokeWidth = 0.20f * layer.a * h
                tmpPath.reset()
                tmpPath.moveTo(0f, 0f)
                tmpPath.lineTo(0.38f * w, h / 2)
                tmpPath.lineTo(w, h / 2)
                tmpPath.moveTo(0f, h)
                tmpPath.lineTo(0.38f * w, h / 2)
                canvas.drawPath(tmpPath, stroke)
            }
            FlagSpecs.Kind.HALF -> {
                tmpPath.reset()
                when (layer.text) {
                    "TL" -> { tmpPath.moveTo(0f, 0f); tmpPath.lineTo(w, 0f); tmpPath.lineTo(0f, h) }
                    "BR" -> { tmpPath.moveTo(w, 0f); tmpPath.lineTo(w, h); tmpPath.lineTo(0f, h) }
                    "TR" -> { tmpPath.moveTo(0f, 0f); tmpPath.lineTo(w, 0f); tmpPath.lineTo(w, h) }
                    else -> { tmpPath.moveTo(0f, 0f); tmpPath.lineTo(0f, h); tmpPath.lineTo(w, h) } // BL
                }
                tmpPath.close()
                canvas.drawPath(tmpPath, fill)
            }
            FlagSpecs.Kind.TOP_TRI -> triangle(canvas, 0f, 0f, w, 0f, w / 2, h / 2)
            FlagSpecs.Kind.BOTTOM_TRI -> triangle(canvas, 0f, h, w, h, w / 2, h / 2)
            FlagSpecs.Kind.DISC ->
                canvas.drawCircle(layer.a * w, layer.b * h, layer.c * h, fill)
            FlagSpecs.Kind.SPLIT_DISC -> {
                val cx = layer.a * w; val cy = layer.b * h; val r = layer.c * h
                canvas.drawCircle(cx, cy, r, fill)
                canvas.save()
                canvas.clipRect(cx - r, cy, cx + r, cy + r)
                fill.color = layer.color2
                canvas.drawCircle(cx, cy, r, fill)
                canvas.restore()
            }
            FlagSpecs.Kind.CRESCENT -> {
                val cx = layer.a * w; val cy = layer.b * h; val r = layer.c * h
                val outer = Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
                val cut = Path().apply {
                    if (layer.d == 1f) addCircle(cx, cy - 0.38f * r, 0.82f * r, Path.Direction.CW)
                    else addCircle(cx + 0.38f * r, cy, 0.82f * r, Path.Direction.CW)
                }
                outer.op(cut, Path.Op.DIFFERENCE)
                canvas.drawPath(outer, fill)
            }
            FlagSpecs.Kind.STAR ->
                star(canvas, layer.a * w, layer.b * h, layer.c * h, layer.d.toInt().coerceAtLeast(3))
            FlagSpecs.Kind.SUN -> sun(canvas, layer.a * w, layer.b * h, layer.c * h)
            FlagSpecs.Kind.RING -> {
                val cx = layer.a * w; val cy = layer.b * h; val ringR = layer.c * h
                for (i in 0 until 12) {
                    val angle = -Math.PI / 2 + i * Math.PI / 6
                    star(canvas,
                        cx + (ringR * cos(angle)).toFloat(),
                        cy + (ringR * sin(angle)).toFloat(),
                        0.055f * h, 5)
                }
            }
            FlagSpecs.Kind.CANTON ->
                canvas.drawRect(0f, 0f, layer.a * w, layer.b * h, fill)
            FlagSpecs.Kind.CANTON_CROSS -> {
                val cw = layer.a * w; val ch = layer.b * h; val t = 0.20f * ch
                canvas.drawRect(cw / 2 - t / 2, 0f, cw / 2 + t / 2, ch, fill)
                canvas.drawRect(0f, ch / 2 - t / 2, cw, ch / 2 + t / 2, fill)
            }
            FlagSpecs.Kind.CANTON_PLUS ->
                plus(canvas, layer.a * w / 2, layer.b * h / 2, 0.68f * layer.b * h)
            FlagSpecs.Kind.CANTON_GRID -> {
                val cw = layer.a * w; val ch = layer.b * h
                for (row in 0 until 5) for (col in 0 until 6) {
                    star(canvas,
                        cw * (col + 0.5f) / 6f, ch * (row + 0.5f) / 5f,
                        0.038f * h, 5)
                }
            }
            FlagSpecs.Kind.UNION -> unionJack(canvas, layer.a * w, layer.b * h)
            FlagSpecs.Kind.RECT ->
                canvas.drawRect(layer.a * w, layer.b * h,
                    (layer.a + layer.c) * w, (layer.b + layer.d) * h, fill)
            FlagSpecs.Kind.TRIANGLE -> triangle(canvas, 0f, 0f, 0f, h, layer.a * w, h / 2)
            FlagSpecs.Kind.TRIANGLE_FREE -> triangle(canvas,
                layer.a * w, layer.b * h, layer.c * w, layer.d * h, layer.e * w, layer.f * h)
            FlagSpecs.Kind.LEFT_BAND -> canvas.drawRect(0f, 0f, layer.a * w, h, fill)
            FlagSpecs.Kind.HBAND -> {
                val t = layer.a * h
                canvas.drawRect(0f, layer.b * h - t / 2, w, layer.b * h + t / 2, fill)
            }
            FlagSpecs.Kind.VBAND -> {
                val t = layer.a * w
                canvas.drawRect(layer.b * w - t / 2, 0f, layer.b * w + t / 2, h, fill)
            }
            FlagSpecs.Kind.DIAMOND -> {
                val rx = layer.a * w / 2; val ry = layer.a * h / 2
                tmpPath.reset()
                tmpPath.moveTo(w / 2, h / 2 - ry)
                tmpPath.lineTo(w / 2 + rx, h / 2)
                tmpPath.lineTo(w / 2, h / 2 + ry)
                tmpPath.lineTo(w / 2 - rx, h / 2)
                tmpPath.close()
                canvas.drawPath(tmpPath, fill)
            }
            FlagSpecs.Kind.BORDER -> {
                stroke.strokeWidth = layer.a * h
                val inset = stroke.strokeWidth / 2
                canvas.drawRect(inset, inset, w - inset, h - inset, stroke)
            }
            FlagSpecs.Kind.INSET -> {
                val ix = layer.a * w; val iy = layer.a * 1.2f * h
                canvas.drawRect(ix, iy, w - ix, h - iy, fill)
            }
        }
    }

    private fun nordicBars(canvas: Canvas, w: Float, h: Float, t: Float) {
        val cx = 0.32f * w
        canvas.drawRect(cx - t / 2, 0f, cx + t / 2, h, fill)
        canvas.drawRect(0f, h / 2 - t / 2, w, h / 2 + t / 2, fill)
    }

    private fun plus(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val arm = size * 0.34f
        canvas.drawRect(cx - arm / 2, cy - size / 2, cx + arm / 2, cy + size / 2, fill)
        canvas.drawRect(cx - size / 2, cy - arm / 2, cx + size / 2, cy + arm / 2, fill)
    }

    private fun triangle(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float,
                         x3: Float, y3: Float) {
        tmpPath.reset()
        tmpPath.moveTo(x1, y1); tmpPath.lineTo(x2, y2); tmpPath.lineTo(x3, y3)
        tmpPath.close()
        canvas.drawPath(tmpPath, fill)
    }

    private fun star(canvas: Canvas, cx: Float, cy: Float, r: Float, points: Int) {
        val inner = r * 0.45f
        tmpPath.reset()
        for (i in 0 until points * 2) {
            val radius = if (i % 2 == 0) r else inner
            val angle = -Math.PI / 2 + i * Math.PI / points
            val x = cx + (radius * cos(angle)).toFloat()
            val y = cy + (radius * sin(angle)).toFloat()
            if (i == 0) tmpPath.moveTo(x, y) else tmpPath.lineTo(x, y)
        }
        tmpPath.close()
        canvas.drawPath(tmpPath, fill)
    }

    private fun sun(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        stroke.strokeWidth = r * 0.20f
        stroke.strokeCap = Paint.Cap.ROUND
        for (i in 0 until 12) {
            val angle = i * Math.PI / 6
            canvas.drawLine(
                cx + (r * 0.55f * cos(angle)).toFloat(), cy + (r * 0.55f * sin(angle)).toFloat(),
                cx + (r * cos(angle)).toFloat(), cy + (r * sin(angle)).toFloat(), stroke)
        }
        stroke.strokeCap = Paint.Cap.BUTT
        canvas.drawCircle(cx, cy, r * 0.62f, fill)
    }

    /** Simplified Union Jack in the top-left canton of size [cw] x [ch]. */
    private fun unionJack(canvas: Canvas, cw: Float, ch: Float) {
        canvas.save()
        canvas.clipRect(0f, 0f, cw, ch)
        fill.color = 0xFF012169.toInt()
        canvas.drawRect(0f, 0f, cw, ch, fill)
        stroke.color = 0xFFFFFFFF.toInt()
        stroke.strokeWidth = 0.18f * ch
        canvas.drawLine(0f, 0f, cw, ch, stroke)
        canvas.drawLine(0f, ch, cw, 0f, stroke)
        stroke.color = 0xFFC8102E.toInt()
        stroke.strokeWidth = 0.08f * ch
        canvas.drawLine(0f, 0f, cw, ch, stroke)
        canvas.drawLine(0f, ch, cw, 0f, stroke)
        fill.color = 0xFFFFFFFF.toInt()
        canvas.drawRect(cw / 2 - 0.15f * ch, 0f, cw / 2 + 0.15f * ch, ch, fill)
        canvas.drawRect(0f, ch / 2 - 0.15f * ch, cw, ch / 2 + 0.15f * ch, fill)
        fill.color = 0xFFC8102E.toInt()
        canvas.drawRect(cw / 2 - 0.09f * ch, 0f, cw / 2 + 0.09f * ch, ch, fill)
        canvas.drawRect(0f, ch / 2 - 0.09f * ch, cw, ch / 2 + 0.09f * ch, fill)
        canvas.restore()
    }
}
