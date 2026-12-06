package com.example.sitedraft.ui.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.example.sitedraft.platform.randomId
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

/**
 * AutoCAD-style editing for AutoCAD people (Kal, Nov 27 demo; Dan's list, built Dec 5): Mirror, Copy by a
 * distance (once or several in a row), Array (rows x columns), Scale, Stretch, Corner (fillet at 0) and Match
 * properties. Pure geometry here; [DrawingManager] runs them on the selection as events, so the connector has them
 * too. Generated parts (foundation, framing, roof built from the plan) are never edited directly: they follow.
 */
object EditTools {

    /** The selected things an edit works on: one or a group, never generated parts or a locked PDF. */
    fun selection(state: CanvasState): List<DrawingElement> {
        val ids = state.selectedElementIds.ifEmpty { setOfNotNull(state.selectedElementId) }
        return state.elements.filter { it.id in ids && !it.id.startsWith(DerivedLayers.GEN_PREFIX) && !it.isLockedPlan }
    }

    /** Rough plan extent of an element (text by its size estimate). */
    fun extent(e: DrawingElement): Rect {
        val pts: List<Offset> = when (e) {
            is DrawingElement.Symbol -> return FloorPlan.bounds(e).takeIf { e.rotation % 90f == 0f } ?: pointsRect(e.edgeSegments().flatMap { listOf(it.first, it.second) })
            is DrawingElement.Line -> listOf(e.start, e.end)
            is DrawingElement.Dimension -> listOf(e.start, e.end)
            is DrawingElement.Circle -> listOf(e.center - Offset(e.radius, e.radius), e.center + Offset(e.radius, e.radius))
            is DrawingElement.Rectangle -> listOf(e.topLeft, e.topLeft + Offset(e.size.width, e.size.height))
            is DrawingElement.Oval -> listOf(e.topLeft, e.topLeft + Offset(e.size.width, e.size.height))
            is DrawingElement.Triangle -> listOf(e.topLeft, e.topLeft + Offset(e.size.width, e.size.height))
            is DrawingElement.Text -> { val s = textSize(e); listOf(e.topLeft, e.topLeft + Offset(s.width, s.height)) }
            is DrawingElement.Freehand -> e.points.map { it.offset }
            is DrawingElement.Image -> listOf(e.topLeft, e.topLeft + Offset(e.size.width, e.size.height))
            is DrawingElement.Pdf -> listOf(e.topLeft, e.topLeft + Offset(e.size.width, e.size.height))
            is DrawingElement.Dxf -> listOf(e.topLeft)
            is DrawingElement.ElevationView -> listOf(e.frame.topLeft, e.frame.bottomRight)
        }
        return pointsRect(pts)
    }

    private fun pointsRect(pts: List<Offset>): Rect =
        if (pts.isEmpty()) Rect.Zero else Rect(pts.minOf { it.x }, pts.minOf { it.y }, pts.maxOf { it.x }, pts.maxOf { it.y })

    fun extent(list: List<DrawingElement>): Rect {
        val rs = list.map { extent(it) }
        if (rs.isEmpty()) return Rect.Zero
        return Rect(rs.minOf { it.left }, rs.minOf { it.top }, rs.maxOf { it.right }, rs.maxOf { it.bottom })
    }

    private fun textSize(t: DrawingElement.Text): Size {
        val lines = t.text.lines()
        val longest = lines.maxOfOrNull { it.length } ?: 0
        return Size(longest * t.fontSize * 0.55f, lines.size * t.fontSize * 1.2f)
    }

    private fun norm(deg: Float): Float { var d = deg % 360f; if (d < 0f) d += 360f; return if (abs(d - 360f) < 0.01f) 0f else d }

    private fun dimValue(start: Offset, end: Offset, state: CanvasState) = (end - start).getDistance() / state.scale.ratio

    /** Moves the anchor of anything by mapping its centre (for things whose shape doesn't change). */
    private fun moveCentre(e: DrawingElement, map: (Offset) -> Offset): DrawingElement {
        val c = extent(e).center
        return e.move(map(c) - c)
    }

    // ---------------------------------------------------------------- Mirror

    fun reflect(p: Offset, a: Offset, b: Offset): Offset {
        val d = b - a
        val len2 = d.x * d.x + d.y * d.y
        if (len2 < 1e-9f) return p
        val t = ((p.x - a.x) * d.x + (p.y - a.y) * d.y) / len2
        val foot = a + d * t
        return foot * 2f - p
    }

    /**
     * [e] mirrored across the line [a]-[b] (a new id). A door comes back handed the other way (a left-hand door
     * mirrors into a right-hand one); a pocket door's pocket, a casement's hinge and a bay's way out follow.
     */
    fun mirrored(e: DrawingElement, a: Offset, b: Offset, state: CanvasState): DrawingElement {
        val theta = Math2.deg(atan2(b.y - a.y, b.x - a.x))
        fun r(p: Offset) = reflect(p, a, b)
        val out: DrawingElement = when (e) {
            is DrawingElement.Line -> e.copy(start = r(e.start), end = r(e.end))
            is DrawingElement.Dimension -> e.copy(start = r(e.start), end = r(e.end), offset = -e.offset, ownerId = null)
            is DrawingElement.Circle -> e.copy(center = r(e.center))
            is DrawingElement.Freehand -> e.copy(points = e.points.map { it.copy(offset = r(it.offset)) })
            is DrawingElement.Rectangle -> moveCentre(e, ::r).let { (it as DrawingElement.Rectangle).copy(rotation = norm(2f * theta - e.rotation)) }
            is DrawingElement.Oval -> moveCentre(e, ::r).let { (it as DrawingElement.Oval).copy(rotation = norm(2f * theta - e.rotation)) }
            is DrawingElement.Triangle -> moveCentre(e, ::r).let { (it as DrawingElement.Triangle).copy(rotation = norm(2f * theta - e.rotation)) }
            is DrawingElement.Symbol -> mirroredSymbol(e, a, b, theta)
            else -> moveCentre(e, ::r) // text stays readable, pictures and views keep their faces
        }
        return out.withId(randomId())
    }

    private fun mirroredSymbol(e: DrawingElement.Symbol, a: Offset, b: Offset, theta: Float): DrawingElement.Symbol {
        val c = reflect(e.center, a, b)
        val axisH = abs(Math2.sinDeg(theta)) < 0.001f   // the mirror line runs east-west
        val axisV = abs(Math2.cosDeg(theta)) < 0.001f   // north-south
        var props = e.properties
        fun toggle(key: String) { props = props + (key to if ((props[key] ?: 0f) >= 0.5f) 0f else 1f) }
        if (PlanSymbols.turnsBySwappingSize(e) && e.rotation == 0f && (axisH || axisV)) {
            // In a wall: same size, no turn. Along the wall the ends swap (pocket side, casement hinge); across it
            // the faces swap (a bay's way out).
            val wallHorizontal = e.size.width >= e.size.height
            val acrossWall = (wallHorizontal && axisV) || (!wallHorizontal && axisH)
            val name = e.symbolName
            if (acrossWall && (PlanSymbols.isPocketDoor(name) || (PlanSymbols.isWindow(name) && PlanSymbols.windowType(e) == PlanSymbols.WINDOW_CASEMENT)))
                toggle(PlanSymbols.PROP_HINGE_RIGHT)
            if (!acrossWall && PlanSymbols.isBay(name) && props.containsKey(PlanSymbols.PROP_BAY_OUT)) toggle(PlanSymbols.PROP_BAY_OUT)
            return e.copy(center = c, properties = props)
        }
        // Anything else: reflection = turn by 2θ - r + 180 and flip end for end, which for a door is its hand.
        if (PlanSymbols.isDoor(e.symbolName)) toggle(PlanSymbols.PROP_HINGE_RIGHT)
        return e.copy(center = c, rotation = norm(2f * theta - e.rotation + 180f), properties = props).squaredUp() as DrawingElement.Symbol
    }

    // ---------------------------------------------------------------- Polar array

    /** [e] turned [deg] degrees about [pivot] (a new id): what a round (polar) array places at each step. */
    fun rotated(e: DrawingElement, pivot: Offset, deg: Float): DrawingElement {
        fun r(p: Offset) = rotateAbout(p, pivot, deg)
        val out: DrawingElement = when (e) {
            is DrawingElement.Line -> e.copy(start = r(e.start), end = r(e.end))
            is DrawingElement.Dimension -> e.copy(start = r(e.start), end = r(e.end), ownerId = null)
            is DrawingElement.Circle -> e.copy(center = r(e.center))
            is DrawingElement.Freehand -> e.copy(points = e.points.map { it.copy(offset = r(it.offset)) })
            is DrawingElement.Symbol -> e.copy(center = r(e.center), rotation = norm(e.rotation + deg)).squaredUp()
            is DrawingElement.Rectangle -> (moveCentre(e, ::r) as DrawingElement.Rectangle).let { it.copy(rotation = norm(it.rotation + deg)) }
            is DrawingElement.Oval -> (moveCentre(e, ::r) as DrawingElement.Oval).let { it.copy(rotation = norm(it.rotation + deg)) }
            is DrawingElement.Triangle -> (moveCentre(e, ::r) as DrawingElement.Triangle).let { it.copy(rotation = norm(it.rotation + deg)) }
            else -> moveCentre(e, ::r)
        }
        return out.withId(randomId())
    }

    // ---------------------------------------------------------------- Scale

    /**
     * [e] scaled by [k] about [base]. Walls, doors and windows get longer or shorter but keep their real thickness
     * (and a door its swing); everything else grows all over. Text grows with it.
     */
    fun scaled(e: DrawingElement, base: Offset, k: Float, state: CanvasState): DrawingElement {
        fun s(p: Offset) = base + (p - base) * k
        return when (e) {
            is DrawingElement.Line -> e.copy(start = s(e.start), end = s(e.end))
            is DrawingElement.Dimension -> e.copy(start = s(e.start), end = s(e.end), value = dimValue(s(e.start), s(e.end), state), ownerId = null)
            is DrawingElement.Circle -> e.copy(center = s(e.center), radius = e.radius * k)
            is DrawingElement.Freehand -> e.copy(points = e.points.map { it.copy(offset = s(it.offset)) })
            is DrawingElement.Rectangle -> e.copy(topLeft = s(e.topLeft), size = Size(e.size.width * k, e.size.height * k))
            is DrawingElement.Oval -> e.copy(topLeft = s(e.topLeft), size = Size(e.size.width * k, e.size.height * k))
            is DrawingElement.Triangle -> e.copy(topLeft = s(e.topLeft), size = Size(e.size.width * k, e.size.height * k))
            is DrawingElement.Text -> e.copy(topLeft = s(e.topLeft), fontSize = e.fontSize * k)
            is DrawingElement.Image -> e.copy(topLeft = s(e.topLeft), size = Size(e.size.width * k, e.size.height * k))
            is DrawingElement.Symbol -> {
                val inch = state.inchesToPx(1f)
                val inWall = e.category == PlanSymbols.WALLS || PlanSymbols.turnsBySwappingSize(e)
                val size = if (inWall) {
                    if (e.size.width >= e.size.height) Size(e.size.width * k, e.size.height) else Size(e.size.width, e.size.height * k)
                } else if (PlanSymbols.isDoor(e.symbolName)) e.size else Size(e.size.width * k, e.size.height * k)
                val props = if (e.category != PlanSymbols.WALLS && e.properties.containsKey("widthInches") && inch > 0f)
                    e.properties + ("widthInches" to max(size.width, size.height) / inch) else e.properties
                e.copy(center = s(e.center), size = size, properties = props)
            }
            else -> moveCentre(e, ::s)
        }
    }

    // ---------------------------------------------------------------- Stretch

    /**
     * AutoCAD's STRETCH: every point inside [window] moves by [d]; points outside stay. A wall or line with one end
     * inside gets longer or shorter (a wall only along its own length - pushing a wall end sideways moves nothing);
     * anything wholly inside, or a door, window or fixture whose centre is inside, just moves.
     */
    fun stretched(e: DrawingElement, window: Rect, d: Offset, state: CanvasState): DrawingElement? {
        fun inside(p: Offset) = p.x >= window.left - 0.01f && p.x <= window.right + 0.01f && p.y >= window.top - 0.01f && p.y <= window.bottom + 0.01f
        return when (e) {
            is DrawingElement.Line -> {
                val a = inside(e.start); val b = inside(e.end)
                if (!a && !b) null else e.copy(start = if (a) e.start + d else e.start, end = if (b) e.end + d else e.end)
            }
            is DrawingElement.Dimension -> {
                val a = inside(e.start); val b = inside(e.end)
                if (!a && !b) null else {
                    val s = if (a) e.start + d else e.start; val t = if (b) e.end + d else e.end
                    e.copy(start = s, end = t, value = dimValue(s, t, state))
                }
            }
            is DrawingElement.Symbol -> {
                if (e.category == PlanSymbols.WALLS && e.rotation == 0f) {
                    val bx = FloorPlan.bounds(e)
                    val horizontal = bx.width >= bx.height
                    val p1 = if (horizontal) Offset(bx.left, bx.center.y) else Offset(bx.center.x, bx.top)
                    val p2 = if (horizontal) Offset(bx.right, bx.center.y) else Offset(bx.center.x, bx.bottom)
                    val a = inside(p1); val b = inside(p2)
                    when {
                        a && b -> e.copy(center = e.center + d)
                        !a && !b -> null
                        else -> {
                            val along = if (horizontal) d.x else d.y
                            val n1 = if (a) p1 + (if (horizontal) Offset(along, 0f) else Offset(0f, along)) else p1
                            val n2 = if (b) p2 + (if (horizontal) Offset(along, 0f) else Offset(0f, along)) else p2
                            val len = if (horizontal) n2.x - n1.x else n2.y - n1.y
                            if (len < 1f) null else e.copy(center = (n1 + n2) / 2f,
                                size = if (horizontal) Size(len, bx.height) else Size(bx.width, len))
                        }
                    }
                } else if (inside(e.center)) e.copy(center = e.center + d) else null
            }
            else -> {
                val r = extent(e)
                if (inside(r.topLeft) && inside(r.bottomRight)) e.move(d) else null
            }
        }
    }

    // ---------------------------------------------------------------- Corner (fillet, radius 0)

    private fun axis(e: DrawingElement): Pair<Offset, Offset>? = when {
        e is DrawingElement.Line -> e.start to e.end
        e is DrawingElement.Symbol && e.category == PlanSymbols.WALLS -> {
            val horizontal = e.size.width >= e.size.height
            val half = if (horizontal) Offset(e.size.width / 2f, 0f) else Offset(0f, e.size.height / 2f)
            val turned = rotateAbout(half, Offset.Zero, e.rotation)
            (e.center - turned) to (e.center + turned)
        }
        else -> null
    }

    private fun intersect(p1: Offset, p2: Offset, p3: Offset, p4: Offset): Offset? {
        val r = p2 - p1; val s = p4 - p3
        val den = r.x * s.y - r.y * s.x
        if (abs(den) < 1e-6f) return null
        val t = ((p3.x - p1.x) * s.y - (p3.y - p1.y) * s.x) / den
        return p1 + r * t
    }

    private fun rebuilt(e: DrawingElement, a: Offset, b: Offset): DrawingElement = when (e) {
        is DrawingElement.Line -> e.copy(start = a, end = b)
        is DrawingElement.Symbol -> {
            val horizontal = e.size.width >= e.size.height
            val t = min(e.size.width, e.size.height)
            val len = (b - a).getDistance()
            e.copy(center = (a + b) / 2f, size = if (horizontal) Size(len, t) else Size(t, len))
        }
        else -> e
    }

    /**
     * AutoCAD's FILLET at radius 0 - "clean up the corner": two lines or walls run (or are cut back) to meet. The end of
     * each nearer the corner moves; the far end stays. Two square walls close like Site Draft draws a corner: [first]
     * runs through to the other's outside face, [second] butts into [first]'s face.
     */
    fun cornered(first: DrawingElement, second: DrawingElement): Pair<DrawingElement, DrawingElement>? {
        val (a1, a2) = axis(first) ?: return null
        val (b1, b2) = axis(second) ?: return null
        val p = intersect(a1, a2, b1, b2) ?: return null
        val aFar = if ((a1 - p).getDistance() > (a2 - p).getDistance()) a1 else a2
        val bFar = if ((b1 - p).getDistance() > (b2 - p).getDistance()) b1 else b2
        val ua = (p - aFar).let { it / it.getDistance().coerceAtLeast(1e-6f) }
        val ub = (p - bFar).let { it / it.getDistance().coerceAtLeast(1e-6f) }
        val wallsSquare = first is DrawingElement.Symbol && second is DrawingElement.Symbol &&
            abs(ua.x * ub.x + ua.y * ub.y) < 0.01f
        if (!wallsSquare) return rebuilt(first, aFar, p) to rebuilt(second, bFar, p)
        val ta = min((first as DrawingElement.Symbol).size.width, first.size.height)
        val tb = min((second as DrawingElement.Symbol).size.width, second.size.height)
        return rebuilt(first, aFar, p + ua * (tb / 2f)) to rebuilt(second, bFar, p - ub * (ta / 2f))
    }

    // ---------------------------------------------------------------- Match properties

    /** Where a door or window sits and how big it is: never copied by Match. */
    private val placeKeys = setOf("widthInches", "depthInches", "posFromEnd", "posToCenter", "posOutside", "openingWallId")

    /**
     * AutoCAD's MATCHPROP: [target] takes [source]'s look - colour, line weight, layer - and, for the same kind of
     * thing, its settings: a wall's type and finishes, a door's or window's heights, trim and type, a cabinet's
     * style and hardware, a text's font. Never its size or place.
     */
    fun matched(source: DrawingElement, target: DrawingElement, state: CanvasState): DrawingElement {
        return when {
            source is DrawingElement.Symbol && target is DrawingElement.Symbol && source.category == target.category -> {
                val keep = target.properties.filterKeys { it in placeKeys }
                var t = target.copy(color = source.color, layerId = source.layerId,
                    properties = source.properties.filterKeys { it !in placeKeys } + keep)
                if (source.category == PlanSymbols.WALLS && source.symbolName != target.symbolName) {
                    // The other wall's type on the same centre line: thickness from the type.
                    val inch = state.inchesToPx(1f)
                    val th = PlanSymbols.footprintInches[source.symbolName]?.second
                    if (th != null && inch > 0f) {
                        val horizontal = t.size.width >= t.size.height
                        t = t.copy(symbolName = source.symbolName,
                            size = if (horizontal) Size(t.size.width, th * inch) else Size(th * inch, t.size.height))
                    }
                }
                t
            }
            target is DrawingElement.Line -> target.copy(color = source.color, strokeWidth = source.strokeWidth.takeIf { it > 0f } ?: target.strokeWidth, layerId = source.layerId)
            target is DrawingElement.Text && source is DrawingElement.Text -> target.copy(color = source.color, fontSize = source.fontSize,
                isBold = source.isBold, isItalic = source.isItalic, fontFamily = source.fontFamily, layerId = source.layerId)
            target is DrawingElement.Dimension && source is DrawingElement.Dimension -> target.copy(color = source.color, format = source.format, layerId = source.layerId)
            target is DrawingElement.Rectangle -> target.copy(color = source.color, strokeWidth = source.strokeWidth.takeIf { it > 0f } ?: target.strokeWidth, layerId = source.layerId)
            target is DrawingElement.Circle -> target.copy(color = source.color, strokeWidth = source.strokeWidth.takeIf { it > 0f } ?: target.strokeWidth, layerId = source.layerId)
            else -> target
        }
    }
}

/** Small trig helpers in degrees (commonMain has no Math.toDegrees). */
internal object Math2 {
    fun deg(rad: Float) = rad * 180f / kotlin.math.PI.toFloat()
    fun sinDeg(d: Float) = kotlin.math.sin(d * kotlin.math.PI.toFloat() / 180f)
    fun cosDeg(d: Float) = kotlin.math.cos(d * kotlin.math.PI.toFloat() / 180f)
}

/** The same element under another id. */
fun DrawingElement.withId(newId: String): DrawingElement = when (this) {
    is DrawingElement.Freehand -> copy(id = newId)
    is DrawingElement.Line -> copy(id = newId)
    is DrawingElement.Rectangle -> copy(id = newId)
    is DrawingElement.Oval -> copy(id = newId)
    is DrawingElement.Triangle -> copy(id = newId)
    is DrawingElement.Circle -> copy(id = newId)
    is DrawingElement.Symbol -> copy(id = newId)
    is DrawingElement.Dimension -> copy(id = newId)
    is DrawingElement.Text -> copy(id = newId)
    is DrawingElement.Image -> copy(id = newId)
    is DrawingElement.Pdf -> copy(id = newId)
    is DrawingElement.Dxf -> copy(id = newId)
    is DrawingElement.ElevationView -> copy(id = newId)
}
