package com.example.sitedraft.ui.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.example.sitedraft.platform.randomId
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * One room's electrical choices (the room electrical card, Dan Nov 27). Found by the point (x, y) inside the room,
 * like a finish-schedule room, so it follows the room when walls move a little. Blank or -1 = automatic.
 */
@Serializable
data class RoomElectrical(
    val id: String = randomId(),
    val x: Float = 0f,
    val y: Float = 0f,
    /** A [ElectricalCode.RoomType] name; blank = worked out from the room's name. */
    val type: String = "",
    /** A [ElectricalCode.LightKind] name; blank = by room type. */
    val light: String = "",
    /** How many cans; 0 = spaced to fit the room. */
    val cans: Int = 0,
    /** Which of the room's doors gets the switch (index into [ElectricalCode.doorsOf]); -1 = automatic. */
    val switchDoor: Int = -1,
    /** 3-way switches at two doors: -1 automatic, 0 off, 1 on. */
    val threeWay: Int = -1,
    /** Plugs beyond what code asks for, set into the widest gaps. */
    val extraPlugs: Int = 0,
    val floorPlug: Boolean = false,
    val tvPlug: Boolean = false,
    /** How the cans are laid out (Dan, Dec 1): a [ElectricalCode.LightPattern] name; blank = rows and columns. */
    val pattern: String = "",
    /** Rows (north-south) and columns (east-west) of cans; 0 = from the count or the spacing. */
    val rows: Int = 0,
    val cols: Int = 0,
    /** About how far apart the cans are, inches; 0 = 6'. */
    val spacingIn: Float = 0f,
    /** Most cans on one switch; 0 = 6 (Dan, Dec 1: in homes, more than that on one switch is too bright). */
    val perSwitch: Int = 0,
    /** Under-cabinet lights under the uppers on their own switch: -1 automatic (a kitchen with uppers), 0 off, 1 on. */
    val underCab: Int = -1
) {
    fun lightSpec(fixture: String = Mep.CAN_6) = LightSpec(pattern, cans, spacingIn, rows, cols, fixture, perSwitch)
}

/**
 * How lights are laid out over a room or an area (the Room card and the Light layout tool, Dan Dec 1). 0 or blank =
 * automatic: rows and columns about 6' apart, half that from the walls, at most 6 on a switch.
 */
@Serializable
data class LightSpec(
    /** A [ElectricalCode.LightPattern] name. */
    val pattern: String = "",
    /** How many lights in all; 0 = from the rows and columns or the spacing. */
    val count: Int = 0,
    /** About how far apart, inches; 0 = 6'. */
    val spacingIn: Float = 0f,
    val rows: Int = 0,
    val cols: Int = 0,
    /** The library symbol each light is. */
    val fixture: String = Mep.CAN_6,
    /** Most lights on one switch; 0 = 6. */
    val perSwitch: Int = 0
)

/**
 * Electrical to code in one press (Dan, Nov 27): plugs, switches and lights, smoke and CO alarms, bath fans, room by
 * room on the level's electrical layer, from the rules of the job's code edition. Every edition the app offers
 * (2015 MRC / IRC 2015 to IRC 2024) carries the same rules used here, except the garage: one receptacle in each
 * garage under the 2015 and 2018 IRC, one per vehicle bay from the 2021 IRC.
 *
 *  - Wall plugs (IRC E3901.2): in habitable rooms no point along the floor line of a wall space 2' or wider is more
 *    than 6' from a receptacle. Doors and fixed cabinets break the wall space; it runs around corners.
 *  - Counters (E3901.4): kitchens, pantries, breakfast and dining rooms: a receptacle at each counter space 12" or
 *    wider, none of it more than 24" from one. A sink, range or refrigerator splits the counter. An island gets one.
 *  - Baths (E3901.6): one within 36" of each basin, GFCI. Laundry (E3901.8): one; set within 6' of the washer.
 *    Hallways 10' or longer (E3901.10): one. Garages and an unfinished basement (E3901.9): GFCI. HVAC equipment
 *    (E3901.11): one within 25' (set beside it). Outside (E3901.7): one at the front and one at the back.
 *  - Lights (E3903): a wall-switched light in every habitable room, bath, hall, stairway and garage, and at each
 *    outside door. Rooms with two doors far apart get 3-way switches.
 *  - Smoke alarms (R314.3): in each bedroom, outside each sleeping area by the bedrooms, and on every story; not
 *    within 3' of a bath door. CO (R315.3): outside each sleeping area by the bedrooms, required where there is a
 *    fuel-fired appliance or an attached garage; a combination smoke/CO alarm is placed there.
 *  - Bath fan (R303.3): one in each bath, switched with the light.
 *
 * What the button places is tagged ([GEN], with where it was put); laying a room out again clears those that were
 * not moved and keeps anything moved or placed by hand, using plugs already there toward the spacing.
 */
object ElectricalCode {
    const val GEN = "ecGen"
    const val GX = "ecX"
    const val GY = "ecY"

    enum class RoomType(val label: String) {
        KITCHEN("Kitchen"), DINING("Dining"), LIVING("Living room"), FAMILY("Family / rec room"), BEDROOM("Bedroom"),
        OFFICE("Office / den"), BATH("Bathroom"), HALL("Hallway"), FOYER("Foyer / mudroom"), CLOSET("Closet"),
        PANTRY("Pantry"), LAUNDRY("Laundry"), GARAGE("Garage"), UTILITY("Utility / mechanical"),
        BASEMENT("Unfinished basement"), OTHER("Other room")
    }

    enum class LightKind(val label: String) {
        CANS("Recessed cans"), CENTER("Center fixture"), FAN("Ceiling fan with light"), PENDANTS("Cans + island pendants"),
        VANITY("Vanity light"), NONE("No light")
    }

    // ---------------------------------------------------------------- laying out cans (Dan, Dec 1)

    /** How the cans are set out. */
    enum class LightPattern(val label: String) {
        GRID("Rows and columns"), RING("Ring around the room"), RING_CENTER("Ring + center"), ROW("One row down the middle")
    }

    /** Lights about 6' apart unless asked otherwise (one press had put 14 cans in a 20' living room at 5'). */
    const val AUTO_SPACING_IN = 72f
    /** Automatic count: about one can per this many square feet (Dan, Dec 1: 9 in a 26' x 13 1/2' living room). */
    const val SQFT_PER_CAN = 40f
    /** Dan, Dec 1: in homes, no more than 6 cans on one switch (a pair of 3-ways is one switch). */
    const val MAX_PER_SWITCH = 6
    /** A ring's cans this far in from the walls at most (over the edge of the furniture, lighting the walls). */
    const val RING_INSET_IN = 30f
    /** Tags what the Light layout tool placed (not [GEN]: the button keeps it, as it keeps what was placed by hand). */
    const val LAYOUT = "ltLayout"

    fun patternOf(name: String) = runCatching { LightPattern.valueOf(name) }.getOrNull() ?: LightPattern.GRID

    /** One light's spot; [center] marks the middle lights of a ring + center (their own switch). */
    data class Spot(val at: Offset, val center: Boolean = false)

    /** Where [spec]'s lights go over [area] (px), [inch] px to the inch. */
    fun lightSpots(area: Rect, spec: LightSpec, inch: Float): List<Spot> {
        val wIn = area.width / inch
        val hIn = area.height / inch
        if (wIn < 1f || hIn < 1f) return emptyList()
        val sp = spec.spacingIn.takeIf { it >= 12f } ?: AUTO_SPACING_IN
        fun along(len: Float) = max(1, (len / sp).roundToInt())
        fun at(xIn: Float, yIn: Float) = Offset(area.left + xIn * inch, area.top + yIn * inch)
        return when (patternOf(spec.pattern)) {
            LightPattern.GRID -> {
                // Automatic (Dan, Dec 1: 9 cans, not 15, in Practice House's 26' x 13 1/2' living room): about one can per
                // [SQFT_PER_CAN] square feet, unless a spacing is given.
                val count = spec.count.takeIf { it > 0 }
                    ?: if (spec.rows <= 0 && spec.cols <= 0 && spec.spacingIn < 12f) max(1, (wIn * hIn / 144f / SQFT_PER_CAN).roundToInt()) else 0
                if (count > 0 && spec.rows <= 0 && spec.cols <= 0) {
                    val ratio = wIn / hIn
                    // Even rows and columns when the number allows it close to the room's shape (9 in 3 rows of 3)...
                    val pairs = (1..count).filter { count % it == 0 }.map { nx -> nx to count / nx }
                    val best = pairs.minBy { (nx, ny) -> abs(kotlin.math.ln(nx.toFloat() / ny) - kotlin.math.ln(ratio)) }
                    if (abs(kotlin.math.ln(best.first.toFloat() / best.second) - kotlin.math.ln(ratio)) <= 0.75f) {
                        val (nx, ny) = best
                        (0 until ny).flatMap { j -> (0 until nx).map { i -> Spot(at(wIn * (i + 0.5f) / nx, hIn * (j + 0.5f) / ny)) } }
                    } else {
                        // ...else rows across the short way, the last row holding what is left.
                        val ny = max(1, kotlin.math.sqrt(count / ratio).roundToInt()).coerceAtMost(count)
                        val per = ceil(count / ny.toFloat()).toInt()
                        val out = mutableListOf<Spot>()
                        for (j in 0 until ny) {
                            val k = min(per, count - j * per)
                            for (i in 0 until k) out += Spot(at(wIn * (i + 0.5f) / k, hIn * (j + 0.5f) / ny))
                        }
                        out
                    }
                } else {
                    val nx = spec.cols.takeIf { it > 0 } ?: along(wIn)
                    val ny = spec.rows.takeIf { it > 0 } ?: along(hIn)
                    (0 until ny).flatMap { j -> (0 until nx).map { i -> Spot(at(wIn * (i + 0.5f) / nx, hIn * (j + 0.5f) / ny)) } }
                }
            }
            LightPattern.ROW -> {
                val wide = wIn >= hIn
                val long = if (wide) wIn else hIn
                val n = spec.count.takeIf { it > 0 } ?: along(long)
                (0 until n).map { i -> val d = long * (i + 0.5f) / n; Spot(if (wide) at(d, hIn / 2f) else at(wIn / 2f, d)) }
            }
            LightPattern.RING, LightPattern.RING_CENTER -> {
                val inset = min(min(RING_INSET_IN, sp / 2f), min(wIn, hIn) / 4f)
                val rw = wIn - 2f * inset
                val rh = hIn - 2f * inset
                val perim = 2f * (rw + rh)
                val n = spec.count.takeIf { it > 0 } ?: max(4, (perim / sp).roundToInt())
                val ring = mutableListOf<Spot>()
                if (n < 4) {
                    for (k in 0 until n) ring += Spot(at(inset + rw * (k + 0.5f) / n, inset + rh / 2f))
                } else {
                    // A can in each corner, the rest shared out along the sides by their length, evenly between the corners.
                    val sides = listOf(rw, rh, rw, rh)
                    val extra = n - 4
                    val raw = sides.map { it / perim * extra }
                    val give = raw.map { it.toInt() }.toMutableList()
                    var left = extra - give.sum()
                    for (i in raw.indices.sortedByDescending { raw[it] - give[it] }) { if (left <= 0) break; give[i]++; left-- }
                    val corners = listOf(Offset(inset, inset), Offset(inset + rw, inset), Offset(inset + rw, inset + rh), Offset(inset, inset + rh))
                    for (sIdx in 0 until 4) {
                        val a = corners[sIdx]
                        val b = corners[(sIdx + 1) % 4]
                        ring += Spot(at(a.x, a.y))
                        for (k in 1..give[sIdx]) { val f = k / (give[sIdx] + 1f); ring += Spot(at(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)) }
                    }
                }
                if (patternOf(spec.pattern) == LightPattern.RING) ring else {
                    // Down the middle of the ring: one, or a row along the long way when the ring is long.
                    val wide = rw >= rh
                    // Kept a spacing short of the ring at each end, so the middle row doesn't run into the ring's sides.
                    val line = max(0f, abs(rw - rh) - sp)
                    val k = if (line < sp / 2f) 1 else (line / sp).roundToInt() + 1
                    ring + (0 until k).map { i ->
                        val d = if (k == 1) 0f else line * (i / (k - 1f) - 0.5f)
                        Spot(if (wide) at(wIn / 2f + d, hIn / 2f) else at(wIn / 2f, hIn / 2f + d), center = true)
                    }
                }
            }
        }
    }

    /**
     * The lights split onto switches, at most [perSwitch] on each (Dan, Dec 1): a ring + center's middle lights on their
     * own; then by zone, whole rows across the room's long way kept together (a ring by stretches of the ring).
     */
    fun <T> switchGroups(items: List<T>, spot: (T) -> Spot, pattern: LightPattern, area: Rect, perSwitch: Int): List<List<T>> {
        val per = perSwitch.takeIf { it > 0 } ?: MAX_PER_SWITCH
        val sets = if (pattern == LightPattern.RING_CENTER) listOf(items.filter { !spot(it).center }, items.filter { spot(it).center }) else listOf(items)
        val out = mutableListOf<List<T>>()
        for (set in sets.filter { it.isNotEmpty() }) {
            if (set.size <= per) { out += set; continue }
            val k = ceil(set.size / per.toFloat()).toInt()
            val target = ceil(set.size / k.toFloat()).toInt()
            val ring = pattern == LightPattern.RING || pattern == LightPattern.RING_CENTER
            // Lines across the long way (a ring keeps its order around the room, one light to a line).
            val wide = area.width >= area.height
            val lines: List<List<T>> = if (ring) set.map { listOf(it) } else set.groupBy { (if (wide) spot(it).at.x else spot(it).at.y).roundToInt() / 4 }
                .entries.sortedBy { it.key }.map { it.value }
            var cur = mutableListOf<T>()
            for (line in lines) {
                if (cur.isNotEmpty() && (cur.size + line.size > per || cur.size >= target)) { out += cur; cur = mutableListOf() }
                if (line.size > per) { line.chunked(per).forEach { out += it } } else cur.addAll(line)
            }
            if (cur.isNotEmpty()) out += cur
        }
        return out
    }

    /** "9 cans in 3 rows of 3, on 2 switches (6 + 3)": what was laid out, for the app's answer. */
    fun describe(groups: List<List<Any>>, pattern: LightPattern, noun: String = "cans"): String {
        val n = groups.sumOf { it.size }
        if (n == 0) return "no $noun"
        val how = when (pattern) { LightPattern.GRID -> "in rows and columns"; LightPattern.ROW -> "in one row"; LightPattern.RING -> "in a ring"; LightPattern.RING_CENTER -> "in a ring with the middle on its own switch" }
        return "$n $noun $how, on ${groups.size} switch${if (groups.size == 1) "" else "es"}" + if (groups.size > 1) " (${groups.joinToString(" + ") { it.size.toString() }})" else ""
    }

    /** The room type from its name ("Master Bedroom", "Hall Bath", "Kitchen"); an unnamed room is OTHER. */
    fun typeOf(name: String): RoomType {
        val n = name.lowercase()
        fun has(vararg w: String) = w.any { n.contains(it) }
        return when {
            has("bath", "powder", "lav", "toilet") || Regex("""\bwc\b""").containsMatchIn(n) -> RoomType.BATH
            has("closet", "w.i.c", "wic") -> RoomType.CLOSET
            has("pantry") -> RoomType.PANTRY
            has("kitchen") -> RoomType.KITCHEN
            has("dining", "breakfast", "nook") -> RoomType.DINING
            has("bed", "nursery", "bunk", "guest", "master suite") -> RoomType.BEDROOM
            has("laundry") -> RoomType.LAUNDRY
            has("garage") -> RoomType.GARAGE
            has("living", "great room", "parlor", "sitting") -> RoomType.LIVING
            has("family", "rec", "bonus", "media", "game", "sunroom", "sun room", "play") -> RoomType.FAMILY
            has("office", "study", "library", "den") -> RoomType.OFFICE
            has("hall", "corridor", "gallery") -> RoomType.HALL
            has("foyer", "entry", "vestibule", "mud") -> RoomType.FOYER
            has("unfinished", "basement") -> RoomType.BASEMENT
            has("mech", "furnace", "utility", "storage") -> RoomType.UTILITY
            else -> RoomType.OTHER
        }
    }

    fun defaultLight(t: RoomType): LightKind = when (t) {
        RoomType.KITCHEN, RoomType.LIVING, RoomType.FAMILY -> LightKind.CANS
        RoomType.BATH -> LightKind.VANITY
        else -> LightKind.CENTER
    }

    /** Rooms the 6'/12' wall rule covers (E3901.2: habitable rooms and similar areas). */
    private fun wallRule(t: RoomType) = t in setOf(RoomType.KITCHEN, RoomType.DINING, RoomType.LIVING, RoomType.FAMILY,
        RoomType.BEDROOM, RoomType.OFFICE, RoomType.OTHER)
    private fun counterRule(t: RoomType) = t in setOf(RoomType.KITCHEN, RoomType.DINING, RoomType.PANTRY)
    /**
     * The room the tap at [p] is in, with its name and its choices. [rect] is its main box (its walls, doors and plugs
     * are walked around it); [parts] are the rest of its floor when it isn't a plain rectangle, an L-shaped room's leg
     * or a jog (Dec 2), each with no wall between it and the room.
     */
    data class Room(val rect: Rect, val name: String, val type: RoomType, val opts: RoomElectrical?, val parts: List<Rect> = emptyList()) {
        /** The whole floor of the room, the main box first. */
        val shape: List<Rect> get() = listOf(rect) + parts
        fun contains(p: Offset) = shape.any { it.contains(p) }
        /** The box around the whole room. */
        val bounds: Rect get() = shape.reduce { a, b -> Rect(min(a.left, b.left), min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom)) }
    }

    /**
     * The room [p] is in: one of [rooms] when it is inside one, else the walls around it. Using the rooms found once,
     * rather than the walls around a point, keeps a big room from reaching around a small one inside it and taking its
     * label (Practice House, Nov 27: the living room took the laundry's label and got no plugs).
     */
    fun roomAt(p: Offset, state: CanvasState): Room? {
        rooms(state).firstOrNull { it.contains(p) }?.let { return it }
        val (rect, name) = CabinetList.roomAt(p, state) ?: return null
        return roomFor(rect, name, state)
    }

    private fun roomFor(rect: Rect, name: String, state: CanvasState, parts: List<Rect> = emptyList()): Room {
        val shape = listOf(rect) + parts
        val opts = state.roomElectrical.firstOrNull { o -> shape.any { it.contains(Offset(o.x, o.y)) } }
        val type = opts?.type?.takeIf { it.isNotBlank() }?.let { runCatching { RoomType.valueOf(it) }.getOrNull() } ?: typeOf(name, rect, state, parts)
        return Room(rect, name, type, opts, parts)
    }

    /** The name on a label inside the room (not a size), else its finish-schedule name, else its main box's size. */
    private fun nameIn(shape: List<Rect>, state: CanvasState): String {
        val rect = shape.first()
        for (t in Layers.onActiveLevel(state).filterIsInstance<DrawingElement.Text>()) {
            if (shape.none { it.contains(t.topLeft + Offset(1f, 1f)) } || t.text.isBlank()) continue
            val first = t.text.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: continue
            if (first.any { it.isLetter() } && !Regex("""^[\d\s.'"x×m-]+$""").matches(first)) return first
        }
        state.roomFinishes.firstOrNull { f -> f.name.isNotBlank() && shape.any { it.contains(FinishSchedule.point(f)) } }?.let { return it.name }
        return "Room " + FloorPlan.formatDims(rect.width / state.scale.ratio, rect.height / state.scale.ratio, state.unitSystem)
    }

    /**
     * The type from the name, and an unnamed room 3' or less across (or under 25 sq ft) is a closet: a reach-in closet
     * walled off inside a bedroom usually has no label.
     */
    fun typeOf(name: String, rect: Rect, state: CanvasState, parts: List<Rect> = emptyList()): RoomType {
        val t = typeOf(name)
        if (t != RoomType.OTHER) return t
        val shape = listOf(rect) + parts
        // An unnamed room with a toilet, tub or shower in it is a bath (Practice House's master bath has no label).
        val wet = Layers.onActiveLevel(state).any { e -> e is DrawingElement.Symbol && shape.any { it.contains(e.center) } &&
            (e.category == PlanSymbols.SHOWERS || e.symbolName == "Toilet" || e.symbolName.contains("Tub")) }
        if (wet) return RoomType.BATH
        if (!name.startsWith("Room ")) return t
        val inch = state.inchesToPx(1f)
        val w = rect.width / inch; val h = rect.height / inch
        val sqft = shape.sumOf { (it.width / inch * it.height / inch).toDouble() }.toFloat() / 144f
        // An L-shaped room is a closet only by its floor area (its main box can be a narrow arm of it).
        return if ((parts.isEmpty() && min(w, h) <= 36f) || sqft < 25f) RoomType.CLOSET else t
    }

    fun optsFor(rect: Rect, state: CanvasState): RoomElectrical? =
        state.roomElectrical.firstOrNull { rect.contains(Offset(it.x, it.y)) }

    /** The room's light: the card's choice, else by type; a kitchen with an island gets pendants over it (Dan, Nov 27). */
    fun lightOf(room: Room, state: CanvasState): LightKind =
        room.opts?.light?.takeIf { it.isNotBlank() }?.let { runCatching { LightKind.valueOf(it) }.getOrNull() }
            ?: if (room.type == RoomType.KITCHEN && hasIsland(room.rect, state)) LightKind.PENDANTS else defaultLight(room.type)

    fun hasIsland(rect: Rect, state: CanvasState) =
        Layers.onActiveLevel(state).any { it is DrawingElement.Symbol && PlanSymbols.isIsland(it) && rect.contains(it.center) }

    /** Every room on the active level (the rooms auto-dimensioning finds). */
    fun rooms(state: CanvasState): List<Room> {
        cache?.let { (els, opts, layer, list) -> if (els === state.elements && opts === state.roomElectrical && layer == state.activeLayerId) return list }
        val level = Layers.onActiveLevel(state)
        // Room dividers (Nov 28) split an open space into rooms: a line with no thickness, so the rooms on each side
        // meet at it (a strip would poke into them and AutoDimension would take them for L-shapes).
        val dividers = level.filterIsInstance<DrawingElement.Line>().filter { it.divider && (it.start.x == it.end.x || it.start.y == it.end.y) }.map {
            Rect(minOf(it.start.x, it.end.x), minOf(it.start.y, it.end.y), maxOf(it.start.x, it.end.x), maxOf(it.start.y, it.end.y))
        }
        val walls = level.filterIsInstance<DrawingElement.Symbol>().filter { it.category == PlanSymbols.WALLS }.map { FloorPlan.bounds(it) } + dividers
        val list = if (walls.isEmpty()) emptyList() else {
            val outer = Rect(walls.minOf { it.left }, walls.minOf { it.top }, walls.maxOf { it.right }, walls.maxOf { it.bottom })
            val boxes = AutoDimension.rooms(walls, outer, state)
            val openings = level.filterIsInstance<DrawingElement.Symbol>().filter { it.category == PlanSymbols.DOORS_WINDOWS }.map { FloorPlan.bounds(it) }
            roomShapes(boxes, walls.filter { it.width > 0.01f && it.height > 0.01f }, dividers, openings, state.inchesToPx(1f))
                .map { (main, parts) -> roomFor(main, nameIn(listOf(main) + parts, state), state, parts) }
        }
        cache = Cache(state.elements, state.roomElectrical, state.activeLayerId, list)
        return list
    }
    private data class Cache(val els: List<DrawingElement>, val opts: List<RoomElectrical>, val layer: String?, val list: List<Room>)
    private var cache: Cache? = null

    /**
     * The rooms' whole floors (Dec 2: L-shaped rooms and open plans). [boxes] are the rooms found as rectangles (one
     * per room; an L-shaped room's box is one arm of it, the other arm found by nobody). The floor is cut into cells
     * along every wall face; the open cells no box covers are joined, through sides with no wall or room divider
     * between, into pieces, and each piece goes to the room it opens into most (an L's other arm, a jog). A piece
     * that reaches the edge of the plan is outside; one that opens into no room and is 25 sq ft or more is a room of
     * its own. A doorway is no way through (a door or window in a gap as thin as a wall closes it). Answers each
     * room's main box and its other parts, as rectangles 12" or more across.
     */
    internal fun roomShapes(boxes: List<Rect>, walls: List<Rect>, dividers: List<Rect>, openings: List<Rect>, inch: Float): List<Pair<Rect, List<Rect>>> {
        val plain = boxes.map { it to emptyList<Rect>() }
        val edges = walls + dividers + boxes
        if (edges.isEmpty()) return plain
        val xs = AutoDimension.merged(edges.flatMap { listOf(it.left, it.right) }, 0.5f)
        val ys = AutoDimension.merged(edges.flatMap { listOf(it.top, it.bottom) }, 0.5f)
        val nx = xs.size - 1
        val ny = ys.size - 1
        if (nx < 1 || ny < 1 || nx * ny > 250_000) return plain
        fun mid(i: Int, j: Int) = Offset((xs[i] + xs[i + 1]) / 2f, (ys[j] + ys[j + 1]) / 2f)
        val open = Array(nx) { i -> BooleanArray(ny) { j ->
            val c = mid(i, j)
            val thin = min(xs[i + 1] - xs[i], ys[j + 1] - ys[j]) < 12f * inch
            walls.none { it.contains(c) } && !(thin && openings.any { it.contains(c) })
        } }
        val owner = Array(nx) { i -> IntArray(ny) { j -> val c = mid(i, j); boxes.indexOfFirst { it.contains(c) } } }
        // A room divider along the side two cells share.
        fun divided(i: Int, j: Int, i2: Int, j2: Int): Boolean = if (i2 != i) {
            val x = xs[max(i, i2)]; val y = (ys[j] + ys[j + 1]) / 2f
            dividers.any { abs(it.left - x) < 0.5f && abs(it.right - x) < 0.5f && y >= it.top && y <= it.bottom }
        } else {
            val y = ys[max(j, j2)]; val x = (xs[i] + xs[i + 1]) / 2f
            dividers.any { abs(it.top - y) < 0.5f && abs(it.bottom - y) < 0.5f && x >= it.left && x <= it.right }
        }
        val steps = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
        val seen = Array(nx) { BooleanArray(ny) }
        val extra = boxes.map { mutableListOf<Rect>() }
        val alone = mutableListOf<List<Rect>>()
        for (i0 in 0 until nx) for (j0 in 0 until ny) {
            if (seen[i0][j0] || !open[i0][j0] || owner[i0][j0] >= 0) continue
            val piece = mutableListOf<Pair<Int, Int>>()
            val queue = ArrayDeque(listOf(i0 to j0)); seen[i0][j0] = true
            var outside = false
            val score = FloatArray(boxes.size)
            while (queue.isNotEmpty()) {
                val (i, j) = queue.removeFirst()
                piece += i to j
                if (i == 0 || j == 0 || i == nx - 1 || j == ny - 1) outside = true
                for ((di, dj) in steps) {
                    val a = i + di; val b = j + dj
                    if (a !in 0 until nx || b !in 0 until ny || !open[a][b] || divided(i, j, a, b)) continue
                    val k = owner[a][b]
                    if (k >= 0) { score[k] += if (di != 0) ys[j + 1] - ys[j] else xs[i + 1] - xs[i]; continue }
                    if (!seen[a][b]) { seen[a][b] = true; queue.addLast(a to b) }
                }
            }
            if (outside) continue
            val rects = cellRects(piece, xs, ys).filter { min(it.width, it.height) >= 12f * inch }
            if (rects.isEmpty()) continue
            val best = score.indices.filter { score[it] > 0f }.maxByOrNull { score[it] }
            if (best != null) extra[best] += rects
            else if (rects.sumOf { (it.width * it.height).toDouble() } / (inch * inch * 144.0) >= 25.0) alone += rects.sortedByDescending { it.width * it.height }
        }
        return boxes.mapIndexed { k, b -> b to extra[k].toList() } + alone.map { it.first() to it.drop(1) }
    }

    /** Grid cells joined into rectangles: runs along each row, a run carried down while the next row has the same one. */
    private fun cellRects(cells: List<Pair<Int, Int>>, xs: List<Float>, ys: List<Float>): List<Rect> {
        val rows = cells.groupBy({ it.second }, { it.first })
        val out = mutableListOf<Rect>()
        var active = mapOf<Pair<Int, Int>, Int>() // run (first, last cell) to the row it started on
        for (j in (rows.keys.minOrNull() ?: return out)..rows.keys.max() + 1) {
            val runs = mutableListOf<Pair<Int, Int>>()
            for (i in (rows[j] ?: emptyList()).sorted()) if (runs.isNotEmpty() && runs.last().second == i - 1) runs[runs.size - 1] = runs.last().first to i else runs += i to i
            val next = mutableMapOf<Pair<Int, Int>, Int>()
            for (r in runs) next[r] = active[r] ?: j
            for ((r, start) in active) if (r !in next || next[r] != start) out += Rect(xs[r.first], ys[start], xs[r.second + 1], ys[j])
            active = next
        }
        return out
    }

    /**
     * Where [spec]'s lights go over a room's whole floor (Dec 2: an L-shaped room gets its lights in the L, not in the box
     * around it). One rectangle: [lightSpots]. More: the count (asked for, or about one per [SQFT_PER_CAN] sq ft) shared
     * out over the parts by floor area, each part laid out on its own; rows and columns, and a ring, go on the main part,
     * the other parts in rows and columns by their area. Parts under 16 sq ft get none.
     */
    fun lightSpotsIn(shape: List<Rect>, spec: LightSpec, inch: Float): List<Spot> {
        if (shape.size <= 1) return shape.firstOrNull()?.let { lightSpots(it, spec, inch) } ?: emptyList()
        val sqft = shape.map { it.width / inch * it.height / inch / 144f }
        val weights = sqft.map { if (it >= 16f) it else 0f }
        val pattern = patternOf(spec.pattern)
        val auto = spec.count <= 0 && spec.rows <= 0 && spec.cols <= 0 && spec.spacingIn < 12f
        val total = when {
            spec.count > 0 -> spec.count
            auto && pattern == LightPattern.GRID -> max(1, (weights.sum() / SQFT_PER_CAN).roundToInt())
            else -> 0
        }
        val counts = if (total > 0) shareOut(total, weights) else null
        return shape.indices.flatMap { k ->
            if (weights[k] <= 0f || (counts != null && counts[k] == 0)) return@flatMap emptyList()
            val own = when {
                k == 0 && counts == null -> spec
                k == 0 && pattern != LightPattern.GRID -> spec.copy(count = counts!![k])
                k == 0 -> spec.copy(count = counts!![k], rows = 0, cols = 0)
                else -> spec.copy(pattern = LightPattern.GRID.name, rows = 0, cols = 0, count = counts?.get(k) ?: 0)
            }
            lightSpots(shape[k], own, inch)
        }
    }

    /** [n] shared out by [weights] (largest remainders), every part with weight getting at least one while there are enough. */
    internal fun shareOut(n: Int, weights: List<Float>): List<Int> {
        val sum = weights.sum()
        if (sum <= 0f) return weights.map { 0 }
        val raw = weights.map { it / sum * n }
        val give = raw.map { it.toInt() }.toMutableList()
        var left = n - give.sum()
        for (i in raw.indices.sortedByDescending { raw[it] - give[it] }) { if (left <= 0) break; give[i]++; left-- }
        val have = weights.indices.filter { weights[it] > 0f }
        if (n >= have.size) for (i in have) if (give[i] == 0) {
            val from = give.indices.filter { give[it] > 1 }.maxByOrNull { give[it] - raw[it] } ?: break
            give[from]--; give[i]++
        }
        return give
    }

    /** The layer the button draws on: the active level's electrical layer, else the active layer. */
    fun layerId(state: CanvasState): String =
        state.effectiveLayers.firstOrNull { it.trade == LayerTrade.ELECTRICAL && it.levelId == state.activeLayer.levelId }?.id
            ?: state.effectiveLayers.firstOrNull { it.trade == LayerTrade.ELECTRICAL }?.id ?: state.activeLayer.id

    /** Why the button can't run with this layer active (a building-wide layer like Exterior or Site has no floor), or null. */
    fun refusal(state: CanvasState): String? =
        if (state.activeLayer.levelId == null) "Make a floor's plan or electrical layer active first: electrical is laid out one floor at a time." else null

    private fun isGen(s: DrawingElement.Symbol) = (s.properties[GEN] ?: 0f) >= 0.5f
    private fun moved(s: DrawingElement.Symbol) =
        abs(s.center.x - (s.properties[GX] ?: s.center.x)) > 1f || abs(s.center.y - (s.properties[GY] ?: s.center.y)) > 1f

    // ---------------------------------------------------------------- the room's outline, walked as one line

    /**
     * The room's sides walked clockwise from its top-left corner, as one line [len] inches long: north (west to east),
     * east (north to south), south (east to west), west (south to north). [at] gives the point on the wall face, the
     * way into the room and the turn a wall device takes (its back to the wall).
     */
    internal class Outline(val r: Rect, val inch: Float) {
        val w = r.width / inch
        val h = r.height / inch
        val len = 2f * (w + h)
        val corners = listOf(0f, w, w + h, 2f * w + h)

        fun side(s: Float): Int { val t = ((s % len) + len) % len; return when { t < w -> 0; t < w + h -> 1; t < 2f * w + h -> 2; else -> 3 } }

        /** The face point, inward direction and rotation at [s] inches along. */
        fun at(s: Float): Triple<Offset, Offset, Float> {
            val t = ((s % len) + len) % len
            return when (side(t)) {
                0 -> Triple(Offset(r.left + t * inch, r.top), Offset(0f, 1f), 0f)
                1 -> Triple(Offset(r.right, r.top + (t - w) * inch), Offset(-1f, 0f), 90f)
                2 -> Triple(Offset(r.right - (t - w - h) * inch, r.bottom), Offset(0f, -1f), 180f)
                else -> Triple(Offset(r.left, r.bottom - (t - 2f * w - h) * inch), Offset(1f, 0f), 270f)
            }
        }

        /** How far along the outline a point near a face is (the nearest face). */
        fun along(p: Offset): Float {
            val dN = abs(p.y - r.top); val dE = abs(p.x - r.right); val dS = abs(p.y - r.bottom); val dW = abs(p.x - r.left)
            val m = minOf(dN, dE, dS, dW)
            return when (m) {
                dN -> ((p.x - r.left) / inch).coerceIn(0f, w)
                dE -> w + ((p.y - r.top) / inch).coerceIn(0f, h)
                dS -> w + h + ((r.right - p.x) / inch).coerceIn(0f, w)
                // Short of the very end, which is the start again (the north-west corner, on the north side).
                else -> 2f * w + h + ((r.bottom - p.y) / inch).coerceIn(0f, h - 0.01f)
            }
        }

        /** Distance from [p] to the nearest face, inches. */
        fun offFace(p: Offset) = minOf(abs(p.y - r.top), abs(p.x - r.right), abs(p.y - r.bottom), abs(p.x - r.left)) / inch

        /** The outline span [from, to] (inches) a box against face [side] covers, or null when it isn't against it. */
        private fun spanFor(side: Int, b: Rect): Pair<Float, Float> = when (side) {
            0 -> ((max(b.left, r.left) - r.left) / inch) to ((min(b.right, r.right) - r.left) / inch)
            1 -> (w + (max(b.top, r.top) - r.top) / inch) to (w + (min(b.bottom, r.bottom) - r.top) / inch)
            2 -> (w + h + (r.right - min(b.right, r.right)) / inch) to (w + h + (r.right - max(b.left, r.left)) / inch)
            else -> (2f * w + h + (r.bottom - min(b.bottom, r.bottom)) / inch) to (2f * w + h + (r.bottom - max(b.top, r.top)) / inch)
        }
        private fun alongX(b: Rect) = b.right > r.left + inch && b.left < r.right - inch
        private fun alongY(b: Rect) = b.bottom > r.top + inch && b.top < r.bottom - inch

        /**
         * The outline span (inches) an item inside the room covers on the face its back is against: [side] (0 N, 1 E,
         * 2 S, 3 W, from its turn) when given, else the first face it is within [reachIn] of. Null when it isn't against one.
         */
        fun spanOn(b: Rect, reachIn: Float, side: Int? = null): Pair<Float, Float>? {
            val tol = reachIn * inch
            val lo = -3f * inch
            val sides = listOfNotNull(
                0.takeIf { alongX(b) && b.top - r.top in lo..tol },
                1.takeIf { alongY(b) && r.right - b.right in lo..tol },
                2.takeIf { alongX(b) && r.bottom - b.bottom in lo..tol },
                3.takeIf { alongY(b) && b.left - r.left in lo..tol })
            val pick = if (side != null) sides.firstOrNull { it == side } else sides.firstOrNull()
            return pick?.let { spanFor(it, b) }
        }

        /** The spans of the room's outline a wall lines: the wall's face on one of the room's sides. */
        fun wallSpans(b: Rect): List<Pair<Float, Float>> = listOfNotNull(
            spanFor(0, b).takeIf { alongX(b) && abs(b.bottom - r.top) <= inch },
            spanFor(1, b).takeIf { alongY(b) && abs(b.left - r.right) <= inch },
            spanFor(2, b).takeIf { alongX(b) && abs(b.top - r.bottom) <= inch },
            spanFor(3, b).takeIf { alongY(b) && abs(b.right - r.left) <= inch })
    }

    /** A door on the room's outline. [latch]: outline inches of the latch jamb; [toward]: +1 the latch is further along. */
    data class Door(val symbol: DrawingElement.Symbol, val from: Float, val to: Float, val latch: Float, val toward: Int,
                    val exterior: Boolean, val otherSide: RoomType?)

    /** The room's doors, in order along its outline. */
    fun doorsOf(rect: Rect, state: CanvasState): List<Door> {
        val inch = state.inchesToPx(1f)
        val o = Outline(rect, inch)
        val walls = Layers.onActiveLevel(state).filterIsInstance<DrawingElement.Symbol>().filter { it.category == PlanSymbols.WALLS }.map { FloorPlan.bounds(it) }
        if (walls.isEmpty()) return emptyList()
        return Layers.onActiveLevel(state).filterIsInstance<DrawingElement.Symbol>()
            .filter { it.category == PlanSymbols.DOORS_WINDOWS &&
                (PlanSymbols.isDoor(it.symbolName) || PlanSymbols.isPocketDoor(it.symbolName) || PlanSymbols.isSlidingDoor(it.symbolName)) }
            .mapNotNull { d ->
                val anchor = Elevation.openingAnchor(d)
                // In a wall that lines this room: the threshold within the wall's thickness of one of the room's faces.
                if (o.offFace(anchor) > 10f) return@mapNotNull null
                // The threshold is in the wall, a few inches past the room's face.
                val inRange = rect.inflate(10f * inch).contains(anchor)
                if (!inRange) return@mapNotNull null
                val c = o.along(anchor)
                val slides = PlanSymbols.isPocketDoor(d.symbolName) || PlanSymbols.isSlidingDoor(d.symbolName)
                // Both ends of the door along the wall: the latch end and the hinge (or pocket) end.
                val (latchPt, hingePt) = if (slides) {
                    // A pocket or sliding door is drawn its width along the wall and the wall's depth across, standing
                    // up in a north-south wall. Its open side is away from the pocket (Dan, Nov 27: the switch goes there).
                    val along = max(d.size.width, d.size.height)
                    val axis = if (d.size.width >= d.size.height) Offset(1f, 0f) else Offset(0f, 1f)
                    val end = axis * (if (PlanSymbols.pocketRight(d)) -along / 2f else along / 2f)
                    rotateAbout(d.center + end, d.center, d.rotation) to rotateAbout(d.center - end, d.center, d.rotation)
                } else {
                    val ex = if (PlanSymbols.hingeRight(d)) -d.size.width / 2f else d.size.width / 2f
                    rotateAbout(d.center + Offset(ex, d.size.height / 2f), d.center, d.rotation) to
                        rotateAbout(d.center + Offset(-ex, d.size.height / 2f), d.center, d.rotation)
                }
                // Measured from the door's real ends, not its middle +/- half its width: a door into a bedroom's entry
                // nook sits partly past the corner of the room's box, and its middle gets pulled back to that corner,
                // which put the switch 9" or more up the wall from the casing (Practice House Bedrooms 2 and 3, Dec 1).
                var latch = o.along(latchPt)
                var hinge = o.along(hingePt)
                if (abs(latch - hinge) > o.len / 2f) { if (latch < hinge) latch += o.len else hinge += o.len }
                val half = (if (slides) max(d.size.width, d.size.height) else d.size.width) / inch / 2f
                val toward = if (latch >= hinge) 1 else -1
                // Both ends pulled to the same corner (the door is all past the room's box): its middle +/- half its width.
                if (abs(latch - hinge) < 1f) { latch = c + toward * half; hinge = c - toward * half }
                // The other side: 24" through the door along the door's own direction (not the room's outline, which can
                // put the probe inside the wall when the door sits at a corner of the room's box; Bedroom 3, Nov 27).
                val slidesAcross = slides && d.size.width < d.size.height
                val normal = rotateAbout(d.center + (if (slidesAcross) Offset(1f, 0f) else Offset(0f, 1f)), d.center, d.rotation) - d.center
                val p1 = anchor + normal * (24f * inch)
                val p2 = anchor - normal * (24f * inch)
                val beyond = when {
                    rect.contains(p1) && !rect.contains(p2) -> p2
                    rect.contains(p2) && !rect.contains(p1) -> p1
                    else -> if ((p1 - rect.center).getDistance() > (p2 - rect.center).getDistance()) p1 else p2
                }
                val outer = Rect(walls.minOf { it.left }, walls.minOf { it.top }, walls.maxOf { it.right }, walls.maxOf { it.bottom })
                val inWall = walls.any { it.contains(beyond) }
                val outside = !outer.contains(beyond) || (!inWall && FloorPlan.areaAt(beyond, state) == null)
                val otherType = if (outside) null else roomAt(beyond, state)?.type
                Door(d, min(latch, hinge) - 3.5f, max(latch, hinge) + 3.5f, latch, toward, outside, otherType)
            }
            .sortedBy { it.from }
    }

    // ---------------------------------------------------------------- spacing

    /**
     * The places along [a]..[b] (inches) that, with the [fixed] ones already there, leave no point more than [reach]
     * from one: each open end counts as a plug [reach] past it, then any gap wider than 2 x [reach] gets the fewest
     * new plugs, spaced evenly.
     */
    fun fill(a: Float, b: Float, fixed: List<Float>, reach: Float): List<Float> {
        val pts = (listOf(a - reach) + fixed.filter { it in a..b }.sorted() + listOf(b + reach))
        val out = mutableListOf<Float>()
        for (i in 0 until pts.size - 1) {
            val g = pts[i + 1] - pts[i]
            if (g <= 2f * reach + 0.01f) continue
            val m = ceil(g / (2f * reach) - 0.0001f).toInt() - 1
            for (k in 1..m) out += pts[i] + g * k / (m + 1)
        }
        return out
    }

    /** Runs of true in a ring of [n] samples (one per inch): (start, end) with end possibly past n (wrapped). */
    private fun runs(mask: BooleanArray): List<Pair<Int, Int>> {
        val n = mask.size
        if (n == 0) return emptyList()
        if (mask.all { it }) return listOf(0 to n)
        val start = (0 until n).first { !mask[it] }
        val out = mutableListOf<Pair<Int, Int>>()
        var i = 0
        while (i < n) {
            val k = (start + i) % n
            if (mask[k]) {
                var j = i
                while (j < n && mask[(start + j) % n]) j++
                out += (start + i) to (start + j)
                i = j
            } else i++
        }
        return out
    }

    // ---------------------------------------------------------------- the layout

    /** [tag]: [GEN] for what the one-press button places, [LAYOUT] for the Light layout tool. */
    private class Builder(val state: CanvasState, val layer: String, val tag: String = GEN) {
        val inch = state.inchesToPx(1f)
        val added = mutableListOf<DrawingElement.Symbol>()
        val legs = mutableListOf<SwitchLeg>()
        /** What was chosen for each room's cans, for the app's answer. */
        val notes = mutableListOf<String>()
        /** Switches already given a group in this pass, so a second group doesn't take the same one. */
        val usedSwitches = mutableSetOf<String>()

        fun put(name: String, center: Offset, rotation: Float = 0f, mountIn: Float? = null, widthIn: Float? = null): DrawingElement.Symbol {
            val (w0, dIn) = Mep.footprints[name] ?: (10f to 8f)
            val wIn = widthIn ?: w0
            val props = buildMap {
                put("widthInches", wIn); put("depthInches", dIn)
                put(tag, 1f); put(GX, center.x); put(GY, center.y)
                if (mountIn != null) put(Mep.MOUNT_H, mountIn)
            }
            val s = DrawingElement.Symbol(symbolName = name, category = Mep.ELECTRICAL, center = center,
                size = Size(wIn * inch, dIn * inch), color = state.currentColor, rotation = rotation, properties = props, layerId = layer)
            added += s
            return s
        }

        /** A wall device at [s] inches along [o], its back to the wall. */
        fun onWall(o: Outline, s: Float, name: String, mountIn: Float? = null): DrawingElement.Symbol {
            val (p, inward, rot) = o.at(s)
            val depth = (Mep.footprints[name]?.second ?: 8f) * inch
            return put(name, p + inward * (depth / 2f), rot, mountIn)
        }
    }

    /** Lays out every room on the active level (null) or the one room at [roomPoint], replacing the button's last layout there. */
    fun apply(state: CanvasState, roomPoint: Offset? = null): CanvasState {
        val all = rooms(state)
        val targets = if (roomPoint == null) all else listOfNotNull(roomAt(roomPoint, state))
        if (targets.isEmpty()) return state
        val inch = state.inchesToPx(1f)
        val level = Layers.onActiveLevel(state).map { it.id }.toSet()
        // Clear what the button put there before and nobody moved.
        val zone: (DrawingElement.Symbol) -> Boolean = if (roomPoint == null) { _ -> true } else { s ->
            targets.any { t -> t.shape.any { it.inflate(14f * inch).contains(Offset(s.properties[GX] ?: s.center.x, s.properties[GY] ?: s.center.y)) } }
        }
        val gone = state.elements.filterIsInstance<DrawingElement.Symbol>()
            .filter { it.id in level && it.category == Mep.ELECTRICAL && isGen(it) && !moved(it) && zone(it) }.map { it.id }.toSet()
        val kept = state.copy(elements = state.elements.filter { it.id !in gone },
            switchLegs = state.switchLegs.filter { it.switchId !in gone && it.deviceId !in gone })
        val b = Builder(kept, layerId(kept))
        for (room in targets) layRoom(room, kept, b)
        if (roomPoint == null) {
            outside(all, kept, b)
            stairs(all, kept, b)
            alarms(all, kept, b)
            equipment(kept, b)
        } else if (targets.first().type == RoomType.BEDROOM) {
            // A bedroom laid out alone still gets its alarm.
            alarms(targets, kept, b, storyAlarm = false)
        }
        lastNotes = b.notes.toList()
        return kept.copy(elements = kept.elements + b.added, switchLegs = (kept.switchLegs + b.legs).distinct())
    }

    /** What [apply] chose for each room's cans the last time it ran ("Living room: 9 cans in rows and columns, on 2 switches (6 + 3)"). */
    var lastNotes: List<String> = emptyList()
        private set

    /**
     * The Light layout tool (Dan, Dec 1): [spec]'s lights over the room at [p], or over the box from [p] to [corner], on the
     * floor's electrical layer, grouped so a tap on one picks them all up to move together, with their switches at the
     * room's door (at most 6 on a switch). Laying out the same place again replaces what the tool (or the one-press
     * button) put there; lights placed by hand stay. Answers the new state and a line saying what was done.
     */
    fun layOut(state: CanvasState, p: Offset, spec: LightSpec, corner: Offset? = null): Pair<CanvasState, String> {
        refusal(state)?.let { return state to it }
        val inch = state.inchesToPx(1f)
        val room = roomAt(if (corner != null) Offset((p.x + corner.x) / 2f, (p.y + corner.y) / 2f) else p, state)
        val area = if (corner != null) Rect(min(p.x, corner.x), min(p.y, corner.y), max(p.x, corner.x), max(p.y, corner.y))
            else room?.bounds ?: return state to "No room there: tap inside a room with walls all around, or pick two corners of an area."
        if (area.width < 12f * inch || area.height < 12f * inch) return state to "That area is too small for a light layout."
        // A room is its whole floor (an L-shaped room's lights in the L, Dec 2); two corners pick a box.
        val shape = if (corner == null && room != null) room.shape else listOf(area)
        val level = Layers.onActiveLevel(state).map { it.id }.toSet()
        val ceilingKinds = setOf(Mep.CAN_4, Mep.CAN_6, Mep.CEILING_LIGHT, Mep.PENDANT)
        val syms = state.elements.filterIsInstance<DrawingElement.Symbol>().filter { it.id in level && it.category == Mep.ELECTRICAL }
        // What goes: the tool's own lights in the area, and the button's ceiling lights there that nobody moved.
        val goneLights = syms.filter { s -> shape.any { it.inflate(inch).contains(s.center) } &&
            ((s.properties[LAYOUT] ?: 0f) >= 0.5f || (isGen(s) && !moved(s) && s.symbolName in ceilingKinds)) }.map { it.id }.toSet()
        // ...and the switches the tool or the button put in for them that run nothing else.
        val candidates = syms.filter { s -> Mep.isSwitch(s.symbolName) && ((s.properties[LAYOUT] ?: 0f) >= 0.5f || (isGen(s) && !moved(s))) }
        val goneSwitches = mutableSetOf<String>()
        repeat(2) { // twice: a 3-way's traveler goes once the switch it runs to has gone
            for (s in candidates) if (state.switchLegs.filter { it.switchId == s.id }.let { legs -> legs.isNotEmpty() && legs.all { it.deviceId in goneLights || it.deviceId in goneSwitches } }) goneSwitches += s.id
        }
        val gone = goneLights + goneSwitches
        val kept = state.copy(elements = state.elements.filter { it.id !in gone },
            switchLegs = state.switchLegs.filter { it.switchId !in gone && it.deviceId !in gone },
            groups = state.groups.map { g -> g - gone }.filter { it.size >= 2 })
        val byHand = kept.elements.filterIsInstance<DrawingElement.Symbol>()
            .count { it.id in level && it.category == Mep.ELECTRICAL && it.symbolName in ceilingKinds && shape.any { r -> r.contains(it.center) } }
        val b = Builder(kept, layerId(kept), LAYOUT)
        val pattern = patternOf(spec.pattern)
        val placed = lightSpotsIn(shape, spec, inch).map { it to b.put(spec.fixture, it.at) }
        if (placed.isEmpty()) return state to "No lights fit there."
        val groups = switchGroups(placed, { it.first }, pattern, area, spec.perSwitch).map { g -> g.map { it.second } }
        if (room != null) placeSwitches(room.shape.map { RoomCtx(room, kept, inch, it) }, b, groups)
        val ids = placed.map { it.second.id }.toSet()
        val out = kept.copy(elements = kept.elements + b.added, switchLegs = (kept.switchLegs + b.legs).distinct(),
            groups = if (ids.size >= 2) kept.groups + listOf(ids) else kept.groups)
        val noun = if (spec.fixture == Mep.CAN_4 || spec.fixture == Mep.CAN_6) "cans" else "lights"
        val where = room?.name?.takeUnless { corner != null } ?: "the area"
        val msg = "Light layout in $where: " + describe(groups, pattern, noun) +
            (if (room == null) ". No room around it, so no switch: place one and draw its legs." else "") +
            (if (byHand > 0) ". $byHand light${if (byHand == 1) "" else "s"} placed by hand there stayed." else "") +
            ". Tap one to move them all."
        return out to msg
    }

    /** The face a symbol's back is against, from its turn: 0 N, 1 E, 2 S, 3 W (its back is its local top). */
    private fun backSide(s: DrawingElement.Symbol): Int = ((kotlin.math.round(s.rotation / 90f).toInt() % 4) + 4) % 4
    private fun Outline.spanOf(s: DrawingElement.Symbol, reachIn: Float) = spanOn(FloorPlan.bounds(s), reachIn, backSide(s)) ?: spanOn(FloorPlan.bounds(s), reachIn)

    /** Electrical items already in [rect] that stay (placed by hand or moved). */
    internal fun existing(rect: Rect, state: CanvasState, inch: Float) = state.elements.filterIsInstance<DrawingElement.Symbol>()
        .filter { it.category == Mep.ELECTRICAL && rect.inflate(2f * inch).contains(it.center) }

    /** A room's outline, where its walls, doors and fixed things are along it, and what is already in it. */
    /** [r]: the room's main box, or one of its other parts (an L's other arm) walked on its own. */
    internal class RoomCtx(val room: Room, val state: CanvasState, val inch: Float, val r: Rect = room.rect) {
        val o = Outline(r, inch)
        val n = o.len.toInt().coerceAtLeast(1)
        /** What is in the room already: the whole room for its main box. */
        val here = (if (r == room.rect) room.shape else listOf(r)).flatMap { existing(it, state, inch) }.distinctBy { it.id }
        val onLevel = Layers.onActiveLevel(state).filterIsInstance<DrawingElement.Symbol>()
        val doors = doorsOf(r, state)
        /** Where there is wall along the outline. */
        val wall = BooleanArray(n)
        /** Wall with nothing in front of it: no door, cabinet, tub... */
        val usable: BooleanArray

        init {
            val walls = onLevel.filter { it.category == PlanSymbols.WALLS }.map { FloorPlan.bounds(it) }
            for (wb in walls) for ((f, e) in o.wallSpans(wb)) for (i in f.toInt() until min(n, ceil(e).toInt())) wall[i] = true
            // A cased opening ("Opening 6'-0\"") is a way in with no wall: a gap, like a door with no door (Practice House's kitchen).
            for (op in onLevel.filter { it.category == PlanSymbols.DOORS_WINDOWS && PlanSymbols.isOpening(it.symbolName) }) {
                if (o.offFace(op.center) > 10f || !r.inflate(10f * inch).contains(op.center)) continue
                val c = o.along(op.center)
                val half = max(op.size.width, op.size.height) / inch / 2f
                for (i in (c - half).toInt()..ceil(c + half).toInt()) wall[((i % n) + n) % n] = false
            }
            usable = wall.copyOf()
            for (d in doors) for (i in d.from.toInt()..ceil(d.to).toInt()) usable[((i % n) + n) % n] = false
            // Fixed things against the walls break the wall space.
            val fixed = onLevel.filter { s ->
                r.inflate(2f * inch).overlaps(FloorPlan.bounds(s)) && when (s.category) {
                    PlanSymbols.CABINETS -> !PlanSymbols.isUpperCabinet(s) && !PlanSymbols.isIsland(s)
                    PlanSymbols.APPLIANCES -> !Appliances.isOverlay(s)
                    PlanSymbols.SHOWERS, PlanSymbols.STAIRS -> true
                    PlanSymbols.FIXTURES -> s.symbolName.contains("Tub") || s.symbolName.contains("Shower") || s.symbolName == "Refrigerator" ||
                        s.symbolName == "Range" || s.symbolName == "Dishwasher" || s.symbolName == "Water Heater"
                    else -> false
                }
            }
            for (s in fixed) o.spanOf(s, 6f)?.let { (f, e) -> for (i in f.toInt() until min(n, ceil(e).toInt())) usable[i] = false }
        }

        fun nudge(s0: Float): Float {
            val s = ((s0 % o.len) + o.len) % o.len
            for (c in o.corners) { val d = s - c; if (abs(d) < 6f) return c + (if (d < 0f) -6f else 6f) }
            if (abs(s - o.len) < 6f) return o.len - 6f
            return s
        }
    }

    private fun layRoom(room: Room, state: CanvasState, b: Builder) {
        val inch = b.inch
        val ctx = RoomCtx(room, state, inch)
        val r = room.rect
        val o = ctx.o
        val n = ctx.n
        val t = room.type
        val opts = room.opts
        val here = ctx.here
        val onLevel = ctx.onLevel
        val doors = ctx.doors
        val usable = ctx.usable
        fun nudge(s0: Float) = ctx.nudge(s0)
        val wallPlugsAt = mutableListOf<Float>()

        // ---- wall plugs (6'/12'): around the main box, then around each other part of an L-shaped room (its own walls;
        // the side open to the rest of the room has no wall, so no plugs).
        fun wallPlugs(c: RoomCtx, extra: Int) {
            val o = c.o
            val usable = c.usable
            val fixedPlugs = c.here.filter { Mep.isOutlet(it.symbolName) && it.symbolName != Mep.COUNTER && o.offFace(it.center) <= 10f }.map { o.along(it.center) }
            val placed = mutableListOf<Pair<Int, Float>>()
            for ((a, e) in runs(usable)) {
                if (e - a < 24) continue
                val fx = fixedPlugs.flatMap { listOf(it, it + o.len) }.filter { it >= a && it <= e }
                fill(a.toFloat(), e.toFloat(), fx, 72f).forEach { placed += (a to it) }
            }
            // Extra plugs (card): into the widest gaps between plugs on the same run.
            val positions = placed.map { it.second }.toMutableList()
            repeat(extra) {
                val runsList = runs(usable).filter { it.second - it.first >= 24 }
                var best: Pair<Float, Float>? = null
                for ((a, e) in runsList) {
                    val pts = (listOf(a.toFloat()) + positions.filter { it >= a && it <= e } + fixedPlugs.filter { it >= a && it <= e } + listOf(e.toFloat())).sorted()
                    for (i in 0 until pts.size - 1) if (best == null || pts[i + 1] - pts[i] > best!!.second - best!!.first) best = pts[i] to pts[i + 1]
                }
                best?.let { positions += (it.first + it.second) / 2f }
            }
            for (p in positions) { val s = c.nudge(p); b.onWall(o, s, Mep.DUPLEX); if (c === ctx) wallPlugsAt += s }
        }
        val partCtx = room.parts.map { RoomCtx(room, state, inch, it) }
        if (wallRule(t)) {
            wallPlugs(ctx, opts?.extraPlugs ?: 0)
            for (c in partCtx) wallPlugs(c, 0)
        }

        // ---- counters (2'/4') and islands
        if (counterRule(t)) {
            val counter = BooleanArray(n)
            val breaks = BooleanArray(n)
            for (s in onLevel) {
                val bb = FloorPlan.bounds(s)
                if (!r.inflate(2f * inch).overlaps(bb)) continue
                val name = s.symbolName
                val isCounter = (s.category == PlanSymbols.CABINETS && !PlanSymbols.isUpperCabinet(s) && !PlanSymbols.isIsland(s) &&
                    !PlanSymbols.isTallCabinet(name)) || name.startsWith("Dishwasher")
                val isBreak = name.startsWith("Sink Base") || Appliances.isRange(name) || Appliances.isFridge(name) || name == "Range" ||
                    name == "Refrigerator" || (s.category == PlanSymbols.FIXTURES && name.contains("Sink")) || PlanSymbols.isTallCabinet(name)
                val span = o.spanOf(s, 6f) ?: continue
                for (i in span.first.toInt() until min(n, ceil(span.second).toInt())) { if (isBreak) breaks[i] = true else if (isCounter) counter[i] = true }
            }
            for (i in 0 until n) if (breaks[i]) counter[i] = false
            for ((a, e) in runs(counter)) {
                if (e - a < 12) continue
                fill(a.toFloat(), e.toFloat(), emptyList(), 24f).forEach { b.onWall(o, nudge(it), Mep.COUNTER) }
            }
            for (isl in onLevel.filter { PlanSymbols.isIsland(it) && room.contains(it.center) }) {
                // On the island's end (its short side), on the counter.
                val ib = FloorPlan.bounds(isl)
                val wide = ib.width >= ib.height
                val c = if (wide) Offset(ib.right, ib.center.y) else Offset(ib.center.x, ib.bottom)
                val rot = if (wide) 270f else 0f
                b.put(Mep.COUNTER, c + (if (wide) Offset(4f * inch, 0f) else Offset(0f, 4f * inch)), rot)
            }
        }

        // ---- baths: GFCI by each basin
        if (t == RoomType.BATH) {
            val basins = onLevel.filter { s -> r.contains(s.center) &&
                ((s.category == PlanSymbols.CABINETS && PlanSymbols.isVanity(s.symbolName)) || (s.category == PlanSymbols.FIXTURES && s.symbolName.contains("Sink"))) }
                .filter { s -> s.category != PlanSymbols.FIXTURES || onLevel.none { v -> v.category == PlanSymbols.CABINETS && PlanSymbols.isVanity(v.symbolName) && FloorPlan.bounds(v).contains(s.center) } }
            if (basins.isEmpty()) {
                runs(usable).maxByOrNull { it.second - it.first }?.let { (a, e) -> b.onWall(o, nudge((a + e) / 2f), Mep.GFCI, 40f) }
            }
            for (v in basins) {
                val span = o.spanOf(v, 6f) ?: continue
                val beside = listOf(span.second + 6f, span.first - 6f).firstOrNull { s -> usable[((s.toInt() % n) + n) % n] }
                if (beside != null) b.onWall(o, nudge(beside), Mep.GFCI, 40f) else b.onWall(o, span.second - 4f, Mep.GFCI, 40f)
                if (span.second - span.first > 60f) b.onWall(o, (span.first + span.second) / 2f, Mep.GFCI, 40f)
            }
        }

        // ---- laundry, halls, garage, basement
        fun longestRunMiddle(): Float? = runs(usable).filter { it.second - it.first >= 24 }.maxByOrNull { it.second - it.first }?.let { (a, e) -> (a + e) / 2f }
        val hasPlug = here.any { Mep.isOutlet(it.symbolName) }
        when (t) {
            RoomType.LAUNDRY -> {
                val washer = onLevel.firstOrNull { r.contains(it.center) && it.symbolName == "Washer" }
                val s = washer?.let { o.spanOf(it, 6f)?.let { (f, e) -> (f + e) / 2f } } ?: longestRunMiddle()
                if (s != null && !hasPlug) b.onWall(o, nudge(s), Mep.DUPLEX, 42f)
            }
            RoomType.HALL, RoomType.FOYER -> if (max(r.width, r.height) / inch >= 120f && !hasPlug) longestRunMiddle()?.let { b.onWall(o, nudge(it), Mep.DUPLEX) }
            RoomType.GARAGE -> {
                val perBay = state.building.codeEdition in setOf(CodeEdition.IRC_2021, CodeEdition.IRC_2024)
                val count = if (perBay) max(1, (max(r.width, r.height) / inch / 132f).toInt()) else 1
                val run = runs(usable).filter { it.second - it.first >= 24 }.maxByOrNull { it.second - it.first }
                if (run != null && !hasPlug) for (k in 0 until count) b.onWall(o, nudge(run.first + (run.second - run.first) * (k + 0.5f) / count), Mep.GFCI)
            }
            RoomType.BASEMENT -> if (!hasPlug) longestRunMiddle()?.let { b.onWall(o, nudge(it), Mep.GFCI) }
            else -> {}
        }

        // ---- card extras
        if (opts?.floorPlug == true) b.put(Mep.FLOOR_OUTLET, r.center + Offset(0f, 18f * inch))
        // A TV in the room (Dan, Dec 1): its plug, coax and data on the wall behind it, at the middle of the screen so the
        // TV hides them. With no TV drawn, the card's TV plug goes on the longest wall at 60" (Dan's height to confirm).
        val tvs = onLevel.filter { isTv(it) && r.contains(it.center) }
        for (tv in tvs) {
            val span = o.spanOf(tv, 8f) ?: continue
            val mid = (span.first + span.second) / 2f
            if (here.any { Mep.isOutlet(it.symbolName) && abs(o.along(it.center) - mid) < (span.second - span.first) / 2f && o.offFace(it.center) < 10f }) continue
            val bottom = tvMiddleIn(tv, inch) - 2.25f
            b.onWall(o, mid - 8f, Mep.DUPLEX, bottom)
            b.onWall(o, mid, Mep.COAX, bottom)
            b.onWall(o, mid + 8f, Mep.DATA, bottom)
        }
        if (opts?.tvPlug == true && tvs.isEmpty()) longestRunMiddle()?.let {
            b.onWall(o, nudge(it + 30f), Mep.DUPLEX, 60f)
            b.onWall(o, nudge(it + 38f), Mep.COAX, 60f)
            b.onWall(o, nudge(it + 46f), Mep.DATA, 60f)
        }

        // ---- lights, each set on its own switch: the cans (no more than 6 to a switch, Dan Dec 1), island pendants, the
        // room's other lights and fans, and under-cabinet lights.
        val light = lightOf(room, state)
        val hasLight = here.any { Mep.isSwitched(it.symbolName) && it.symbolName != Mep.UNDER_CABINET }
        val groups = mutableListOf<List<DrawingElement.Symbol>>()
        val general = mutableListOf<DrawingElement.Symbol>()
        val wIn = r.width / inch
        val hIn = r.height / inch
        if (!hasLight && light != LightKind.NONE) {
            fun cans() {
                val spec = opts?.lightSpec() ?: LightSpec()
                val pattern = patternOf(spec.pattern)
                // No can over an island that gets pendants (Dan, Nov 27).
                val skip = if (light == LightKind.PENDANTS) onLevel.filter { PlanSymbols.isIsland(it) && room.contains(it.center) }.map { FloorPlan.bounds(it).inflate(6f * inch) } else emptyList()
                val spots = lightSpotsIn(room.shape, spec, inch).filter { s -> skip.none { it.contains(s.at) } }
                val placed = spots.map { it to b.put(spec.fixture, it.at) }
                val split = switchGroups(placed, { it.first }, pattern, room.bounds, spec.perSwitch).map { g -> g.map { it.second } }
                groups += split
                b.notes += "${room.name}: " + describe(split, pattern)
            }
            when (light) {
                LightKind.CANS -> cans()
                LightKind.PENDANTS -> {
                    cans()
                    val pend = mutableListOf<DrawingElement.Symbol>()
                    for (isl in onLevel.filter { PlanSymbols.isIsland(it) && room.contains(it.center) }) {
                        val ib = FloorPlan.bounds(isl)
                        val wide = ib.width >= ib.height
                        val lenIn = (if (wide) ib.width else ib.height) / inch
                        val k = if (lenIn >= 84f) 3 else 2
                        for (q in 0 until k) pend += b.put(Mep.PENDANT,
                            if (wide) Offset(ib.left + ib.width * (q + 0.5f) / k, ib.center.y) else Offset(ib.center.x, ib.top + ib.height * (q + 0.5f) / k))
                    }
                    groups += pend
                }
                LightKind.FAN -> {
                    val area = wIn * hIn / 144f
                    general += b.put(if (area > 300f) Mep.FAN_60 else if (area >= 144f) Mep.FAN_52 else Mep.FAN_44, r.center)
                }
                LightKind.VANITY -> {
                    val v = onLevel.firstOrNull { s -> r.contains(s.center) && s.category == PlanSymbols.CABINETS && PlanSymbols.isVanity(s.symbolName) }
                    val span = v?.let { o.spanOf(it, 6f) }
                    if (span != null) general += b.onWall(o, (span.first + span.second) / 2f, Mep.SCONCE, 78f)
                    else general += b.put(Mep.CEILING_LIGHT, r.center)
                }
                LightKind.CENTER -> {
                    val long = max(wIn, hIn)
                    val k = when (t) {
                        RoomType.HALL -> max(1, ceil(long / 120f).toInt())
                        RoomType.GARAGE -> if (wIn * hIn / 144f > 400f) 2 else 1
                        else -> 1
                    }
                    for (q in 0 until k) general += b.put(Mep.CEILING_LIGHT,
                        if (wIn >= hIn) Offset(r.left + r.width * (q + 0.5f) / k, r.center.y) else Offset(r.center.x, r.top + r.height * (q + 0.5f) / k))
                    // An L-shaped hall (Dec 2): lights down its other arm too, one each 10'.
                    if (t == RoomType.HALL) for (p in room.parts) {
                        val pw = p.width / inch; val ph = p.height / inch
                        if (max(pw, ph) < 48f) continue
                        val kp = max(1, ceil(max(pw, ph) / 120f).toInt())
                        for (q in 0 until kp) general += b.put(Mep.CEILING_LIGHT,
                            if (pw >= ph) Offset(p.left + p.width * (q + 0.5f) / kp, p.center.y) else Offset(p.center.x, p.top + p.height * (q + 0.5f) / kp))
                    }
                }
                LightKind.NONE -> {}
            }
        }
        if (t == RoomType.BATH && here.none { it.symbolName == Mep.BATH_FAN || it.symbolName == Mep.BATH_FAN_LIGHT }) {
            val all = groups.flatten() + general
            val at = if (all.any { abs(it.center.x - r.center.x) < inch && abs(it.center.y - r.center.y) < inch }) r.center + Offset(0f, 24f * inch) else r.center
            general += b.put(Mep.BATH_FAN, at)
        }
        if (general.isNotEmpty()) groups += general.toList()
        // Under-cabinet lights (Dan, Nov 27): one under each upper, at its front edge, the whole set on its own switch.
        val uppers = onLevel.filter { it.category == PlanSymbols.CABINETS && PlanSymbols.isUpperCabinet(it) && room.shape.any { p -> p.inflate(2f * inch).contains(it.center) } }
        val wantUc = when (opts?.underCab ?: -1) { 1 -> true; 0 -> false; else -> t == RoomType.KITCHEN }
        if (wantUc && uppers.isNotEmpty() && here.none { it.symbolName == Mep.UNDER_CABINET }) {
            groups += uppers.map { u ->
                val front = rotateAbout(u.center + Offset(0f, u.size.height / 2f - 2.5f * inch), u.center, u.rotation)
                b.put(Mep.UNDER_CABINET, front, u.rotation, widthIn = (u.size.width / inch - 3f).coerceAtLeast(8f))
            }
        }
        // A stair in the room: a light over it, a 3-way switch where you step on.
        for (st in onLevel.filter { it.category == PlanSymbols.STAIRS && room.contains(it.center) }) {
            val l = b.put(Mep.CEILING_LIGHT, st.center)
            val foot = stairEntry(st, state)
            val sw = runs(usable).minByOrNull { (a, e) -> (a..e).minOf { s -> (o.at(s.toFloat()).first - foot).getDistance() } }?.let { (a, e) ->
                val sNear = (a..e).minByOrNull { s -> (o.at(s.toFloat()).first - foot).getDistance() }!!.toFloat()
                b.onWall(o, nudge(sNear), Mep.SWITCH_3)
            }
            if (sw != null) b.legs += SwitchLeg(sw.id, l.id)
        }

        // ---- switches at the door(s): for the new lights, or for lights kept from before (moved or placed by hand) that
        // no switch runs yet.
        if (groups.isEmpty()) {
            val kept = here.filter { l -> Mep.isSwitched(l.symbolName) && state.switchLegs.none { it.deviceId == l.id } }
            val cans = kept.filter { it.symbolName == Mep.CAN_4 || it.symbolName == Mep.CAN_6 }
            groups += cans.chunked(opts?.perSwitch?.takeIf { it > 0 } ?: MAX_PER_SWITCH)
            (kept - cans.toSet()).takeIf { it.isNotEmpty() }?.let { groups += it }
        }
        placeSwitches(listOf(ctx) + partCtx, b, groups)
    }

    /**
     * A switch for each group of lights at the room's door (two doors: a 3-way at each, Dan Nov 27), ganged side by side
     * away from the door, 6" apart. With no door, beside the room's widest opening. [ctxs]: the room's main box first,
     * then the other parts of an L-shaped room (Dec 2), whose doors count as the room's too.
     */
    private fun placeSwitches(ctxs: List<RoomCtx>, b: Builder, groups0: List<List<DrawingElement.Symbol>>) {
        val groups = groups0.filter { it.isNotEmpty() }
        if (groups.isEmpty()) return
        val inch = b.inch
        val main0 = ctxs.first()
        val t = main0.room.type
        val opts = main0.room.opts
        // Each door with the part of the room it is in; the same door seen from two parts counts once.
        val doors = ctxs.flatMap { c -> c.doors.map { c to it } }.distinctBy { it.second.symbol.id }
        val switchable = doors.filter { it.second.otherSide != RoomType.CLOSET || t == RoomType.CLOSET }
        fun at(cd: Pair<RoomCtx, Door>) = cd.first.o.at(cd.second.latch).first
        val chosen: List<Pair<RoomCtx, Door>> = run {
            val pick = opts?.switchDoor?.takeIf { it >= 0 }?.let { doors.getOrNull(it) }
            // The room you come into from outside (a living room, foyer or unnamed great room with the front door, Dec 2):
            // its switch at that door, not at a bedroom's.
            val entry = if (t in setOf(RoomType.LIVING, RoomType.FAMILY, RoomType.FOYER, RoomType.OTHER)) switchable.firstOrNull { it.second.exterior } else null
            val main = pick ?: entry ?: switchable.firstOrNull { it.second.otherSide in setOf(RoomType.HALL, RoomType.FOYER, RoomType.LIVING, RoomType.FAMILY, RoomType.OTHER) }
                ?: switchable.firstOrNull { !it.second.exterior } ?: switchable.firstOrNull()
            // Two ways in = 3-way switches, one at each (Dan, Nov 27), e.g. the two pocket doors of a Jack-and-Jill bath,
            // each on the door's open side. The card can turn it off.
            val want3 = when (opts?.threeWay ?: -1) { 1 -> true; 0 -> false; else -> switchable.size >= 2 }
            val second = if (want3 && main != null) switchable.filter { it.second.symbol.id != main.second.symbol.id }.maxByOrNull { (at(it) - at(main)).getDistance() } else null
            listOfNotNull(main, second)
        }
        // Each spot: the part it is in, where the first switch goes, and which way along the wall the rest of the gang runs.
        val starts: List<Triple<RoomCtx, Float, Int>> = if (chosen.isEmpty()) {
            // No door (an open room, like a kitchen open to the living room; Dan, Nov 27): beside its widest opening, the
            // gap in its walls 2' or wider, on the wall just past the opening's edge. With no opening, the longest wall run.
            val ctx = main0
            val n = ctx.n
            val gap = runs(BooleanArray(n) { !ctx.wall[it] }).filter { it.second - it.first >= 24 }.maxByOrNull { it.second - it.first }
            val spot = gap?.let { (a, e) -> listOf(e + 6f to 1, a - 6f to -1).firstOrNull { (p, _) -> ctx.usable[((p.toInt() % n) + n) % n] } ?: (e + 6f to 1) }
                ?: runs(ctx.usable).maxByOrNull { it.second - it.first }?.let { (a, _) -> a + 6f to 1 }
            listOfNotNull(spot?.let { Triple(ctx, it.first, it.second) })
        } else chosen.map { (ctx, d) ->
            // Tight to the casing on the side the door opens from (Dan, Nov 27): 3 1/2" casing, then the box (5" to its middle).
            val n = ctx.n
            val s = d.latch + d.toward * 5f
            if (ctx.wall[((s.toInt() % n) + n) % n]) Triple(ctx, s, d.toward) else Triple(ctx, (if (d.toward > 0) d.from else d.to) - d.toward * 2.5f, -d.toward)
        }
        val name = if (chosen.size > 1) Mep.SWITCH_3 else Mep.SWITCH
        // A 3-way pair is one switch (Dan, Dec 1): the first switch runs the leg to the lights, light to light, and the
        // other a traveler to the first (its leg points at the first switch).
        val firstOf = mutableMapOf<Int, DrawingElement.Symbol>()
        for ((ctx, s0, dir) in starts) {
            val o = ctx.o
            groups.forEachIndexed { k, g ->
                val s = ctx.nudge(s0 + dir * 6f * k)
                // A switch already there (placed by hand or kept) is used rather than a second one beside it.
                val reach = if (k == 0) 18f else 3f
                // Not one that runs something elsewhere (the porch light's switch beside the front door).
                val devices = (ctx.state.elements + b.added).associateBy { it.id }
                fun ownsElsewhere(sw: DrawingElement.Symbol) = (ctx.state.switchLegs + b.legs).any { leg ->
                    leg.switchId == sw.id && (devices[leg.deviceId] as? DrawingElement.Symbol)?.let { d -> ctx.room.shape.none { it.inflate(2f * inch).contains(d.center) } } == true }
                val near = main0.here.firstOrNull { Mep.isSwitch(it.symbolName) && it.id !in b.usedSwitches &&
                    (o.at(s).first - it.center).getDistance() < reach * inch && !ownsElsewhere(it) }
                val sw = near ?: b.onWall(o, s, name)
                b.usedSwitches += sw.id
                val first = firstOf[k]
                if (first == null) { firstOf[k] = sw; for (l in g) b.legs += SwitchLeg(sw.id, l.id) }
                else b.legs += SwitchLeg(sw.id, first.id)
            }
        }
    }

    /** Every door of [room], its main box's first (the order the Room card's door choice counts), then its other parts'. */
    fun doorsOf(room: Room, state: CanvasState): List<Door> =
        room.shape.flatMap { doorsOf(it, state) }.distinctBy { it.symbol.id }

    // ---------------------------------------------------------------- switch legs (the switch card, Dec 2)

    /**
     * What switch [sw] runs, for its card and the plan: [driver] is the switch whose leg runs the lights ([sw], or the
     * other 3-way when [sw] only has a traveler to it); [lights] the lights and fans the driver runs, in the order
     * they're wired (nearest first, then light to light); [partners] the 3-way switches paired with the driver.
     */
    data class Legs(val driver: DrawingElement.Symbol, val lights: List<DrawingElement.Symbol>, val partners: List<DrawingElement.Symbol>)

    fun legsOf(sw: DrawingElement.Symbol, state: CanvasState): Legs {
        val byId = state.elements.associateBy { it.id }
        fun sym(id: String) = byId[id] as? DrawingElement.Symbol
        // A 3-way with only a traveler: its lights are the other switch's.
        val out = state.switchLegs.filter { it.switchId == sw.id }.mapNotNull { sym(it.deviceId) }
        val driver = out.singleOrNull()?.takeIf { Mep.isSwitch(it.symbolName) } ?: sw
        val stops = state.switchLegs.filter { it.switchId == driver.id }.mapNotNull { sym(it.deviceId) }.filter { !Mep.isSwitch(it.symbolName) }
        val partners = (state.switchLegs.filter { it.deviceId == driver.id }.mapNotNull { sym(it.switchId) } +
            state.switchLegs.filter { it.switchId == driver.id }.mapNotNull { sym(it.deviceId) }).filter { Mep.isSwitch(it.symbolName) && it.id != driver.id }.distinctBy { it.id }
        // Wiring order: the nearest light to the switch, then from each light the nearest not yet reached.
        val left = stops.toMutableList()
        val ordered = mutableListOf<DrawingElement.Symbol>()
        var at = driver.center
        while (left.isNotEmpty()) { val next = left.minBy { (it.center - at).getDistanceSquared() }; left.remove(next); ordered += next; at = next.center }
        return Legs(driver, ordered, partners)
    }

    /** The lights and fans in the room around [sw] (its whole floor), or within 20' of it when it is in no room. */
    fun lightsNear(sw: DrawingElement.Symbol, state: CanvasState): List<DrawingElement.Symbol> {
        val room = roomAt(sw.center, state) ?: rooms(state).firstOrNull { r -> r.shape.any { it.inflate(8f * state.inchesToPx(1f)).contains(sw.center) } }
        val inch = state.inchesToPx(1f)
        return Layers.onActiveLevel(state).filterIsInstance<DrawingElement.Symbol>().filter { d ->
            Mep.isSwitched(d.symbolName) && (room?.contains(d.center) ?: ((d.center - sw.center).getDistance() < 240f * inch))
        }.sortedBy { (it.center - sw.center).getDistanceSquared() }
    }

    /**
     * Switch [switchId] takes light [deviceId] (Dec 2): a light runs from one switch, so its leg from any other switch
     * goes (a 3-way partner's traveler stays); if [switchId] runs it already, it lets it go. A switch as [deviceId] pairs
     * the two as 3-ways (one traveler between them) or unpairs them.
     */
    fun toggleLeg(state: CanvasState, switchId: String, deviceId: String): CanvasState {
        val sw = state.elements.firstOrNull { it.id == switchId } as? DrawingElement.Symbol ?: return state
        val dev = state.elements.firstOrNull { it.id == deviceId } as? DrawingElement.Symbol ?: return state
        if (Mep.isSwitch(dev.symbolName)) {
            val pair = state.switchLegs.filter { (it.switchId == switchId && it.deviceId == deviceId) || (it.switchId == deviceId && it.deviceId == switchId) }
            if (pair.isNotEmpty()) return state.copy(switchLegs = state.switchLegs - pair.toSet())
            // Paired: one runs the lights, the other a traveler to it. The one with lights keeps them (both with lights:
            // [deviceId]'s take [switchId]'s).
            val ls = legsOf(sw, state)
            val ld = legsOf(dev, state)
            if (ld.driver.id == switchId || ls.driver.id == deviceId) return state
            return if (ls.lights.isNotEmpty() && ld.lights.isEmpty())
                state.copy(switchLegs = state.switchLegs.filter { it.switchId != deviceId } + SwitchLeg(deviceId, ls.driver.id))
            else {
                val moved = ls.lights.map { SwitchLeg(ld.driver.id, it.id) }
                state.copy(switchLegs = state.switchLegs.filter { it.switchId != switchId } + moved + SwitchLeg(switchId, ld.driver.id))
            }
        }
        val driver = legsOf(sw, state).driver.id
        val leg = SwitchLeg(driver, deviceId)
        if (leg in state.switchLegs) return state.copy(switchLegs = state.switchLegs - leg)
        return state.copy(switchLegs = state.switchLegs.filter { it.deviceId != deviceId } + leg)
    }

    /** Switch [switchId] runs exactly [deviceIds] (all the room's lights, or none), taking them from any other switch. */
    fun setLegs(state: CanvasState, switchId: String, deviceIds: List<String>): CanvasState {
        val sw = state.elements.firstOrNull { it.id == switchId } as? DrawingElement.Symbol ?: return state
        val driver = legsOf(sw, state).driver.id
        val ids = deviceIds.toSet()
        val byId = state.elements.associateBy { it.id }
        fun isLight(id: String) = (byId[id] as? DrawingElement.Symbol)?.let { !Mep.isSwitch(it.symbolName) } == true
        val keep = state.switchLegs.filter { !(it.switchId == driver && isLight(it.deviceId)) && it.deviceId !in ids }
        return state.copy(switchLegs = keep + ids.filter { it in byId }.map { SwitchLeg(driver, it) })
    }

    /** A TV (not a TV stand). */
    fun isTv(s: DrawingElement.Symbol) = s.symbolName.startsWith("TV") && !s.symbolName.startsWith("TV Stand")

    /** The middle of a TV's screen off the floor, inches, as its elevation draws it (bottom 30" up, 16:9). */
    fun tvMiddleIn(tv: DrawingElement.Symbol, inch: Float) = 30f + tv.size.width / inch * 9f / 16f / 2f

    /** Outside: a light at each outside door (switched inside), and weatherproof plugs front and back. */
    private fun outside(rooms: List<Room>, state: CanvasState, b: Builder) {
        val inch = b.inch
        // Each outside door with the part of its room it is in (an L-shaped room's other arm too, Dec 2).
        val outs = rooms.flatMap { room -> room.shape.flatMap { part -> doorsOf(part, state).filter { it.exterior }.map { part to it } } }
            .distinctBy { it.second.symbol.id }
        val sides = mutableSetOf<Int>()
        for ((room, d) in outs) {
            val o = Outline(room, inch)
            val (p, inward, rot) = o.at(d.latch + d.toward * 8f)
            val thick = b.state.elements.filterIsInstance<DrawingElement.Symbol>().filter { it.category == PlanSymbols.WALLS }
                .map { FloorPlan.bounds(it) }.firstOrNull { it.inflate(inch).contains(p - inward * inch) }
                ?.let { if (inward.x != 0f) it.width else it.height } ?: (6f * inch)
            val outsideFace = p - inward * thick
            val depth = (Mep.footprints[Mep.EXTERIOR_LIGHT]?.second ?: 6f) * inch
            val lamp = b.put(Mep.EXTERIOR_LIGHT, outsideFace - inward * (depth / 2f), (rot + 180f) % 360f)
            val sw = b.onWall(o, d.latch + d.toward * 14f, Mep.SWITCH)
            b.legs += SwitchLeg(sw.id, lamp.id)
            val side = o.side(d.latch)
            if (sides.size < 2 && side !in sides) {
                sides += side
                val (q, inw2, r2) = o.at(d.from - 12f)
                val wpDepth = (Mep.footprints[Mep.WP]?.second ?: 8f) * inch
                b.put(Mep.WP, q - inw2 * thick - inw2 * (wpDepth / 2f), (r2 + 180f) % 360f)
            }
        }
        // Front and back (E3901.7): with no outside door on the far side, a plug in the middle of the building's far wall.
        val walls = Layers.onActiveLevel(state).filterIsInstance<DrawingElement.Symbol>().filter { it.category == PlanSymbols.WALLS }.map { FloorPlan.bounds(it) }
        if (walls.isEmpty()) return
        val outer = Rect(walls.minOf { it.left }, walls.minOf { it.top }, walls.maxOf { it.right }, walls.maxOf { it.bottom })
        val want = when (sides.size) { 0 -> listOf(0, 2); 1 -> listOf((sides.first() + 2) % 4); else -> emptyList() }
        val half = (Mep.footprints[Mep.WP]?.second ?: 8f) * inch / 2f
        for (k in want) when (k) {
            0 -> b.put(Mep.WP, Offset(outer.center.x, outer.top - half), 180f)
            1 -> b.put(Mep.WP, Offset(outer.right + half, outer.center.y), 270f)
            2 -> b.put(Mep.WP, Offset(outer.center.x, outer.bottom + half), 0f)
            else -> b.put(Mep.WP, Offset(outer.left - half, outer.center.y), 90f)
        }
    }

    /**
     * Where you step onto [st] on this floor, 18" out from its end (the foot of a stair going up, the head of one going
     * down): the stair's 3-way goes on the wall there, not halfway along its side (Practice House, Dec 1).
     */
    fun stairEntry(st: DrawingElement.Symbol, state: CanvasState): Offset {
        val inch = state.inchesToPx(1f)
        val hw = st.size.width / 2f
        val hh = st.size.height / 2f
        val w = Stairs.layout(st).width * inch
        val m = if (Stairs.code(st, Stairs.TURN) == 1) -1f else 1f
        val down = Stairs.goesDown(st, state)
        // In the stair's own frame the first step is at the bottom (+y), climbing toward -y.
        val (p, out) = when (Stairs.type(st.symbolName)) {
            Stairs.Type.STRAIGHT, Stairs.Type.DECK -> if (down) Offset(0f, -hh) to Offset(0f, -1f) else Offset(0f, hh) to Offset(0f, 1f)
            Stairs.Type.L_LANDING -> if (down) Offset(m * hw, -hh + w / 2f) to Offset(m, 0f) else Offset(m * (-hw + w / 2f), hh) to Offset(0f, 1f)
            Stairs.Type.U_LANDING -> if (down) Offset(hw - w / 2f, hh) to Offset(0f, 1f) else Offset(-hw + w / 2f, hh) to Offset(0f, 1f)
            else -> Offset(0f, hh) to Offset(0f, 1f)
        }
        return rotateAbout(st.center + p + out * (18f * inch), st.center, st.rotation)
    }

    /** A stair not inside a room (open to a hall): a light over it and a 3-way switch on the wall where you step on (E3903.3). */
    private fun stairs(rooms: List<Room>, state: CanvasState, b: Builder) {
        val inch = b.inch
        val onLevel = Layers.onActiveLevel(state).filterIsInstance<DrawingElement.Symbol>()
        val walls = onLevel.filter { it.category == PlanSymbols.WALLS }.map { FloorPlan.bounds(it) }
        for (st in onLevel.filter { it.category == PlanSymbols.STAIRS && rooms.none { r -> r.rect.contains(it.center) } }) {
            if (existing(FloorPlan.bounds(st), state, inch).any { Mep.isSwitched(it.symbolName) }) continue
            val light = b.put(Mep.CEILING_LIGHT, FloorPlan.bounds(st).center)
            val c = stairEntry(st, state)
            val stairBox = FloorPlan.bounds(st)
            // The nearest wall face to where you step on (not one the stair itself covers), the device turned so its
            // back is to that wall.
            var best: Triple<Float, Offset, Float>? = null
            for (w in walls) {
                val faces = listOf(
                    Triple(Offset(c.x.coerceIn(w.left, w.right), w.bottom), Offset(0f, 1f), 0f),
                    Triple(Offset(c.x.coerceIn(w.left, w.right), w.top), Offset(0f, -1f), 180f),
                    Triple(Offset(w.right, c.y.coerceIn(w.top, w.bottom)), Offset(1f, 0f), 270f),
                    Triple(Offset(w.left, c.y.coerceIn(w.top, w.bottom)), Offset(-1f, 0f), 90f))
                for ((p, out, rot) in faces) {
                    val d = (p - c).getDistance()
                    // Only a face that looks toward the stair.
                    if ((c - p).x * out.x + (c - p).y * out.y <= 0f) continue
                    if (stairBox.deflate(2f * inch).contains(p + out * (4f * inch))) continue
                    if (best == null || d < best!!.first) best = Triple(d, p + out * (4f * inch), rot)
                }
            }
            best?.let { (_, p, rot) -> val sw = b.put(Mep.SWITCH_3, p, rot); b.legs += SwitchLeg(sw.id, light.id) }
        }
    }

    /** Rooms that never get a smoke/CO alarm: steam and cooking set them off, and closets and garages aren't where code puts them. */
    private val noAlarm = setOf(RoomType.BATH, RoomType.KITCHEN, RoomType.CLOSET, RoomType.PANTRY, RoomType.GARAGE, RoomType.LAUNDRY)

    /** Smoke in each bedroom, smoke/CO outside each sleeping area, and one on the story if none yet. */
    private fun alarms(rooms: List<Room>, state: CanvasState, b: Builder, storyAlarm: Boolean = true) {
        val inch = b.inch
        val placed = mutableListOf<Offset>()
        fun hasAlarm(r: Rect) = existing(r, state, inch).any { it.symbolName == Mep.SMOKE || it.symbolName == Mep.SMOKE_CO } ||
            b.added.any { (it.symbolName == Mep.SMOKE || it.symbolName == Mep.SMOKE_CO) && r.contains(it.center) }
        for (room in rooms.filter { it.type == RoomType.BEDROOM }) {
            val r = room.rect
            if (!hasAlarm(r)) {
                // Just inside the door from the hall (Dan, Nov 27: a fire elsewhere in the house reaches it sooner), on the
                // ceiling 12" in from the wall. Kept at least 36" past a ceiling fan's blade tips (NFPA 72): slid along
                // the wall when the fan is closer.
                val o = Outline(r, inch)
                val doors = doorsOf(r, state)
                val d = doors.firstOrNull { it.otherSide !in setOf(RoomType.BATH, RoomType.CLOSET) } ?: doors.firstOrNull()
                val fan = b.added.firstOrNull { it.symbolName.startsWith("Ceiling Fan") && r.contains(it.center) }
                val clear = fan?.let { it.size.width / 2f + 36f * inch } ?: 0f
                val at = if (d == null) r.center + Offset(24f * inch, 0f) else {
                    val mid = (d.from + d.to) / 2f
                    listOf(0f, 6f, -6f, 12f, -12f, 18f, -18f, 24f, -24f, 36f, -36f, 48f, -48f).map { k ->
                        val (p, inward, _) = o.at(mid + k)
                        p + inward * (12f * inch)
                    }.firstOrNull { p -> r.deflate(4f * inch).contains(p) && (fan == null || (p - fan.center).getDistance() >= clear) }
                        ?: o.at(mid).let { (p, inward, _) -> p + inward * (12f * inch) }
                }
                b.put(Mep.SMOKE, at)
            }
            // Outside the sleeping area: in the room past each bedroom door.
            for (d in doorsOf(r, state)) {
                // Only into the rest of the house (a hall, living room...): never a bath, kitchen, closet or garage (Dan, Nov 27).
                if (d.exterior || d.otherSide in noAlarm || d.otherSide == RoomType.BEDROOM) continue
                val o = Outline(r, inch)
                val (p, inward, _) = o.at((d.from + d.to) / 2f)
                val thick = 6f * inch
                var at = p - inward * (thick + 30f * inch)
                if (placed.any { (it - at).getDistance() < 180f * inch }) continue
                // Not within 3' of a bath door.
                val bathDoors = rooms.filter { it.type == RoomType.BATH }.flatMap { doorsOf(it.rect, state) }.map { Elevation.openingAnchor(it.symbol) }
                bathDoors.firstOrNull { (it - at).getDistance() < 36f * inch }?.let { bd -> val v = at - bd; val l = v.getDistance(); at = bd + (if (l < 0.01f) Offset(36f * inch, 0f) else v / l * (40f * inch)) }
                // And it has to land in such a room (a shallow closet can't send it through into the bath behind).
                val landing = roomAt(at, state)
                if (landing == null || landing.type in noAlarm || landing.type == RoomType.BEDROOM) continue
                b.put(Mep.SMOKE_CO, at)
                placed += at
            }
        }
        if (storyAlarm && b.added.none { it.symbolName == Mep.SMOKE || it.symbolName == Mep.SMOKE_CO } &&
            state.elements.filterIsInstance<DrawingElement.Symbol>().none { (it.symbolName == Mep.SMOKE || it.symbolName == Mep.SMOKE_CO) && it.id in Layers.onActiveLevel(state).map { e -> e.id } }) {
            rooms.filter { it.type !in setOf(RoomType.KITCHEN, RoomType.BATH, RoomType.GARAGE, RoomType.CLOSET, RoomType.PANTRY) }
                .maxByOrNull { it.rect.width * it.rect.height }?.let { b.put(Mep.SMOKE, it.rect.center + Offset(30f * inch, 0f)) }
        }
    }

    /** A plug beside each furnace (E3901.11: within 25' of HVAC equipment). */
    private fun equipment(state: CanvasState, b: Builder) {
        val inch = b.inch
        for (f in Layers.onActiveLevel(state).filterIsInstance<DrawingElement.Symbol>().filter { it.symbolName == Mep.FURNACE }) {
            val r = FloorPlan.areaAt(f.center, state) ?: continue
            if (existing(r, state, inch).any { Mep.isOutlet(it.symbolName) && (it.center - f.center).getDistance() < 300f * inch }) continue
            val o = Outline(r, inch)
            val s = o.along(f.center)
            b.onWall(o, s + 30f, Mep.DUPLEX)
        }
    }

    /** One line for the app's answer: what the button placed. */
    fun summary(before: CanvasState, after: CanvasState): String {
        val ids = before.elements.map { it.id }.toSet()
        val added = after.elements.filterIsInstance<DrawingElement.Symbol>().filter { it.id !in ids }
        fun count(p: (String) -> Boolean) = added.count { p(it.symbolName) }
        val plugs = count { Mep.isOutlet(it) || it == Mep.FLOOR_OUTLET }
        val sw = count { Mep.isSwitch(it) }
        val lights = count { Mep.isSwitched(it) && it != Mep.BATH_FAN && it != Mep.BATH_FAN_LIGHT }
        val fans = count { it == Mep.BATH_FAN || it == Mep.BATH_FAN_LIGHT }
        val alarms = count { it == Mep.SMOKE || it == Mep.SMOKE_CO }
        return "Electrical to code (${before.building.codeEdition.short}): $plugs plugs, $sw switches, $lights lights, $fans bath fans, $alarms smoke/CO alarms."
    }
}
