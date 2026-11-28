package study.english

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.brush.StockBrushes
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.hypot

data class InkPoint(val x: Float, val y: Float, val pressure: Float)
data class Ink(val points: List<InkPoint>, val marker: Boolean = false) {
    fun encode() = JSONObject().put("marker", marker).put("points",
        JSONArray(points.map { JSONArray(listOf(it.x, it.y, it.pressure)) })).toString()

    companion object {
        fun decode(raw: String): Ink {
            val json = JSONObject(raw)
            val points = json.getJSONArray("points")
            return Ink(List(points.length()) { i ->
                val point = points.getJSONArray(i)
                InkPoint(point.getDouble(0).toFloat(), point.getDouble(1).toFloat(), point.getDouble(2).toFloat())
            }, json.optBoolean("marker"))
        }
    }
}

enum class PaperTool { Select, Pen, Marker, Erase }

class PaperView(context: Context) : View(context) {
    var page: PdfPage? = null
        set(value) { if (field !== value) { zoom = 1f; panX = 0f; panY = 0f }; field = value; invalidate() }
    var tool = PaperTool.Select
    var fingerInk = false
    var inks = emptyList<Pair<String, Ink>>()
    var highlights = emptyList<Bounds>()
    var onInk: (Ink) -> Unit = {}
    var onErase: (Set<String>) -> Unit = {}
    var onSelection: (Int, Int) -> Unit = { _, _ -> }
    var onWord: (Int) -> Unit = {}
    private val canvasBounds = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val strokeRenderer by lazy { CanvasStrokeRenderer.create() }
    private val strokeCache = mutableMapOf<String, Pair<Ink, Stroke>>()
    private var strokeAspect = 0f
    private var points = mutableListOf<InkPoint>()
    private val erased = linkedSetOf<String>()
    private var pointer = -1
    private var selectStart: Glyph? = null
    private var selectEnd: Glyph? = null
    private var panX = 0f
    private var panY = 0f
    private var zoom = 1f
    private var lastX = 0f
    private var lastY = 0f
    private var lastReveal = 0
    private var gesture = false
    private var writingTool: PaperTool? = null
    private val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val previous = zoom
            zoom = (zoom * detector.scaleFactor).coerceIn(1f, 4f)
            val factor = zoom / previous
            panX = detector.focusX - width / 2f - (detector.focusX - width / 2f - panX) * factor
            panY = detector.focusY - height / 2f - (detector.focusY - height / 2f - panY) * factor
            constrain()
            invalidate()
            return true
        }
    }).apply { isQuickScaleEnabled = false; isStylusScaleEnabled = false }

    private fun measurePaper(): Pair<Float, Float> {
        val bitmap = page?.bitmap ?: return width.toFloat() to height.toFloat()
        val factor = minOf(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
        return bitmap.width * factor to bitmap.height * factor
    }

    private fun constrain() {
        val (w, h) = measurePaper()
        val x = ((w * zoom - width) / 2).coerceAtLeast(0f)
        val y = ((h * zoom - height) / 2).coerceAtLeast(0f)
        panX = panX.coerceIn(-x, x)
        panY = panY.coerceIn(-y, y)
    }

    fun reveal(request: Int, target: Bounds?) {
        if (target == null || request == lastReveal) return
        if (width == 0 || height == 0) {
            post { if (isAttachedToWindow && width > 0 && height > 0) reveal(request, target) }
            return
        }
        lastReveal = request
        val (paperWidth, paperHeight) = measurePaper()
        panX = (.5f - (target.left + target.right) / 2) * paperWidth * zoom
        panY = (.5f - (target.top + target.bottom) / 2) * paperHeight * zoom
        constrain()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val (w, h) = measurePaper()
        val x = (width - w * zoom) / 2 + panX
        val y = (height - h * zoom) / 2 + panY
        canvasBounds.set(x, y, x + w * zoom, y + h * zoom)
        paint.color = Color.rgb(233, 237, 237)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        val save = canvas.save()
        canvas.clipRect(canvasBounds)
        paint.color = Color.WHITE
        val bitmap = page?.bitmap
        if (bitmap == null) {
            canvas.drawRect(canvasBounds, paint)
            paint.color = Color.rgb(223, 232, 235)
            for (i in 1..8) {
                val lineY = canvasBounds.top + canvasBounds.height() * i / 9
                canvas.drawLine(canvasBounds.left, lineY, canvasBounds.right, lineY, paint)
            }
        } else canvas.drawBitmap(bitmap, null, canvasBounds, paint)
        val first = selectStart
        val last = selectEnd
        val live = if (first != null && last != null) {
            page?.boxes(minOf(first.start, last.start), maxOf(first.end, last.end)).orEmpty()
        } else emptyList()
        paint.color = Color.argb(92, 225, 172, 49)
        (highlights + live).forEach {
            canvas.drawRect(canvasBounds.left + it.left * canvasBounds.width(),
                canvasBounds.top + it.top * canvasBounds.height(),
                canvasBounds.left + it.right * canvasBounds.width(),
                canvasBounds.top + it.bottom * canvasBounds.height(), paint)
        }
        val aspect = w / h
        if (aspect != strokeAspect) { strokeCache.clear(); strokeAspect = aspect }
        val ids = inks.mapTo(hashSetOf()) { it.first }
        strokeCache.keys.retainAll(ids)
        val transform = Matrix().apply {
            setScale(canvasBounds.height() / InkUnit, canvasBounds.height() / InkUnit)
            postTranslate(canvasBounds.left, canvasBounds.top)
        }
        inks.filterNot { it.first in erased }.forEach { (id, ink) ->
            val stroke = strokeCache[id]?.takeIf { it.first == ink }?.second
                ?: ink.toStroke(aspect).also { strokeCache[id] = ink to it }
            strokeRenderer.draw(canvas, stroke, transform)
        }
        if (points.isNotEmpty()) drawInk(canvas, canvasBounds, Ink(points, writingTool == PaperTool.Marker), paint)
        canvas.restoreToCount(save)
    }

    private fun glyph(x: Float, y: Float): Glyph? {
        if (!canvasBounds.contains(x, y)) return null
        val nx = (x - canvasBounds.left) / canvasBounds.width()
        val ny = (y - canvasBounds.top) / canvasBounds.height()
        return page?.glyphs?.asSequence()?.filter {
            ny >= it.bounds.top - .009f && ny <= it.bounds.bottom + .007f
        }?.minByOrNull {
            val b = it.bounds
            val distance = maxOf(b.left - nx, nx - b.right, 0f)
            distance + kotlin.math.abs((b.top + b.bottom) / 2 - ny) * .6f
        }?.takeIf { nx >= it.bounds.left - .035f && nx <= it.bounds.right + .035f }
    }

    private fun sample(x: Float, y: Float, pressure: Float) {
        val nx = ((x - canvasBounds.left) / canvasBounds.width()).coerceIn(0f, 1f)
        val ny = ((y - canvasBounds.top) / canvasBounds.height()).coerceIn(0f, 1f)
        if (writingTool == PaperTool.Erase) {
            val threshold = 16f * resources.displayMetrics.density
            inks.forEach { (id, ink) ->
                if (ink.points.any { hypot((it.x - nx) * canvasBounds.width(), (it.y - ny) * canvasBounds.height()) < threshold })
                    erased.add(id)
            }
        } else points.add(InkPoint(nx, ny, pressure.coerceIn(.15f, 1f)))
    }

    private fun beginWriting(event: MotionEvent, index: Int): Boolean {
        val mode = when (event.getToolType(index)) {
            MotionEvent.TOOL_TYPE_ERASER -> PaperTool.Erase
            MotionEvent.TOOL_TYPE_STYLUS -> tool
            else -> if (fingerInk && event.actionMasked == MotionEvent.ACTION_DOWN) tool else PaperTool.Select
        }
        val x = event.getX(index)
        val y = event.getY(index)
        if (mode == PaperTool.Select || !canvasBounds.contains(x, y)) return false
        writingTool = mode
        pointer = event.getPointerId(index)
        selectStart = null
        selectEnd = null
        sample(x, y, event.getPressure(index))
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || canvasBounds.isEmpty) return false
        if (writingTool == null) scale.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                pointer = event.getPointerId(0)
                lastX = event.x
                lastY = event.y
                gesture = false
                if (!beginWriting(event, 0) && tool == PaperTool.Select) {
                    selectStart = glyph(event.x, event.y)
                    selectEnd = selectStart
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (writingTool == null) {
                if (!beginWriting(event, event.actionIndex)) {
                    gesture = true
                    selectStart = null
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val i = event.findPointerIndex(pointer)
                if (i >= 0) {
                    val x = event.getX(i)
                    val y = event.getY(i)
                    if (writingTool != null) {
                        for (j in 0 until event.historySize) sample(event.getHistoricalX(i, j), event.getHistoricalY(i, j), event.getHistoricalPressure(i, j))
                        sample(x, y, event.getPressure(i))
                    } else if (!gesture && selectStart != null) {
                        glyph(x, y)?.let { selectEnd = it }
                    } else if (!scale.isInProgress && event.pointerCount == 1) {
                        panX += x - lastX
                        panY += y - lastY
                        constrain()
                    }
                    lastX = x
                    lastY = y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == pointer) {
                if (writingTool != null) {
                    sample(event.getX(event.actionIndex), event.getY(event.actionIndex), event.getPressure(event.actionIndex))
                    if (points.isNotEmpty()) onInk(Ink(points.toList(), writingTool == PaperTool.Marker))
                    if (erased.isNotEmpty()) onErase(erased.toSet())
                } else if (!gesture) {
                    val first = selectStart
                    val last = glyph(event.getX(event.actionIndex), event.getY(event.actionIndex)) ?: selectEnd
                    if (first != null && last != null) {
                        if (first == last && first == selectEnd) onWord(first.start)
                        else onSelection(minOf(first.start, last.start), maxOf(first.end, last.end))
                        performClick()
                    }
                }
                resetGesture()
            }
            MotionEvent.ACTION_CANCEL -> resetGesture()
        }
        invalidate()
        return true
    }

    private fun resetGesture() {
        writingTool = null
        pointer = -1
        selectStart = null
        selectEnd = null
        points.clear()
        erased.clear()
        parent.requestDisallowInterceptTouchEvent(false)
    }

    override fun performClick() = super.performClick()
}

private const val InkUnit = 1000f

private fun Ink.toStroke(aspect: Float): Stroke {
    val inputs = MutableStrokeInputBatch()
    points.forEachIndexed { index, point ->
        inputs.add(InputToolType.STYLUS, point.x * aspect * InkUnit, point.y * InkUnit,
            index * 8L, pressure = point.pressure.coerceIn(0f, 1f))
    }
    val size = InkUnit * minOf(aspect, 1f) * if (marker) .018f else .0044f
    val brush = Brush.createWithColorIntArgb(
        if (marker) StockBrushes.highlighter() else StockBrushes.pressurePen(),
        if (marker) Color.argb(83, 235, 181, 33) else Color.rgb(28, 52, 69),
        size, .15f
    )
    return Stroke(brush, inputs)
}

fun drawInk(canvas: Canvas, area: RectF, ink: Ink, paint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)) {
    if (ink.points.isEmpty()) return
    paint.color = if (ink.marker) Color.argb(58, 235, 181, 33) else Color.rgb(28, 52, 69)
    paint.strokeCap = Paint.Cap.ROUND
    fun width(p: Float) = minOf(area.width(), area.height()) *
        if (ink.marker) .018f else (.0016f + .0028f * p)
    fun x(p: InkPoint) = area.left + p.x * area.width()
    fun y(p: InkPoint) = area.top + p.y * area.height()
    if (ink.points.size == 1) {
        val p = ink.points.first()
        canvas.drawCircle(x(p), y(p), width(p.pressure) / 2, paint)
    } else {
        ink.points.zipWithNext().forEach { (a, b) ->
            paint.strokeWidth = width((a.pressure + b.pressure) / 2)
            canvas.drawLine(x(a), y(a), x(b), y(b), paint)
        }
    }
}
