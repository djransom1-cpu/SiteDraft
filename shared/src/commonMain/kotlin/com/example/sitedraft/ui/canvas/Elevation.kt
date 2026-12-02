package com.example.sitedraft.ui.canvas

import com.example.sitedraft.util.format
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.min
import kotlin.math.max

/** Which side of a wall the viewer stands on when looking at its elevation (screen directions: up = north). */
@kotlinx.serialization.Serializable
enum class ViewerSide(val label: String, val looking: String) {
    BELOW("From below", "looking north"),
    ABOVE("From above", "looking south"),
    RIGHT("From the right", "looking west"),
    LEFT("From the left", "looking east"),
}

/** Heights (inches) that the elevation of a wall is built from. The wall's length comes from the plan. */
@kotlinx.serialization.Serializable
data class ElevationSpec(
    val wallId: String,
    val side: ViewerSide,
    val wallHeightIn: Float = 96f,
    val counterHeightIn: Float = 36f,
    val upperBottomIn: Float = 54f,
    val upperHeightIn: Float = 30f,
    val sillIn: Float = 36f,
    val windowHeightIn: Float = 48f,
    val doorHeightIn: Float = 80f,
    /** Set (0 back, 1 left, 2 right, 3 front) when [wallId] is a shower: that face of it. */
    val showerFace: Int = -1,
    /** Wall tile (a backsplash, a wainscot) from [tileFromIn] to [tileToIn] up the wall; none when to <= from. */
    val tileFromIn: Float = 0f,
    val tileToIn: Float = 0f,
    /** Index into [Shower.tilePatterns]: grid, subway, herringbone, hex. */
    val tilePattern: Int = 0,
    val tileSizeIn: Float = 4f,
    /** The tile's long side, laid along the wall; 0 = square (or the pattern's own proportion). */
    val tileLengthIn: Float = 0f,
    /** 0 = the tile runs the whole wall; 1 = only over the counter-height cabinet run(s) (a backsplash). */
    val tileExtent: Int = 0,
    /** Set (0 right side, 1 left side) when [wallId] is a stair: its side elevation. */
    val stairSide: Int = -1,
    /** Set (0 front, 1 back, 2 left end, 3 right end) when [wallId] is an island: that face of it. */
    val islandFace: Int = -1,
    /** True: [wallId]'s framing elevation (WallFraming, Nov 24) - plates, studs on layout, jacks, kings, headers, cripples. */
    val framing: Boolean = false,
    /** Crown molding on top of the uppers (and pantries), this tall in inches; 0 = none. */
    val crownIn: Float = 0f,
    /** A valance across the gap between two uppers over a sink (the window over the sink). */
    val valance: Boolean = false,
    /** Door and window casing on this elevation (see [Trim]). */
    val trimOn: Boolean = false,
    val casingIn: Float = 2.25f,
    /** [Trim.HEAD_MITERED], [Trim.HEAD_BACKBAND] or [Trim.HEAD_CORNICE]. */
    val headStyle: Int = 0,
    /** 0 picture frame, 1 stool and apron. */
    val windowTrim: Int = 0,
    /** Height of a cornice head's frieze, inches (5 1/2" at least). */
    val friezeIn: Float = 5.5f,
    /** Baseboard height, inches; 0 = none. */
    val baseIn: Float = 0f,
    /**
     * The stretch of the wall shown, inches along it from the viewer's left end (Dan, Nov 25: elevations by room,
     * or any length of wall). [toIn] <= [fromIn] = the whole wall.
     */
    val fromIn: Float = 0f,
    val toIn: Float = 0f,
    /**
     * Natalie, Nov 28: how deep the room is in front of this face, inches. Walls standing parallel to the face inside
     * that depth (a closet front 2' out) are drawn in front of it, with their doors and windows. 0 = off.
     */
    val foreIn: Float = 0f,
    /** The room it belongs to (Nov 28), named in its title: "Kitchen, north wall, ...". Blank = no room named. */
    val roomName: String = "",
)

/**
 * Builds an interior elevation of one wall from the floor plan: everything standing against the
 * viewed face of the wall (cabinets, appliances, fixtures), the doors and windows in it, and the
 * walls that butt into it, drawn to the same scale as plain lines, rectangles and text that can
 * then be edited like anything else on the canvas.
 */
object Elevation {
    /** How far (inches) an item's back may stand off the wall face and still count as against it. */
    const val BACK_REACH_IN = 6f

    /** Closet units: 84" tall carcasses; rods at the standard 66" (single) and 40" / 80" (double). */
    const val CLOSET_UNIT_HEIGHT_IN = 84f
    const val SINGLE_ROD_IN = 66f
    const val DOUBLE_ROD_LOWER_IN = 40f
    const val DOUBLE_ROD_UPPER_IN = 80f

    /** How far a farmhouse sink's apron reaches down from the counter top, inches. */
    const val FARMHOUSE_APRON_IN = 10f

    /** [DEVICE]: a plug, switch, sconce, thermostat, wall register or return grille on the wall (Mep, Nov 27). */
    enum class Kind { OPENING, FIXTURE, CUT_WALL, DEVICE, FORE_WALL }

    /** A plan symbol seen in the elevation, with its extent along the wall measured from the viewer's left end (px). */
    data class WallItem(val symbol: DrawingElement.Symbol, val from: Float, val to: Float, val kind: Kind)

    fun isHorizontal(wall: DrawingElement.Symbol) = wall.size.width >= wall.size.height

    fun sidesFor(wall: DrawingElement.Symbol): List<ViewerSide> =
        if (isHorizontal(wall)) listOf(ViewerSide.BELOW, ViewerSide.ABOVE) else listOf(ViewerSide.RIGHT, ViewerSide.LEFT)

    /**
     * The side with more cabinets and fixtures against it. Doors and windows show from both
     * sides, so they do not count. On a tie (a bare wall, or one with only a door) the viewer
     * stands inside the room: on the side facing the rest of the plan's walls. Before, a tie went
     * to the first side in the list, which put the viewer OUTSIDE an east or south wall.
     */
    fun defaultSide(wall: DrawingElement.Symbol, state: CanvasState): ViewerSide {
        val sides = sidesFor(wall)
        val counts = sides.associateWith { side -> itemsOnWall(wall, side, state).count { it.kind != Kind.OPENING } }
        val best = counts.values.maxOrNull() ?: 0
        val tied = sides.filter { counts[it] == best }
        if (tied.size == 1) return tied[0]
        return interiorSide(wall, state) ?: tied[0]
    }

    /** The side of [wall] that faces the middle of the plan's other walls, or null with no other walls. */
    fun interiorSide(wall: DrawingElement.Symbol, state: CanvasState): ViewerSide? {
        val others = Layers.onLevelOf(wall, state).filterIsInstance<DrawingElement.Symbol>()
            .filter { it.category == PlanSymbols.WALLS && it.id != wall.id }
            .map { FloorPlan.bounds(it).center }
        if (others.isEmpty()) return null
        val middle = Offset(others.map { it.x }.average().toFloat(), others.map { it.y }.average().toFloat())
        val wb = FloorPlan.bounds(wall)
        return if (isHorizontal(wall)) {
            if (middle.y >= wb.center.y) ViewerSide.BELOW else ViewerSide.ABOVE
        } else {
            if (middle.x >= wb.center.x) ViewerSide.RIGHT else ViewerSide.LEFT
        }
    }

    /**
     * The point of a door or window that lies in its wall. Windows, sliding doors and cased
     * openings are centred in the wall. A hinged door is a square the size of its swing whose
     * threshold (the unrotated bottom edge) sits on the wall's centre line, so its centre is half
     * a door-width off the wall; testing the centre is why doors never showed in elevations.
     */
    fun openingAnchor(symbol: DrawingElement.Symbol): Offset {
        if (!PlanSymbols.isDoor(symbol.symbolName)) return symbol.center
        val threshold = symbol.center + Offset(0f, symbol.size.height / 2f)
        return rotateAbout(threshold, symbol.center, symbol.rotation)
    }

    /**
     * Where along the wall (px from the viewer's left) the wall tile runs: the whole wall, or
     * for a backsplash only over the counter-height run(s) - base cabinets, vanities, the range,
     * dishwasher and other undercounter appliances, side by side - so it stops at a tall
     * cabinet, the refrigerator or open wall.
     */
    fun tileSpans(wall: DrawingElement.Symbol, spec: ElevationSpec, state: CanvasState): List<Pair<Float, Float>> {
        val length = cropPx(wall, spec, state).let { it.second - it.first }
        if (spec.tileExtent != 1) return listOf(0f to length)
        val inch = state.inchesToPx(1f)
        val runs = itemsInView(wall, spec, state)
            .filter { it.kind == Kind.FIXTURE && sitsAtCounter(it.symbol) }
            .map { it.from to it.to }.sortedBy { it.first }
        val merged = mutableListOf<Pair<Float, Float>>()
        for (r in runs) {
            val last = merged.lastOrNull()
            if (last != null && r.first <= last.second + inch) merged[merged.size - 1] = last.first to maxOf(last.second, r.second)
            else merged += r
        }
        return merged
    }

    /** Counter height and standing in the cabinet run. */
    fun sitsAtCounter(s: DrawingElement.Symbol): Boolean {
        val n = s.symbolName
        return when (s.category) {
            PlanSymbols.CABINETS -> n.startsWith("Base") || n.startsWith("Corner Base") || PlanSymbols.isVanity(n) ||
                (PlanSymbols.isFiller(n) && !n.startsWith("Upper"))
            PlanSymbols.FIXTURES -> n == "Dishwasher" || n == "Range" || n == "Kitchen Sink" || n in PlanSymbols.counterSinks
            PlanSymbols.APPLIANCES -> Appliances.atCounter(n)
            PlanSymbols.OUTDOOR -> true
            else -> false
        }
    }

    /**
     * Bottom and top (inches) of an upper. Uppers line up at the top: one shorter than the
     * elevation's "Uppers high" (an 18" one over the range, 24" over the sink) keeps the top line
     * and its bottom rises; a taller one (42") keeps the bottom and its top rises.
     */
    fun upperSpan(upper: DrawingElement.Symbol, spec: ElevationSpec): Pair<Float, Float> {
        val line = spec.upperBottomIn + spec.upperHeightIn
        val own = PlanSymbols.upperHeightOf(upper) ?: return spec.upperBottomIn to line
        return if (own < spec.upperHeightIn) (line - own) to line else spec.upperBottomIn to (spec.upperBottomIn + own)
    }

    /** Whether [s] stands on the floor in front of the wall (the base stops at it). */
    fun standsOnFloor(s: DrawingElement.Symbol): Boolean = when {
        PlanSymbols.isUpperCabinet(s) -> false
        s.category == PlanSymbols.HOODS -> false
        s.category == PlanSymbols.APPLIANCES && Appliances.isOverlay(s) -> false
        s.symbolName == PlanSymbols.WALL_HUNG_SINK -> false
        s.category == PlanSymbols.FIXTURES && s.symbolName in PlanSymbols.counterSinks -> false
        s.symbolName.startsWith("TV") && !s.symbolName.startsWith("TV Stand") -> false
        Mirrors.isMirror(s.symbolName) -> false
        BathAccessories.isAccessory(s.symbolName) -> false
        else -> true
    }

    fun lengthPx(wall: DrawingElement.Symbol): Float = if (isHorizontal(wall)) wall.size.width else wall.size.height

    fun sizePx(wall: DrawingElement.Symbol, spec: ElevationSpec, state: CanvasState): Size =
        if (spec.showerFace >= 0 && wall.category == PlanSymbols.SHOWERS) Shower.elevationSize(wall, spec.showerFace, state)
        else if (spec.stairSide >= 0 && wall.category == PlanSymbols.STAIRS) Stairs.elevationSize(wall, spec.stairSide, state)
        else if (spec.islandFace >= 0 && PlanSymbols.isIsland(wall)) islandSize(wall, spec, state)
        else if (spec.framing && wall.category == PlanSymbols.WALLS) WallFraming.elevationSize(wall, state)
        else Size(cropPx(wall, spec, state).let { it.second - it.first }, state.inchesToPx(spec.wallHeightIn))

    /** Where a point sits along the wall, measured from the end on the viewer's LEFT. */
    fun alongOf(wall: Rect, side: ViewerSide, p: Offset): Float = when (side) {
        ViewerSide.BELOW -> p.x - wall.left
        ViewerSide.ABOVE -> wall.right - p.x
        ViewerSide.RIGHT -> wall.bottom - p.y
        ViewerSide.LEFT -> p.y - wall.top
    }

    /**
     * For a diagonal corner cabinet: is its angled door at the right-hand (to) end of its run
     * along this wall? The door sits across the front-right corner of the unrotated symbol
     * (see drawCabinet), so turn that point by the symbol's rotation and see which way it lies.
     */
    fun cornerDoorAtToEnd(symbol: DrawingElement.Symbol, wall: DrawingElement.Symbol, side: ViewerSide, state: CanvasState): Boolean {
        val wb = FloorPlan.bounds(wall)
        val d = state.inchesToPx(12f)
        val doorLocal = Offset(symbol.size.width / 2f - d / 2f, symbol.size.height / 2f - d / 2f)
        val doorWorld = rotateAbout(symbol.center + doorLocal, symbol.center, symbol.rotation)
        return alongOf(wb, side, doorWorld) > alongOf(wb, side, symbol.center)
    }

    /** Extent of a footprint along the wall, measured from the end on the viewer's LEFT. */
    fun alongExtent(wall: Rect, side: ViewerSide, b: Rect): Pair<Float, Float> = when (side) {
        ViewerSide.BELOW -> Pair(b.left - wall.left, b.right - wall.left)
        ViewerSide.ABOVE -> Pair(wall.right - b.right, wall.right - b.left)
        ViewerSide.RIGHT -> Pair(wall.bottom - b.bottom, wall.bottom - b.top)
        ViewerSide.LEFT -> Pair(b.top - wall.top, b.bottom - wall.top)
    }

    /**
     * A cabinet, vanity or appliance whose front faces across this view rather than at it (Dan, Nov 25: the J&J
     * vanity against the west wall showed its doors and faucet on the north wall's elevation). Seen end-on, it
     * shows its end panel. Corner cabinets face both walls, so they never count.
     */
    fun endOn(s: DrawingElement.Symbol, side: ViewerSide): Boolean {
        if (s.category != PlanSymbols.CABINETS && s.category != PlanSymbols.APPLIANCES) return false
        if (s.symbolName.startsWith("Corner") || s.symbolName.startsWith("Island")) return false
        // A symbol's front faces south at 0 degrees, west at 90, north at 180, east at 270.
        val facingViewer = when (side) {
            ViewerSide.BELOW -> 0
            ViewerSide.ABOVE -> 180
            ViewerSide.RIGHT -> 270
            ViewerSide.LEFT -> 90
        }
        return (quarter(s) - facingViewer + 360) % 180 == 90
    }

    private fun quarter(s: DrawingElement.Symbol) = (((s.rotation % 360f) + 360f) % 360f / 90f).roundToInt() % 4 * 90

    /** An end-on item's front is at the right-hand end of its end panel, as this view sees it. */
    fun frontOnRight(s: DrawingElement.Symbol, side: ViewerSide): Boolean = quarter(s) == when (side) {
        ViewerSide.BELOW -> 270
        ViewerSide.ABOVE -> 90
        ViewerSide.RIGHT -> 180
        ViewerSide.LEFT -> 0
    }

    /** How tall an item stands, for its end panel (inches, bottom to top). */
    fun endPanelSpan(s: DrawingElement.Symbol, spec: ElevationSpec): Pair<Float, Float> = when {
        PlanSymbols.isUpperCabinet(s) -> upperSpan(s, spec)
        Mirrors.isMirror(s.symbolName) -> Mirrors.span(s)
        BathAccessories.isAccessory(s.symbolName) -> BathAccessories.span(s)
        PlanSymbols.isVanity(s.symbolName) -> 0f to PlanSymbols.vanityTop(s)
        s.symbolName.startsWith("Pantry") || PlanSymbols.isOvenCabinet(s.symbolName) -> 0f to PlanSymbols.PANTRY_HEIGHT_IN
        Appliances.isFridge(s.symbolName) -> 0f to 70f
        Appliances.isWallOven(s.symbolName) -> 0f to PlanSymbols.PANTRY_HEIGHT_IN
        else -> 0f to spec.counterHeightIn
    }

    /** The stretch of the wall an elevation shows, px along it from the viewer's left end. */
    fun cropPx(wall: DrawingElement.Symbol, spec: ElevationSpec, state: CanvasState): Pair<Float, Float> {
        val len = lengthPx(wall)
        if (spec.toIn <= spec.fromIn) return 0f to len
        val inch = state.inchesToPx(1f)
        val a = (spec.fromIn * inch).coerceIn(0f, len)
        val b = (spec.toIn * inch).coerceIn(0f, len)
        return if (b - a < inch) 0f to len else a to b
    }

    /** What stands on the wall within the elevation's stretch, measured from the stretch's left end. */
    fun itemsInView(wall: DrawingElement.Symbol, spec: ElevationSpec, state: CanvasState): List<WallItem> {
        val (a, b) = cropPx(wall, spec, state)
        val all = itemsOnWall(wall, spec.side, state)
        if (a <= 0f && b >= lengthPx(wall)) return all
        return all.mapNotNull { if (it.to <= a + 0.5f || it.from >= b - 0.5f) null else it.copy(from = (it.from - a).coerceAtLeast(0f), to = (it.to - a).coerceAtMost(b - a)) }
    }

    /**
     * What stands between the viewed face and the viewer (Natalie, Nov 28): walls parallel to the face, more than 1"
     * out from it and inside [ElevationSpec.foreIn], each followed by the doors and windows in it, farthest first so
     * nearer ones draw over them. Measured from the view's left end like [itemsInView].
     */
    fun itemsInFront(wall: DrawingElement.Symbol, spec: ElevationSpec, state: CanvasState): List<WallItem> {
        if (spec.foreIn <= 0f || wall.category != PlanSymbols.WALLS) return emptyList()
        val inch = state.inchesToPx(1f)
        val wb = FloorPlan.bounds(wall)
        val (a, b) = cropPx(wall, spec, state)
        val horizontal = isHorizontal(wall)
        val side = spec.side
        fun gap(r: Rect): Float = when (side) {
            ViewerSide.BELOW -> r.top - wb.bottom
            ViewerSide.ABOVE -> wb.top - r.bottom
            ViewerSide.RIGHT -> r.left - wb.right
            ViewerSide.LEFT -> wb.left - r.right
        }
        fun cut(r: Rect): Pair<Float, Float>? {
            val (f, t) = alongExtent(wb, side, r)
            val f2 = max(f, a)
            val t2 = min(t, b)
            return if (t2 - f2 < inch) null else (f2 - a) to (t2 - a)
        }
        val symbols = Layers.onLevelOf(wall, state).filterIsInstance<DrawingElement.Symbol>()
        val openings = symbols.filter { it.category == PlanSymbols.DOORS_WINDOWS }
        val out = mutableListOf<WallItem>()
        symbols.filter { it.category == PlanSymbols.WALLS && it.id != wall.id && !DerivedLayers.isGenerated(it) && isHorizontal(it) == horizontal }
            .map { it to FloorPlan.bounds(it) }
            .filter { (_, r) -> gap(r) >= inch && gap(r) <= (spec.foreIn - 1f) * inch }
            .sortedByDescending { (_, r) -> gap(r) }
            .forEach { (w, r) ->
                val (f, t) = cut(r) ?: return@forEach
                out += WallItem(w, f, t, Kind.FORE_WALL)
                for (o in openings) {
                    if (!r.inflate(2f * inch).contains(openingAnchor(o))) continue
                    val (of, ot) = cut(FloorPlan.bounds(o)) ?: continue
                    out += WallItem(o, of, ot, Kind.OPENING)
                }
            }
        return out
    }

    fun itemsOnWall(wall: DrawingElement.Symbol, side: ViewerSide, state: CanvasState): List<WallItem> {
        val wb = FloorPlan.bounds(wall)
        val inch = state.inchesToPx(1f)
        val length = lengthPx(wall)
        val horizontalWall = isHorizontal(wall)
        val items = mutableListOf<WallItem>()
        for (s in state.elements.filterIsInstance<DrawingElement.Symbol>()) {
            if (s.id == wall.id) continue
            val b = FloorPlan.bounds(s)
            val (from, to) = alongExtent(wb, side, b)
            if (to <= 0f || from >= length) continue
            val kind: Kind = when (s.category) {
                PlanSymbols.DOORS_WINDOWS -> if (wb.inflate(2f * inch).contains(openingAnchor(s))) Kind.OPENING else continue
                PlanSymbols.WALLS -> {
                    val perpendicular = (b.width >= b.height) != horizontalWall
                    val touches = when (side) {
                        ViewerSide.BELOW -> abs(b.top - wb.bottom) <= inch
                        ViewerSide.ABOVE -> abs(b.bottom - wb.top) <= inch
                        ViewerSide.RIGHT -> abs(b.left - wb.right) <= inch
                        ViewerSide.LEFT -> abs(b.right - wb.left) <= inch
                    }
                    if (perpendicular && touches) Kind.CUT_WALL else continue
                }
                // Wall devices on this face: their centre within 8" of it, on the viewer's side.
                Mep.ELECTRICAL, Mep.HVAC, Mep.PLUMBING -> {
                    if (!Mep.isWallDevice(s.symbolName)) continue
                    val c = s.center
                    val off = when (side) {
                        ViewerSide.BELOW -> c.y - wb.bottom
                        ViewerSide.ABOVE -> wb.top - c.y
                        ViewerSide.RIGHT -> c.x - wb.right
                        ViewerSide.LEFT -> wb.left - c.x
                    }
                    if (off >= -1f * inch && off <= 8f * inch) Kind.DEVICE else continue
                }
                PlanSymbols.FIXTURES, PlanSymbols.CABINETS, PlanSymbols.OUTDOOR, PlanSymbols.CLOSET, PlanSymbols.FURNITURE,
                PlanSymbols.APPLIANCES, PlanSymbols.HOODS -> {
                    if (s.symbolName.startsWith("Island")) continue
                    // Signed gap from the viewed face to the item's back edge: positive = in front of the wall.
                    val back = when (side) {
                        ViewerSide.BELOW -> b.top - wb.bottom
                        ViewerSide.ABOVE -> wb.top - b.bottom
                        ViewerSide.RIGHT -> b.left - wb.right
                        ViewerSide.LEFT -> wb.left - b.right
                    }
                    if (back >= -3f * inch && back <= BACK_REACH_IN * inch) Kind.FIXTURE else continue
                }
                else -> continue
            }
            items += WallItem(s, from.coerceIn(0f, length), to.coerceIn(0f, length), kind)
        }
        return items.sortedBy { it.from }
    }

    /**
     * The elevation as canvas elements. [origin] is the bottom-left corner of the floor line; the
     * view runs to the right and up from there, at the drawing's scale.
     */
    /**
     * The view with an ink that shows on [background]. The drawing's default ink is white (made
     * for the Blueprint canvas), and an elevation is plain lines and boxes that keep their colour,
     * unlike plan symbols, which draw black on a light canvas. So on the White canvas an elevation
     * placed with white ink came out white on white: invisible. Ink too close to the canvas is
     * swapped for black (light canvas) or white (dark canvas); any other colour is kept.
     */
    fun withVisibleInk(view: DrawingElement.ElevationView, background: androidx.compose.ui.graphics.Color): DrawingElement.ElevationView =
        view.copy(color = visibleInk(view.color, background))

    fun visibleInk(ink: androidx.compose.ui.graphics.Color, background: androidx.compose.ui.graphics.Color): androidx.compose.ui.graphics.Color {
        val lightCanvas = background.luminance() > 0.5f
        val lightInk = ink.luminance() > 0.5f
        return if (lightCanvas != lightInk) ink
        else if (lightCanvas) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White
    }

    /** What an [DrawingElement.ElevationView] shows right now: rebuilt from the plan every time it is drawn. */
    fun partsOf(view: DrawingElement.ElevationView, state: CanvasState): List<DrawingElement> {
        val wall = state.elements.find { it.id == view.spec.wallId } as? DrawingElement.Symbol
        return when {
            wall == null -> missingWall(view, state)
            view.spec.showerFace >= 0 && wall.category == PlanSymbols.SHOWERS ->
                Shower.buildElevation(wall, view.spec.showerFace, view.origin, state, view.color)
            view.spec.stairSide >= 0 && wall.category == PlanSymbols.STAIRS ->
                Stairs.buildElevation(wall, view.spec.stairSide, view.origin, state, view.color)
            view.spec.islandFace >= 0 && PlanSymbols.isIsland(wall) ->
                buildIsland(wall, view.spec, view.origin, state, view.color)
            view.spec.framing && wall.category == PlanSymbols.WALLS ->
                WallFraming.buildElevation(wall, view.spec.side, view.origin, state, view.color)
            else -> build(wall, view.spec, view.origin, state, view.color)
        }
    }

    /** The wall this view was made from is gone: keep the frame so the view can still be found and deleted. */
    fun missingWall(view: DrawingElement.ElevationView, state: CanvasState): List<DrawingElement> {
        val h = state.inchesToPx(view.spec.wallHeightIn)
        return listOf(
            DrawingElement.Rectangle(topLeft = Offset(view.origin.x, view.origin.y - h), size = Size(view.size.width, h), color = view.color, strokeWidth = 1f),
            DrawingElement.Text(text = "Elevation: its wall was deleted", topLeft = view.origin + Offset(0f, state.inchesToPx(2f)), fontSize = (state.inchesToPx(6f)).coerceIn(10f, 36f), color = view.color)
        )
    }

    /**
     * [freeStanding]: no wall behind (an island): no ceiling or wall-end lines, only the floor.
     * [title] replaces the usual "Elevation, ... wide x ... high" line. [counterExtendIn] runs
     * the countertop past the first run's left end and the last run's right end (an overhang).
     */
    fun build(
        wall: DrawingElement.Symbol, spec: ElevationSpec, origin: Offset, state: CanvasState,
        color: androidx.compose.ui.graphics.Color = state.currentColor,
        freeStanding: Boolean = false, title: String? = null, counterExtendIn: Pair<Float, Float> = 0f to 0f
    ): List<DrawingElement> {
        val inch = state.inchesToPx(1f)
        // The stretch of the wall shown (Nov 25): the whole wall, a room's part of it, or a length typed in.
        val (cropA, _) = cropPx(wall, spec, state)
        val length = cropPx(wall, spec, state).let { it.second - it.first }
        val heavy = 3f
        val medium = 2f
        val light = 1f
        val out = mutableListOf<DrawingElement>()

        fun px(xLocal: Float, hIn: Float) = Offset(origin.x + xLocal, origin.y - hIn * inch)
        fun line(x1: Float, h1: Float, x2: Float, h2: Float, sw: Float = light) {
            out += DrawingElement.Line(start = px(x1, h1), end = px(x2, h2), color = color, strokeWidth = sw)
        }
        // With wall tile on, everything standing in front of the wall hides the tile behind it.
        val tiled = spec.tileToIn > spec.tileFromIn
        // Wainscot on this face of the wall (Wainscot, Nov 25): kept on the wall, so it's here on every rebuild.
        val wainscot = if (!freeStanding && spec.showerFace < 0 && spec.islandFace < 0 && spec.stairSide < 0 && !spec.framing)
            Wainscot.specOf(wall, spec.side) else null
        // Art and wallpaper on this face of the wall (WallDecor, Nov 25), kept on the wall like the wainscot.
        val decor = if (!freeStanding && spec.showerFace < 0 && spec.islandFace < 0 && spec.stairSide < 0 && !spec.framing)
            WallDecorations.on(state, wall.id, spec.side) else emptyList()
        val opaque = if (tiled || wainscot != null || decor.isNotEmpty()) Fill(pattern = FillPattern.SOLID, color = state.backgroundColor) else Fill()
        fun rect(xFrom: Float, xTo: Float, hBottom: Float, hTop: Float, sw: Float = medium, fill: Fill = opaque) {
            if (xTo <= xFrom || hTop <= hBottom) return
            out += DrawingElement.Rectangle(topLeft = px(xFrom, hTop), size = Size(xTo - xFrom, (hTop - hBottom) * inch), color = color, strokeWidth = sw, fill = fill)
        }
        fun circle(xc: Float, hc: Float, rIn: Float, sw: Float = light) {
            out += DrawingElement.Circle(center = px(xc, hc), radius = rIn * inch, color = color, strokeWidth = sw)
        }
        /**
         * Door fronts across [xFrom]..[xTo] between two heights; [count] doors (two from 30"
         * when 0). Knobs sit near the top of a base door and near the BOTTOM of an upper's
         * ([knobsLow]), where a hand reaches them.
         */
        // The door style and hardware of the cabinet being drawn (set per item below).
        var doorStyle = PlanSymbols.STYLE_SLAB
        var hardware = PlanSymbols.HW_KNOBS_PULLS
        /** The style's panel inside one door or drawer face, [x1]..[x2] px by [h1]..[h2] inches. */
        fun facePanel(x1: Float, x2: Float, h1: Float, h2: Float, drawer: Boolean) {
            val rail = if (drawer) 1.25f else 2.5f
            if ((x2 - x1) <= 2f * rail * inch + inch || (h2 - h1) <= 2f * rail + 1f) return
            when (doorStyle) {
                PlanSymbols.STYLE_SHAKER -> rect(x1 + rail * inch, x2 - rail * inch, h1 + rail, h2 - rail, light)
                PlanSymbols.STYLE_RAISED -> {
                    rect(x1 + rail * inch, x2 - rail * inch, h1 + rail, h2 - rail, light)
                    if (!drawer && (x2 - x1) > 9f * inch && (h2 - h1) > 9f) rect(x1 + 4f * inch, x2 - 4f * inch, h1 + 4f, h2 - 4f, light)
                }
                PlanSymbols.STYLE_GLASS -> {
                    rect(x1 + rail * inch, x2 - rail * inch, h1 + rail, h2 - rail, light)
                    if (!drawer) {
                        // Two short glints across the glass.
                        val gx = x1 + (x2 - x1) * 0.35f
                        val gh = h2 - (h2 - h1) * 0.3f
                        line(gx, gh, gx + 3f * inch, gh - 3f)
                        line(gx + 1.5f * inch, gh - 3f, gx + 4f * inch, gh - 5.5f)
                    }
                }
                else -> Unit
            }
        }
        fun doors(xFrom: Float, xTo: Float, hBottom: Float, hTop: Float, count: Int = 0, knobsLow: Boolean = false) {
            val inset = inch
            rect(xFrom + inset, xTo - inset, hBottom + 1f, hTop - 1f, light)
            val two = if (count in 1..2) count == 2 else xTo - xFrom >= 30f * inch
            val mid = (xFrom + xTo) / 2f
            if (two) line(mid, hBottom + 1f, mid, hTop - 1f)
            if (two) { facePanel(xFrom + inset, mid, hBottom + 1f, hTop - 1f, false); facePanel(mid, xTo - inset, hBottom + 1f, hTop - 1f, false) }
            else facePanel(xFrom + inset, xTo - inset, hBottom + 1f, hTop - 1f, false)
            val knobH = if (knobsLow) hBottom + 3f else minOf(hTop - 3f, hBottom + (hTop - hBottom) * 0.8f)
            val knobXs = if (two) listOf(mid - 1.5f * inch, mid + 1.5f * inch) else listOf(xTo - 2.5f * inch)
            for (kx in knobXs) {
                if (hardware == PlanSymbols.HW_BAR_PULLS) {
                    // A 5" bar standing upright by the latch edge; on an upper it starts low.
                    val (lo, hi) = if (knobsLow) Pair(hBottom + 2f, hBottom + 7f) else Pair(knobH - 2.5f, knobH + 2.5f)
                    line(kx, lo, kx, hi, medium)
                } else circle(kx, knobH, 0.5f)
            }
        }
        /**
         * A diagonal corner unit seen from one of its walls: most of its width is the blank
         * side of the cabinet, and the angled door shows foreshortened, [doorIn] wide, at the
         * end that faces the room ([doorAtTo]).
         */
        fun cornerUnit(xFrom: Float, xTo: Float, hBottom: Float, hTop: Float, doorAtTo: Boolean, doorIn: Float, upper: Boolean) {
            val doorW = minOf(doorIn * inch, xTo - xFrom)
            val doorFrom = if (doorAtTo) xTo - doorW else xFrom
            val doorTo = if (doorAtTo) xTo else xFrom + doorW
            val edge = if (doorAtTo) doorFrom else doorTo
            line(edge, hBottom, edge, hTop, light) // where the side panel meets the angled door
            doors(doorFrom, doorTo, hBottom, hTop, 1, knobsLow = upper)
        }
        /** A stack of [n] equal drawers between two heights, pulls centred. */
        fun drawers(xFrom: Float, xTo: Float, hBottom: Float, hTop: Float, n: Int) {
            val each = (hTop - hBottom) / n
            val xc2 = (xFrom + xTo) / 2f
            for (i in 0 until n) {
                val b = hBottom + each * i
                rect(xFrom + inch, xTo - inch, b + 0.5f, b + each - 0.5f, light)
                facePanel(xFrom + inch, xTo - inch, b + 0.5f, b + each - 0.5f, true)
                if (hardware == PlanSymbols.HW_KNOBS) circle(xc2, b + each / 2f, 0.5f)
                else line(xc2 - 2f * inch, b + each / 2f, xc2 + 2f * inch, b + each / 2f, medium)
            }
        }
        /** A base cabinet's chosen fronts between the toe kick and the counter. */
        fun fronts(symbol: DrawingElement.Symbol, xFrom: Float, xTo: Float, hBottom: Float, hTop: Float) {
            val count = PlanSymbols.doorCount(symbol, (xTo - xFrom) / inch)
            when (PlanSymbols.front(symbol)) {
                PlanSymbols.FRONT_DRAWER_DOORS -> {
                    // A 6" drawer under the counter, doors below it.
                    drawers(xFrom, xTo, hTop - 7f, hTop, 1)
                    doors(xFrom, xTo, hBottom, hTop - 7f, count)
                }
                PlanSymbols.FRONT_THREE_DRAWERS -> drawers(xFrom, xTo, hBottom, hTop, 3)
                PlanSymbols.FRONT_FOUR_DRAWERS -> drawers(xFrom, xTo, hBottom, hTop, 4)
                else -> doors(xFrom, xTo, hBottom, hTop, count)
            }
        }

        /**
         * A closet rod at [rodIn] off the floor with a 3/4" shelf 2" above it. Just the shelf
         * and the rod (with its end brackets): hanging clothes made the drawing too busy.
         */
        fun shelfAndRod(xFrom: Float, xTo: Float, rodIn: Float) {
            val shelfIn = rodIn + 2f
            val p = 0.75f * inch
            rect(xFrom + p, xTo - p, shelfIn, shelfIn + 0.75f, light)
            line(xFrom + p, rodIn, xTo - p, rodIn, medium)
            // Rod brackets up to the shelf at each end.
            line(xFrom + p + inch, rodIn, xFrom + p + inch, shelfIn)
            line(xTo - p - inch, rodIn, xTo - p - inch, shelfIn)
        }
        /** The carcass every closet unit shares: a 3/4" pilaster at each end, 84" tall, with a top. */
        fun closetUnit(xFrom: Float, xTo: Float) {
            val p = 0.75f * inch
            rect(xFrom, xFrom + p, 0f, CLOSET_UNIT_HEIGHT_IN, medium)
            rect(xTo - p, xTo, 0f, CLOSET_UNIT_HEIGHT_IN, medium)
            rect(xFrom + p, xTo - p, CLOSET_UNIT_HEIGHT_IN - 0.75f, CLOSET_UNIT_HEIGHT_IN, light)
        }
        /** A table or desk top at [topIn] on legs set 2" in from the ends. */
        fun tableWithLegs(xFrom: Float, xTo: Float, topIn: Float) {
            rect(xFrom, xTo, topIn - 1.5f, topIn)
            line(xFrom + 2f * inch, 0f, xFrom + 2f * inch, topIn - 1.5f, medium)
            line(xTo - 2f * inch, 0f, xTo - 2f * inch, topIn - 1.5f, medium)
        }

        // Wall tile, so everything in front of it is drawn over it. Drawn after the paint and wallpaper (Dan, Dec 1:
        // a painted kitchen wall covered its tile backsplash): the tile goes on over them, and art hangs on top.
        var tileDrawn = false
        fun drawTile() {
            if (tileDrawn || !tiled) return
            tileDrawn = true
            val top = spec.tileToIn.coerceAtMost(spec.wallHeightIn)
            val pattern = Shower.tilePatterns.getOrElse(spec.tilePattern) { FillPattern.TILE }
            for ((a, b) in tileSpans(wall, spec, state)) {
                // Solid under the tile lines, so no paint or wallpaper shows between them.
                if (decor.isNotEmpty()) rect(a, b, spec.tileFromIn, top, light, Fill(pattern = FillPattern.SOLID, color = state.backgroundColor))
                rect(a, b, spec.tileFromIn, top, light, Fill(
                    pattern = pattern, spacing = spec.tileSizeIn.coerceAtLeast(1f) * inch, lineWidth = 0.75f,
                    length = if (spec.tileLengthIn > 0f) spec.tileLengthIn * inch else 0f
                ))
            }
        }
        // Frame: floor, ceiling, ends (an island stands free: just its floor line).
        line(0f, 0f, length, 0f, heavy)
        if (!freeStanding) {
            line(0f, spec.wallHeightIn, length, spec.wallHeightIn, medium)
            line(0f, 0f, 0f, spec.wallHeightIn, medium)
            line(length, 0f, length, spec.wallHeightIn, medium)
        }

        val counterTop = spec.counterHeightIn
        val counterRuns = mutableListOf<Pair<Float, Float>>()
        // Uppers and pantries (from, to, bottom, top), for the crown and the valance.
        val upperRuns = mutableListOf<FloatArray>()
        val items = itemsInView(wall, spec, state)
        // Wallpaper (above the wainscot when there is one) and art, behind everything standing in front of the wall;
        // doors, windows, trim and cabinets are drawn over them with a solid fill, so they cut through.
        // Wallpaper first, then art, so the art hangs on the paper whichever was added first.
        // Paint first (Nov 26), then wallpaper over it, then art on top.
        for (d in decor.sortedBy { when (it.kind) { WallDecor.PAINT -> 0; WallDecor.WALLPAPER -> 1; else -> 2 } }) {
            if (d.kind != WallDecor.PAINT && d.kind != WallDecor.WALLPAPER) drawTile()
            if (d.kind == WallDecor.PAINT) {
                // The paint colour over the wall face above any wainscot, its number and name in the top corner.
                val paint = Color(0xFF000000.toInt() or d.rgb)
                val bottom = wainscot?.heightIn?.coerceAtMost(spec.wallHeightIn) ?: 0f
                // Just its rooms along the wall (0 = the whole face), cut to this view's length.
                val spansPx = if (d.rooms == 0) listOf(0f to length) else Wainscot.roomSpans(wall, spec.side, state)
                    .filterIndexed { i, _ -> (d.rooms shr i) and 1 == 1 }
                    .map { (f, t) -> (f * inch - cropA).coerceIn(0f, length) to (t * inch - cropA).coerceIn(0f, length) }
                    .filter { it.second - it.first > inch }
                if (spansPx.isEmpty()) continue
                for ((x1, x2) in spansPx) rect(x1, x2, bottom, spec.wallHeightIn, 0.5f, Fill(pattern = FillPattern.SOLID, color = paint))
                val tag = (inch * 3f).coerceIn(8f, 24f)
                val dark = (0.299f * paint.red + 0.587f * paint.green + 0.114f * paint.blue) < 0.5f
                out += DrawingElement.Text(text = "PAINT: " + d.paintLabel.uppercase(), topLeft = Offset(origin.x + spansPx.first().first + 3f * inch, px(0f, spec.wallHeightIn - 3f).y),
                    fontSize = tag, color = if (dark) Color.White else color)
                continue
            }
            val pic = WallDecorations.picture(state, d.pictureId) ?: continue
            if (d.kind == WallDecor.WALLPAPER) {
                val bottom = wainscot?.heightIn?.coerceAtMost(spec.wallHeightIn) ?: 0f
                val rh = WallDecorations.heightFor(pic, d.repeatIn)
                for (t in WallDecorations.tiles(0f, length / inch, bottom, spec.wallHeightIn, d.repeatIn, rh)) {
                    out += DrawingElement.Image(bitmap = pic.bitmap, topLeft = px(t[0] * inch, t[1] + t[3]),
                        size = Size(t[2] * inch, t[3] * inch), srcW = t[4], srcH = t[5])
                }
            } else {
                val x = d.xIn * inch - cropA
                if (x + d.widthIn * inch <= 0f || x >= length) continue
                // The frame is solid, so the wallpaper stops at its outside edge (Dan, Nov 25); the picture goes on it.
                val f = d.frameIn.coerceAtLeast(0f)
                if (f > 0f) rect(x - f * inch, x + (d.widthIn + f) * inch, d.bottomIn - f, d.bottomIn + d.heightIn + f, medium,
                    Fill(pattern = FillPattern.SOLID, color = state.backgroundColor))
                out += DrawingElement.Image(bitmap = pic.bitmap, topLeft = px(x, d.bottomIn + d.heightIn), size = Size(d.widthIn * inch, d.heightIn * inch))
                if (f > 0f) rect(x, x + d.widthIn * inch, d.bottomIn, d.bottomIn + d.heightIn, light, Fill())
            }
        }
        drawTile()
        // Wainscot behind everything standing in front of the wall: it stops at the door casings and runs
        // under the windows whose trim comes below it (Dan's rules, Wainscot).
        if (wainscot != null) {
            val doorsIn = mutableListOf<Pair<Float, Float>>()
            val windowsIn = mutableListOf<Wainscot.Window>()
            val rawWindows = mutableListOf<FloatArray>()
            for (o in items.filter { it.kind == Kind.OPENING }) {
                val win = PlanSymbols.isWindow(o.symbol.symbolName)
                if (!win) {
                    val (a, b) = if (spec.trimOn) Trim.outerEdges(o.from, o.to, false, Trim.specFor(o.symbol, spec), inch) else (o.from to o.to)
                    doorsIn += a / inch to b / inch; continue
                }
                val sill = o.symbol.properties[PlanSymbols.PROP_SILL_IN] ?: spec.sillIn
                val top = sill + (o.symbol.properties[PlanSymbols.PROP_HEIGHT_IN] ?: spec.windowHeightIn)
                rawWindows += floatArrayOf(o.from, o.to, sill, top)
            }
            // A gang of windows is one unit here too, so the wainscot runs under it in one piece (Nov 25).
            for (g in Trim.gangs(rawWindows, inch)) {
                val first = rawWindows[g.minBy { rawWindows[it][0] }]
                val last = rawWindows[g.maxBy { rawWindows[it][1] }]
                val sill = first[2]
                val (a, b) = if (spec.trimOn) Trim.outerEdges(first[0], last[1], true, spec, inch) else (first[0] to last[1])
                val trimBottom = if (!spec.trimOn) sill else if (spec.windowTrim == 1) sill - Trim.STOOL_IN - spec.casingIn else sill - spec.casingIn
                windowsIn += Wainscot.Window(a / inch, b / inch, trimBottom)
            }
            // Walls butting into this one cut it too, and it goes only in the rooms picked along the wall.
            val cuts = items.filter { it.kind == Kind.CUT_WALL }.map { it.from / inch to it.to / inch }
            doorsIn += cuts
            // Rooms are counted along the whole wall, then moved to this elevation's stretch.
            Wainscot.roomSpans(wall, spec.side, state).forEachIndexed { i, r -> if (!wainscot.inRoom(i)) doorsIn += (r.first - cropA / inch) to (r.second - cropA / inch) }
            // It stops behind base cabinets, counters, tall units and floor-standing appliances.
            for (it in items.filter { it.kind == Kind.FIXTURE && Wainscot.stopsBehind(it.symbol, wainscot.style) }) doorsIn += it.from / inch to it.to / inch
            val top = wainscot.heightIn.coerceAtMost(spec.wallHeightIn)
            val stretches = Wainscot.stretches(length / inch, top, doorsIn, windowsIn)
            for (m in Wainscot.marks(wainscot, stretches, spec.baseIn)) when (m) {
                is Wainscot.Mark.Box -> if (m.tile) rect(m.x1 * inch, m.x2 * inch, m.h1, m.h2, light, Fill(
                    pattern = FillPattern.BRICK, spacing = Wainscot.TILE_COURSE_IN * inch, lineWidth = 0.75f, length = Wainscot.TILE_LENGTH_IN * inch))
                    else rect(m.x1 * inch, m.x2 * inch, m.h1, m.h2, if (m.heavy) medium else light, Fill())
                is Wainscot.Mark.Seg -> line(m.x1 * inch, m.h1, m.x2 * inch, m.h2)
            }
        }
        // Vanities carry their own top height; sinks set into a vanity sit at that height
        // instead of the kitchen counter's. Vanity tops are kept apart from the counter runs.
        val vanities = items.filter { it.kind == Kind.FIXTURE && it.symbol.category == PlanSymbols.CABINETS && PlanSymbols.isVanity(it.symbol.symbolName) }
        val vanityRuns = mutableListOf<Triple<Float, Float, Float>>()
        fun overlaps(a: WallItem, from: Float, to: Float) = a.from < to - 0.5f * inch && a.to > from + 0.5f * inch
        fun vanityUnder(from: Float, to: Float) = vanities.firstOrNull { overlaps(it, from, to) }
        fun hostTop(from: Float, to: Float): Float = vanityUnder(from, to)?.let { PlanSymbols.vanityTop(it.symbol) } ?: counterTop
        val sinkItems = items.filter { it.kind == Kind.FIXTURE && it.symbol.category == PlanSymbols.FIXTURES && it.symbol.symbolName in PlanSymbols.counterSinks }
        val aprons = sinkItems.filter { it.symbol.symbolName == PlanSymbols.FARMHOUSE_SINK }
        /** A faucet standing on a top at [topIn]: spout up and over the bowl. */
        // Faucets stand in front of the wall and its trim: drawn last, after the window trim (Dan, Nov 25: the
        // kitchen faucet was cut off by the trim of the window over the sink).
        val faucets = mutableListOf<FloatArray>()
        fun faucet(xc: Float, topIn: Float, tall: Float = 8f) { faucets += floatArrayOf(xc, topIn, tall) }
        // The appliance and hood drawings use this builder's own helpers.
        val rectFn: (Float, Float, Float, Float, Float, Fill) -> Unit = { a, b, c, d, e, f -> rect(a, b, c, d, e, f) }
        val lineFn: (Float, Float, Float, Float, Float) -> Unit = { a, b, c, d, e -> line(a, b, c, d, e) }
        val circleFn: (Float, Float, Float, Float) -> Unit = { a, b, c, d -> circle(a, b, c, d) }
        val doorsFn: (Float, Float, Float, Float, Int, Boolean) -> Unit = { a, b, c, d, e, f -> doors(a, b, c, d, e, f) }
        val drawersFn: (Float, Float, Float, Float, Int) -> Unit = { a, b, c, d, e -> drawers(a, b, c, d, e) }
        val appliancePen = object : Appliances.ElevPen {
            override val inch = inch
            override fun rect(x1: Float, x2: Float, h1: Float, h2: Float, sw: Float) = rectFn(x1, x2, h1, h2, sw, opaque)
            override fun line(x1: Float, h1: Float, x2: Float, h2: Float, sw: Float) = lineFn(x1, h1, x2, h2, sw)
            override fun circle(xc: Float, hc: Float, rIn: Float, sw: Float) = circleFn(xc, hc, rIn, sw)
            override fun doors(x1: Float, x2: Float, h1: Float, h2: Float, count: Int, knobsLow: Boolean) = doorsFn(x1, x2, h1, h2, count, knobsLow)
            override fun drawers(x1: Float, x2: Float, h1: Float, h2: Float, n: Int) = drawersFn(x1, x2, h1, h2, n)
            override fun blank(x1: Float, x2: Float, h1: Float, h2: Float) {
                if (!(tiled || wainscot != null || decor.isNotEmpty()) || x2 <= x1 || h2 <= h1) return
                out += DrawingElement.Rectangle(
                    topLeft = px(x1, h2), size = Size(x2 - x1, (h2 - h1) * inch),
                    color = androidx.compose.ui.graphics.Color.Transparent, strokeWidth = 0f, fill = opaque
                )
            }
        }
        for (item in items) {
            // Seen end-on: just its end panel - toe kick and the edge of the top on a base or vanity (Nov 25).
            if (item.kind == Kind.FIXTURE && endOn(item.symbol, spec.side)) {
                val (bottom, top) = endPanelSpan(item.symbol, spec)
                val onFloor = bottom <= 0.5f
                if (onFloor && top <= spec.counterHeightIn + 0.5f) {
                    // Base or vanity: the box over a 4" x 3" toe kick, the top 1 1/2" over it.
                    if (frontOnRight(item.symbol, spec.side)) rect(item.from, item.to - 3f * inch, 0f, 4f, light)
                    else rect(item.from + 3f * inch, item.to, 0f, 4f, light)
                    rect(item.from, item.to, 4f, top - 1.5f, medium)
                    rect(item.from - 0.5f * inch, item.to + 0.5f * inch, top - 1.5f, top, medium)
                } else rect(item.from, item.to, bottom, top, medium)
                continue
            }
            doorStyle = PlanSymbols.doorStyle(item.symbol)
            hardware = PlanSymbols.hardware(item.symbol)
            val from = item.from
            val to = item.to
            val w = to - from
            val xc = (from + to) / 2f
            val name = item.symbol.symbolName
            when (item.kind) {
                Kind.DEVICE, Kind.FORE_WALL -> Unit // devices drawn after everything, below; walls in front at the end
                Kind.CUT_WALL -> {
                    rect(from, to, 0f, spec.wallHeightIn, medium)
                    line(from, 0f, to, spec.wallHeightIn)
                    line(from, spec.wallHeightIn, to, 0f)
                }
                // Each door or window can carry its own height (and a window its sill) in its
                // properties; the elevation's wall-wide numbers are only the fallback.
                Kind.OPENING -> when {
                    PlanSymbols.isWindow(name) -> {
                        val sill = item.symbol.properties[PlanSymbols.PROP_SILL_IN] ?: spec.sillIn
                        val top = sill + (item.symbol.properties[PlanSymbols.PROP_HEIGHT_IN] ?: spec.windowHeightIn)
                        rect(from, to, sill, top, medium)
                        // Drawn the way it opens (PlanSymbols.windowType).
                        val mid = (sill + top) / 2f
                        val win = item.symbol
                        when (PlanSymbols.windowType(win)) {
                            PlanSymbols.WINDOW_SLIDER -> line(xc, sill, xc, top)
                            PlanSymbols.WINDOW_CASEMENT -> {
                                // The swing lines meet at the hinge side: find which end of this view it is.
                                val vertical = win.size.height > win.size.width
                                val half = (if (vertical) win.size.height else win.size.width) / 2f
                                val edge = if (PlanSymbols.hingeRight(win)) half else -half
                                val hinge = win.center + if (vertical) Offset(0f, edge) else Offset(edge, 0f)
                                val wb = FloorPlan.bounds(wall)
                                val hingeAtTo = alongOf(wb, spec.side, hinge) > alongOf(wb, spec.side, win.center)
                                val hx = if (hingeAtTo) to else from
                                val lx = if (hingeAtTo) from else to
                                line(lx, top, hx, mid)
                                line(lx, sill, hx, mid)
                            }
                            PlanSymbols.WINDOW_AWNING -> {
                                // Hinged at the top: the swing lines meet there.
                                line(from, sill, xc, top)
                                line(to, sill, xc, top)
                            }
                            PlanSymbols.WINDOW_FIXED -> {}
                            else -> line(from, mid, to, mid) // double hung: the meeting rail
                        }
                        if (!spec.trimOn) rect(from - inch, to + inch, sill - 1.5f, sill, light) // sill (the trim brings its own stool)
                    }
                    PlanSymbols.isOpening(name) -> {
                        // Cased opening: the hole with its casing, nothing hung in it.
                        val doorH = item.symbol.properties[PlanSymbols.PROP_HEIGHT_IN] ?: spec.doorHeightIn
                        rect(from, to, 0f, doorH, medium)
                        if (!spec.trimOn) rect(from - 2f * inch, to + 2f * inch, 0f, doorH + 2f, light)
                    }
                    PlanSymbols.isPocketDoor(name) -> {
                        // One slab filling the opening, a recessed pull at the edge away from the pocket.
                        val doorH = item.symbol.properties[PlanSymbols.PROP_HEIGHT_IN] ?: spec.doorHeightIn
                        rect(from, to, 0f, doorH, medium)
                        val d = item.symbol
                        // The latch edge in the symbol's own frame (vertical walls draw it turned), then along this view.
                        val vertical = d.size.height > d.size.width
                        val half = (if (vertical) d.size.height else d.size.width) / 2f
                        val edge = if (PlanSymbols.pocketRight(d)) -half else half
                        val latch = d.center + if (vertical) Offset(0f, edge) else Offset(edge, 0f)
                        val wb = FloorPlan.bounds(wall)
                        val latchAtTo = alongOf(wb, spec.side, latch) > alongOf(wb, spec.side, d.center)
                        val px = if (latchAtTo) to - 2.5f * inch else from + 2.5f * inch
                        rect(px - 0.75f * inch, px + 0.75f * inch, 34f, 40f, light)
                    }
                    PlanSymbols.isBarnDoor(name) -> {
                        // Dan, Nov 27: the panel hung over the opening, lapping it 1" each side, the track and hangers above.
                        val doorH = item.symbol.properties[PlanSymbols.PROP_HEIGHT_IN] ?: spec.doorHeightIn
                        rect(from - inch, to + inch, 0f, doorH + 1f, medium)
                        if (PlanSymbols.isBiParting(name)) line(xc, 0f, xc, doorH + 1f)
                        val span = to - from + 2f * inch
                        val t1 = if (PlanSymbols.isBiParting(name)) from - inch - span / 2f else from - inch - span
                        val t2 = if (PlanSymbols.isBiParting(name)) to + inch + span / 2f else to + inch + span
                        rect(t1, t2, doorH + 3f, doorH + 4.5f, light)
                        for (hx in listOf(from + 4f * inch, to - 4f * inch)) line(hx, doorH + 1f, hx, doorH + 3f)
                    }
                    PlanSymbols.isBifold(name) -> {
                        // The panels' joints, each panel a quarter (a pair) or half of the opening.
                        val doorH = item.symbol.properties[PlanSymbols.PROP_HEIGHT_IN] ?: spec.doorHeightIn
                        rect(from, to, 0f, doorH, medium)
                        val n = if (PlanSymbols.isBifoldPair(name, (to - from) / inch)) 4 else 2
                        for (i in 1 until n) { val x = from + (to - from) * i / n; line(x, 0f, x, doorH) }
                    }
                    PlanSymbols.isDoubleDoor(name) -> {
                        // Two leaves, each with its panel, meeting at the middle.
                        val doorH = item.symbol.properties[PlanSymbols.PROP_HEIGHT_IN] ?: spec.doorHeightIn
                        rect(from, to, 0f, doorH, medium)
                        line(xc, 0f, xc, doorH)
                        rect(from + 3f * inch, xc - 3f * inch, 8f, doorH - 8f, light)
                        rect(xc + 3f * inch, to - 3f * inch, 8f, doorH - 8f, light)
                        circle(xc - 2f * inch, 36f, 1f); circle(xc + 2f * inch, 36f, 1f)
                    }
                    PlanSymbols.isSlidingDoor(name) -> {
                        val doorH = item.symbol.properties[PlanSymbols.PROP_HEIGHT_IN] ?: spec.doorHeightIn
                        rect(from, to, 0f, doorH, medium)
                        line(xc, 0f, xc, doorH)
                        line(xc - 2f * inch, 30f, xc - 2f * inch, 42f)
                        line(xc + 2f * inch, 30f, xc + 2f * inch, 42f)
                    }
                    else -> {
                        val doorH = item.symbol.properties[PlanSymbols.PROP_HEIGHT_IN] ?: spec.doorHeightIn
                        rect(from, to, 0f, doorH, medium)
                        rect(from + 3f * inch, to - 3f * inch, 8f, doorH - 8f, light)
                        // The knob is on the latch jamb: find which end of this view it is at.
                        val d = item.symbol
                        val latchLocal = Offset(if (PlanSymbols.hingeRight(d)) -d.size.width / 2f else d.size.width / 2f, d.size.height / 2f)
                        val latch = rotateAbout(d.center + latchLocal, d.center, d.rotation)
                        val wb = FloorPlan.bounds(wall)
                        val latchAtTo = alongOf(wb, spec.side, latch) > alongOf(wb, spec.side, openingAnchor(d))
                        circle(if (latchAtTo) to - 3f * inch else from + 3f * inch, 36f, 1f)
                    }
                }
                Kind.FIXTURE -> when {
                    item.symbol.category == PlanSymbols.APPLIANCES || item.symbol.category == PlanSymbols.HOODS -> {
                        Appliances.drawElevation(item.symbol, from, to, counterTop, spec.upperBottomIn + spec.upperHeightIn, spec.wallHeightIn, appliancePen)
                        if (Appliances.underCounter(name)) counterRuns += Pair(from, to)
                    }
                    PlanSymbols.isFiller(name) -> {
                        // A blank strip at base or upper height, no door.
                        if (name.startsWith("Upper")) {
                            rect(from, to, spec.upperBottomIn, spec.upperBottomIn + spec.upperHeightIn)
                            upperRuns += floatArrayOf(from, to, spec.upperBottomIn, spec.upperBottomIn + spec.upperHeightIn)
                        } else {
                            rect(from, to, 0f, counterTop - 1.5f)
                            line(from, 4f, to, 4f) // toe kick
                            counterRuns += Pair(from, to)
                        }
                    }
                    name.startsWith("Base") || name.startsWith("Corner Base") -> {
                        rect(from, to, 0f, counterTop - 1.5f)
                        line(from, 4f, to, 4f) // toe kick
                        // Under a farmhouse sink the apron takes the top of the cabinet face.
                        val frontsTop = if (aprons.any { overlaps(it, from, to) }) counterTop - FARMHOUSE_APRON_IN else counterTop - 1.5f
                        if (name.startsWith("Corner")) cornerUnit(from, to, 4f, counterTop - 1.5f, cornerDoorAtToEnd(item.symbol, wall, spec.side, state), 12f, upper = false)
                        else fronts(item.symbol, from, to, 4f, frontsTop)
                        counterRuns += Pair(from, to)
                    }
                    name == PlanSymbols.LYNX_36_GRILL -> {
                        // Built into the counter, per the Lynx drawing: 11" front panel below the
                        // counter line (9" control panel inside a 1 1/8" trim), hood 14 7/8" above
                        // it closed, handle bar across the hood, thermometer in the middle.
                        val panelBottom = counterTop - PlanSymbols.LYNX_36_PANEL_H
                        val hoodTop = counterTop + PlanSymbols.LYNX_36_HOOD_ABOVE_COUNTER
                        rect(from, to, panelBottom, counterTop)
                        rect(from + 1.125f * inch, to - 1.125f * inch, panelBottom + 1f, panelBottom + 10f, light)
                        for (x in listOf(0.1f, 0.19f, 0.5f, 0.8f)) circle(from + w * x, panelBottom + 5.5f, 1.25f)
                        rect(from, to, counterTop, hoodTop)
                        line(from, counterTop + 1.75f, to, counterTop + 1.75f) // hood lip
                        line(from + 1.5f * inch, counterTop + 4f, to - 1.5f * inch, counterTop + 4f, medium) // handle bar
                        circle(xc, counterTop + 9f, 1.5f) // thermometer
                    }
                    name == "Dishwasher" -> {
                        rect(from, to, 0f, counterTop - 1.5f)
                        line(from, counterTop - 5f, to, counterTop - 5f)
                        counterRuns += Pair(from, to)
                    }
                    name == "Kitchen Sink" -> {
                        // The sink sits in the counter: show the faucet (drawn last, solid, in front of any window trim).
                        faucet(xc, counterTop, 10f)
                        counterRuns += Pair(from, to)
                    }
                    PlanSymbols.isVanity(name) -> {
                        // Cabinet to 1 1/2" under its own top, toe kick, chosen fronts, and a
                        // faucet over each sink unless a separate sink symbol stands on it.
                        val top = PlanSymbols.vanityTop(item.symbol)
                        rect(from, to, 0f, top - 1.5f)
                        line(from, 4f, to, 4f)
                        fronts(item.symbol, from, to, 4f, top - 1.5f)
                        vanityRuns += Triple(from, to, top)
                        val sinks = PlanSymbols.sinkCount(item.symbol)
                        if (sinks > 0 && sinkItems.none { overlaps(it, from, to) }) {
                            for (i in 0 until sinks) faucet(from + w * (i + 0.5f) / sinks, top)
                        }
                    }
                    PlanSymbols.isLinenTower(name) -> {
                        // Full height: toe kick, doors below a fixed shelf at 34", doors above.
                        val top = PlanSymbols.LINEN_TOWER_HEIGHT_IN
                        rect(from, to, 0f, top)
                        line(from, 4f, to, 4f)
                        val count = PlanSymbols.doorCount(item.symbol, w / inch)
                        doors(from, to, 4f, 34f, count)
                        doors(from, to, 35f, top - 1f, count, knobsLow = true)
                    }
                    name == PlanSymbols.VESSEL_SINK -> {
                        // The bowl sits on the top; a tall faucet reaches over it.
                        val top = hostTop(from, to)
                        rect(from, to, top, top + 5.5f)
                        line(xc - w * 0.35f, top, xc + w * 0.35f, top, medium)
                        faucet(to - 1f * inch, top, 13f)
                        if (vanityUnder(from, to) == null) counterRuns += Pair(from, to)
                    }
                    name in PlanSymbols.counterSinks -> {
                        // Undermount, drop-in, single bowl, bar and farmhouse sinks: set into a
                        // vanity top or the counter, so only the faucet shows; a farmhouse sink
                        // also shows its apron below the counter.
                        val top = hostTop(from, to)
                        if (name == PlanSymbols.FARMHOUSE_SINK) {
                            rect(from, to, top - FARMHOUSE_APRON_IN, top - 1.5f)
                        }
                        faucet(xc, top, if (name == PlanSymbols.BAR_SINK || name == PlanSymbols.UNDERMOUNT_SINK || name == PlanSymbols.DROP_IN_SINK) 8f else 10f)
                        if (vanityUnder(from, to) == null) counterRuns += Pair(from, to)
                    }
                    name == PlanSymbols.PEDESTAL_SINK -> {
                        // Basin rim at 34", pedestal down to a flared foot.
                        val rim = 34f
                        rect(from, to, rim - 6f, rim)
                        val colW = min(w * 0.3f, 7f * inch)
                        rect(xc - colW / 2f, xc + colW / 2f, 2f, rim - 6f, light)
                        rect(xc - colW * 0.8f, xc + colW * 0.8f, 0f, 2f, light)
                        faucet(xc, rim)
                    }
                    name == PlanSymbols.WALL_HUNG_SINK || name == PlanSymbols.CORNER_SINK -> {
                        // Basin hung on the wall, rim at 34", the trap below it.
                        val rim = 34f
                        rect(from, to, rim - 7f, rim)
                        line(xc, rim - 7f, xc, rim - 13f, light)
                        line(xc, rim - 13f, xc + 3f * inch, rim - 13f, light)
                        faucet(xc, rim)
                    }
                    name == PlanSymbols.UTILITY_SINK -> {
                        // Laundry tub on legs, rim at 34".
                        rect(from, to, 20f, 34f)
                        line(from + inch, 0f, from + inch, 20f, medium)
                        line(to - inch, 0f, to - inch, 20f, medium)
                        faucet(xc, 34f, 10f)
                    }
                    name == "Bathroom Sink" -> {
                        rect(from, to, 0f, 32f)
                        doors(from, to, 4f, 32f)
                        rect(from - 0.5f * inch, to + 0.5f * inch, 32f, 33.5f)
                        line(xc, 33.5f, xc, 41f, medium)
                        line(xc, 41f, xc + 4f * inch, 39.5f, medium)
                    }
                    name == PlanSymbols.UPPER_CORNER -> {
                        val (bottom, top) = upperSpan(item.symbol, spec)
                        rect(from, to, bottom, top)
                        cornerUnit(from, to, bottom, top, cornerDoorAtToEnd(item.symbol, wall, spec.side, state), 12f, upper = true)
                        upperRuns += floatArrayOf(from, to, bottom, top)
                    }
                    name.startsWith("Upper") -> {
                        // Each upper can carry its own height; see upperSpan.
                        val (bottom, top) = upperSpan(item.symbol, spec)
                        rect(from, to, bottom, top)
                        doors(from, to, bottom, top, PlanSymbols.doorCount(item.symbol, w / inch), knobsLow = true)
                        upperRuns += floatArrayOf(from, to, bottom, top)
                    }
                    PlanSymbols.isOvenCabinet(name) -> {
                        // The wall oven set into it draws the toe kick, drawers, oven(s) and doors above (Appliances);
                        // with no oven in it yet, an empty oven opening between the drawers and the doors.
                        val top = spec.upperBottomIn + spec.upperHeightIn
                        upperRuns += floatArrayOf(from, to, 0f, top)
                        val hasOven = items.any { o -> o !== item && Appliances.isWallOven(o.symbol.symbolName) && o.from < to - inch && o.to > from + inch }
                        if (!hasOven) {
                            rect(from, to, 0f, top)
                            line(from, 4f, to, 4f)
                            drawers(from, to, 4f, 18f, 1)
                            rect(from + 1.5f * inch, to - 1.5f * inch, 19f, 74f, light)
                            line(from + 1.5f * inch, 46.5f, to - 1.5f * inch, 46.5f, light)
                            if (top - 75f > 6f) doors(from, to, 75f, top - 1f, PlanSymbols.doorCount(item.symbol, w / inch))
                        }
                    }
                    name.startsWith("Pantry") -> {
                        val top = spec.upperBottomIn + spec.upperHeightIn
                        rect(from, to, 0f, top)
                        upperRuns += floatArrayOf(from, to, 0f, top)
                        line(from, 4f, to, 4f)
                        doors(from, to, 4f, top, PlanSymbols.doorCount(item.symbol, w / inch))
                    }
                    name == "Refrigerator" -> {
                        rect(from, to, 0f, 70f)
                        line(from + w * 0.4f, 0f, from + w * 0.4f, 70f)
                        line(from + w * 0.4f - 2f * inch, 30f, from + w * 0.4f - 2f * inch, 50f)
                        line(from + w * 0.4f + 2f * inch, 30f, from + w * 0.4f + 2f * inch, 50f)
                    }
                    name == "Range" -> {
                        rect(from, to, 0f, 36f)
                        rect(from, to, 36f, 42f, light) // backguard
                        rect(from + 3f * inch, to - 3f * inch, 8f, 24f, light) // oven window
                        for (i in 0 until 4) circle(from + w * (0.2f + 0.2f * i), 32f, 0.75f)
                    }
                    name == "Water Heater" -> {
                        rect(from, to, 0f, 58f)
                        line(from, 52f, to, 52f)
                    }
                    name == "Washer" || name == "Dryer" -> {
                        rect(from, to, 0f, 38f)
                        line(from, 34f, to, 34f)
                        circle(xc, 18f, min(w / inch * 0.3f, 10f))
                    }
                    name == "Toilet" -> {
                        val tankW = min(w, 20f * inch)
                        rect(xc - tankW / 2f, xc + tankW / 2f, 15f, 29f)
                        val bowlW = min(w, 14f * inch)
                        rect(xc - bowlW / 2f, xc + bowlW / 2f, 0f, 15f)
                    }
                    name == "Bathtub" -> {
                        val tub = item.symbol
                        if (TubShower.isOn(tub)) {
                            // Tub/shower (Nov 25): tile from the rim up the walls around it, over whatever is behind.
                            val rim = TubShower.RIM_IN
                            val tileTop = TubShower.prop(tub, TubShower.TILE_H).coerceIn(rim, spec.wallHeightIn)
                            rect(from, to, rim, tileTop, light, Fill(pattern = FillPattern.SOLID, color = state.backgroundColor))
                            rect(from, to, rim, tileTop, light, Fill(pattern = FillPattern.BRICK, spacing = TubShower.TILE_COURSE_IN * inch,
                                lineWidth = 0.75f, length = TubShower.TILE_LENGTH_IN * inch))
                            // The valve end: spout over the rim, the lever, the showerhead on its arm.
                            if (TubShower.valveHere(tub, spec.side)) {
                                val spout = TubShower.prop(tub, TubShower.SPOUT_H)
                                val valveH = TubShower.prop(tub, TubShower.VALVE_H)
                                val headH = TubShower.prop(tub, TubShower.HEAD_H)
                                rect(xc - 1.5f * inch, xc + 1.5f * inch, spout, spout + 2f, medium)
                                circle(xc, valveH, 3.5f, medium)
                                line(xc, valveH, xc + 2.5f * inch, valveH + 2.5f, medium) // lever
                                line(xc, headH, xc, headH - 2f, medium) // arm
                                circle(xc, headH - 4f, 2.5f, medium)
                            }
                            rect(from, to, 0f, rim)
                        } else {
                            rect(from, to, 0f, 18f)
                            line(from + 6f * inch, 18f, from + 6f * inch, 30f, medium)
                            line(from + 6f * inch, 30f, from + 10f * inch, 28f, medium)
                        }
                    }
                    name == PlanSymbols.CLAWFOOT_TUB -> {
                        // The tub on four feet: rolled rim at 25", the body curving in to its bottom at 8".
                        val i = inch
                        line(from, 25f, to, 25f, medium)
                        line(from, 25f, from + 2f * i, 14f, medium); line(from + 2f * i, 14f, from + 7f * i, 8f, medium)
                        line(to, 25f, to - 2f * i, 14f, medium); line(to - 2f * i, 14f, to - 7f * i, 8f, medium)
                        line(from + 7f * i, 8f, to - 7f * i, 8f, medium)
                        line(from, 23.5f, to, 23.5f)
                        for (fx in listOf(from + 9f * i, to - 9f * i)) {
                            line(fx - 1.5f * i, 8f, fx - 2.5f * i, 0f); line(fx + 1.5f * i, 8f, fx + 2.5f * i, 0f)
                            line(fx - 3.5f * i, 0f, fx + 3.5f * i, 0f)
                        }
                    }
                    name == "Shower Stall" -> {
                        rect(from, to, 0f, 78f)
                        line(xc, 0f, xc, 78f)
                        line(from + 4f * inch, 6f, from + 4f * inch, 78f, light)
                    }
                    // ---- Closet parts ----
                    // Every closet unit is 84" tall with a pilaster at each end (closetUnit);
                    // rods sit at the standard heights: single hang 66", double hang 40" and 80".
                    name.startsWith("Rod ") -> {
                        // A hanging rod alone at the single-hang height, no shelf or pilasters.
                        val p = 0.75f * inch
                        line(from + p, SINGLE_ROD_IN, to - p, SINGLE_ROD_IN, medium)
                    }
                    name.startsWith("Shelf & Rod") -> {
                        closetUnit(from, to)
                        shelfAndRod(from, to, SINGLE_ROD_IN)
                    }
                    name.startsWith("Double Hang") -> {
                        closetUnit(from, to)
                        shelfAndRod(from, to, DOUBLE_ROD_UPPER_IN)
                        shelfAndRod(from, to, DOUBLE_ROD_LOWER_IN)
                    }
                    name.startsWith("Shelving") -> {
                        // 3/4" shelves every 12" between the pilasters.
                        closetUnit(from, to)
                        var hIn = 12f
                        while (hIn < CLOSET_UNIT_HEIGHT_IN - 1f) { rect(from + 0.75f * inch, to - 0.75f * inch, hIn, hIn + 0.75f, light); hIn += 12f }
                    }
                    name.startsWith("Drawers") -> {
                        // A bank of four 8" drawers on a 4" base, pulls centred, shelves above.
                        closetUnit(from, to)
                        val p = 0.75f * inch
                        rect(from + p, to - p, 36f, 36.75f, light)
                        for (i in 0 until 4) {
                            val bottom = 4f + 8f * i
                            rect(from + p + inch, to - p - inch, bottom + 0.5f, bottom + 7.5f, light)
                            line(xc - 2f * inch, bottom + 4f, xc + 2f * inch, bottom + 4f, medium)
                        }
                        for (hIn in listOf(48f, 60f, 72f)) rect(from + p, to - p, hIn, hIn + 0.75f, light)
                    }
                    name.startsWith("Shoe") -> {
                        // Shoe tiers low down, open above.
                        closetUnit(from, to)
                        for (hIn in listOf(6f, 14f, 22f, 30f)) rect(from + 0.75f * inch, to - 0.75f * inch, hIn, hIn + 0.75f, light)
                    }
                    // ---- Furniture ----
                    name.startsWith("Sofa") || name.startsWith("Loveseat") || name == "Armchair" || name == "Recliner" -> {
                        // Back to 34", arms to 24", seat at 18".
                        val armW = 6f * inch
                        rect(from, to, 2f, 34f)
                        rect(from, from + armW, 2f, 24f, light)
                        rect(to - armW, to, 2f, 24f, light)
                        line(from + armW, 18f, to - armW, 18f)
                        val seats = if (name.startsWith("Sofa")) 3 else if (name.startsWith("Loveseat")) 2 else 1
                        val seatW = (w - 2f * armW) / seats
                        for (i in 1 until seats) line(from + armW + seatW * i, 18f, from + armW + seatW * i, 30f)
                    }
                    name.startsWith("Coffee Table") || name.startsWith("End Table") -> tableWithLegs(from, to, if (name.startsWith("Coffee")) 18f else 24f)
                    name.startsWith("Kitchen Table") || name.startsWith("Round Table") || name.startsWith("Desk") -> tableWithLegs(from, to, 30f)
                    name == "Dining Chair" -> {
                        rect(from, to, 18f, 19f)
                        rect(from + inch, to - inch, 19f, 36f, light)
                        line(from + inch, 0f, from + inch, 18f); line(to - inch, 0f, to - inch, 18f)
                    }
                    name == "Office Chair" -> {
                        rect(from, to, 18f, 20f)
                        rect(from + 2f * inch, to - 2f * inch, 22f, 40f, light)
                        line(xc, 0f, xc, 18f, medium)
                        line(from + 2f * inch, 0f, to - 2f * inch, 0f, medium)
                    }
                    name.endsWith("Bed") -> {
                        // Headboard against the wall, mattress in front of it.
                        rect(from, to, 0f, 48f)
                        rect(from - inch, to + inch, 14f, 24f, light)
                    }
                    name == "Nightstand" -> {
                        rect(from, to, 0f, 24f)
                        rect(from + inch, to - inch, 14f, 22f, light)
                    }
                    name.startsWith("Dresser") -> {
                        rect(from, to, 0f, 32f)
                        for (i in 0 until 3) {
                            val bottom = 4f + 9f * i
                            rect(from + inch, to - inch, bottom, bottom + 8f, light)
                        }
                    }
                    name.startsWith("Wall Unit") -> {
                        // Full height with three bays, a TV bay in the middle, shelves in the sides.
                        rect(from, to, 0f, 84f)
                        val bay = w / 3f
                        line(from + bay, 0f, from + bay, 84f)
                        line(to - bay, 0f, to - bay, 84f)
                        for (hIn in listOf(24f, 48f, 72f)) {
                            rect(from, from + bay, hIn, hIn + 0.75f, light)
                            rect(to - bay, to, hIn, hIn + 0.75f, light)
                        }
                        rect(from + bay, to - bay, 24f, 24.75f, light)
                    }
                    name.startsWith("Bookcase") -> {
                        rect(from, to, 0f, 72f)
                        var hIn = 12f
                        while (hIn < 72f) { rect(from, to, hIn, hIn + 0.75f, light); hIn += 12f }
                    }
                    // Mirrors (Nov 28). A full mirror over a vanity runs the vanity's width (side-by-side vanities
                    // as one) and sits on its backsplash, unless its own bottom is set.
                    // Towel bars, rings, hooks and paper holders (Dec 1), at their own height.
                    BathAccessories.isAccessory(name) -> BathAccessories.drawElevation(item.symbol, from, to, appliancePen)
                    Mirrors.isMirror(name) -> {
                        val under = if (name == Mirrors.VANITY) vanities.filter { overlaps(it, from, to) } else emptyList()
                        val x1 = under.minOfOrNull { it.from } ?: from
                        val x2 = under.maxOfOrNull { it.to } ?: to
                        val (b, t) = Mirrors.span(item.symbol, under.maxOfOrNull { PlanSymbols.vanityTop(it.symbol) })
                        Mirrors.drawElevation(item.symbol, x1, x2, b, t, appliancePen)
                    }
                    name.startsWith("TV Stand") -> {
                        rect(from, to, 0f, 24f)
                        line(from, 12f, to, 12f)
                    }
                    name.startsWith("TV") -> {
                        // A 16:9 screen, its bottom 30" up (on a stand or a wall bracket).
                        val screenH = w / inch * 9f / 16f
                        rect(from, to, 30f, 30f + screenH)
                        rect(from + inch, to - inch, 31f, 29f + screenH, light)
                    }
                    else -> rect(from, to, 0f, 30f)
                }
            }
        }

        // Plugs, switches, sconces, thermostats, wall registers and grilles (Mep, Nov 27), over the wall finish, unless a
        // cabinet or appliance in front of the wall hides them (a plug behind a base cabinet).
        for (d in items.filter { it.kind == Kind.DEVICE }) {
            val bottom = Mep.mountIn(d.symbol)
            val hidden = items.any { f ->
                f.kind == Kind.FIXTURE && f.from < d.to && f.to > d.from && !PlanSymbols.isUpperCabinet(f.symbol) &&
                    endPanelSpan(f.symbol, spec).let { (b, t) -> bottom >= b && bottom < t }
            }
            if (!hidden) Mep.drawElevation(d.symbol, d.from, d.to, appliancePen)
        }

        // Door and window casing, and the base, which stops at the door casing and at anything
        // standing on the floor.
        val openings = items.filter { it.kind == Kind.OPENING }
        val blocked = mutableListOf<Pair<Float, Float>>()
        for (it in items) {
            when (it.kind) {
                Kind.CUT_WALL -> blocked += it.from to it.to
                Kind.FIXTURE -> if (standsOnFloor(it.symbol)) blocked += it.from to it.to
                Kind.OPENING, Kind.DEVICE, Kind.FORE_WALL -> Unit
            }
        }
        // Windows side by side with the same head and sill are trimmed as one unit (Trim.gangs, Dan Nov 25).
        val windowSpans = mutableListOf<FloatArray>()
        val windowSyms = mutableListOf<DrawingElement.Symbol>()
        for (o in openings) {
            val props = o.symbol.properties
            val window = PlanSymbols.isWindow(o.symbol.symbolName)
            val bottom = if (window) props[PlanSymbols.PROP_SILL_IN] ?: spec.sillIn else 0f
            val top = if (window) bottom + (props[PlanSymbols.PROP_HEIGHT_IN] ?: spec.windowHeightIn) else props[PlanSymbols.PROP_HEIGHT_IN] ?: spec.doorHeightIn
            if (window) { windowSpans += floatArrayOf(o.from, o.to, bottom, top); windowSyms += o.symbol; continue }
            // Its own trim when it has some (Trim.specFor, Nov 27).
            val own = Trim.specFor(o.symbol, spec)
            if (spec.trimOn) Trim.drawOpening(appliancePen, o.from, o.to, bottom, top, false, own)
            blocked += if (spec.trimOn) Trim.outerEdges(o.from, o.to, false, own, inch) else (o.from to o.to)
        }
        if (spec.trimOn) for (g in Trim.gangs(windowSpans, inch)) {
            val w0 = windowSpans[g.first()]
            // A gang takes its first window's trim.
            val own = Trim.specFor(windowSyms[g.first()], spec)
            if (g.size == 1) Trim.drawOpening(appliancePen, w0[0], w0[1], w0[2], w0[3], true, own)
            else Trim.drawGang(appliancePen, g.map { windowSpans[it][0] to windowSpans[it][1] }, w0[2], w0[3], own)
        }
        Trim.drawBase(appliancePen, length, blocked, spec)
        // Each faucet a solid shape - base, body and spout - filled so nothing behind it (window trim) runs through it.
        val solid = Fill(pattern = FillPattern.SOLID, color = state.backgroundColor)
        for ((xc, topIn, tall) in faucets.map { Triple(it[0], it[1], it[2]) }) {
            rect(xc - 1.25f * inch, xc + 1.25f * inch, topIn, topIn + 1f, medium, solid)            // base
            rect(xc - 0.6f * inch, xc + 0.6f * inch, topIn + 1f, topIn + tall, medium, solid)        // body
            rect(xc - 0.6f * inch, xc + 4.5f * inch, topIn + tall - 1.2f, topIn + tall, medium, solid) // spout
            rect(xc + 3.6f * inch, xc + 4.5f * inch, topIn + tall - 2.5f, topIn + tall - 1.2f, medium, solid) // spout tip
        }

        // Crown molding along the tops of the uppers and pantries: one piece per stretch at the
        // same top, returned 1 1/2" past each open end, stopping at the ceiling.
        if (spec.crownIn > 0f && upperRuns.isNotEmpty()) {
            val runs = upperRuns.sortedBy { it[0] }
            val pieces = mutableListOf<FloatArray>() // from, to, top
            for (r in runs) {
                val last = pieces.lastOrNull()
                if (last != null && r[0] <= last[1] + inch && kotlin.math.abs(r[3] - last[2]) < 0.25f) last[1] = maxOf(last[1], r[1])
                else pieces += floatArrayOf(r[0], r[1], r[3])
            }
            for (p in pieces) {
                val c = minOf(spec.crownIn, spec.wallHeightIn - p[2])
                if (c <= 0.1f) continue
                rect(p[0] - 1.5f * inch, p[1] + 1.5f * inch, p[2], p[2] + c, medium)
                line(p[0] - 1f * inch, p[2] + c * 0.4f, p[1] + 1f * inch, p[2] + c * 0.4f)
                line(p[0] - 0.5f * inch, p[2] + c * 0.75f, p[1] + 0.5f * inch, p[2] + c * 0.75f)
            }
        }
        // Valance: across the gap between two uppers with a sink under it, at the uppers'
        // bottom, a board with a shallow arch cut in its bottom edge.
        if (spec.valance && upperRuns.size >= 2) {
            val runs = upperRuns.filter { it[2] > 0f }.sortedBy { it[0] }
            for (k in 0 until runs.size - 1) {
                val a = runs[k][1]
                val b = runs[k + 1][0]
                if (b - a < 12f * inch || b - a > 84f * inch) continue
                if (sinkItems.none { it.from < b && it.to > a }) continue
                val bottom = minOf(runs[k][2], runs[k + 1][2])
                val board = 5f
                line(a, bottom + board, b, bottom + board, medium)
                line(a, bottom, a, bottom + board)
                line(b, bottom, b, bottom + board)
                val rise = 3f
                var prevX = a
                var prevH = bottom
                for (i in 1..12) {
                    val t = i / 12f
                    val x = a + (b - a) * t
                    val hgt = bottom + rise * 4f * t * (1f - t)
                    line(prevX, prevH, x, hgt, medium)
                    prevX = x
                    prevH = hgt
                }
            }
        }

        // One countertop over each run of base cabinets, appliances and sinks.
        counterRuns.sortBy { it.first }
        val merged = mutableListOf<Pair<Float, Float>>()
        for (run in counterRuns) {
            val last = merged.lastOrNull()
            if (last != null && run.first <= last.second + inch) merged[merged.size - 1] = Pair(last.first, maxOf(last.second, run.second))
            else merged += run
        }
        merged.forEachIndexed { k, (a, b) ->
            val left = if (k == 0) counterExtendIn.first * inch else 0f
            val right = if (k == merged.lastIndex) counterExtendIn.second * inch else 0f
            rect(a - 0.5f * inch - left, b + 0.5f * inch + right, counterTop - 1.5f, counterTop, medium)
        }

        // One vanity top over each run of vanities that stand side by side at the same height.
        vanityRuns.sortBy { it.first }
        val vMerged = mutableListOf<Triple<Float, Float, Float>>()
        for (run in vanityRuns) {
            val last = vMerged.lastOrNull()
            if (last != null && run.third == last.third && run.first <= last.second + inch) vMerged[vMerged.size - 1] = Triple(last.first, maxOf(last.second, run.second), last.third)
            else vMerged += run
        }
        for ((a, b, top) in vMerged) rect(a - 0.5f * inch, b + 0.5f * inch, top - 1.5f, top, medium)

        // Walls standing in front of this face inside the room (Natalie, Nov 28: the closet front 2' out from the
        // south wall), drawn over the back wall, with their doors and windows, casing and base.
        val fore = itemsInFront(wall, spec, state)
        if (fore.isNotEmpty()) {
            val face = Fill(pattern = FillPattern.SOLID, color = state.backgroundColor)
            val wb = FloorPlan.bounds(wall)
            var foreWall: WallItem? = null
            val foreDoors = mutableListOf<Pair<Float, Float>>()
            fun baseForWall() {
                val fw = foreWall ?: return
                Trim.drawBase(appliancePen, length, listOf(0f to fw.from, fw.to to length) + foreDoors, spec)
                foreDoors.clear()
            }
            for (f in fore) {
                if (f.kind == Kind.FORE_WALL) {
                    baseForWall()
                    foreWall = f
                    rect(f.from, f.to, 0f, spec.wallHeightIn, heavy, face)
                    continue
                }
                val name = f.symbol.symbolName
                val props = f.symbol.properties
                val window = PlanSymbols.isWindow(name)
                val bottom = if (window) props[PlanSymbols.PROP_SILL_IN] ?: spec.sillIn else 0f
                val top = if (window) bottom + (props[PlanSymbols.PROP_HEIGHT_IN] ?: spec.windowHeightIn) else props[PlanSymbols.PROP_HEIGHT_IN] ?: spec.doorHeightIn
                val (x1, x2) = f.from to f.to
                val xc = (x1 + x2) / 2f
                rect(x1, x2, bottom, top, medium, face)
                when {
                    window -> line(x1, (bottom + top) / 2f, x2, (bottom + top) / 2f)
                    PlanSymbols.isOpening(name) -> Unit
                    PlanSymbols.isBifold(name) -> {
                        val n = if (PlanSymbols.isBifoldPair(name, (x2 - x1) / inch)) 4 else 2
                        for (i in 1 until n) { val x = x1 + (x2 - x1) * i / n; line(x, 0f, x, top) }
                    }
                    PlanSymbols.isDoubleDoor(name) -> {
                        line(xc, 0f, xc, top)
                        rect(x1 + 3f * inch, xc - 3f * inch, 8f, top - 8f, light)
                        rect(xc + 3f * inch, x2 - 3f * inch, 8f, top - 8f, light)
                        circle(xc - 2f * inch, 36f, 1f); circle(xc + 2f * inch, 36f, 1f)
                    }
                    PlanSymbols.isSlidingDoor(name) || PlanSymbols.isBarnDoor(name) && PlanSymbols.isBiParting(name) -> line(xc, 0f, xc, top)
                    PlanSymbols.isPocketDoor(name) || PlanSymbols.isBarnDoor(name) -> Unit
                    else -> {
                        rect(x1 + 3f * inch, x2 - 3f * inch, 8f, top - 8f, light)
                        val d = f.symbol
                        val latchLocal = Offset(if (PlanSymbols.hingeRight(d)) -d.size.width / 2f else d.size.width / 2f, d.size.height / 2f)
                        val latch = rotateAbout(d.center + latchLocal, d.center, d.rotation)
                        val latchAtTo = alongOf(wb, spec.side, latch) > alongOf(wb, spec.side, openingAnchor(d))
                        circle(if (latchAtTo) x2 - 3f * inch else x1 + 3f * inch, 36f, 1f)
                    }
                }
                val own = Trim.specFor(f.symbol, spec)
                if (spec.trimOn) Trim.drawOpening(appliancePen, x1, x2, bottom, top, window, own)
                if (!window) foreDoors += if (spec.trimOn) Trim.outerEdges(x1, x2, false, own, inch) else (x1 to x2)
            }
            baseForWall()
        }

        // Title under the floor line.
        val fontSize = (inch * 6f).coerceIn(10f, 36f)
        val lengthIn = length / inch
        out += DrawingElement.Text(
            text = title ?: ((if (spec.roomName.isNotBlank()) "${spec.roomName}, " else "Elevation, ") +
                "${formatFeetInches(lengthIn)} wide x ${formatFeetInches(spec.wallHeightIn)} high, ${spec.side.looking}"),
            topLeft = px(0f, -8f),
            fontSize = fontSize,
            color = color
        )
        return out
    }

    // ------------------------------------------------------------------ islands

    val islandFaceLabels = listOf("Front", "Back", "Left end", "Right end")

    /** How far the island's countertop overhangs on its front, back, left and right (inches). */
    private fun islandOverhangs(island: DrawingElement.Symbol): FloatArray {
        val mode = island.properties[PlanSymbols.PROP_OVERHANG]?.toInt() ?: 0
        val o = island.properties[PlanSymbols.PROP_OVERHANG_IN] ?: 12f
        return when (mode) {
            1 -> floatArrayOf(o, 0f, 0f, 0f)
            2 -> floatArrayOf(o, o, 0f, 0f)
            3 -> floatArrayOf(o, 0f, 0f, o)
            else -> floatArrayOf(0f, 0f, 0f, 0f)
        }
    }

    /** An island face: as long as that face, as high as the counter plus room for the title. */
    fun islandSize(island: DrawingElement.Symbol, spec: ElevationSpec, state: CanvasState): Size {
        val along = if (spec.islandFace < 2) island.size.width else island.size.height
        return Size(along, state.inchesToPx(spec.counterHeightIn))
    }

    /**
     * The elevation of one face of an island: the same cabinet fronts, door style and hardware
     * as wall cabinets (it is built as a run of 24"-ish bases against an invisible wall), the
     * countertop with its overhang, and plain end panels on the ends. The plan's island has
     * doors on both long sides, so the front and back look alike; seen from the back, the
     * right-end overhang is on the viewer's left.
     */
    fun buildIsland(island: DrawingElement.Symbol, spec: ElevationSpec, origin: Offset, state: CanvasState, color: androidx.compose.ui.graphics.Color): List<DrawingElement> {
        val inch = state.inchesToPx(1f)
        val face = spec.islandFace.coerceIn(0, 3)
        val along = if (face < 2) island.size.width else island.size.height
        val t = 4.5f * inch
        val wall = DrawingElement.Symbol(symbolName = "2x4 Wall", category = PlanSymbols.WALLS, center = Offset(along / 2f, -t / 2f), size = Size(along, t), color = color)
        val bays = mutableListOf<DrawingElement.Symbol>()
        if (face < 2) {
            val count = kotlin.math.round(island.size.width / (24f * inch)).toInt().coerceAtLeast(1)
            val bay = island.size.width / count
            for (i in 0 until count) bays += DrawingElement.Symbol(
                symbolName = "Base 24\"", category = PlanSymbols.CABINETS, color = color, properties = island.properties,
                center = Offset(bay * (i + 0.5f), 12f * inch), size = Size(bay, 24f * inch)
            )
        }
        // Overhang past each end of this view, viewer's left then right.
        val (f, b, l, r) = islandOverhangs(island).toList()
        val ext = when (face) {
            0 -> l to r
            1 -> r to l
            2 -> b to f
            else -> f to b
        }
        val lengthIn = along / inch
        val title = "Island, ${islandFaceLabels[face].lowercase()}, ${formatFeetInches(lengthIn)} wide"
        val flat = spec.copy(wallId = wall.id, side = ViewerSide.BELOW, tileFromIn = 0f, tileToIn = 0f, islandFace = -1, showerFace = -1, stairSide = -1)
        val out = build(wall, flat, origin, CanvasState(elements = listOf(wall) + bays, scale = state.scale, unitSystem = state.unitSystem, backgroundColor = state.backgroundColor),
            color, freeStanding = true, title = title, counterExtendIn = ext).toMutableList()
        if (face >= 2) {
            // An end: a finished end panel with a toe kick, the countertop over it.
            val top = spec.counterHeightIn
            fun px(x: Float, hIn: Float) = Offset(origin.x + x, origin.y - hIn * inch)
            out += DrawingElement.Rectangle(topLeft = px(0f, top - 1.5f), size = Size(along, (top - 1.5f) * inch), color = color, strokeWidth = 2f)
            out += DrawingElement.Rectangle(topLeft = px(2f * inch, top - 4f), size = Size((along - 4f * inch).coerceAtLeast(0f), (top - 9.5f) * inch), color = color, strokeWidth = 1f)
            val x0 = -0.5f * inch - ext.first * inch
            val x1 = along + 0.5f * inch + ext.second * inch
            out += DrawingElement.Rectangle(topLeft = px(x0, top), size = Size(x1 - x0, 1.5f * inch), color = color, strokeWidth = 2f)
        }
        return out
    }

    private fun formatFeetInches(inches: Float): String =
        com.example.sitedraft.ui.canvas.formatFeetInches(inches / 12f)
}
