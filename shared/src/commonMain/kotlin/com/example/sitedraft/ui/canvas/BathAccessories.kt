package com.example.sitedraft.ui.canvas

import androidx.compose.ui.geometry.Offset

/**
 * Bath accessories (Dan, Dec 1): towel bars, a towel ring, a robe hook and a toilet paper holder. They hang on a wall
 * like a mirror: a thin shape in the plan, drawn in the elevations at their height. Width is the plan symbol's width;
 * the height is to the middle of the bar, ring, hook or roll ([PROP_HEIGHT_IN]), set per piece.
 *
 * Starting heights, the usual ones, for Dan to confirm: towel bar 48", towel ring 50", robe hook 70", toilet paper
 * holder 26" (to the middle of the roll, about 8" in front of the bowl).
 */
object BathAccessories {
    const val TOWEL_BAR_18 = "Towel Bar 18\""
    const val TOWEL_BAR_24 = "Towel Bar 24\""
    const val TOWEL_BAR_30 = "Towel Bar 30\""
    const val TOWEL_BAR_36 = "Towel Bar 36\""
    const val TOWEL_RING = "Towel Ring"
    const val ROBE_HOOK = "Robe Hook"
    const val PAPER_HOLDER = "Toilet Paper Holder"
    val towelBars = listOf(TOWEL_BAR_18, TOWEL_BAR_24, TOWEL_BAR_30, TOWEL_BAR_36)
    val names = towelBars + listOf(TOWEL_RING, ROBE_HOOK, PAPER_HOLDER)

    /** Height off the floor to the middle of the piece, inches. */
    const val PROP_HEIGHT_IN = "accHeightIn"

    /** Plan footprints, inches: width along the wall (a bar's posts outside to outside) x how far it stands off it. */
    val footprints: Map<String, Pair<Float, Float>> = buildMap {
        for (b in towelBars) put(b, Pair(barLength(b) + 2f, 3f))
        put(TOWEL_RING, Pair(7f, 3f))
        put(ROBE_HOOK, Pair(2f, 3f))
        put(PAPER_HOLDER, Pair(7f, 4f))
    }

    fun isAccessory(name: String) = name in names
    fun isTowelBar(name: String) = name in towelBars

    /** The bar's nominal length (the "24" of a 24" towel bar). */
    fun barLength(name: String): Float = Regex("""(\d+)"$""").find(name)?.groupValues?.get(1)?.toFloatOrNull() ?: 24f

    fun defaultHeightIn(name: String): Float = when {
        isTowelBar(name) -> 48f
        name == TOWEL_RING -> 50f
        name == ROBE_HOOK -> 70f
        else -> 26f
    }

    fun heightIn(s: DrawingElement.Symbol) = s.properties[PROP_HEIGHT_IN] ?: defaultHeightIn(s.symbolName)

    /** How much of the wall it covers in an elevation, bottom to top, inches off the floor. */
    fun span(s: DrawingElement.Symbol): Pair<Float, Float> {
        val h = heightIn(s)
        return when {
            isTowelBar(s.symbolName) -> (h - 1.5f) to (h + 1.5f)
            s.symbolName == TOWEL_RING -> (h - 4f) to (h + 2f)
            s.symbolName == ROBE_HOOK -> (h - 2f) to (h + 1.5f)
            else -> (h - 2.5f) to (h + 2.5f)
        }
    }

    /** The piece in an elevation between [from] and [to] (px along the view). */
    fun drawElevation(s: DrawingElement.Symbol, from: Float, to: Float, pen: Appliances.ElevPen) {
        val inch = pen.inch
        val h = heightIn(s)
        val xc = (from + to) / 2f
        when {
            isTowelBar(s.symbolName) -> {
                // A round post at each end, the bar between them.
                pen.rect(from, from + 1.5f * inch, h - 1.5f, h + 1.5f, 1.5f)
                pen.rect(to - 1.5f * inch, to, h - 1.5f, h + 1.5f, 1.5f)
                pen.line(from + 1.5f * inch, h + 0.4f, to - 1.5f * inch, h + 0.4f, 1.5f)
                pen.line(from + 1.5f * inch, h - 0.4f, to - 1.5f * inch, h - 0.4f, 1.5f)
            }
            s.symbolName == TOWEL_RING -> {
                pen.rect(xc - 1f * inch, xc + 1f * inch, h, h + 2f, 1.5f)
                pen.circle(xc, h - 1.5f, 3f, 1.5f)
            }
            s.symbolName == ROBE_HOOK -> {
                pen.rect(xc - 0.75f * inch, xc + 0.75f * inch, h - 0.5f, h + 1.5f, 1.5f)
                pen.line(xc, h - 0.5f, xc, h - 2f, 1.5f)
                pen.line(xc, h - 2f, xc + 0.75f * inch, h - 1.25f, 1.5f)
            }
            else -> {
                // The post and the roll.
                pen.rect(from, from + 1.5f * inch, h - 1.5f, h + 1.5f, 1.5f)
                pen.circle(xc + 0.5f * inch, h, 2.25f, 1.5f)
                pen.line(from + 1.5f * inch, h, to, h, 1f)
            }
        }
    }

    /**
     * A piece tapped onto a wall's elevation instead of the plan (Dan, Dec 1: the towel bar he put on the J&J bath's
     * elevation landed there as a plan symbol, over the tile): where it goes in the plan, against that face of the
     * wall at the tapped spot, its turn (back to the wall), and the tapped height. Null when [p] isn't on a wall elevation.
     */
    fun onElevation(name: String, p: Offset, state: CanvasState): Triple<Offset, Float, Float>? {
        val inch = state.inchesToPx(1f)
        val view = state.elements.filterIsInstance<DrawingElement.ElevationView>().firstOrNull { it.frame.contains(p) } ?: return null
        val spec = view.spec
        if (spec.showerFace >= 0 || spec.islandFace >= 0 || spec.stairSide >= 0 || spec.framing) return null
        val wall = state.elements.firstOrNull { it.id == spec.wallId } as? DrawingElement.Symbol ?: return null
        val wb = FloorPlan.bounds(wall)
        val along = p.x - view.origin.x + Elevation.cropPx(wall, spec, state).first
        val h = (view.origin.y - p.y) / inch
        val half = (footprints[name]?.second ?: 3f) * inch / 2f
        val (c, rot) = when (spec.side) {
            ViewerSide.BELOW -> Offset(wb.left + along, wb.bottom + half) to 0f
            ViewerSide.ABOVE -> Offset(wb.right - along, wb.top - half) to 180f
            ViewerSide.RIGHT -> Offset(wb.right + half, wb.bottom - along) to 270f
            ViewerSide.LEFT -> Offset(wb.left - half, wb.top + along) to 90f
        }
        return Triple(c, rot, h.coerceIn(6f, spec.wallHeightIn - 6f))
    }

    /** Its tag on the plan. */
    fun planTag(name: String) = when {
        isTowelBar(name) -> "TB"
        name == TOWEL_RING -> "TR"
        name == ROBE_HOOK -> "RH"
        else -> "TP"
    }
}
