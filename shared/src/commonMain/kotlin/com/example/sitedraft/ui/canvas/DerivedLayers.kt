package com.example.sitedraft.ui.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.example.sitedraft.platform.randomId
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Builds the foundation and first-floor framing layers from the first-floor plan (Nov 19 2026),
 * so drawing the plan once draws the layers under it.
 *
 * From the plan's walls (symbols in [PlanSymbols.WALLS] on the first-floor plan layer, square to
 * the page):
 *  - Foundation: an 8" block foundation wall under every exterior wall ([FloorPlan.EXTERIOR_WALL]),
 *    outside faces flush, with a continuous footing 6" past its outside face all the way round
 *    (projection, width and thickness from the building inputs).
 *  - First-floor framing: one joist bay over the footprint, joists run the short way at 16" o.c.,
 *    sized from the building's joist depth, with evenly spaced beams so no span is over 14'
 *    (ProCalc's floor layout). Posts on pad footings carry each beam at 8' o.c. at most.
 *  - Ladders: every interior wall that runs with the joists gets a ladder (the two joists either
 *    side of it, blocked at 16" o.c. from the wall's end so the blocks land under the studs;
 *    the code maximum is 48", R502.2). For a bearing wall that is the doubled, separated
 *    joists the code asks for.
 *  - Bearing walls ([Structure.BEARING]) across the joists that don't sit over a beam get a beam
 *    under them on posts and pad footings, so every bearing point comes down to a footing.
 *
 * Live until edited: every generated element has an id starting "gen:" and carries a hash of
 * itself as generated ([GEN_HASH]). Each sync rebuilds the generated set; an element whose hash
 * no longer matches was edited by hand and is left alone from then on, and one the user deleted
 * ([CanvasState.generatedIds] has it, the drawing doesn't) stays deleted. [rebuild] starts over.
 *
 * Only rectangular footprints frame correctly for now: the joist bay covers the outline of the
 * exterior walls. Slab-on-grade projects get no foundation or floor-framing layer, so nothing is
 * built for them.
 */
object DerivedLayers {
    const val GEN_PREFIX = "gen:"
    const val GEN_HASH = "genHash"
    /** Longest joist span before another beam goes in, inches (14'). */
    const val MAX_SPAN_IN = 168f
    /** Longest beam span between posts, inches (8'). */
    const val MAX_POST_SPACING_IN = 96f
    const val FOUNDATION_WALL = "8\" Block Wall"
    const val PAD_IN = 24f
    /** A bearing wall within this of a beam line is carried by that beam. */
    const val ON_BEAM_IN = 12f

    fun isGenerated(e: DrawingElement) = e.id.startsWith(GEN_PREFIX)

    /**
     * Anchor bolt positions along a sill [lengthIn] long, inches from one end: [endIn] in from
     * each end, then evenly spaced between no more than [spacingIn] apart.
     */
    fun anchorBolts(lengthIn: Float, endIn: Float, spacingIn: Float): List<Float> {
        if (lengthIn <= 0f || spacingIn <= 0f) return emptyList()
        if (lengthIn <= 2f * endIn) return listOf(lengthIn / 2f)
        val run = lengthIn - 2f * endIn
        val gaps = ceil(run / spacingIn - 1e-4f).toInt().coerceIn(1, 1000)
        return (0..gaps).map { endIn + run * it / gaps }
    }

    private fun hashOf(s: DrawingElement.Symbol): Float {
        fun r(v: Float) = (v * 100f).roundToInt()
        val props = s.properties.filterKeys { it != GEN_HASH }.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${r(it.value)}" }
        return listOf(s.symbolName, s.category, s.layerId, r(s.center.x), r(s.center.y), r(s.size.width), r(s.size.height), r(s.rotation), props)
            .joinToString("|").hashCode().toFloat()
    }

    private fun stamped(s: DrawingElement.Symbol) = s.copy(properties = s.properties + (GEN_HASH to hashOf(s)))

    /** True when [e] is generated and still exactly as it was generated. */
    fun isUntouched(e: DrawingElement): Boolean =
        e is DrawingElement.Symbol && isGenerated(e) && e.properties[GEN_HASH] == hashOf(e)

    /** Brings the generated layers in line with the plan. Returns [state] itself when nothing changes. */
    fun sync(state: CanvasState): CanvasState {
        // The floors above (UpperFloors, Nov 27): their outside walls and the stair coming up, whether or not the
        // layers under the plan are built from it.
        val upper = UpperFloors.parts(state)
        if (!state.building.autoLayers && upper.isEmpty() && state.elements.none { it.id.startsWith(GEN_PREFIX + "up") }) return state
        // Stairs open the floor framing at their top (Stairs.floorOpening, Nov 24).
        // Section and detail markers go where their drawings belong once the drawings are in the model (CalloutsAuto, Nov 24).
        val desired = if (!state.building.autoLayers) (upper + Guards.forStairs(state)).map { stamped(it) } else {
            // The upper floors' walls as they'll be, so their joists are framed in the same pass (Nov 27).
            val framedOn = state.copy(elements = state.elements.filter { !it.id.startsWith(GEN_PREFIX + "up") } + upper)
            val parts = planParts(framedOn)
            (parts + Stairs.floorOpenings(state) + Guards.forStairs(state) + CalloutsAuto.forPlan(state, parts) + upper).map { stamped(it) }
        }
        val current = state.elements.filter { isGenerated(it) }
        val currentIds = current.map { it.id }.toSet()
        val suppressed = state.suppressedGenIds + (state.generatedIds - currentIds)
        // Dan (Nov 22): a change that leaves hand-edited structure short updates it too. A beam set by
        // hand that no longer passes takes the designed shape; a pad or post smaller than designed grows
        // to the designed size. Everything else about the edit stays (it remains an edit).
        val byId = desired.associateBy { it.id }
        val edited = current.filter { !isUntouched(it) }.map { e ->
            val want = byId[e.id]
            if (e !is DrawingElement.Symbol || want == null) return@map e
            when (e.symbolName) {
                Structure.JOIST_BAY -> {
                    val mine = SteelEngine.AISC_DATABASE.getOrNull((e.properties[Structure.BEAM_SECTION] ?: -1f).toInt())
                    val designed = want.properties[Structure.BEAM_SECTION] ?: -1f
                    if (mine != null && designed >= 0f && !StructuralDesign.beamPasses(state, mine))
                        e.copy(properties = e.properties + (Structure.BEAM_SECTION to designed)) else e
                }
                Structure.PAD, Structure.POST ->
                    if (e.size.width < want.size.width - 0.5f || e.size.height < want.size.height - 0.5f)
                        e.copy(size = androidx.compose.ui.geometry.Size(maxOf(e.size.width, want.size.width), maxOf(e.size.height, want.size.height)),
                            properties = e.properties + (want.properties[Structure.THICK]?.let { t -> mapOf(Structure.THICK to maxOf(t, e.properties[Structure.THICK] ?: 0f)) } ?: emptyMap()))
                    else e
                else -> e
            }
        }
        val editedIds = edited.map { it.id }.toSet()
        val fresh = desired.filter { it.id !in suppressed && it.id !in editedIds }
        // Generated parts draw first, under the plan.
        val elements = edited + fresh + state.elements.filter { !isGenerated(it) }
        val generatedIds = editedIds + fresh.map { it.id }
        if (elements == state.elements && generatedIds == state.generatedIds && suppressed == state.suppressedGenIds) return state
        return state.copy(elements = elements, generatedIds = generatedIds, suppressedGenIds = suppressed)
    }

    /**
     * Match floor plan: the parts for [layerId] (the foundation, or a floor's framing) drawn once
     * as ordinary elements - not live, edit them like anything you drew. Empty when the plan has
     * no exterior walls or the layer isn't one the plan builds.
     */
    fun matchLayer(state: CanvasState, layerId: String): List<DrawingElement.Symbol> =
        (planParts(state) + Stairs.floorOpenings(state) + Guards.forStairs(state)).filter { it.layerId == layerId }.map { it.copy(id = randomId()) }

    /** Id prefix (after [GEN_PREFIX]) of the parts built for the new area of a remodel. */
    const val NEW_AREA = "na:"

    /** The exterior walls that count for a remodel: hand-drawn 2x6 walls not coming out. */
    private fun remodelExterior(state: CanvasState) = state.elements.filterIsInstance<DrawingElement.Symbol>().filter {
        it.category == PlanSymbols.WALLS && it.symbolName == FloorPlan.EXTERIOR_WALL && !isGenerated(it) && Remodel.status(it) != WallStatus.DEMO
    }

    /**
     * What the plan builds. A remodel with both Existing and New exterior walls (Dan, Nov 24: new walls added to an
     * existing house) is built twice: the existing house on its own (its foundation, drawn Existing, as [asExisting]),
     * and the new area on its own (footings and foundation walls under the new walls, its own joist bay, beam, posts
     * and pads, sized to it), so the existing house isn't framed as new. The new area's parts carry [NEW_AREA] in
     * their ids; garages, porches and wings go with the existing house. Otherwise everything as one building.
     */
    fun planParts(state: CanvasState): List<DrawingElement.Symbol> {
        val ext = remodelExterior(state)
        val existing = ext.filter { Remodel.status(it) == WallStatus.EXISTING }
        val fresh = ext.filter { Remodel.status(it) != WallStatus.EXISTING }
        if (existing.isEmpty() || fresh.isEmpty()) return asExisting(build(state), state)
        val freshIds = fresh.map { it.id }.toSet()
        val existingIds = existing.map { it.id }.toSet()
        val house = asExisting(build(state.copy(elements = state.elements.filter { it.id !in freshIds })), state, onlyExisting = true)
        val additions = listOf("ga", "pc", "wg", "rim:wg")
        val newArea = build(state.copy(elements = state.elements.filter { it.id !in existingIds && !Wings.isWing(it) && !Garages.isGarage(it) && !Porches.isPorch(it) }))
            .filter { p -> additions.none { p.id.removePrefix(GEN_PREFIX).startsWith(it) } }
            .map { it.copy(id = GEN_PREFIX + NEW_AREA + it.id.removePrefix(GEN_PREFIX)) }
        return house + newArea
    }

    /**
     * Remodel (Dan, Nov 24): when every exterior wall is Existing, the existing house gets no floor
     * framing (framing plans are for new remodeled areas and new work): its joists, beams, posts,
     * pads, ladders and anchor bolts are left out. Its foundation walls and footings stay, drawn
     * Existing, for new work to tie into. Wings, garages and porches (additions) are built in full, New.
     */
    private fun asExisting(parts: List<DrawingElement.Symbol>, state: CanvasState, onlyExisting: Boolean = false): List<DrawingElement.Symbol> {
        val ext = remodelExterior(state)
        if (!onlyExisting && (ext.isEmpty() || ext.any { Remodel.status(it) != WallStatus.EXISTING })) return parts
        val additions = listOf("ga", "pc", "wg", "rim:wg")
        // Kept and drawn Existing: the foundation always; with "Show existing framing" (Dan: an option,
        // existing houses are laid out their own way) the joist bay, beams, posts and pads too.
        val keptExisting = listOf("fw:", "ftg:") +
            if (state.building.showExistingFraming) listOf("bay:", "bbeam", "jbeam", "post", "pad") else emptyList()
        return parts.mapNotNull { p ->
            val key = p.id.removePrefix(GEN_PREFIX)
            when {
                additions.any { key.startsWith(it) } -> p
                keptExisting.any { key.startsWith(it) } -> p.copy(properties = p.properties + (Remodel.PROP_STATUS to WallStatus.EXISTING.code))
                else -> null
            }
        }
    }

    /** Throws away every generated part, edited or deleted ones included, and builds them again. */
    fun rebuild(state: CanvasState): CanvasState =
        sync(state.copy(elements = state.elements.filter { !isGenerated(it) }, generatedIds = emptySet(), suppressedGenIds = emptySet()))

    /** Removes every generated part that is still as generated (switching the builder off). */
    fun clearUntouched(state: CanvasState): CanvasState =
        state.copy(elements = state.elements.filter { !isUntouched(it) }, generatedIds = emptySet(), suppressedGenIds = emptySet())

    private fun isSquare(rotation: Float): Boolean {
        val r = ((rotation % 90f) + 90f) % 90f
        return r < 0.5f || r > 89.5f
    }

    /** A wall's rectangle on the page (walls taller than wide run up-down). */
    private fun wallRect(w: DrawingElement.Symbol): Rect {
        val turned = abs((((w.rotation % 180f) + 180f) % 180f) - 90f) < 1f
        val ww = if (turned) w.size.height else w.size.width
        val hh = if (turned) w.size.width else w.size.height
        return Rect(w.center.x - ww / 2f, w.center.y - hh / 2f, w.center.x + ww / 2f, w.center.y + hh / 2f)
    }

    /**
     * One side of the house outline the exterior walls close in (Dan, Dec 5), on the line [at] (y for an across side, x
     * for an up-and-down one) from [from] to [to]. [outward] is +1 when the outside is toward +x/+y. [startCorner] and
     * [endCorner]: 1 an outside corner, -1 an inside corner (a jog), 0 a joint between two walls along one side.
     */
    internal class OutlineEdge(val horizontal: Boolean, val at: Float, val from: Float, val to: Float, val outward: Float,
                               val startCorner: Int, val endCorner: Int)

    /**
     * The closed outline round the outside of [walls] (their outside faces), one edge per side; null when the walls don't
     * close in a room (a gap at a corner), so the caller can fall back to wall by wall. Wall edges within [snap] count as one.
     */
    internal fun outline(walls: List<Rect>, snap: Float): List<OutlineEdge>? {
        val g = houseGrid(walls, snap) ?: return null
        return regionEdges(g.xs, g.ys) { i, j -> !g.outside[i][j] }
    }

    /** [walls] on a grid of their own edge lines: which cells are outside the house (the rest is walls and rooms). */
    private class HouseGrid(val xs: List<Float>, val ys: List<Float>, val outside: Array<BooleanArray>)

    private fun houseGrid(walls: List<Rect>, snap: Float): HouseGrid? {
        if (walls.isEmpty()) return null
        fun axis(v: List<Float>): List<Float> {
            val lines = mutableListOf<Float>()
            for (x in v.sorted()) if (lines.isEmpty() || x - lines.last() > snap) lines += x
            return lines
        }
        val xs = axis(walls.flatMap { listOf(it.left, it.right) })
        val ys = axis(walls.flatMap { listOf(it.top, it.bottom) })
        val nx = xs.size - 1
        val ny = ys.size - 1
        if (nx < 1 || ny < 1) return null
        fun ix(x: Float) = xs.indices.minBy { abs(xs[it] - x) }
        fun iy(y: Float) = ys.indices.minBy { abs(ys[it] - y) }
        val wall = Array(nx) { BooleanArray(ny) }
        for (r in walls) for (i in ix(r.left) until ix(r.right)) for (j in iy(r.top) until iy(r.bottom)) wall[i][j] = true
        // Outside: the open cells reachable from the edge of the grid.
        val outside = Array(nx) { BooleanArray(ny) }
        val todo = ArrayDeque<Int>()
        for (i in 0 until nx) for (j in 0 until ny)
            if ((i == 0 || j == 0 || i == nx - 1 || j == ny - 1) && !wall[i][j]) { outside[i][j] = true; todo.addLast(i * ny + j) }
        while (todo.isNotEmpty()) {
            val c = todo.removeLast()
            val i = c / ny
            val j = c % ny
            for ((di, dj) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                val a = i + di
                val b = j + dj
                if (a in 0 until nx && b in 0 until ny && !wall[a][b] && !outside[a][b]) { outside[a][b] = true; todo.addLast(a * ny + b) }
            }
        }
        // No room closed in: the walls leave a gap somewhere.
        if ((0 until nx).none { i -> (0 until ny).any { j -> !wall[i][j] && !outside[i][j] } }) return null
        return HouseGrid(xs, ys, outside)
    }

    /** The outline of the cells [inside] says are in, on the grid [xs] x [ys]: one edge per side, corners marked. */
    internal fun regionEdges(xs: List<Float>, ys: List<Float>, inside: (Int, Int) -> Boolean): List<OutlineEdge> {
        val nx = xs.size - 1
        val ny = ys.size - 1
        fun house(i: Int, j: Int) = i in 0 until nx && j in 0 until ny && inside(i, j)
        fun corner(inHouse: Boolean) = if (inHouse) -1 else 1
        val out = mutableListOf<OutlineEdge>()
        // Across sides, on the line between rows j - 1 and j.
        for (j in 0..ny) {
            var i = 0
            while (i < nx) {
                val above = house(i, j - 1)
                val below = house(i, j)
                if (above == below) { i++; continue }
                var e = i
                while (e < nx && house(e, j - 1) == above && house(e, j) == below) e++
                val row = if (below) j else j - 1
                out += OutlineEdge(true, ys[j], xs[i], xs[e], if (below) -1f else 1f, corner(house(i - 1, row)), corner(house(e, row)))
                i = e
            }
        }
        // Up-and-down sides, on the line between columns i - 1 and i.
        for (i in 0..nx) {
            var j = 0
            while (j < ny) {
                val left = house(i - 1, j)
                val right = house(i, j)
                if (left == right) { j++; continue }
                var e = j
                while (e < ny && house(i - 1, e) == left && house(i, e) == right) e++
                val col = if (right) i else i - 1
                out += OutlineEdge(false, xs[i], ys[j], ys[e], if (right) -1f else 1f, corner(house(col, j - 1)), corner(house(col, e)))
                j = e
            }
        }
        return out
    }

    /** The outline of [base] with [holes] taken out of it (a joist bay less its notches). */
    internal fun rectRegionEdges(base: Rect, holes: List<Rect>): List<OutlineEdge> {
        // Lines a hair apart (rounding, Dan Dec 5: a sliver along the bay's edge got a rim of its own) count as one.
        fun lines(v: List<Float>, lo: Float, hi: Float): List<Float> {
            val out = mutableListOf<Float>()
            for (x in (listOf(lo, hi) + v.map { it.coerceIn(lo, hi) }).sorted()) if (out.isEmpty() || x - out.last() > 0.5f) out += x
            out[out.size - 1] = hi
            return out
        }
        val xs = lines(holes.flatMap { listOf(it.left, it.right) }, base.left, base.right)
        val ys = lines(holes.flatMap { listOf(it.top, it.bottom) }, base.top, base.bottom)
        return regionEdges(xs, ys) { i, j ->
            val c = Offset((xs[i] + xs[i + 1]) / 2f, (ys[j] + ys[j + 1]) / 2f)
            holes.none { it.contains(c) }
        }
    }

    /**
     * The parts of the box round the house that aren't house (Dan, Dec 5: a jog's notch), page px: where the first-floor
     * framing laid over that box must leave out. Empty when the walls don't close in a room.
     */
    internal fun notches(walls: List<Rect>, snap: Float): List<Rect> {
        val g = houseGrid(walls, snap) ?: return emptyList()
        val nx = g.xs.size - 1
        val ny = g.ys.size - 1
        val runs = mutableListOf<Rect>()
        for (i in 0 until nx) {
            var j = 0
            while (j < ny) {
                if (!g.outside[i][j]) { j++; continue }
                var e = j
                while (e < ny && g.outside[i][e]) e++
                runs += Rect(g.xs[i], g.ys[j], g.xs[i + 1], g.ys[e])
                j = e
            }
        }
        // Side by side runs of the same height make one notch.
        val merged = mutableListOf<Rect>()
        for (r in runs.sortedWith(compareBy({ it.top }, { it.bottom }, { it.left }))) {
            val last = merged.lastOrNull()
            if (last != null && abs(last.top - r.top) < 0.01f && abs(last.bottom - r.bottom) < 0.01f && abs(last.right - r.left) < 0.01f)
                merged[merged.size - 1] = Rect(last.left, last.top, r.right, last.bottom)
            else merged += r
        }
        return merged
    }

    /**
     * The strip along [e] between [inner] and [outer] off its line (positive outward), from [from] to [to] along it. The
     * across sides own the corners, outside and inside (jog) corners alike; the up-and-down sides stop against them, so
     * the strips round the outline close every corner with no gaps or overlaps. A corner 0 (a joint) just ends there.
     */
    internal fun bandPiece(e: OutlineEdge, inner: Float, outer: Float, from: Float = e.from, to: Float = e.to,
                           startCorner: Int = e.startCorner, endCorner: Int = e.endCorner): Rect {
        val a1 = if (e.horizontal) when (startCorner) { 1 -> from - outer; -1 -> from + inner; else -> from }
            else when (startCorner) { 1 -> from - inner; -1 -> from + outer; else -> from }
        val a2 = if (e.horizontal) when (endCorner) { 1 -> to + outer; -1 -> to - inner; else -> to }
            else when (endCorner) { 1 -> to + inner; -1 -> to - outer; else -> to }
        val c1 = e.at + e.outward * inner
        val c2 = e.at + e.outward * outer
        return if (e.horizontal) Rect(a1, minOf(c1, c2), a2, maxOf(c1, c2)) else Rect(minOf(c1, c2), a1, maxOf(c1, c2), a2)
    }

    /** A band [depth] wide round the outside of the outline [walls] close in (Dan, Dec 5: the brick and its ledge). */
    internal fun outsideBand(walls: List<Rect>, depth: Float, snap: Float): List<Rect> =
        if (depth <= 0f) emptyList() else outline(walls, snap)?.map { bandPiece(it, 0f, depth) }?.filter { it.width > 0.01f && it.height > 0.01f } ?: emptyList()

    /** A wall's share of the outline: the side its outside face is on, the stretch of it that's this wall's, and the ends. */
    private class Share(val edge: OutlineEdge, val from: Float, val to: Float, val startCorner: Int, val endCorner: Int)

    /**
     * Each exterior wall's share of the [edges] (Dan, Dec 5): the side its outside face lies on (the most of it); walls
     * along one side split it where they meet, the ends of the side keep its corners. A wall on no side gets none.
     */
    private fun shares(walls: List<DrawingElement.Symbol>, edges: List<OutlineEdge>, snap: Float): Map<String, Share> {
        val byEdge = mutableMapOf<OutlineEdge, MutableList<Pair<DrawingElement.Symbol, Rect>>>()
        for (w in walls) {
            val r = wallRect(w)
            val horizontal = r.width >= r.height
            val best = edges.filter { it.horizontal == horizontal }.mapNotNull { e ->
                val onLine = if (horizontal) abs(r.top - e.at) < snap || abs(r.bottom - e.at) < snap else abs(r.left - e.at) < snap || abs(r.right - e.at) < snap
                val lo = if (horizontal) r.left else r.top
                val hi = if (horizontal) r.right else r.bottom
                val overlap = minOf(hi, e.to) - maxOf(lo, e.from)
                if (onLine && overlap > snap) e to overlap else null
            }.maxByOrNull { it.second }?.first ?: continue
            byEdge.getOrPut(best) { mutableListOf() } += w to r
        }
        val out = mutableMapOf<String, Share>()
        for ((e, ws) in byEdge) {
            val sorted = ws.sortedBy { (_, r) -> if (e.horizontal) r.center.x else r.center.y }
            for ((k, wr) in sorted.withIndex()) {
                fun lo(r: Rect) = if (e.horizontal) r.left else r.top
                fun hi(r: Rect) = if (e.horizontal) r.right else r.bottom
                val from = if (k == 0) e.from else (hi(sorted[k - 1].second) + lo(wr.second)) / 2f
                val to = if (k == sorted.size - 1) e.to else (hi(wr.second) + lo(sorted[k + 1].second)) / 2f
                out[wr.first.id] = Share(e, from, to, if (k == 0) e.startCorner else 0, if (k == sorted.size - 1) e.endCorner else 0)
            }
        }
        return out
    }

    /** Everything the plan calls for, before stamping. */
    fun build(state: CanvasState): List<DrawingElement.Symbol> {
        val s = state.building
        val wingWalls = wingPlanWalls(state)
        if (s.foundation == FoundationType.SLAB) return wingWalls
        val layers = state.effectiveLayers.map { it.id }.toSet()
        val foundationLayer = Building.FOUNDATION.takeIf { it in layers }
        val structuralLayer = "${Building.FLOOR1}-structural".takeIf { it in layers }
        val inch = state.inchesToPx(1f)
        if (inch <= 0f) return wingWalls

        val walls = state.elements.filterIsInstance<DrawingElement.Symbol>().filter {
            it.category == PlanSymbols.WALLS && !isGenerated(it) && isSquare(it.rotation) &&
                Layers.layerOf(it, state).id == Building.FLOOR1_PLAN &&
                // A wall coming out (Remodel) gets no ladder, footing or framing of its own.
                Remodel.status(it) != WallStatus.DEMO
        }
        // Exterior walls belong on the first-floor plan; ones moved to another layer by mistake
        // (Nov 19 2026: a plan's 2x6 walls ended up on Foundation) still count when the plan has none.
        // An outside wall is a 2x6, or any wall with the outdoors on one side (Dan, Nov 27: older houses have 2x4
        // outside walls): a point 12" off one of its long faces that no walls close in on all four sides.
        val rects = walls.map { wallRect(it) }
        val inch12 = state.inchesToPx(12f)
        fun enclosed(p: Offset) = rects.any { it.right <= p.x && p.y >= it.top && p.y <= it.bottom } &&
            rects.any { it.left >= p.x && p.y >= it.top && p.y <= it.bottom } &&
            rects.any { it.bottom <= p.y && p.x >= it.left && p.x <= it.right } &&
            rects.any { it.top >= p.y && p.x >= it.left && p.x <= it.right }
        fun facesOutside(w: DrawingElement.Symbol): Boolean {
            val r = wallRect(w)
            val probes = if (r.height > r.width) listOf(Offset(r.left - inch12, r.center.y), Offset(r.right + inch12, r.center.y))
                else listOf(Offset(r.center.x, r.top - inch12), Offset(r.center.x, r.bottom + inch12))
            return probes.any { !enclosed(it) }
        }
        // A job with 2x6 walls anywhere keeps the 2x6 rule; with none, the walls must close in at least one room.
        val any2x6 = state.elements.any { it is DrawingElement.Symbol && it.category == PlanSymbols.WALLS && it.symbolName == FloorPlan.EXTERIOR_WALL && !isGenerated(it) }
        val formsRooms = !any2x6 && run {
            val xs = rects.flatMap { listOf(it.left, it.right) }.distinct().sorted()
            val ys = rects.flatMap { listOf(it.top, it.bottom) }.distinct().sorted()
            xs.zipWithNext().any { (x1, x2) -> ys.zipWithNext().any { (y1, y2) ->
                val p = Offset((x1 + x2) / 2f, (y1 + y2) / 2f)
                rects.none { it.contains(p) } && enclosed(p)
            } }
        }
        val exterior = walls.filter { it.symbolName == FloorPlan.EXTERIOR_WALL || (formsRooms && facesOutside(it)) }.ifEmpty {
            state.elements.filterIsInstance<DrawingElement.Symbol>().filter {
                it.category == PlanSymbols.WALLS && it.symbolName == FloorPlan.EXTERIOR_WALL && !isGenerated(it) && isSquare(it.rotation)
            }
        }
        if (exterior.isEmpty()) return wingWalls
        val footprint = exterior.map { wallRect(it) }.reduce { a, r ->
            Rect(minOf(a.left, r.left), minOf(a.top, r.top), maxOf(a.right, r.right), maxOf(a.bottom, r.bottom))
        }
        val out = mutableListOf<DrawingElement.Symbol>()
        out += wingWalls
        val color = exterior.first().color

        fun symbol(id: String, name: String, category: String, center: Offset, size: Size, layer: String?, props: Map<String, Float> = emptyMap()) =
            DrawingElement.Symbol(
                id = GEN_PREFIX + id, symbolName = name, category = category, center = center, size = size, color = color,
                properties = mapOf("widthInches" to size.width / inch, "depthInches" to size.height / inch) + props, layerId = layer
            )

        // ---- Foundation walls and footings under the exterior walls ----
        if (foundationLayer != null) {
            // With brick or stone veneer the foundation runs [ledge] past the framing for the brick to sit on
            // (Dan, Nov 27): the wall is that much thicker, outward, and the footing that much wider.
            val ledge = Building.brickLedgeIn(s) * inch
            val t0 = Building.foundationWallIn(s) * inch
            val t = t0 + ledge
            val f = s.footingWidthIn * inch + ledge
            // The footing runs past the wall's outside face all the way round, corners included:
            // centred under the wall unless set (Nov 23, the code rule), [footingWidthIn] wide.
            val p = Building.footingProjections(s).first * inch
            val outer = footprint.inflate(ledge)
            // The outline of the house (Dan, Dec 5): each wall's foundation wall and footing run to the real corners of
            // the house, jogs included, not to the corners of the box round it. Walls that leave a gap fall back to that.
            val edges = outline(exterior.map { wallRect(it) }, inch / 2f)
            val share = if (edges == null) emptyMap() else shares(exterior, edges, inch / 2f)
            for (ew in exterior) {
                val r = wallRect(ew)
                val vertical = r.height > r.width
                var center: Offset
                var wallSize: Size
                var footCenter: Offset
                var footSize: Size
                // One continuous footing round the house (Dan, Nov 22): the long sides run to the outside
                // corners and own them; the short sides stop against them, no overlaps. An end away from a
                // corner (a side built of several walls) just meets the next piece.
                val tol = t + 2f * inch
                var joinStart: Int
                var joinEnd: Int
                var innerSign: Float
                // Anchor bolts stay down the middle of the wall under the framing, not the brick.
                var boltLine: Offset
                var boltLen: Float
                var ledgeStrip: Rect? = null
                if (!vertical) {
                    val outsideTop = r.center.y < footprint.center.y
                    val inward = if (outsideTop) 1f else -1f
                    val frame = if (outsideTop) r.top else r.bottom
                    val face = frame - inward * ledge
                    val atStart = abs(r.left - footprint.left) < tol
                    val atEnd = abs(r.right - footprint.right) < tol
                    // The long sides own the corners, the ledge's too.
                    val wl = if (atStart) r.left - ledge else r.left
                    val wr = if (atEnd) r.right + ledge else r.right
                    center = Offset((wl + wr) / 2f, face + inward * t / 2f)
                    wallSize = Size(wr - wl, t)
                    boltLine = Offset(r.center.x, frame + inward * t0 / 2f)
                    boltLen = r.width
                    if (ledge > 0f) ledgeStrip = Rect(wl, minOf(face, frame), wr, maxOf(face, frame))
                    val x1 = if (atStart) outer.left - p else r.left
                    val x2 = if (atEnd) outer.right + p else r.right
                    footCenter = Offset((x1 + x2) / 2f, face + inward * (f / 2f - p))
                    footSize = Size(x2 - x1, f)
                    joinStart = if (atStart) Structure.JOIN_OWN else 0
                    joinEnd = if (atEnd) Structure.JOIN_OWN else 0
                    innerSign = inward
                } else {
                    val outsideLeft = r.center.x < footprint.center.x
                    val inward = if (outsideLeft) 1f else -1f
                    val frame = if (outsideLeft) r.left else r.right
                    val face = frame - inward * ledge
                    center = Offset(face + inward * t / 2f, r.center.y)
                    wallSize = Size(t, r.height)
                    boltLine = Offset(frame + inward * t0 / 2f, r.center.y)
                    boltLen = r.height
                    if (ledge > 0f) ledgeStrip = Rect(minOf(face, frame), r.top, maxOf(face, frame), r.bottom)
                    val atStart = abs(r.top - footprint.top) < tol
                    val atEnd = abs(r.bottom - footprint.bottom) < tol
                    val y1 = if (atStart) outer.top - p + f else r.top
                    val y2 = if (atEnd) outer.bottom + p - f else r.bottom
                    footCenter = Offset(face + inward * (f / 2f - p), (y1 + y2) / 2f)
                    footSize = Size(f, (y2 - y1).coerceAtLeast(inch))
                    joinStart = if (atStart) Structure.JOIN_BUTT else 0
                    joinEnd = if (atEnd) Structure.JOIN_BUTT else 0
                    innerSign = inward
                }
                // At an inside corner the piece round the corner meets the footing on its outside (Dan, Dec 5).
                var outCut = 0
                share[ew.id]?.let { sh ->
                    val e = sh.edge
                    val fwR = bandPiece(e, -t0, ledge, sh.from, sh.to, sh.startCorner, sh.endCorner)
                    center = fwR.center
                    wallSize = fwR.size
                    val ftR = bandPiece(e, ledge + p - f, ledge + p, sh.from, sh.to, sh.startCorner, sh.endCorner)
                    footCenter = ftR.center
                    footSize = ftR.size
                    fun join(c: Int) = if (c == 0) 0 else if (e.horizontal) Structure.JOIN_OWN else Structure.JOIN_BUTT
                    joinStart = join(sh.startCorner)
                    joinEnd = join(sh.endCorner)
                    innerSign = -e.outward
                    outCut = (if (sh.startCorner < 0) 1 else 0) + (if (sh.endCorner < 0) 2 else 0)
                    boltLine = if (e.horizontal) Offset(r.center.x, e.at - e.outward * t0 / 2f) else Offset(e.at - e.outward * t0 / 2f, r.center.y)
                }
                out += symbol("fw:${ew.id}", s.foundationWall.symbol, PlanSymbols.WALLS, center, wallSize, foundationLayer)
                // Walls off the outline (a gap somewhere): the ledge and brick wall by wall, as before.
                if (edges == null) ledgeStrip?.let { ls ->
                    out += symbol("bl:${ew.id}", Structure.BRICK_LEDGE, Structure.FOUNDATION, ls.center, ls.size, foundationLayer)
                    out += symbol("bv:${ew.id}", Structure.BRICK_VENEER, Structure.FOUNDATION, ls.center, ls.size, Building.FLOOR1_PLAN)
                }
                // Anchor bolts down the middle of the wall: [anchorBoltEndIn] from each end, then
                // evenly spaced no more than [anchorBoltSpacingIn] apart (Dan: 12", 32").
                // The brick ledge and the brick on the plan are made below, as one band round the house (Dan, Dec 5).
                val len = boltLen
                for ((i, a) in anchorBolts(len / inch, s.anchorBoltEndIn, s.anchorBoltSpacingIn).withIndex()) {
                    val along = a * inch - len / 2f
                    val at = if (vertical) Offset(boltLine.x, boltLine.y + along) else Offset(boltLine.x + along, boltLine.y)
                    out += symbol("ab:${ew.id}:$i", Structure.ANCHOR_BOLT, Structure.FOUNDATION, at, Size(3f * inch, 3f * inch), foundationLayer)
                }
                out += symbol("ftg:${ew.id}", Structure.FOOTING, Structure.FOUNDATION, footCenter, footSize, foundationLayer,
                    mapOf(Structure.THICK to s.footingThicknessIn,
                        Structure.JOIN to (joinStart + 3 * joinEnd).toFloat(), Structure.INNER to innerSign,
                        // Drain tile on basement footings (Dan): Form-A-Drain unless picked otherwise.
                        Structure.DRAIN to if (s.foundation != FoundationType.BASEMENT) 0f else if (s.drainTile == DrainTile.FORM_A_DRAIN) 1f else 2f,
                        // Its rebar, for the callout (Nov 28).
                        Structure.REBAR to s.rebarSize.toFloat(), Structure.BARS_TOP to s.footingBarsTop.toFloat(), Structure.BARS_BOT to s.footingBarsBottom.toFloat()) +
                        (if (outCut != 0) mapOf(Structure.OUT_CUT to outCut.toFloat()) else emptyMap()))
            }
            // The brick ledge, and the brick itself on the floor plan (Dan, Nov 27), as one continuous band round the
            // outside of the framing (Dan, Dec 5): traced from the closed outline the exterior walls make, not cut to each
            // wall's own length, so every corner closes and a jog's brick starts at the framing, on the outside.
            if (ledge > 0f && edges != null) for ((i, band) in edges.map { bandPiece(it, 0f, ledge) }.withIndex()) {
                out += symbol("bl:o$i", Structure.BRICK_LEDGE, Structure.FOUNDATION, band.center, band.size, foundationLayer)
                out += symbol("bv:o$i", Structure.BRICK_VENEER, Structure.FOUNDATION, band.center, band.size, Building.FLOOR1_PLAN)
            }
            // Porches on the first-floor plan (Porches, Nov 23): their footings, walls, piers and posts.
            val porches = state.elements.filterIsInstance<DrawingElement.Symbol>().filter {
                Porches.isPorch(it) && !isGenerated(it) && Layers.layerOf(it, state).id == Building.FLOOR1_PLAN
            }
            for (pc in porches) for (part in Porches.foundation(pc, footprint, s, inch)) {
                out += symbol("pc:${pc.id}:${part.key}", part.name, part.category, part.center, part.size, foundationLayer, part.props)
            }
            // Garages (Garages, Nov 23): frost walls and footings, lead walls down to a basement footing.
            for (ga in state.elements.filterIsInstance<DrawingElement.Symbol>().filter {
                Garages.isGarage(it) && !isGenerated(it) && Layers.layerOf(it, state).id == Building.FLOOR1_PLAN
            }) for (part in Garages.foundation(ga, footprint, s, inch)) {
                out += symbol("ga:${ga.id}:${part.key}", part.name, part.category, part.center, part.size, foundationLayer, part.props)
            }
            // Wings (Wings, Nov 23): their foundation; a basement wing takes the house basement wall and footing out
            // where it joins (Dan: the basement wall turns and follows the wing). Other kinds leave the house's as is.
            for (wg in Wings.wings(state)) {
                for (part in Wings.foundation(wg, footprint, s, inch)) {
                    out += symbol("${Wings.genKey(wg)}fd:${part.key}", part.name, part.category, part.center, part.size, foundationLayer, part.props)
                }
                val cut = Wings.houseCut(wg, footprint, s, inch) ?: continue
                val keep = out.filter { e -> !(e.id.startsWith(GEN_PREFIX + "fw:") || e.id.startsWith(GEN_PREFIX + "ftg:") || e.id.startsWith(GEN_PREFIX + "ab:")) }
                val changed = out.filter { it !in keep }.flatMap { e ->
                    val r = Rect(e.center.x - e.size.width / 2f, e.center.y - e.size.height / 2f, e.center.x + e.size.width / 2f, e.center.y + e.size.height / 2f)
                    val c = if (e.id.startsWith(GEN_PREFIX + "ftg:")) cut.second else cut.first
                    if (!r.overlaps(c)) return@flatMap listOf(e)
                    if (e.id.startsWith(GEN_PREFIX + "ab:")) return@flatMap emptyList()
                    cutOut(e, r, c, inch)
                }
                out.clear(); out += keep + changed
            }
        }

        // ---- The floors above: their joists (Dan, Nov 27: "2nd floor structural isn't putting joists in") ----
        out += upperFloorFraming(state, color)

        // ---- First-floor framing ----
        if (structuralLayer == null) return out
        val joistsUpDown = footprint.width >= footprint.height // joists span the short way
        val spanIn = (if (joistsUpDown) footprint.height else footprint.width) / inch
        // Dan's rule (Nov 22): as few beams as keep each joist span within his limit (15'): one
        // center beam up to 30' deep. Sized, with the posts and pads, by StructuralDesign.
        val beams = StructuralDesign.beamCount(spanIn, s.structure.maxJoistSpanFt)
        val design = StructuralDesign.design(state)
        val main = design?.beams?.firstOrNull()
        val sectionIndex = main?.shape?.let { sh -> SteelEngine.AISC_DATABASE.indexOf(sh) } ?: -1
        // The jog's notches (Dan, Dec 5): the framing stops at the real outline, not the box round it.
        val bayNotches = notches(exterior.map { wallRect(it) }, inch / 2f)
        val bay = symbol("bay:floor1", Structure.JOIST_BAY, Structure.FRAMING, footprint.center, footprint.size, structuralLayer,
            Structure.notchProps(bayNotches.map { it.translate(-footprint.center) }, inch) + mapOf(
                Structure.SPACING to 16f,
                Structure.JOIST to Structure.joistCodeFor(s.joistDepthIn).toFloat(),
                Structure.DIRECTION to if (joistsUpDown) 1f else 0f,
                Structure.BEAMS to beams.toFloat(),
                Structure.BEAM_SECTION to sectionIndex.toFloat(),
                // The posts, for the beam's note (Dan, Nov 28: one note on the beam).
                Structure.POST_SECTION to (main?.post?.let { SteelEngine.AISC_DATABASE.indexOf(it) } ?: -1).toFloat(),
                Structure.POST_COUNT to ((main?.spans ?: 1) - 1).coerceAtLeast(0).toFloat(),
                Structure.POST_OC_IN to if (main == null || main.postsByHand) 0f else main.spanFt * 12f,
                Structure.POST_KIND to if (s.structure.post == PostType.HSS) 1f else 0f
            ))
        out += bay
        val layout = Structure.bayLayout(bay, bay.size.width, bay.size.height, inch)
        // Bay frame -> page: along is x when the joists run across, y when they run up and down.
        fun page(along: Float, cross: Float) =
            if (layout.alongX) footprint.center + Offset(along, cross) else footprint.center + Offset(cross, along)

        /**
         * Posts on pads along a line across the joists at [along], from [c1] to [c2] (cross, bay frame).
         * [spans] given: that many equal spans (the main beam, Dan's 12'-apart rule), pads and posts as
         * designed; otherwise the old 8'-apart rule with 24" pads (a beam under a bearing wall).
         */
        fun postsUnder(key: String, along: Float, c1: Float, c2: Float, spans: Int? = null) {
            if (foundationLayer == null) return
            val lenIn = (c2 - c1) / inch
            val n = if (spans != null) spans - 1 else (ceil(lenIn / MAX_POST_SPACING_IN).toInt() - 1).coerceAtLeast(0)
            val padIn = if (spans != null) main?.padIn ?: PAD_IN else PAD_IN
            val thickIn = if (spans != null) main?.padThickIn ?: 12f else 12f
            val postIn = if (spans != null) main?.post?.d?.toFloat() ?: 5.5f else 5.5f
            for (j in 1..n) {
                val c = c1 + (c2 - c1) * j / (n + 1)
                val at = page(along, c)
                out += symbol("pad:$key:$j", Structure.PAD, Structure.FOUNDATION, at, Size(padIn * inch, padIn * inch), foundationLayer,
                    mapOf(Structure.THICK to thickIn))
                out += symbol("post:$key:$j", Structure.POST, Structure.FRAMING, at, Size(postIn * inch, postIn * inch), foundationLayer)
            }
        }
        // The main beams run between the foundation walls (inside faces): the posts as designed, evenly spaced, and
        // a pad under every post on the line, sized for its own load (posts moved or added by hand included).
        val wallIn = Building.foundationWallIn(s) * inch
        layout.beams.forEachIndexed { i, b ->
            val db = design?.beams?.getOrNull(i)
            // A beam pocket in the foundation wall at each end of the beam (Dan, Dec 5): the beam's flange plus 1/2" each
            // side across, 4" of bearing and 1/2" air space into the wall; only where a foundation wall is there to take it.
            if (foundationLayer != null) {
                val bfIn = (db?.shape?.bf ?: main?.shape?.bf ?: 4.0).toFloat()
                val across = (bfIn + 1f) * inch
                val deep = (BeamPocketDetail.BEARING_IN + BeamPocketDetail.AIR_IN) * inch
                val inside = layout.width / 2f - wallIn
                for ((k, room) in listOf(1f, -1f).withIndex()) {
                    val at = page(b, -room * (inside + deep / 2f))
                    val inWall = out.any { e -> e.id.startsWith(GEN_PREFIX + "fw:") &&
                        abs(e.center.x - at.x) <= e.size.width / 2f && abs(e.center.y - at.y) <= e.size.height / 2f }
                    if (!inWall) continue
                    out += symbol("pocket:b$i:$k", Structure.BEAM_POCKET, Structure.FOUNDATION, at,
                        if (layout.alongX) Size(across, deep) else Size(deep, across), foundationLayer,
                        mapOf(Structure.INNER to room, Structure.DIRECTION to if (layout.alongX) 1f else 0f))
                }
            }
            if (db == null) {
                postsUnder("b$i", b, -layout.width / 2f + wallIn, layout.width / 2f - wallIn,
                    spans = StructuralDesign.postSpans((layout.width - 2f * wallIn) / inch / 12f, StructuralDesign.spacingFt(s.structure)))
                return@forEachIndexed
            }
            if (foundationLayer == null) return@forEachIndexed
            val c1 = -layout.width / 2f + wallIn
            val c2 = layout.width / 2f - wallIn
            val postIn = db.post?.d?.toFloat() ?: 5.5f
            for (j in 1 until db.designedSpans) {
                val at = page(b, c1 + (c2 - c1) * j / db.designedSpans)
                out += symbol("post:b$i:$j", Structure.POST, Structure.FRAMING, at, Size(postIn * inch, postIn * inch), foundationLayer)
            }
            for (spot in db.posts) {
                val padId = if (spot.id.startsWith(GEN_PREFIX + "post:")) "pad:" + spot.id.removePrefix(GEN_PREFIX + "post:") else "pad:hand:${spot.id}"
                out += symbol(padId, Structure.PAD, Structure.FOUNDATION, spot.center, Size(spot.padIn * inch, spot.padIn * inch), foundationLayer,
                    mapOf(Structure.THICK to spot.padThickIn))
            }
        }

        // Blocking between the last joist and the rim along the outside walls that run with the joists (Dan, Nov 23):
        // 16" o.c., matching the stud layout above.
        out += rimLadders("house", footprint.center, layout, inch, structuralLayer, color, skipEdge = null,
            notches = bayNotches.map { it.translate(-footprint.center) })
        // Joist lines (cross positions in the bay frame), edges included.
        val joistLines = (listOf(-layout.width / 2f) + layout.joists + listOf(layout.width / 2f)).sorted()
        for (w in walls) {
            if (w.symbolName == FloorPlan.EXTERIOR_WALL) continue
            val r = wallRect(w)
            if (!footprint.overlaps(r)) continue
            val wallUpDown = r.height > r.width
            val parallel = wallUpDown == !layout.alongX
            val bearing = (w.properties[Structure.BEARING] ?: 0f) >= 0.5f
            // Wall centre and extent in the bay frame.
            val d = r.center - footprint.center
            val wallAlong = if (layout.alongX) d.x else d.y
            val wallCross = if (layout.alongX) d.y else d.x
            val wallLen = if (wallUpDown) r.height else r.width
            if (parallel) {
                // Ladder: the joist at or just before the wall's centre line and the next one.
                val i = joistLines.indexOfLast { it <= wallCross + 0.01f }.coerceIn(0, joistLines.size - 2)
                val a = joistLines[i]
                val b = joistLines[i + 1]
                val crossMid = (a + b) / 2f
                val size = if (layout.alongX) Size(wallLen, b - a) else Size(b - a, wallLen)
                out += symbol("ladder:${w.id}", Structure.LADDER, Structure.FRAMING, page(wallAlong, crossMid), size, structuralLayer,
                    mapOf(Structure.BLOCKS to Structure.DEFAULT_LADDER_BLOCKS_IN))
            } else if (bearing) {
                // Across the joists: carried by a beam if it sits over one, otherwise a beam of its own.
                val onBeam = layout.beams.any { abs(it - wallAlong) <= ON_BEAM_IN * inch }
                if (!onBeam) {
                    val size = if (layout.alongX) Size(4.5f * inch, wallLen) else Size(wallLen, 4.5f * inch)
                    out += symbol("bbeam:${w.id}", Structure.BEAM, Structure.FRAMING, page(wallAlong, wallCross), size, structuralLayer)
                    postsUnder("w${w.id}", wallAlong, wallCross - wallLen / 2f, wallCross + wallLen / 2f)
                    // Posts at both ends too, unless an end lands on the foundation wall.
                    if (foundationLayer != null) for ((k, c) in listOf(wallCross - wallLen / 2f, wallCross + wallLen / 2f).withIndex()) {
                        if (abs(abs(c) - layout.width / 2f) < 12f * inch) continue
                        val at = page(wallAlong, c)
                        out += symbol("pad:w${w.id}:e$k", Structure.PAD, Structure.FOUNDATION, at, Size(PAD_IN * inch, PAD_IN * inch), foundationLayer,
                            mapOf(Structure.THICK to 12f))
                        out += symbol("post:w${w.id}:e$k", Structure.POST, Structure.FRAMING, at, Size(5.5f * inch, 5.5f * inch), foundationLayer)
                    }
                }
            }
        }
        // The porches' floors (Porches.framing, Nov 23): joists off the house, or a masonry porch's cap.
        for (pc in state.elements.filterIsInstance<DrawingElement.Symbol>().filter {
            Porches.isPorch(it) && !isGenerated(it) && Layers.layerOf(it, state).id == Building.FLOOR1_PLAN
        }) for (part in Porches.framing(pc, footprint, s, inch)) {
            out += symbol("pcf:${pc.id}:${part.key}", part.name, part.category, part.center, part.size, structuralLayer, part.props)
        }
        for (ga in state.elements.filterIsInstance<DrawingElement.Symbol>().filter {
            Garages.isGarage(it) && !isGenerated(it) && Layers.layerOf(it, state).id == Building.FLOOR1_PLAN
        }) Garages.slab(ga, inch, Garages.sharedWall(ga, state)).let { part ->
            out += symbol("gaf:${ga.id}:${part.key}", part.name, part.category, part.center, part.size, structuralLayer, part.props)
        }
        // Wings' floors (Wings.framing): a joist bay inside the foundation walls with its rim blocking and any beam
        // on posts and pads (8' apart), or a slab.
        for (wg in Wings.wings(state)) for (part in Wings.framing(wg, footprint, s, inch, joistsUpDown)) {
            val sym = symbol("wgf:${wg.id}:${part.key}", part.name, part.category, part.center, part.size, structuralLayer, part.props)
            out += sym
            if (part.name != Structure.JOIST_BAY) continue
            val wl = Structure.bayLayout(sym, sym.size.width, sym.size.height, inch)
            val fr = Wings.frame(wg, footprint, inch)
            // The edge on the house wall line has no wall above it now: no blocking there.
            val houseEdge = fr?.let { f ->
                val c = sym.center
                val crossIsY = wl.alongX
                val houseCoord = f.hf
                val lo = if (crossIsY) c.y - wl.width / 2f else c.x - wl.width / 2f
                val hi = if (crossIsY) c.y + wl.width / 2f else c.x + wl.width / 2f
                when {
                    crossIsY != (f.side == Porches.Side.TOP || f.side == Porches.Side.BOTTOM) -> null
                    abs(lo - houseCoord) < abs(hi - houseCoord) -> -1
                    else -> 1
                }
            }
            out += rimLadders("wg${wg.id}", sym.center, wl, inch, structuralLayer, color, houseEdge)
            // A basement wing: the beam across the opening where the house basement wall came out (Dan, Nov 23).
            run {
                val houseSpanFt = StructuralDesign.design(state)?.joistSpanFt ?: (spanIn / 12f / (beams + 1))
                // The wing's joists land on it when they run out from the house (square to the opening).
                val wingRunsOut = fr != null && (wl.alongX != (fr.side == Porches.Side.TOP || fr.side == Porches.Side.BOTTOM))
                val wingSpanFt = if (wingRunsOut) wl.length / inch / 12f / (wl.beams.size + 1) else 0f
                val jb = Wings.jointBeam(wg, state, houseSpanFt, wingSpanFt) ?: return@run
                val idx = jb.shape?.let { SteelEngine.AISC_DATABASE.indexOf(it) } ?: -1
                out += symbol("jbeam:${wg.id}", Structure.BEAM, Structure.FRAMING, jb.rect.center, jb.rect.size, structuralLayer,
                    mapOf(Structure.BEAM_SECTION to idx.toFloat()))
                if (foundationLayer != null) jb.posts.forEachIndexed { i, at ->
                    out += symbol("pad:jb${wg.id}:$i", Structure.PAD, Structure.FOUNDATION, at, Size(PAD_IN * inch, PAD_IN * inch), foundationLayer, mapOf(Structure.THICK to 12f))
                    out += symbol("post:jb${wg.id}:$i", Structure.POST, Structure.FRAMING, at, Size(5.5f * inch, 5.5f * inch), foundationLayer)
                }
            }
            if (foundationLayer != null) wl.beams.forEachIndexed { i, b ->
                val c1 = -wl.width / 2f; val c2 = wl.width / 2f
                val n = (ceil((c2 - c1) / inch / MAX_POST_SPACING_IN).toInt() - 1).coerceAtLeast(0)
                for (j in 1..n) {
                    val cc = c1 + (c2 - c1) * j / (n + 1)
                    val at = if (wl.alongX) sym.center + Offset(b, cc) else sym.center + Offset(cc, b)
                    out += symbol("pad:wg${wg.id}:b$i:$j", Structure.PAD, Structure.FOUNDATION, at, Size(PAD_IN * inch, PAD_IN * inch), foundationLayer, mapOf(Structure.THICK to 12f))
                    out += symbol("post:wg${wg.id}:b$i:$j", Structure.POST, Structure.FRAMING, at, Size(5.5f * inch, 5.5f * inch), foundationLayer)
                }
            }
        }
        return out
    }

    /**
     * Ladders of blocking between each rim and the joist next to it, on the bay's edges that run with the joists
     * ([skipEdge] -1 or 1: not that edge). Blocks at 16" o.c. to land under the studs.
     */
    /**
     * Each upper floor's joists (Nov 27): one joist bay per rectangle of that floor's outline (its outside walls, the ones
     * carried up from the floor below included), so an L-shaped floor or one over a one-story wing gets joists only where
     * the floor is. Joists run the short way of the whole floor at 16" o.c., at the building's joist size. No beams are
     * drawn: an upper floor bears on the walls below, picked by hand for now.
     */
    private fun upperFloorFraming(state: CanvasState, color: androidx.compose.ui.graphics.Color): List<DrawingElement.Symbol> {
        val s = state.building
        if (s.upperFloors.isEmpty()) return emptyList()
        val inch = state.inchesToPx(1f)
        if (inch <= 0f) return emptyList()
        val layers = state.effectiveLayers.map { it.id }.toSet()
        val of = Layers.resolver(state)
        val out = mutableListOf<DrawingElement.Symbol>()
        for (n in 2..(s.upperFloors.size + 1)) {
            val plan = "${Building.floorId(n)}-plan"
            val framing = "${Building.floorId(n)}-structural"
            if (plan !in layers || framing !in layers) continue
            val ws = state.elements.filterIsInstance<DrawingElement.Symbol>().filter {
                it.category == PlanSymbols.WALLS && isSquare(it.rotation) && of(it).id == plan && Remodel.status(it) != WallStatus.DEMO
            }
            // The outside walls: carried up from below, or drawn as 2x6 exterior walls on this floor.
            val outside = ws.filter { it.id.startsWith(GEN_PREFIX + "up") || it.symbolName == FloorPlan.EXTERIOR_WALL }.map { wallRect(it) }
            if (outside.size < 3) continue
            val floor = s.upperFloors[n - 2]
            // The walls of the floor below, where the joists can bear (Dan, Nov 27: second-floor beams).
            val below = if (n == 2) Building.FLOOR1_PLAN else "${Building.floorId(n - 1)}-plan"
            val belowWalls = state.elements.filterIsInstance<DrawingElement.Symbol>().filter {
                it.category == PlanSymbols.WALLS && isSquare(it.rotation) && of(it).id == below && Remodel.status(it) != WallStatus.DEMO
            }.map { wallRect(it) }
            for ((k, r) in floorRects(outside, inch).withIndex()) {
                val all = outside.reduce { a, b -> Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
                val joistsUpDown = all.width >= all.height
                val beams = upperBeams(r, joistsUpDown, belowWalls, s.structure.maxJoistSpanFt, inch)
                out += DrawingElement.Symbol(
                    id = GEN_PREFIX + "bay:floor$n:$k", symbolName = Structure.JOIST_BAY, category = Structure.FRAMING,
                    center = r.center, size = r.size, color = color, layerId = framing,
                    properties = mapOf(
                        Structure.SPACING to 16f,
                        Structure.JOIST to Structure.joistCodeFor(floor.joistDepthIn ?: s.joistDepthIn).toFloat(),
                        Structure.DIRECTION to if (joistsUpDown) 1f else 0f,
                        Structure.BEAMS to beams.toFloat(),
                        Structure.BEAM_SECTION to -1f,
                        "widthInches" to r.width / inch, "depthInches" to r.height / inch
                    )
                )
            }
        }
        return out
    }

    /**
     * Beams an upper floor's joist bay [r] needs (Dan, Nov 27): its joists span [r] the short way of the floor; walls of the
     * floor below running across the joists, under most of the bay's width and not at its edges, carry them. When the
     * longest stretch between those supports is within the joist span limit ([maxSpanFt], Dan's 15'), none; otherwise as
     * few evenly spaced beams as bring the whole span within it, as on the first floor. Not sized here.
     */
    internal fun upperBeams(r: Rect, joistsUpDown: Boolean, belowWalls: List<Rect>, maxSpanFt: Float, inch: Float): Int {
        val (a1, a2) = if (joistsUpDown) r.top to r.bottom else r.left to r.right // along the joists
        val (c1, c2) = if (joistsUpDown) r.left to r.right else r.top to r.bottom // across them
        val supports = belowWalls.mapNotNull { w ->
            val across = if (joistsUpDown) w.width >= w.height else w.height > w.width // a wall running across the joists
            if (!across) return@mapNotNull null
            val at = if (joistsUpDown) w.center.y else w.center.x
            if (at <= a1 + 12f * inch || at >= a2 - 12f * inch) return@mapNotNull null
            val w1 = if (joistsUpDown) w.left else w.top
            val w2 = if (joistsUpDown) w.right else w.bottom
            val cover = (minOf(w2, c2) - maxOf(w1, c1)).coerceAtLeast(0f)
            if (cover < 0.6f * (c2 - c1)) null else at
        }.sorted()
        val stops = listOf(a1) + supports + listOf(a2)
        val longest = stops.zipWithNext { p, q -> q - p }.maxOrNull() ?: 0f
        if (longest / inch <= maxSpanFt * 12f + 0.5f) return 0
        return StructuralDesign.beamCount((a2 - a1) / inch, maxSpanFt)
    }

    /**
     * A floor's outline from its outside walls, as rectangles: the walls' edges cut the plan into cells (edges within 2" of
     * each other taken as one); a cell is in the floor when it's under a wall or walls close it in on all four sides; the
     * cells are joined into strips across, then strips of the same width down. Rectangles under 2' are dropped.
     */
    private fun floorRects(walls: List<Rect>, inch: Float): List<Rect> {
        fun cluster(vs: List<Float>): List<Float> {
            val sorted = vs.sorted()
            val out = mutableListOf<MutableList<Float>>()
            for (v in sorted) if (out.isNotEmpty() && v - out.last().last() <= 2f * inch) out.last() += v else out += mutableListOf(v)
            return out.map { g -> g.average().toFloat() }
        }
        val xs = cluster(walls.flatMap { listOf(it.left, it.right) })
        val ys = cluster(walls.flatMap { listOf(it.top, it.bottom) })
        if (xs.size < 2 || ys.size < 2) return emptyList()
        fun inside(x: Float, y: Float): Boolean {
            if (walls.any { it.contains(Offset(x, y)) }) return true
            return walls.any { it.left > x && it.top <= y && it.bottom >= y } && walls.any { it.right < x && it.top <= y && it.bottom >= y } &&
                walls.any { it.top > y && it.left <= x && it.right >= x } && walls.any { it.bottom < y && it.left <= x && it.right >= x }
        }
        // Strips across each band of cells.
        data class Strip(val x1: Float, val x2: Float, var y1: Float, var y2: Float)
        val done = mutableListOf<Strip>()
        var open = mutableListOf<Strip>()
        for (j in 0 until ys.size - 1) {
            val y1 = ys[j]; val y2 = ys[j + 1]
            val runs = mutableListOf<Pair<Float, Float>>()
            var start: Float? = null
            for (i in 0 until xs.size - 1) {
                val inCell = inside((xs[i] + xs[i + 1]) / 2f, (y1 + y2) / 2f)
                if (inCell && start == null) start = xs[i]
                if (!inCell && start != null) { runs += start to xs[i]; start = null }
            }
            if (start != null) runs += start to xs.last()
            val next = mutableListOf<Strip>()
            for ((a, b) in runs) {
                val cont = open.firstOrNull { kotlin.math.abs(it.x1 - a) < 0.5f && kotlin.math.abs(it.x2 - b) < 0.5f && kotlin.math.abs(it.y2 - y1) < 0.5f }
                if (cont != null) { cont.y2 = y2; next += cont; open.remove(cont) } else next += Strip(a, b, y1, y2)
            }
            done += open
            open = next
        }
        done += open
        val min = 24f * inch
        return done.map { Rect(it.x1, it.y1, it.x2, it.y2) }.filter { it.width >= min && it.height >= min }
    }

    private fun rimLadders(key: String, center: Offset, layout: Structure.BayLayout, inch: Float, layer: String, color: androidx.compose.ui.graphics.Color, skipEdge: Int?,
                           notches: List<Rect> = emptyList()): List<DrawingElement.Symbol> {
        if (layout.joists.isEmpty()) return emptyList()
        val out = mutableListOf<DrawingElement.Symbol>()
        // Notches (Dan, Dec 5) in along/cross terms: the blocking stops at them, and their sides that run with the joists
        // (outside walls too) get blocking of their own.
        val cuts = notches.map { r -> if (layout.alongX) Rect(r.left, r.top, r.right, r.bottom) else Rect(r.top, r.left, r.bottom, r.right) }
        fun ladder(id: String, cross: Float, gap: Float, a1: Float, a2: Float) {
            if (a2 - a1 < inch * 12f) return
            val mid = (a1 + a2) / 2f
            val at = if (layout.alongX) center + Offset(mid, cross) else center + Offset(cross, mid)
            val len = a2 - a1
            val size = if (layout.alongX) Size(len, gap) else Size(gap, len)
            out += DrawingElement.Symbol(id = GEN_PREFIX + id, symbolName = Structure.LADDER, category = Structure.FRAMING,
                center = at, size = size, color = color, layerId = layer,
                properties = mapOf("widthInches" to size.width / inch, "depthInches" to size.height / inch, Structure.BLOCKS to Structure.DEFAULT_LADDER_BLOCKS_IN))
        }
        /** [a1]..[a2] less the notches that reach cross line [c]. */
        fun open(c: Float, a1: Float, a2: Float): List<Pair<Float, Float>> {
            var spans = listOf(a1 to a2)
            for (n in cuts.filter { c >= it.top - 0.5f && c <= it.bottom + 0.5f }) spans = spans.flatMap { (x, y) ->
                listOf(x to minOf(y, n.left), maxOf(x, n.right) to y).filter { it.second - it.first > 0.5f }
            }
            return spans
        }
        val halfL = layout.length / 2f
        for ((sign, edge, next) in listOf(Triple(-1, -layout.width / 2f, layout.joists.first()), Triple(1, layout.width / 2f, layout.joists.last()))) {
            if (sign == skipEdge) continue
            val gap = abs(next - edge)
            if (gap < inch) continue
            val cross = (edge + next) / 2f
            val tag = if (sign < 0) "a" else "b"
            val spans = open(edge, -halfL, halfL)
            if (spans.size == 1 && spans[0].first <= -halfL + 0.5f && spans[0].second >= halfL - 0.5f) {
                ladder("rim:$key:$tag", cross, gap, -halfL, halfL)
            } else spans.forEachIndexed { k, (a1, a2) -> ladder("rim:$key:$tag$k", cross, gap, a1, a2) }
        }
        // A notch's side running with the joists, inside the bay: blocking between it and the joist next to it.
        cuts.forEachIndexed { k, n ->
            for ((side, line) in listOf(-1 to n.top, 1 to n.bottom)) {
                if (line <= -layout.width / 2f + 0.5f || line >= layout.width / 2f - 0.5f) continue
                // The house is on the far side of the notch's edge from the notch.
                val next = if (side < 0) layout.joists.filter { it < line - inch * 1.5f }.maxOrNull() else layout.joists.filter { it > line + inch * 1.5f }.minOrNull()
                next ?: continue
                val gap = abs(next - line)
                if (gap < inch) continue
                ladder("rim:$key:n$k$side", (line + next) / 2f, gap, n.left, n.right)
            }
        }
        return out
    }

    /** [e] (rect [r]) with the stretch across [c] taken out along its length: the pieces either side. */
    private fun cutOut(e: DrawingElement.Symbol, r: Rect, c: Rect, inch: Float): List<DrawingElement.Symbol> {
        val horizontal = r.width >= r.height
        val pieces = if (horizontal) listOf(r.left to minOf(c.left, r.right), maxOf(c.right, r.left) to r.right)
            else listOf(r.top to minOf(c.top, r.bottom), maxOf(c.bottom, r.top) to r.bottom)
        return pieces.withIndex().filter { (_, ab) -> ab.second - ab.first > 0.5f }.map { (i, ab) ->
            val (a, b) = ab
            val nr = if (horizontal) Rect(a, r.top, b, r.bottom) else Rect(r.left, a, r.right, b)
            val endFlags = (e.properties[Structure.JOIN] ?: 0f).toInt()
            // The cut ends just meet the wing's footings: no corner of their own.
            val join = if (i == 0) endFlags % 3 else 3 * (endFlags / 3)
            e.copy(id = e.id + ":" + (if (i == 0) "a" else "b"), center = nr.center, size = nr.size,
                properties = e.properties + mapOf(Structure.JOIN to join.toFloat(), "widthInches" to nr.width / inch, "depthInches" to nr.height / inch))
        }
    }

    /** The wings' plan walls (first-floor plan, generated so windows and doors can go in them). */
    private fun wingPlanWalls(state: CanvasState): List<DrawingElement.Symbol> {
        val inch = state.inchesToPx(1f)
        if (inch <= 0f) return emptyList()
        val fp = runCatching { RoofPlan.footprint(state) }.getOrNull() ?: return emptyList()
        val color = state.elements.filterIsInstance<DrawingElement.Symbol>().firstOrNull { it.symbolName == FloorPlan.EXTERIOR_WALL }?.color ?: state.currentColor
        return Wings.wings(state).flatMap { wg ->
            Wings.planWalls(wg, fp, inch).map { part ->
                DrawingElement.Symbol(id = GEN_PREFIX + Wings.genKey(wg) + part.key, symbolName = part.name, category = part.category,
                    center = part.center, size = part.size, color = color, layerId = wg.layerId,
                    properties = mapOf("widthInches" to part.size.width / inch, "depthInches" to part.size.height / inch))
            }
        }
    }
}
