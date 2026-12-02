package com.example.sitedraft.ui.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.sitedraft.platform.encodePng
import com.example.sitedraft.platform.todayDateText
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A picture of the drawing or of a sheet for Claude to check by eye (connector view_picture, Nov 28). Not an app event:
 * the bridge answers a lone `Picture` action with a PNG instead of running anything. Drawn by the same code as the
 * screen and the PDF export, on white.
 */
object ClaudePicture {
    const val ACTION = "Picture"

    /** A lone Picture action (connector view_picture, Nov 28): what to draw and how big, else null. */
    fun asked(actions: String): Pair<String, Int>? = runCatching {
        val list = kotlinx.serialization.json.Json.parseToJsonElement(actions) as? kotlinx.serialization.json.JsonArray ?: return null
        val one = list.singleOrNull() as? kotlinx.serialization.json.JsonObject ?: return null
        if ((one["action"] as? kotlinx.serialization.json.JsonPrimitive)?.content != ACTION) return null
        val args = one["args"] as? kotlinx.serialization.json.JsonObject
        val what = (args?.get("what") as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
        val px = (args?.get("maxPx") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()?.coerceIn(400, 2400) ?: 1600
        what to px
    }.getOrNull()

    class Result(val png: ByteArray, val what: String, val width: Int, val height: Int)

    /** [what]: blank or "plan" for the whole drawing as the canvas shows it (its layers); else a sheet's number or title. */
    fun render(state: CanvasState, what: String?, maxPx: Int = 1600): Result {
        val key = what?.trim().orEmpty()
        if (key.isEmpty() || key.equals("plan", true) || key.equals("drawing", true)) return plan(state, maxPx)
        val sheets = Sheets.renumbered(state.sheets, state)
        val sheet = sheets.firstOrNull { it.number.equals(key, true) } ?: sheets.firstOrNull { it.title.equals(key, true) }
            ?: sheets.firstOrNull { it.title.contains(key, true) }
            ?: throw IllegalArgumentException("No sheet '$key'. Sheets: " + sheets.joinToString { "${it.number} ${it.title}" } + ". Or ask for the plan.")
        val (wIn, hIn) = Sheets.paperIn(sheet)
        val dpi = maxPx / max(wIn, hIn)
        val w = (wIn * dpi).roundToInt().coerceAtLeast(1); val h = (hIn * dpi).roundToInt().coerceAtLeast(1)
        val bmp = ImageBitmap(w, h)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bmp), Size(w.toFloat(), h.toFloat())) {
            drawRect(Color.White)
            drawSheet(sheet, state, dpi, state.projectName, todayDateText())
        }
        return Result(encodePng(bmp), "${sheet.number} ${sheet.title}", w, h)
    }

    private fun plan(state: CanvasState, maxPx: Int): Result {
        val st = state.copy(backgroundColor = Color.White, background = DrawingBackground.PLAIN, selectedElementId = null)
        val rects = st.elements.map { it.boundingRect() }.filter { it.width.isFinite() && it.height.isFinite() }
        val b = if (rects.isEmpty()) Rect(0f, 0f, 100f, 100f)
            else Rect(rects.minOf { it.left }, rects.minOf { it.top }, rects.maxOf { it.right }, rects.maxOf { it.bottom })
        val pad = max(b.width, b.height) * 0.04f + 10f
        val box = b.inflate(pad)
        val k = maxPx / max(box.width, box.height).coerceAtLeast(1f)
        val w = (box.width * k).roundToInt().coerceAtLeast(1); val h = (box.height * k).roundToInt().coerceAtLeast(1)
        val bmp = ImageBitmap(w, h)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bmp), Size(w.toFloat(), h.toFloat())) {
            drawRect(Color.White)
            scale(k, k, pivot = Offset.Zero) { translate(-box.left, -box.top) { drawDocumentContents(st) } }
        }
        return Result(encodePng(bmp), "plan", w, h)
    }
}
