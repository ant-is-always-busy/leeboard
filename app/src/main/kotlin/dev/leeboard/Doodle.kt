package dev.leeboard

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import android.widget.TextView

// The pieces of the hand-drawn look: wobbly outlined shapes, dotted paper and the two fonts.

/**
 * A box drawn by hand: an ink outline whose corners are all a little different, with a hard
 * shadow down and to the right. While pressed, the box sits on its shadow.
 *
 * @param shadow null for a box with no shadow.
 * @param drop how far below the box the shadow falls, in dp.
 */
class DoodleDrawable(
    private val fill: Int,
    stroke: Int,
    private val shadow: Int?,
    variant: Int,
    private val density: Float,
    private val drop: Float = 3f,
) : Drawable() {

    private val radii = CORNERS[variant.mod(CORNERS.size)].map { it * density }.toFloatArray()
    private val line = 2f * density
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = line
        strokeJoin = Paint.Join.ROUND
        color = stroke
    }
    private val path = Path()
    private val box = RectF()
    private var pressed = false

    override fun draw(canvas: Canvas) {
        val dx = if (shadow != null) 2f * density else 0f
        val dy = if (shadow != null) drop * density else 0f
        val b = bounds
        box.set(b.left + line / 2, b.top + line / 2, b.right - dx - line / 2, b.bottom - dy - line / 2)
        path.reset()
        path.addRoundRect(box, radii, Path.Direction.CW)

        if (shadow != null) {
            canvas.save()
            canvas.translate(dx, dy)
            if (!pressed) {
                fillPaint.color = shadow
                canvas.drawPath(path, fillPaint)
                val ink = linePaint.color
                linePaint.color = shadow
                canvas.drawPath(path, linePaint)
                linePaint.color = ink
                canvas.restore()
                canvas.save()
            }
        }
        if (Color.alpha(fill) != 0) {
            fillPaint.color = fill
            canvas.drawPath(path, fillPaint)
        }
        canvas.drawPath(path, linePaint)
        if (shadow != null) canvas.restore()
    }

    override fun isStateful(): Boolean = shadow != null

    override fun onStateChange(state: IntArray): Boolean {
        val now = state.contains(android.R.attr.state_pressed)
        if (now == pressed) return false
        pressed = now
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        // x and y radius of each corner in dp: top left, top right, bottom right, bottom left.
        val CORNERS = listOf(
            listOf(14f, 9f, 9f, 13f, 13f, 8f, 8f, 14f),
            listOf(9f, 13f, 14f, 8f, 8f, 14f, 13f, 9f),
            listOf(12f, 8f, 8f, 15f, 11f, 9f, 15f, 12f),
            listOf(16f, 11f, 11f, 15f, 15f, 10f, 10f, 16f),
        )
    }
}

/** The intensity meter: one hand-drawn dot per level, coloured in up to the current one. */
class DotsDrawable(
    private val level: Int,
    private val levels: Int,
    private val on: Int,
    stroke: Int,
    private val density: Float,
) : Drawable() {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = on }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = stroke
    }
    private val oval = RectF()

    /** How many of the dots are coloured in. Counting it up from none fills them one by one. */
    var filled: Int = level + 1
        set(value) {
            field = value
            invalidateSelf()
        }

    override fun getIntrinsicWidth(): Int = (levels * STEP * density).toInt()

    override fun getIntrinsicHeight(): Int = (STEP * density).toInt()

    override fun draw(canvas: Canvas) {
        for (i in 0 until levels) {
            // No two dots are quite the same size.
            val squash = WOBBLE[i % WOBBLE.size] * density
            val left = bounds.left + (i * STEP + 1.5f) * density
            val top = bounds.top + 1.5f * density
            oval.set(left, top + squash, left + 8f * density - squash, top + 8f * density)
            if (i < filled) canvas.drawOval(oval, fillPaint)
            canvas.drawOval(oval, linePaint)
        }
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val STEP = 11f
        val WOBBLE = listOf(0.6f, 0f, 0.9f)
    }
}

/**
 * A stroke of the pen: the scribble through a word, the arrow, the ring round what replaced it.
 * It stretches to its bounds. It can be shown whole, or only so far along its length, which is
 * how it is drawn before the user's eyes.
 */
class PenDrawable(private val stroke: Stroke, color: Int, private val density: Float) : Drawable() {

    /** The shapes, drawn by hand on purpose: the lines are meant to be a little off. */
    enum class Stroke(val width: Float, val height: Float, val pen: Float, trace: Path.() -> Unit) {
        STRIKE(44f, 16f, 1.5f, {
            moveTo(2f, 10f)
            lineTo(16f, 5.5f)
            lineTo(13f, 10.5f)
            lineTo(29f, 5.5f)
            lineTo(26f, 10.5f)
            lineTo(42f, 6f)
        }),
        ARROW(34f, 16f, 2.2f, {
            moveTo(2f, 9.4f)
            cubicTo(9f, 5.8f, 18f, 11.6f, 30f, 7.8f)
            moveTo(24.6f, 3.2f)
            lineTo(30.4f, 7.7f)
            lineTo(25.4f, 12.8f)
        }),
        RING(60f, 36f, 2.2f, {
            moveTo(33f, 3.4f)
            cubicTo(46f, 2.6f, 57.4f, 8.6f, 56.8f, 18.6f)
            cubicTo(56.2f, 28.6f, 42f, 33.4f, 28f, 32.8f)
            cubicTo(14f, 32.2f, 2.8f, 27f, 3.4f, 17.4f)
            cubicTo(4f, 8.4f, 16f, 2.8f, 38f, 4.6f)
        });

        val path = Path().apply(trace)
    }

    /** How much of the stroke is on the paper, from 0 (none) to 1 (all of it). */
    var drawn = 1f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidateSelf()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }
    private val fit = Matrix()
    private val whole = Path()
    private val part = Path()
    private val measure = PathMeasure()
    private var length = 0f

    override fun getIntrinsicWidth(): Int = (stroke.width * density).toInt()

    override fun getIntrinsicHeight(): Int = (stroke.height * density).toInt()

    override fun onBoundsChange(bounds: Rect) {
        val across = bounds.width() / stroke.width
        val down = bounds.height() / stroke.height
        fit.setScale(across, down)
        fit.postTranslate(bounds.left.toFloat(), bounds.top.toFloat())
        stroke.path.transform(fit, whole)
        paint.strokeWidth = stroke.pen * minOf(across, down)
        // A stroke may lift the pen: its length is that of all its pieces.
        length = 0f
        measure.setPath(whole, false)
        do length += measure.length while (measure.nextContour())
    }

    override fun draw(canvas: Canvas) {
        if (drawn >= 1f) {
            canvas.drawPath(whole, paint)
            return
        }
        var left = length * drawn
        if (left <= 0f) return
        part.rewind()
        measure.setPath(whole, false)
        do {
            measure.getSegment(0f, minOf(left, measure.length), part, true)
            left -= measure.length
        } while (left > 0f && measure.nextContour())
        canvas.drawPath(part, paint)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** A small character in a key's top corner: what holding the key down types instead. */
class HintDrawable(private val hint: String, font: Typeface, color: Int, private val density: Float) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = font
        textSize = 10f * density
        textAlign = Paint.Align.RIGHT
        this.color = color
    }

    override fun draw(canvas: Canvas) {
        canvas.drawText(hint, bounds.right - 7f * density, bounds.top + 14f * density, paint)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Paper with a grid of dots, as in a dotted notebook. */
fun dottedPaper(resources: Resources, paper: Int, dot: Int): Drawable {
    val density = resources.displayMetrics.density
    val size = (14 * density).toInt()
    val tile = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(tile)
    canvas.drawColor(paper)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = dot
    canvas.drawCircle(size / 2f, size / 2f, density, paint)
    val drawable = BitmapDrawable(resources, tile)
    drawable.setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    return drawable
}

/** Sets one stretch of text in [font]. */
class FontSpan(private val font: Typeface) : MetricAffectingSpan() {
    override fun updateDrawState(paint: TextPaint) {
        paint.typeface = font
    }

    override fun updateMeasureState(paint: TextPaint) {
        paint.typeface = font
    }
}

/**
 * Puts the Burmese in [text] in [burmese]. The handwriting font has no Burmese letters, and left
 * alone the system would fill them in with its own, plainer font.
 */
fun withBurmeseFont(text: CharSequence, burmese: Typeface): CharSequence {
    val out = SpannableStringBuilder(text)
    var start = -1
    for (i in 0..out.length) {
        val isBurmese = i < out.length && out[i] in 'က'..'႟'
        if (isBurmese && start < 0) start = i
        if (!isBurmese && start >= 0) {
            out.setSpan(FontSpan(burmese), start, i, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            start = -1
        }
    }
    return out
}

/** The palette, the fonts and the few building blocks that the keyboard and the app share. */
class DoodleKit(private val context: Context) {

    val dark: Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val paper = if (dark) 0xFF232326.toInt() else 0xFFFBF7EC.toInt()
    val paperDot = if (dark) 0xFF3A3A41.toInt() else 0xFFDDD5C0.toInt()
    val ink = if (dark) 0xFFF4F1E8.toInt() else 0xFF1B1B1F.toInt()

    /** The fill of anything drawn on the paper: a key, a chip, a card. */
    val card = if (dark) 0xFF303036.toInt() else 0xFFFFFFFF.toInt()
    val shadow = if (dark) 0xFF0A0A0B.toInt() else 0xFF1B1B1F.toInt()
    val highlighter = 0xFFFFD23F.toInt()

    /** Ink on highlighter stays dark in both themes. */
    val highlighterInk = 0xFF1B1B1F.toInt()
    val red = 0xFFE5231B.toInt()

    val handwriting: Typeface = font(context, "fonts/GochiHand-Regular.ttf")
    val burmese: Typeface = font(context, "fonts/Padauk-Regular.ttf")
    val burmeseBold: Typeface = font(context, "fonts/Padauk-Bold.ttf")

    private val density = context.resources.displayMetrics.density

    fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    fun paperBackground(): Drawable = dottedPaper(context.resources, paper, paperDot)

    /** Text in the handwriting font, with any Burmese in it set in Padauk. */
    fun label(text: CharSequence, sizeSp: Float, color: Int = ink, bold: Boolean = false): TextView {
        val v = TextView(context)
        v.typeface = handwriting
        v.text = withBurmeseFont(text, if (bold) burmeseBold else burmese)
        v.textSize = sizeSp
        v.setTextColor(color)
        return v
    }

    fun box(fill: Int, variant: Int, shadowed: Boolean = true, drop: Float = 3f): Drawable =
        DoodleDrawable(fill, ink, if (shadowed) shadow else null, variant, density, drop)

    fun tinted(iconRes: Int, tint: Int): Drawable {
        val d = context.getDrawable(iconRes)!!.mutate()
        d.setTint(tint)
        return d
    }

    private companion object {
        /** Fonts already read from the assets. They are the same for every kit, so read each once. */
        val fonts = HashMap<String, Typeface>()

        fun font(context: Context, path: String): Typeface =
            fonts.getOrPut(path) { Typeface.createFromAsset(context.assets, path) }
    }
}
