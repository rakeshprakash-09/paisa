package com.paisa.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.min

/** Receipt label that draws its own dotted leader from the end of its text to its right edge.
 *  It takes the free width (weight 1), so a long label ellipsizes and the amount after it never moves off the paper. */
class LeaderTextView(ctx: Context) : android.widget.TextView(ctx) {
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = T.outline() }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val l = layout ?: return
        val r = context.dp(1).toFloat(); val step = r * 4
        var x = paddingLeft + l.getLineRight(0) + context.dp(6)
        val y = (paddingTop + l.getLineBaseline(0)).toFloat() - r
        while (x < width - paddingRight - r) { canvas.drawCircle(x, y, r, dot); x += step }
    }
}

/** Torn edge of the paper: [down] teeth hang below the paper (end of the roll), else they point up (top of a sheet). */
class ZigzagView(ctx: Context, private val down: Boolean = true, private val paper: Int = T.surface()) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = paper }
    private val path = android.graphics.Path()
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onMeasure(widthSpec: Int, heightSpec: Int) = setMeasuredDimension(MeasureSpec.getSize(widthSpec), context.dp(8))
    override fun onDraw(canvas: Canvas) {
        val t = height.toFloat(); val w = t * 2
        path.reset()
        val base = if (down) 0f else t; val tip = if (down) t else 0f
        path.moveTo(0f, base)
        var x = 0f
        while (x < width) { path.lineTo(x + w / 2, tip); path.lineTo(x + w, base); x += w }
        path.lineTo(width.toFloat(), base); path.close()
        canvas.drawPath(path, p)
    }
}

/** Dot-matrix share bar: a row of small printed blocks, [frac] of them filled in [color]. */
class BlockBarView(ctx: Context) : View(ctx) {
    var grow = 1f
    var frac = 0f
    var color = 0
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(widthSpec: Int, heightSpec: Int) = setMeasuredDimension(MeasureSpec.getSize(widthSpec), context.dp(10))

    override fun onDraw(canvas: Canvas) {
        val w = context.dp(4).toFloat(); val gap = context.dp(2).toFloat()
        val n = ((width + gap) / (w + gap)).toInt().coerceAtLeast(1)
        val on = if (frac > 0f) (n * frac * grow).toInt().coerceAtLeast(if (grow >= 1f) 1 else 0) else 0
        for (i in 0 until n) {
            p.color = if (i < on) color else T.divider()
            val l = i * (w + gap)
            canvas.drawRect(l, 0f, l + w, height.toFloat(), p)
        }
    }
}

/** Donut of each category's share of the month. Slices sweep open as [grow] goes from 0 to 1. */
class PieView(ctx: Context) : View(ctx) {
    var grow = 1f
    private fun dp(v: Number): Int = context.dp(v)
    /** [colorIdx] is the chart colour index of the category (see T.chartColor). */
    data class Part(val label: String, val amount: Long, val colorIdx: Int)
    var parts: List<Part> = emptyList()
        set(value) {
            field = value
            contentDescription = value.joinToString(", ") { it.label }
            invalidate()
        }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val oval = RectF()

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), dp(200))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val total = parts.sumOf { it.amount }
        if (total <= 0L) return
        val d = min(width, height) - dp(16).toFloat()
        val cx = width / 2f; val cy = height / 2f
        oval.set(cx - d / 2, cy - d / 2, cx + d / 2, cy + d / 2)
        val ring = d * 0.2f
        oval.inset(ring / 2, ring / 2)
        p.style = Paint.Style.STROKE; p.strokeWidth = ring; p.strokeCap = Paint.Cap.BUTT
        var start = -90f
        parts.forEach { part ->
            val sweep = 360f * part.amount / total * grow
            p.color = T.chartColor(part.colorIdx)
            canvas.drawArc(oval, start, sweep, false, p)
            start += sweep
        }
    }
}

/** Splash wordmark drawn on canvas, centred in its full width: no TextView measuring, so nothing can clip it. [chars] is how many letters are printed; the print head sits after the last one. */
class PrintWordView(ctx: Context, private val word: String, sizeSp: Float) : View(ctx) {
    var chars = 0
        set(value) { field = value; invalidate() }
    var head = true
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Fonts.display; textSize = sizeSp * ctx.resources.displayMetrics.scaledDensity; letterSpacing = 0.06f
    }
    init { contentDescription = word }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), (p.fontMetrics.let { it.descent - it.ascent } + context.dp(8)).toInt())

    override fun onDraw(canvas: Canvas) {
        val full = p.measureText(word)
        val x0 = (width - full) / 2f
        val base = height / 2f - (p.fontMetrics.ascent + p.fontMetrics.descent) / 2f
        val shown = word.take(chars)
        p.color = T.chromeInk(); canvas.drawText(shown, x0, base, p)
        if (head && chars < word.length) {
            val hx = x0 + p.measureText(shown)
            p.color = T.primary(); canvas.drawRect(hx, context.dp(4).toFloat(), hx + context.dp(10), height - context.dp(4).toFloat(), p)
        }
    }
}

/** Window background of a sheet: paper with a torn top edge. The padding keeps content below the teeth. */
class PaperDrawable(ctx: Context) : android.graphics.drawable.Drawable() {
    private val t = ctx.dp(8).toFloat()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = T.surface() }
    private val path = android.graphics.Path()
    override fun draw(canvas: Canvas) {
        val b = bounds; val w = t * 2
        path.reset(); path.moveTo(b.left.toFloat(), b.top + t)
        var x = b.left.toFloat()
        while (x < b.right) { path.lineTo(x + w / 2, b.top.toFloat()); path.lineTo(x + w, b.top + t); x += w }
        path.lineTo(b.right.toFloat(), b.bottom.toFloat()); path.lineTo(b.left.toFloat(), b.bottom.toFloat()); path.close()
        canvas.drawPath(path, p)
    }
    override fun getPadding(padding: android.graphics.Rect): Boolean { padding.set(0, t.toInt(), 0, 0); return true }
    override fun setAlpha(alpha: Int) { p.alpha = alpha }
    override fun setColorFilter(cf: android.graphics.ColorFilter?) { p.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}
