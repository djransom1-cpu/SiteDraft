package com.example.sitedraft.ui.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The ductwork under the first floor (Dan, Dec 2), drawn on the basement ductwork layer for the M-1 duct plan:
 *
 *  - The supply main (a rectangular trunk) follows the beam, along one side of it, out both ways from the furnace as
 *    far as the last branch, stepping down in size as the branches take their air off (0.10" per 100 ft).
 *  - A round branch to every supply register: 6", 7" when the register carries more than 100 CFM. Each branch runs in
 *    a joist bay, in line with the joists, with a takeoff at the main and a volume damper in it near the takeoff. A
 *    floor register the button placed on a wall across the joists is slid (up to 8") to the middle of its bay so the
 *    branch comes straight up into it.
 *  - The return main on the other side of the beam, and a panned joist bay from it out to each return grille.
 *  - The furnace in the basement, under the beam line, where the button put it along the house.
 *
 * Everything here is tagged like the rest of HVAC to code ([HvacCode.GEN]) and laid out again on each press; pieces
 * moved by hand stay.
 */
object HvacDucts {
    /** The side of the beam each main runs on (the main's inside edge this far off the beam's middle), inches. */
    const val BEAM_CLEAR_IN = 5f
    /** The takeoff and the damper this far out along the branch from the main's edge, inches. */
    const val TAKEOFF_IN = 4f
    const val DAMPER_IN = 14f
    /** A register's branch: 6" round; 7" over this many CFM (Dan, Dec 2). */
    const val BRANCH_7_OVER_CFM = 100f

    /** On a main's trunk pieces: which main it is. */
    const val MAIN = "hvMain"
    /** On a run that drops below the joists to cross them (around the stairs): 1. */
    const val BELOW_JOISTS = "hvBelow"
    /** On a takeoff off the top of the main (a branch going over the beam, Dan Dec 2): 1. */
    const val TOP_TAKEOFF = "hvTop"
    const val SUPPLY_MAIN = 1f
    const val RETURN_MAIN = 2f

    fun branchFor(cfm: Float): String = if (cfm > BRANCH_7_OVER_CFM) "Round Duct 7\"" else "Round Duct 6\""

    /**
     * The smallest trunk that carries [cfm] at 0.10" per 100 ft: 8" deep while one is big enough (under the joists, one
     * depth all the way so the main steps down only in width), deeper only for a main too big for 8x30.
     */
    fun trunkFor(cfm: Float): String {
        val need = Mep.roundFor(cfm.coerceAtLeast(1f))
        val byCapacity = Mep.trunks.sortedBy { Mep.ductRound(it) ?: 0f }
        fun fits(t: String) = (Mep.ductRound(t) ?: 0f) >= need - 0.01f
        return byCapacity.firstOrNull { Mep.trunkSize(it)?.first == 8f && fits(it) } ?: byCapacity.firstOrNull { fits(it) } ?: byCapacity.last()
    }

    /** Where the floor's joists and main beam are: the beam runs along x when [alongX]; [beam] its cross position, px. */
    data class Frame(val alongX: Boolean, val beam: Float, val spacingIn: Float, val origin: Offset, val fromBay: Boolean)

    /** The first floor's beam and joists: from its joist bay when the structure is built, else the joists the short way, a beam down the middle. */
    fun frame(state: CanvasState, outer: Rect): Frame {
        val inch = state.inchesToPx(1f)
        val of = Layers.resolver(state)
        val origin = FramingLayout.origin(state) ?: outer.topLeft
        val bay = state.elements.filterIsInstance<DrawingElement.Symbol>()
            .filter { it.symbolName == Structure.JOIST_BAY && of(it).levelId == Building.framingId(1) }
            .maxByOrNull { it.size.width * it.size.height }
        if (bay != null && bay.rotation % 180f == 0f) {
            val l = Structure.bayLayout(bay, bay.size.width, bay.size.height, inch)
            // Joists left-right (alongX): the beams cross them, up and down the page, at x = centre + along.
            val beamAlongX = !l.alongX
            val mid = if (beamAlongX) bay.center.y else bay.center.x
            val houseMid = if (beamAlongX) outer.center.y else outer.center.x
            val beam = l.beams.map { mid + it }.minByOrNull { abs(it - houseMid) } ?: houseMid
            return Frame(beamAlongX, beam, Structure.prop(bay, Structure.SPACING).coerceAtLeast(4f), origin, true)
        }
        val beamAlongX = outer.width >= outer.height
        return Frame(beamAlongX, if (beamAlongX) outer.center.y else outer.center.x, FramingLayout.SPACING_IN, origin, false)
    }

    private class Put(val state: CanvasState, val layer: String) {
        val inch = state.inchesToPx(1f)
        val added = mutableListOf<DrawingElement.Symbol>()
        fun put(name: String, center: Offset, wIn: Float, dIn: Float, rotation: Float, extra: Map<String, Float> = emptyMap()) {
            val props = buildMap {
                put("widthInches", wIn); put("depthInches", dIn)
                put(HvacCode.GEN, 1f); put(HvacCode.GX, center.x); put(HvacCode.GY, center.y)
                putAll(extra)
            }
            added += DrawingElement.Symbol(symbolName = name, category = Mep.HVAC, center = center, size = Size(wIn * inch, dIn * inch),
                color = state.currentColor, rotation = rotation, properties = props, layerId = layer)
        }
    }

    private fun isGen(s: DrawingElement.Symbol) = (s.properties[HvacCode.GEN] ?: 0f) >= 0.5f
    private fun moved(s: DrawingElement.Symbol) =
        abs(s.center.x - (s.properties[HvacCode.GX] ?: s.center.x)) > 1f || abs(s.center.y - (s.properties[HvacCode.GY] ?: s.center.y)) > 1f

    private val supplyNames = setOf(Mep.REG_4X10, Mep.REG_4X12, Mep.WALL_REG_6X12, Mep.TOE_KICK_3X12)

    /**
     * Lays the ducts out for the first floor's registers and returns, replacing the last layout. [level] is the ids of
     * the elements on the first floor. Adds its lines to [notes]. A house on a slab gets none (its ducts are in the attic).
     */
    fun apply(state0: CanvasState, level: Set<String>, notes: MutableList<String>): CanvasState {
        if (state0.building.foundation == FoundationType.SLAB) return state0
        val inch = state0.inchesToPx(1f)
        if (inch <= 0f) return state0
        // The ductwork layer, added to a project whose layer list is already written out.
        var state = if (state0.layers.isNotEmpty() && state0.layers.none { it.id == Building.DUCTS })
            state0.copy(layers = state0.layers + Building.ductLayer(state0.building)) else state0
        val of = Layers.resolver(state)
        // The last layout's ducts go (those moved by hand stay).
        val gone = state.elements.filterIsInstance<DrawingElement.Symbol>()
            .filter { it.category == Mep.HVAC && of(it).id == Building.DUCTS && isGen(it) && !moved(it) && it.symbolName != Mep.FURNACE }.map { it.id }.toSet()
        state = state.copy(elements = state.elements.filter { it.id !in gone })

        val walls = state.elements.filterIsInstance<DrawingElement.Symbol>().filter { it.id in level && it.category == PlanSymbols.WALLS }.map { FloorPlan.bounds(it) }
        if (walls.isEmpty()) return state
        val outer = Rect(walls.minOf { it.left }, walls.minOf { it.top }, walls.maxOf { it.right }, walls.maxOf { it.bottom })
        val f = frame(state, outer)
        val ax = f.alongX
        fun p(u: Float, v: Float) = if (ax) Offset(u, v) else Offset(v, u)
        fun uOf(o: Offset) = if (ax) o.x else o.y
        fun vOf(o: Offset) = if (ax) o.y else o.x
        val trunkRot = if (ax) 0f else 90f
        val branchRot = if (ax) 90f else 0f
        val sp = f.spacingIn * inch
        val uOrigin = uOf(f.origin)
        // Inside the foundation walls (Dan, Dec 2: "last duct is in the foundation wall"): nothing runs in them.
        val inner = insideFoundation(state, outer)
        val uLo = if (ax) inner.left else inner.top
        val uHi = if (ax) inner.right else inner.bottom
        val vLo = if (ax) inner.top else inner.left
        val vHi = if (ax) inner.bottom else inner.right
        /** A bay whose duct (up to 8" round) stays clear of the foundation walls. */
        fun bayOk(b: Float) = b - 4f * inch >= uLo && b + 4f * inch <= uHi
        // Floor openings (the stairs): no duct runs up a bay through one (Dan, Dec 2).
        val openings = state.elements.filterIsInstance<DrawingElement.Symbol>()
            .filter { it.symbolName == Structure.OPENING && of(it).levelId == Building.framingId(1) }.map { rectOf(it).inflate(inch) }
        fun crosses(b: Float, v1: Float, v2: Float, halfIn: Float): Boolean {
            val a = p(b - halfIn * inch, min(v1, v2)); val c = p(b + halfIn * inch, max(v1, v2))
            val r = Rect(min(a.x, c.x), min(a.y, c.y), max(a.x, c.x), max(a.y, c.y))
            return openings.any { it.overlaps(r) }
        }
        /** The middle of the joist bay nearest [u], not under a wall at [v] (a register by an end wall uses the bay on the room side). */
        fun bayAt(u: Float, v: Float?): Float {
            val k = kotlin.math.round((u - uOrigin - sp / 2f) / sp)
            val c = uOrigin + sp / 2f + k * sp
            val options = listOf(c, c - sp, c + sp, c - 2 * sp, c + 2 * sp).sortedBy { abs(it - u) }
            return options.firstOrNull { b -> bayOk(b) && (v == null || walls.none { it.contains(p(b, v)) }) } ?: options.firstOrNull { bayOk(it) } ?: c
        }
        /** Where a run crossing below the joists goes across: at the register, kept 6" inside the foundation. */
        fun jogAt(v: Float) = v.coerceIn(vLo + 6f * inch, vHi - 6f * inch)

        val symbols = state.elements.filterIsInstance<DrawingElement.Symbol>()
        val put = Put(state, Building.DUCTS)

        val returns = symbols.filter { it.id in level && it.symbolName.startsWith("Return Grille") }
        val cfmOf = { s: DrawingElement.Symbol -> s.properties[Mep.CFM]?.takeIf { it > 0f } ?: if (s.symbolName.startsWith("Return")) HvacCode.returnCfm(s.symbolName) else 100f }
        // The returns' main on the side of the beam with more return air; the supply main on the other.
        val retSide = if (returns.sumOf { (if (vOf(it.center) > f.beam) cfmOf(it) else -cfmOf(it)).toDouble() } >= 0.0) 1f else -1f
        val supSide = -retSide

        // The furnace: into the basement, beside the beam on the supply side (the main comes off its top), where the
        // button put it along the house, inside the foundation.
        var furnace = symbols.firstOrNull { it.symbolName == Mep.FURNACE }
        val furnaceMoves = furnace != null && isGen(furnace) && !moved(furnace) && state.building.foundation == FoundationType.BASEMENT
        if (furnace != null && furnaceMoves) {
            val at = p(uOf(furnace.center).coerceIn(uLo + 20f * inch, uHi - 20f * inch), f.beam + supSide * (BEAM_CLEAR_IN + 15f) * inch)
            furnace = furnace.copy(center = at, layerId = Building.DUCTS,
                properties = furnace.properties + (HvacCode.GX to at.x) + (HvacCode.GY to at.y))
        }
        val uF = furnace?.let { uOf(it.center) } ?: (uLo + 90f * inch)

        // Floor registers on walls across the joists: slid to the middle of their bay (Dan: line up with the joist runs).
        val regs = symbols.filter { it.id in level && it.symbolName in supplyNames }.map { r ->
            val acrossJoists = ((((r.rotation % 180f) + 180f) % 180f) < 45f || (((r.rotation % 180f) + 180f) % 180f) > 135f) == ax
            if (!isGen(r) || moved(r) || !r.symbolName.startsWith("Floor Register") || !acrossJoists) r
            else {
                val b = bayAt(uOf(r.center), vOf(r.center))
                if (abs(b - uOf(r.center)) > 8.5f * inch) r
                else { val at = p(b, vOf(r.center)); r.copy(center = at, properties = r.properties + (HvacCode.GX to at.x) + (HvacCode.GY to at.y)) }
            }
        }

        /**
         * The bay a run goes up: the register's own when it is free and clear of openings, else the nearest one that is
         * (Dan, Dec 2: around the stairs, "go up into the first available joist cavity and then you jump below joist to
         * get to register"). Returns (the bay it runs up, the register's own bay).
         */
        fun route(u: Float, v: Float, used: MutableSet<Pair<Int, Boolean>>, halfIn: Float): Pair<Float, Float> {
            val home = bayAt(u, v)
            val side = v > f.beam
            fun key(x: Float) = kotlin.math.floor((x - uOrigin) / sp).toInt() to side
            val tries = (0..8).flatMap { k -> if (k == 0) listOf(home) else listOf(home - k * sp, home + k * sp) }.filter { bayOk(it) }
            val b = tries.firstOrNull { key(it) !in used && !crosses(it, f.beam, jogAt(v), halfIn) }
                ?: tries.firstOrNull { !crosses(it, f.beam, jogAt(v), halfIn) } ?: home
            used += key(b)
            return b to home
        }

        // ---- Supply: a branch per register, in a free bay near it.
        class Branch(val reg: DrawingElement.Symbol, val u: Float, val home: Float, val cfm: Float)
        val used = mutableSetOf<Pair<Int, Boolean>>()
        val branches = regs.sortedBy { abs(vOf(it.center) - f.beam) }.map { r ->
            val (b, home) = route(uOf(r.center), vOf(r.center), used, 4f)
            Branch(r, b, home, cfmOf(r))
        }
        val supplyWidths = runMain(put, branches.map { it.u to it.cfm }, uF, f.beam, supSide, inch, ::p, trunkRot, SUPPLY_MAIN, uLo, uHi)
        // ---- Returns: a panned joist bay from the return main out to each grille.
        val retUsed = mutableSetOf<Pair<Int, Boolean>>()
        val retBays = returns.map { g ->
            val u = uOf(g.center) - (if (g.size.width / inch > f.spacingIn + 1f) sp / 2f else 0f)
            route(u, vOf(g.center), retUsed, 7.25f) to g
        }
        val returnWidths = runMain(put, retBays.map { it.first.first to cfmOf(it.second) }, uF, f.beam, retSide, inch, ::p, trunkRot, RETURN_MAIN, uLo, uHi)
        var jogs = 0
        for (br in branches) {
            val wIn = supplyWidths(br.u)
            val toward = if (vOf(br.reg.center) > f.beam) 1f else -1f
            // The main's edge the branch leaves from: the side toward the register.
            val near = f.beam + supSide * BEAM_CLEAR_IN * inch
            val far = near + supSide * wIn * inch
            // Over the beam (Dan, Dec 2): a branch to the far side comes off the top of the main and runs up in its
            // joist bay over the beam and the return main; its damper is past them, where it can be reached.
            val overBeam = toward != supSide
            val edge = if (overBeam) (near + far) / 2f else far
            val end = vOf(br.reg.center)
            val name = branchFor(br.cfm)
            val d = Mep.roundSize(name)!!
            val props = mapOf(Mep.CFM to br.cfm.roundToInt().toFloat())
            if (overBeam) put.put(Mep.TAKEOFF, p(br.u, edge), 8f, 8f, branchRot, mapOf(TOP_TAKEOFF to 1f))
            else put.put(Mep.TAKEOFF, p(br.u, edge + toward * TAKEOFF_IN * inch), 8f, 8f, branchRot)
            fun run(b: Float, a: Float, z: Float) { val len = abs(z - a); if (len / inch > 1f) put.put(name, p(b, (a + z) / 2f), len / inch, d, branchRot, props) }
            val jog = abs(br.u - br.home) > inch
            val upTo = if (jog) jogAt(end) else end
            // Past the beam and the return main: 8" past when there is room, else halfway to the register.
            val clear = f.beam + toward * (BEAM_CLEAR_IN + (if (returns.isEmpty()) 0f else returnWidths(br.u))) * inch
            val damperAt = if (!overBeam) edge + toward * DAMPER_IN * inch
                else if ((upTo - clear) * toward / inch > 14f) clear + toward * 8f * inch else (clear + upTo) / 2f
            val room = if (overBeam) (upTo - clear) * toward / inch > 4f else abs(upTo - edge) / inch > DAMPER_IN + 6f
            if (room) put.put(Mep.DAMPER, p(br.u, damperAt), 4f, d + 2f, branchRot)
            run(br.u, edge, upTo)
            if (jog) {
                // Down below the joists and across to the register's own bay, then up into it.
                jogs++
                put.put(name, p((br.u + br.home) / 2f, upTo), abs(br.home - br.u) / inch, d, trunkRot, props + (BELOW_JOISTS to 1f))
                run(br.home, upTo, end)
            }
            // The boot under the register (the register itself is on the floor above).
            put.put(Mep.BOOT, p(br.home, end), 12f, 8f, branchRot)
        }

        for ((bh, g) in retBays) {
            val (b, home) = bh
            val wIn = returnWidths(b)
            val toward = if (vOf(g.center) > f.beam) 1f else -1f
            val near = f.beam + retSide * BEAM_CLEAR_IN * inch
            val edge = if (toward == retSide) near + retSide * wIn * inch else near
            val end = vOf(g.center)
            val cfmProp = mapOf(Mep.CFM to cfmOf(g).roundToInt().toFloat())
            val jog = abs(b - home) > inch
            val upTo = if (jog) jogAt(end) else end
            if (abs(upTo - edge) / inch > 1f) put.put(Mep.PANNED_JOIST, p(b, (edge + upTo) / 2f), abs(upTo - edge) / inch, 14.5f, branchRot, cfmProp)
            if (jog) {
                jogs++
                put.put("Round Duct 10\"", p((b + home) / 2f, upTo), abs(home - b) / inch, 10f, trunkRot, cfmProp + (BELOW_JOISTS to 1f))
                if (abs(end - upTo) / inch > 1f) put.put(Mep.PANNED_JOIST, p(home, (upTo + end) / 2f), abs(end - upTo) / inch, 14.5f, branchRot, cfmProp)
            }
        }

        // The biggest piece of each main, for the note.
        fun biggest(side: Float) = put.added.filter { Mep.trunkSize(it.symbolName) != null && (vOf(it.center) - f.beam) * side > 0f }
            .maxByOrNull { Mep.ductRound(it.symbolName) ?: 0f }?.symbolName
        val sevens = branches.count { branchFor(it.cfm) != "Round Duct 6\"" }
        notes += "Ducts in the basement: supply main ${biggest(supSide)?.let(::sizeWord) ?: "none"} along the beam, ${branches.size} branches " +
            "(${branches.size - sevens} at 6\", $sevens at 7\"), each with a takeoff and damper; return main ${biggest(retSide)?.let(::sizeWord) ?: "none"}, " +
            "${retBays.size} panned joist bays." + (if (jogs > 0) " $jogs run(s) drop below the joists to get around the stairs." else "") + if (!f.fromBay) " No floor framing yet: joists taken the short way, a beam down the middle." else ""

        // The registers slid to their bays, the furnace moved down, the ducts added.
        val changed = (regs.filter { r -> symbols.first { it.id == r.id }.center != r.center } + listOfNotNull(furnace?.takeIf { furnaceMoves })).associateBy { it.id }
        val els = state.elements.map { changed[it.id] ?: it }
        return state.copy(elements = els + put.added)
    }

    /**
     * The inside of the foundation walls (the basement's clear space), from the walls on the Foundation layer; the
     * first floor's outline in by the foundation wall's thickness when they are not drawn.
     */
    fun insideFoundation(state: CanvasState, outer: Rect): Rect {
        val of = Layers.resolver(state)
        val fw = state.elements.filterIsInstance<DrawingElement.Symbol>()
            .filter { it.category == PlanSymbols.WALLS && of(it).id == Building.FOUNDATION }.map { FloorPlan.bounds(it) }
        val inch = state.inchesToPx(1f)
        if (fw.isEmpty()) return outer.deflate(Building.foundationWallIn(state.building) * inch)
        val c = outer.center
        val west = fw.filter { it.height > it.width && it.center.x < c.x }.maxOfOrNull { it.right } ?: outer.left
        val east = fw.filter { it.height > it.width && it.center.x > c.x }.minOfOrNull { it.left } ?: outer.right
        val north = fw.filter { it.width >= it.height && it.center.y < c.y }.maxOfOrNull { it.bottom } ?: outer.top
        val south = fw.filter { it.width >= it.height && it.center.y > c.y }.minOfOrNull { it.top } ?: outer.bottom
        return Rect(west, north, east, south)
    }

    /** A symbol's box on the plan, turned a quarter turn when it is. */
    fun rectOf(s: DrawingElement.Symbol): Rect {
        val q = ((((s.rotation % 180f) + 180f) % 180f) - 90f).let { kotlin.math.abs(it) < 45f }
        val w = if (q) s.size.height else s.size.width; val h = if (q) s.size.width else s.size.height
        return Rect(s.center.x - w / 2f, s.center.y - h / 2f, s.center.x + w / 2f, s.center.y + h / 2f)
    }

    private fun sizeWord(trunk: String) = Mep.trunkSize(trunk)?.let { (h, w) -> "${w.toInt()}x${h.toInt()}" } ?: trunk

    /**
     * A main along the beam on [side], out from the furnace at [uF] each way to its last takeoff, a trunk piece per size
     * (each sized to the air still to go past it), an end cap at each end. [taps]: (where along, CFM) of what comes off
     * it. Returns each tap's main width there, inches.
     */
    private fun runMain(put: Put, taps: List<Pair<Float, Float>>, uF: Float, beam: Float, side: Float, inch: Float,
                        p: (Float, Float) -> Offset, rot: Float, main: Float, uMin: Float, uMax: Float): (Float) -> Float {
        val widthAt = mutableMapOf<Float, Float>()
        for (dir in listOf(-1f, 1f)) {
            val run = taps.filter { (u, _) -> if (dir < 0) u < uF else u >= uF }.sortedBy { (u, _) -> abs(u - uF) }
            if (run.isEmpty()) continue
            var left = run.sumOf { it.second.toDouble() }.toFloat()
            var size = trunkFor(left)
            var start = uF
            fun piece(a: Float, b: Float, name: String, cfm: Float) {
                val (h, w) = Mep.trunkSize(name)!!
                // Kept inside the foundation walls.
                val a1 = a.coerceIn(uMin + 2f * inch, uMax - 2f * inch); val b1 = b.coerceIn(uMin + 2f * inch, uMax - 2f * inch)
                val len = abs(b1 - a1)
                if (len < inch) return
                val v = beam + side * (BEAM_CLEAR_IN + w / 2f) * inch
                put.put(name, p((a1 + b1) / 2f, v), len / inch, w, rot, mapOf(Mep.CFM to cfm.roundToInt().toFloat(), MAIN to main))
            }
            var startCfm = left
            for ((i, t) in run.withIndex()) {
                widthAt[t.first] = Mep.trunkSize(size)!!.second
                left -= t.second
                // Past this takeoff (or the next if it shares the spot), the main can step down.
                val next = if (left <= 0.5f) size else trunkFor(left)
                val last = i == run.lastIndex
                if (next != size || last) {
                    val endU = t.first + dir * 6f * inch
                    piece(start, endU, size, startCfm)
                    start = endU; size = next; startCfm = left
                }
            }
            val w = Mep.trunkSize(size)!!.second
            put.put(Mep.END_CAP, p((start + dir * 2f * inch).coerceIn(uMin + 4f * inch, uMax - 4f * inch), beam + side * (BEAM_CLEAR_IN + w / 2f) * inch), 4f, w, rot)
        }
        return { u -> widthAt[u] ?: widthAt.entries.minByOrNull { abs(it.key - u) }?.value ?: 12f }
    }
}
