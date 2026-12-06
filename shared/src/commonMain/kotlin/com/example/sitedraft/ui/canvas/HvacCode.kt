package com.example.sitedraft.ui.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The house's HVAC rules of thumb (Dan, Dec 2), changeable per house. */
@Serializable
data class HvacSettings(
    /** Square feet of house per ton of cooling (Dan: 500; less for high ceilings). */
    val sqftPerTon: Float = 500f,
    /** Supply air per square foot of floor (Dan: 1 CFM per sq ft). */
    val cfmPerSqft: Float = 1f,
    /** What one supply register delivers (Dan: about 100 CFM). */
    val cfmPerRegister: Float = 100f
)

/**
 * HVAC to code in one press (Dan, Dec 2), set up like Electrical to code. The code (IRC M1401.3, M1601.1) sizes the
 * system by ACCA Manual J, S and D and has no count of registers per square foot, so this lays the floor out by Dan's
 * rules of thumb, to be checked with a load calculation:
 *
 *  - Supply registers: the floor's square feet x 1 CFM, at 100 CFM a register (an 1800 sq ft floor gets 18). Every
 *    room gets one first, except a small reach-in closet (a walk-in closet, a bath and a powder room each get one);
 *    a garage and an unfinished basement get none. The rest go one at a time to the room carrying the most air per
 *    register, so the biggest rooms get the extras. An open area that runs on from a room (a dining area or mudroom
 *    with no wall, a hall) is its own space here and gets its own register.
 *  - A bath (Dan, Dec 2) gets no floor register, never one in the tub: a 3x12 in the vanity toe kick, else a wall register.
 *  - Registers go on the floor at outside walls under the windows (the most heat loss), the biggest windows first,
 *    then spread along the outside walls; a room with no outside wall gets one on its longest clear wall.
 *  - Returns (Dan): one in each bedroom and a bigger one in the main area, enough between them to carry the supply
 *    air, on inside walls up high: 84" (7') to the bottom of the grille. A grille carries about 2 CFM per square inch
 *    of face (about 300 ft/min through it, quiet).
 *  - Equipment: tons = square feet / 500 (changeable), rounded up to the half ton. The furnace at one end of the house,
 *    about 7 1/2' (Dan: 5' to 10') in from the end wall: in the basement when there is one (drawn dashed, below the
 *    floor), else in a utility room when there is one. The AC condenser outside that end wall.
 *
 * What the button places is tagged ([GEN], with where it was put); pressing it again clears those that were not moved
 * and keeps anything moved or placed by hand.
 */
object HvacCode {
    const val GEN = "hvGen"
    const val GX = "hvX"
    const val GY = "hvY"
    /** On a furnace or condenser: its size in tons. */
    const val TONS = "tons"
    /** On a furnace drawn on a floor above it (it is in the basement): 1. */
    const val BELOW = "below"

    /** Return grilles 84" up to the bottom (Dan, Dec 2: about 7' off the floor). */
    const val RETURN_H = 84f
    /** About what a return grille carries per square inch of face, CFM (about 300 ft/min). */
    const val RETURN_CFM_PER_SQIN = 2f
    /** The furnace this far in from the inside face of the end wall (Dan: 5' to 10'). */
    const val FURNACE_IN = 90f
    /** A space joined to a room (an L's arm, an open dining area, a hall) this big or more gets registers of its own. */
    const val ZONE_SQFT = 40f
    /** A closet narrower than this is a reach-in (no register); wider is a walk-in (one). */
    const val REACH_IN_IN = 48f

    /** The furnace the button put in the basement (on the ductwork layer) is laid out again with the rest. */
    private const val FURNACE_NAME = Mep.FURNACE

    private fun isGen(s: DrawingElement.Symbol) = (s.properties[GEN] ?: 0f) >= 0.5f
    private fun moved(s: DrawingElement.Symbol) =
        abs(s.center.x - (s.properties[GX] ?: s.center.x)) > 1f || abs(s.center.y - (s.properties[GY] ?: s.center.y)) > 1f

    /** The layer the button draws on: the active level's mechanical layer, else the active layer. */
    fun layerId(state: CanvasState): String =
        state.effectiveLayers.firstOrNull { it.trade == LayerTrade.MECHANICAL && it.levelId == state.activeLayer.levelId }?.id
            ?: state.effectiveLayers.firstOrNull { it.trade == LayerTrade.MECHANICAL }?.id ?: state.activeLayer.id

    fun refusal(state: CanvasState): String? =
        if (state.activeLayer.levelId == null) "Make a floor's plan or mechanical layer active first: HVAC is laid out one floor at a time." else null

    // ---------------------------------------------------------------- the spaces that get air

    /** One space that gets supply air: a room, or a part of one big enough to count on its own. */
    data class Zone(val room: ElectricalCode.Room, val rect: Rect, val sqft: Float, val main: Boolean) {
        val type get() = room.type
    }

    /** Rooms that get no supply register. */
    fun noSupply(room: ElectricalCode.Room, inch: Float): Boolean = when (room.type) {
        ElectricalCode.RoomType.GARAGE, ElectricalCode.RoomType.BASEMENT -> true
        ElectricalCode.RoomType.CLOSET, ElectricalCode.RoomType.PANTRY -> {
            val n = room.name.lowercase()
            val walkIn = n.contains("walk") || n.contains("wic") || n.contains("w.i.c")
            // Dan: a small reach-in closet gets none, a walk-in gets one.
            !walkIn && min(room.rect.width, room.rect.height) / inch < REACH_IN_IN
        }
        else -> false
    }

    /** The spaces on the active level that get air: each room's main box with its small parts, and its big parts on their own. */
    fun zones(state: CanvasState): List<Zone> {
        val inch = state.inchesToPx(1f)
        fun sqft(r: Rect) = r.width / inch * (r.height / inch) / 144f
        return ElectricalCode.rooms(state).filter { !noSupply(it, inch) }.flatMap { room ->
            val big = room.parts.filter { sqft(it) >= ZONE_SQFT }
            val small = room.parts.filter { sqft(it) < ZONE_SQFT }
            listOf(Zone(room, room.rect, sqft(room.rect) + small.sumOf { sqft(it).toDouble() }.toFloat(), true)) +
                big.map { Zone(room, it, sqft(it), false) }
        }
    }

    /**
     * How many registers each zone gets (Dan, Dec 2): the total is the floor area x [HvacSettings.cfmPerSqft] /
     * [HvacSettings.cfmPerRegister] (at least one per zone); every zone gets one, then each extra goes to the zone
     * carrying the most air per register.
     */
    fun registerCounts(sqft: List<Float>, settings: HvacSettings = HvacSettings()): List<Int> {
        if (sqft.isEmpty()) return emptyList()
        val total = max(sqft.size, (sqft.sum() * settings.cfmPerSqft / settings.cfmPerRegister).roundToInt())
        val give = MutableList(sqft.size) { 1 }
        repeat(total - sqft.size) {
            val i = sqft.indices.maxBy { sqft[it] / give[it] }
            give[i]++
        }
        return give
    }

    /** Tons for [sqft] at [sqftPerTon], up to the next half ton (1 1/2 at least). */
    fun tons(sqft: Float, sqftPerTon: Float): Float = max(1.5f, ceil(sqft / sqftPerTon.coerceAtLeast(100f) * 2f) / 2f)

    /** The return grille, smallest first, that carries [cfm]; the biggest when none does. */
    fun returnFor(cfm: Float): String =
        returnSizes.firstOrNull { returnCfm(it) >= cfm } ?: returnSizes.last()

    /** Dan's typical returns are 6" tall, one or two bays wide; the 12" tall two-bay one for the main area. */
    val returnSizes = listOf(Mep.RETURN_6X14, Mep.RETURN_6X30, Mep.RETURN_12X30)

    /** What a return grille carries, CFM: its face area x [RETURN_CFM_PER_SQIN]. */
    fun returnCfm(name: String): Float = Mep.grilleSize(name)?.let { (h, w) -> h * w * RETURN_CFM_PER_SQIN } ?: 0f

    // ---------------------------------------------------------------- placing

    private class Builder(val state: CanvasState, val layer: String) {
        val inch = state.inchesToPx(1f)
        val added = mutableListOf<DrawingElement.Symbol>()

        fun put(name: String, center: Offset, rotation: Float = 0f, extra: Map<String, Float> = emptyMap()): DrawingElement.Symbol {
            val (wIn, dIn) = Mep.footprints[name] ?: (12f to 4f)
            val props = buildMap {
                put("widthInches", wIn); put("depthInches", dIn)
                put(GEN, 1f); put(GX, center.x); put(GY, center.y)
                putAll(extra)
            }
            val s = DrawingElement.Symbol(symbolName = name, category = Mep.HVAC, center = center,
                size = Size(wIn * inch, dIn * inch), color = state.currentColor, rotation = rotation, properties = props, layerId = layer)
            added += s
            return s
        }

        /** A register or grille [off] inches off the wall face at [s] along [o], its back to the wall. */
        fun onWall(o: ElectricalCode.Outline, s: Float, name: String, off: Float, extra: Map<String, Float> = emptyMap()): DrawingElement.Symbol {
            val (p, inward, rot) = o.at(s)
            return put(name, p + inward * (off * inch), rot, extra)
        }
    }

    /** The building's wall boxes on the active level, and the box around them. */
    private fun walls(state: CanvasState) = Layers.onActiveLevel(state).filterIsInstance<DrawingElement.Symbol>()
        .filter { it.category == PlanSymbols.WALLS }.map { FloorPlan.bounds(it) }

    /** Whether the wall face at [s] along [o] is an outside wall: 18" past it is outdoors (no room, not in a wall). */
    private fun outsideAt(o: ElectricalCode.Outline, s: Float, walls: List<Rect>, outer: Rect, state: CanvasState): Boolean {
        val (p, inward, _) = o.at(s)
        val beyond = p - inward * (18f * o.inch)
        if (!outer.contains(beyond)) return true
        if (walls.any { it.contains(beyond) }) return false
        return FloorPlan.areaAt(beyond, state) == null
    }

    /** Runs of true in [mask] (one per inch along the outline), as (from, to) inches, not wrapping. */
    private fun runsOf(mask: BooleanArray): List<Pair<Float, Float>> {
        val out = mutableListOf<Pair<Float, Float>>()
        var i = 0
        while (i < mask.size) {
            if (!mask[i]) { i++; continue }
            var j = i
            while (j < mask.size && mask[j]) j++
            out += i.toFloat() to j.toFloat()
            i = j
        }
        return out
    }

    /**
     * Where [k] supply registers go along the zone's outline (inches along it): under its windows on outside walls,
     * biggest first; then spread along the clear outside wall; then the longest clear wall.
     */
    private fun supplySpots(ctx: ElectricalCode.RoomCtx, k: Int, walls: List<Rect>, outer: Rect, state: CanvasState): List<Float> {
        val o = ctx.o
        val n = ctx.n
        val inch = ctx.inch
        // Clear wall, in from the corners, split into outside and inside wall.
        val clear = BooleanArray(n) { i -> ctx.usable[i] && o.corners.none { c -> abs(i - c) < 8f } && i < n - 8 }
        val outsideMask = BooleanArray(n)
        val runs0 = runsOf(clear)
        for ((a, b) in runs0) {
            // Each side of the outline on its own: a run can turn a corner only at the corners, which are not clear.
            val mid = (a + b) / 2f
            if (outsideAt(o, mid, walls, outer, state)) for (i in a.toInt() until b.toInt()) outsideMask[i] = true
        }
        val picked = mutableListOf<Float>()
        fun free(s: Float) = picked.none { abs(it - s) < 30f }
        // Windows on outside walls, biggest first.
        val windows = Layers.onActiveLevel(state).filterIsInstance<DrawingElement.Symbol>()
            .filter { it.category == PlanSymbols.DOORS_WINDOWS && PlanSymbols.isWindow(it.symbolName) }
            .filter { w -> val a = Elevation.openingAnchor(w); o.offFace(a) <= 10f && ctx.r.inflate(10f * inch).contains(a) }
            .sortedByDescending { max(it.size.width, it.size.height) }
        for (w in windows) {
            if (picked.size >= k) break
            val s = o.along(Elevation.openingAnchor(w))
            val i = s.toInt().coerceIn(0, n - 1)
            if (outsideMask[i] && free(s)) picked += s
        }
        // Then spread along the clear outside wall (the longest runs first), else any clear wall.
        for (mask in listOf(outsideMask, clear)) {
            var guard = 0
            while (picked.size < k && guard++ < 50) {
                val runs = runsOf(mask).filter { (a, b) -> b - a >= 12f }
                if (runs.isEmpty()) break
                // The clear spot furthest from what is placed (a run's end counts at twice its distance, so registers
                // spread evenly rather than crowding the corners).
                var best: Float? = null
                var bestScore = 0f
                for ((a, b) in runs) {
                    var s = a + 4f
                    while (s <= b - 4f) {
                        val toPicked = picked.minOfOrNull { abs(it - s) } ?: Float.MAX_VALUE
                        val score = min(toPicked, 2f * min(s - a, b - s))
                        if (score > bestScore && free(s)) { bestScore = score; best = s }
                        s += 3f
                    }
                }
                val b = best ?: break
                picked += b
            }
        }
        // Nothing clear at all (a tiny closet): the middle of its longest side.
        if (picked.isEmpty() && k > 0) picked += if (o.w >= o.h) o.w / 2f else o.w + o.h / 2f
        return picked
    }

    /** The middle of the longest clear inside wall run of [ctx] (inches along its outline), or null. */
    private fun returnSpot(ctx: ElectricalCode.RoomCtx, widthIn: Float, walls: List<Rect>, outer: Rect, state: CanvasState, avoid: List<Float>,
                           supplies: List<Offset>): Float? {
        val o = ctx.o
        val clear = BooleanArray(ctx.n) { i -> ctx.wall[i] && ctx.usable[i] && o.corners.none { c -> abs(i - c) < 6f } && i < ctx.n - 6 }
        val runs = runsOf(clear).filter { (a, b) -> b - a >= widthIn + 4f && avoid.none { it in a..b } }
        val inside = runs.filter { (a, b) -> !outsideAt(o, (a + b) / 2f, walls, outer, state) }
        val run = (inside.ifEmpty { runs }).maxByOrNull { it.second - it.first } ?: return null
        // Along that wall, as far from the supply registers as it goes (air should cross the room, not short-cycle
        // from a register straight into the return), the middle when none is near.
        val half = widthIn / 2f + 2f
        val lo = run.first + half
        val hi = run.second - half
        if (hi <= lo || supplies.isEmpty()) return (run.first + run.second) / 2f
        var best = (run.first + run.second) / 2f
        fun clearance(s: Float) = supplies.minOf { (it - o.at(s).first).getDistance() } / o.inch
        var bestScore = clearance(best)
        if (bestScore >= 72f) return best
        var s = lo
        while (s <= hi) { val c = clearance(s); if (c > bestScore + 0.5f) { bestScore = c; best = s }; s += 3f }
        return best
    }

    /** Lays out the active level, replacing the button's last layout there. */
    fun apply(state: CanvasState): CanvasState {
        val inch = state.inchesToPx(1f)
        val level = Layers.onActiveLevel(state).map { it.id }.toSet()
        val gone = state.elements.filterIsInstance<DrawingElement.Symbol>()
            .filter { (it.id in level || (it.symbolName == FURNACE_NAME && it.layerId == Building.DUCTS && state.activeLayer.levelId == Building.FLOOR1)) && it.category == Mep.HVAC && isGen(it) && !moved(it) }.map { it.id }.toSet()
        val kept = state.copy(elements = state.elements.filter { it.id !in gone })
        val b = Builder(kept, layerId(kept))
        val settings = kept.hvac
        val notes = mutableListOf<String>()
        val wallBoxes = walls(kept)
        if (wallBoxes.isEmpty()) { lastNotes = emptyList(); return kept }
        val outer = Rect(wallBoxes.minOf { it.left }, wallBoxes.minOf { it.top }, wallBoxes.maxOf { it.right }, wallBoxes.maxOf { it.bottom })
        val zones = zones(kept)
        val totalSqft = zones.sumOf { it.sqft.toDouble() }.toFloat()

        // Supply registers. Registers placed by hand (or moved) in a zone count toward it.
        val counts = registerCounts(zones.map { it.sqft }, settings)
        val supplies = setOf(Mep.REG_4X10, Mep.REG_4X12, Mep.WALL_REG_6X12, Mep.TOE_KICK_3X12)
        val byHand = kept.elements.filterIsInstance<DrawingElement.Symbol>().filter { it.id in level && it.symbolName in supplies }
        var registers = 0
        val onLevel = Layers.onActiveLevel(kept).filterIsInstance<DrawingElement.Symbol>()
        for ((z, k0) in zones.zip(counts)) {
            val have = byHand.count { z.rect.inflate(6f * inch).contains(it.center) }
            var k = (k0 - have).coerceAtLeast(0)
            val cfm = z.sqft * settings.cfmPerSqft / k0
            val cfmProp = mapOf(Mep.CFM to cfm.roundToInt().toFloat())
            var name = if (cfm > 110f) Mep.REG_4X12 else Mep.REG_4X10
            val ctx = ElectricalCode.RoomCtx(z.room, kept, inch, z.rect)
            if (z.type == ElectricalCode.RoomType.BATH) {
                // Dan, Dec 2: no floor register in a bath (and never in the tub): a 3x12 in the vanity's toe kick, in
                // the middle of its front, 1 1/2" back (in the 3" toe-kick recess). No vanity: a wall register low on a clear wall.
                val vanities = onLevel.filter { it.category == PlanSymbols.CABINETS && PlanSymbols.isVanity(it.symbolName) && z.rect.inflate(2f * inch).contains(it.center) }
                    .sortedWith(compareBy({ PlanSymbols.isVanityDrawers(it.symbolName) }, { -it.size.width }))
                for (v in vanities) {
                    if (k <= 0) break
                    val front = rotateAbout(v.center + Offset(0f, v.size.height / 2f - 1.5f * inch), v.center, v.rotation)
                    b.put(Mep.TOE_KICK_3X12, front, v.rotation, cfmProp); k--; registers++
                }
                name = Mep.WALL_REG_6X12
            }
            val spots = (if (k > 0) supplySpots(ctx, k, wallBoxes, outer, kept) else emptyList())
                // In a bath only on clear wall: never in front of the tub or shower.
                .let { if (z.type == ElectricalCode.RoomType.BATH) it.filter { s -> ctx.usable[s.toInt().coerceIn(0, ctx.n - 1)] } else it }
            // A floor register 2" off the wall face (its middle 4" off).
            val off = if (name == Mep.WALL_REG_6X12) 1.5f else 2f + (Mep.footprints[name]?.second ?: 4f) / 2f
            for (s in spots) b.onWall(ctx.o, s, name, off, cfmProp)
            registers += spots.size + have
        }

        // Returns: one per bedroom sized to its air; the rest of the air through the main area.
        val totalCfm = totalSqft * settings.cfmPerSqft
        var carried = 0f
        var returns = 0
        fun placeReturn(z: Zone, cfm: Float, avoid: List<Float> = emptyList()): Float? {
            val name = returnFor(cfm)
            val wIn = Mep.footprints[name]?.first ?: 14f
            val ctx = ElectricalCode.RoomCtx(z.room, kept, inch, z.rect)
            val supplyAt = (b.added + byHand).filter { it.symbolName in supplies }.map { it.center }
            val s = returnSpot(ctx, wIn, wallBoxes, outer, kept, avoid, supplyAt) ?: return null
            val g = b.onWall(ctx.o, s, name, 1.5f, mapOf(Mep.MOUNT_H to RETURN_H, Mep.CFM to min(cfm, returnCfm(name)).roundToInt().toFloat()))
            // Lined up with the studs (Dan: "a hundred percent").
            val aligned = Mep.alignToFraming(g, kept)
            if (aligned !== g) { b.added[b.added.lastIndex] = aligned.copy(properties = aligned.properties + (GX to aligned.center.x) + (GY to aligned.center.y)) }
            carried += returnCfm(name).coerceAtMost(cfm); returns++
            return s
        }
        val returnsByHand = kept.elements.filterIsInstance<DrawingElement.Symbol>().filter { it.id in level && it.symbolName.startsWith("Return Grille") }
        for (z in zones.filter { it.main && it.type == ElectricalCode.RoomType.BEDROOM }) {
            val bedCfm = zones.filter { it.room === z.room }.sumOf { it.sqft.toDouble() }.toFloat() * settings.cfmPerSqft
            val mine = returnsByHand.filter { r -> z.room.shape.any { it.inflate(6f * inch).contains(r.center) } }
            if (mine.isNotEmpty()) { carried += mine.sumOf { returnCfm(it.symbolName).toDouble() }.toFloat(); continue }
            placeReturn(z, bedCfm)
        }
        // The main area: the biggest living space (not a kitchen, bath or closet), then the next, until the air is carried.
        val mainKinds = setOf(ElectricalCode.RoomType.LIVING, ElectricalCode.RoomType.FAMILY, ElectricalCode.RoomType.HALL,
            ElectricalCode.RoomType.FOYER, ElectricalCode.RoomType.DINING, ElectricalCode.RoomType.OTHER, ElectricalCode.RoomType.OFFICE)
        carried += returnsByHand.filter { r -> zones.none { z -> z.type == ElectricalCode.RoomType.BEDROOM && z.room.shape.any { it.inflate(6f * inch).contains(r.center) } } }
            .sumOf { returnCfm(it.symbolName).toDouble() }.toFloat()
        val hosts = zones.filter { it.type in mainKinds }.sortedByDescending { it.sqft }
        val usedIn = mutableMapOf<Zone, MutableList<Float>>()
        var guard = 0
        while (totalCfm - carried > 20f && hosts.isNotEmpty() && guard < hosts.size * 2) {
            val z = hosts[guard % hosts.size]; guard++
            val s = placeReturn(z, totalCfm - carried, usedIn[z] ?: emptyList()) ?: continue
            usedIn.getOrPut(z) { mutableListOf() } += s
        }

        // Equipment: one furnace and condenser for the house, placed once.
        val tons = tons(totalSqft, settings.sqftPerTon)
        val anyFurnace = kept.elements.any { it is DrawingElement.Symbol && it.symbolName == Mep.FURNACE }
        if (!anyFurnace && zones.isNotEmpty()) equipment(kept, b, outer, wallBoxes, tons, notes)
        else kept.elements.filterIsInstance<DrawingElement.Symbol>().firstOrNull { it.symbolName == Mep.FURNACE }?.let { notes += "Furnace already drawn: it stays where it is." }

        // The ducts under the first floor (Dan, Dec 2): mains along the beam, branches and panned joists in the bays.
        var out = kept.copy(elements = kept.elements + b.added)
        if (kept.activeLayer.levelId == Building.FLOOR1 && zones.isNotEmpty())
            out = HvacDucts.apply(out, level + b.added.map { it.id }, notes)

        val missing = totalCfm - carried
        lastNotes = listOf(
            "${totalSqft.roundToInt()} sq ft: ${totalCfm.roundToInt()} CFM, $registers supply registers in ${zones.size} spaces, " +
                "$returns return grilles placed, ${fmtTons(tons)} tons at ${settings.sqftPerTon.roundToInt()} sq ft a ton."
        ) + notes + (if (missing > 20f) listOf("Returns are ${missing.roundToInt()} CFM short: no clear inside wall for more. Add a grille by hand.") else emptyList()) +
            "Sized by rule of thumb (1 CFM per sq ft, 100 CFM a register): check with a Manual J load calculation."
        lastTons = tons
        return out
    }

    fun fmtTons(t: Float) = if (t % 1f == 0f) t.toInt().toString() else t.toString()

    /** The furnace at one end of the house, the AC condenser outside that end. */
    private fun equipment(state: CanvasState, b: Builder, outer: Rect, walls: List<Rect>, tons: Float, notes: MutableList<String>) {
        val inch = b.inch
        val basement = state.building.foundation == FoundationType.BASEMENT
        val wide = outer.width >= outer.height
        val rooms = ElectricalCode.rooms(state)
        // The end: the one with a utility or laundry room near it, else the west (or north) end.
        val service = rooms.firstOrNull { it.type == ElectricalCode.RoomType.UTILITY } ?: rooms.firstOrNull { it.type == ElectricalCode.RoomType.LAUNDRY }
        val farEnd = service?.let { if (wide) it.rect.center.x > outer.center.x else it.rect.center.y > outer.center.y } ?: false
        // The end wall's thickness: the wall box at that end.
        val endWall = walls.filter { if (wide) (if (farEnd) abs(it.right - outer.right) < inch else abs(it.left - outer.left) < inch) && it.height > it.width
            else (if (farEnd) abs(it.bottom - outer.bottom) < inch else abs(it.top - outer.top) < inch) && it.width > it.height }
        val thick = endWall.minOfOrNull { min(it.width, it.height) } ?: (6.5f * inch)
        val inDist = thick + FURNACE_IN * inch
        val furnaceAt: Offset
        val inUtility = !basement && service?.type == ElectricalCode.RoomType.UTILITY
        if (inUtility) furnaceAt = service!!.rect.center
        else {
            val along = if (wide) (if (farEnd) outer.right - inDist else outer.left + inDist) else (if (farEnd) outer.bottom - inDist else outer.top + inDist)
            // Across: the middle of the house, moved off any wall it lands in.
            var across = if (wide) outer.center.y else outer.center.x
            fun at(a: Float) = if (wide) Offset(along, a) else Offset(a, along)
            val half = 18f * inch
            var k = 0
            while (walls.any { it.inflate(half).contains(at(across)) } && k < 40) { k++; across += (if (k % 2 == 0) 1 else -1) * k * 6f * inch }
            furnaceAt = at(across)
        }
        b.put(Mep.FURNACE, furnaceAt, if (wide) 90f else 0f, buildMap { put(TONS, tons); if (basement) put(BELOW, 1f) })
        // The condenser 2' off the outside face of that end wall, lined up with the furnace.
        val off = (24f + 15f) * inch
        val acAt = if (wide) Offset(if (farEnd) outer.right + off else outer.left - off, furnaceAt.y)
            else Offset(furnaceAt.x, if (farEnd) outer.bottom + off else outer.top - off)
        b.put(Mep.CONDENSER, acAt, 0f, mapOf(TONS to tons))
        val endName = if (wide) (if (farEnd) "east" else "west") else (if (farEnd) "south" else "north")
        notes += when {
            basement -> "Furnace in the basement (drawn dashed) about 7 1/2' in from the $endName end wall; AC outside that wall."
            inUtility -> "Furnace in the ${service!!.name}; AC outside the $endName end wall."
            else -> "Furnace about 7 1/2' in from the $endName end wall: drag it into the mechanical closet. AC outside that wall."
        }
    }

    var lastNotes: List<String> = emptyList()
        private set
    var lastTons: Float = 0f
        private set

    /** One line for the app's answer. */
    fun summary(): String = "HVAC: " + lastNotes.joinToString(" ")
}
