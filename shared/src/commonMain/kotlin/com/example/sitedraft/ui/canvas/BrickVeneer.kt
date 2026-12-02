package com.example.sitedraft.ui.canvas

/**
 * Masonry veneer in the wall sections: brick and stone (Dan, Nov 28: the wall section didn't show brick on a brick house).
 *
 * Dan's rules: brick always sits on a brick ledge, 4" standard ([Building.BRICK_LEDGE_IN]), and the ledge starts at grade;
 * the mason parges the foundation a little. A brick skirt (wainscot) with siding above is common too. Stone is different:
 * it's adhered to the wall of the house, no air space, 2" to 4" thick; it still gets the 4" ledge at grade (Nov 28).
 *
 * Claude's starting values, for Dan to correct (Nov 28): brick 3 5/8" with a 1" air space, corrugated metal ties every 16"
 * up and 24" along, through-wall flashing at the ledge lapped up the wall with weep holes every 24" in the first course;
 * stone [STONE_IN] thick including its setting bed (Dan: 4"), over lath and a scratch coat, a weep screed at the ledge.
 *
 * Coordinates as the sections use them: x = 0 at the outside face of the framing (outward negative), e = elevation.
 */
object BrickVeneer {
    const val SHEATHING_IN = 0.4375f
    const val AIR_IN = 1f
    const val BRICK_IN = 3.625f
    /** Adhered stone, stone and setting bed (Dan: 2" to 4" thick; drawn 4"). */
    const val STONE_IN = 4f // Dan, Nov 28: draw it 4"
    const val TIE_OC_IN = 16f
    const val FLASH_UP_IN = 8f

    private fun masonry(f: WallFinish?) = f == WallFinish.BRICK || f == WallFinish.STONE

    /** Brick or stone is the house's main finish. */
    fun main(s: BuildingSettings): Boolean = masonry(s.exterior?.main)
    /** A brick or stone wainscot (skirt) under another finish. */
    fun wainscot(s: BuildingSettings): Boolean = !main(s) && masonry(s.exterior?.wainscot)
    fun any(s: BuildingSettings): Boolean = main(s) || wainscot(s)
    /** Which masonry: the main finish's, else the skirt's. */
    fun material(s: BuildingSettings): WallFinish? = when {
        main(s) -> s.exterior?.main
        wainscot(s) -> s.exterior?.wainscot
        else -> null
    }
    fun isStone(s: BuildingSettings): Boolean = material(s) == WallFinish.STONE

    /** The veneer's inside face (the air space's outer side for brick; the wrap for stone) and outside face. */
    fun innerX(s: BuildingSettings): Float = if (isStone(s)) -(SHEATHING_IN + 0.15f) else -(SHEATHING_IN + AIR_IN)
    fun outerX(s: BuildingSettings): Float = innerX(s) - (if (isStone(s)) STONE_IN else BRICK_IN)

    fun courseIn(s: BuildingSettings): Float {
        val e = s.exterior
        val v = if (main(s)) e?.mainIn else e?.wainscotIn
        return (v ?: (material(s) ?: WallFinish.BRICK).defaultIn).coerceAtLeast(1f)
    }

    /** The skirt's top, under its sill, above the top of the foundation, inches (the sill's top is at the wainscot height). */
    fun wainscotTopAboveFoundation(s: BuildingSettings): Float =
        (s.exterior?.wainscotHeightIn ?: 36f) - (s.exterior?.wainscotSillIn ?: 0f)

    interface Pen {
        fun box(x1: Float, e1: Float, x2: Float, e2: Float, ink: Shower.Ink)
        fun seg(x1: Float, e1: Float, x2: Float, e2: Float, ink: Shower.Ink)
        fun path(points: List<Pair<Float, Float>>, ink: Shower.Ink)
        fun label(text: String, x: Float, e: Float)
    }

    /**
     * Draws the veneer from [bottomE] up to [topE]: brick courses and ties across the air space, or adhered stone; when
     * [ledgeAtBottom], the flashing (brick) or weep screed (stone) on the ledge. A skirt gets its sill on top. Returns
     * where the finish above starts (the sill's top), or [topE].
     */
    fun draw(s: BuildingSettings, bottomE: Float, topE: Float, ledgeAtBottom: Boolean, sillOnTop: Boolean, pen: Pen, labels: Boolean = true): Float {
        if (topE <= bottomE + 0.5f) return topE
        val stone = isStone(s)
        val inner = innerX(s)
        val outer = outerX(s)
        pen.box(outer, bottomE, inner, topE, Shower.Ink.LINE)
        val c = courseIn(s)
        var e = bottomE + c
        var n = 0
        if (stone) {
            // Stones of uneven height: a joint across most of the face each course, alternating the side it starts from.
            while (e < topE - 0.2f && n < 200) {
                val jag = if (n % 2 == 0) 0.6f else -0.6f
                pen.path(listOf(outer to e, (outer + inner) / 2f to e + jag, inner to e), Shower.Ink.FAINT)
                e += c; n++
            }
            // The setting bed and scratch coat against the wall.
            pen.seg(inner - 0.75f, bottomE, inner - 0.75f, topE, Shower.Ink.FAINT_DASHED)
        } else {
            while (e < topE - 0.2f && n < 400) { pen.seg(outer, e, inner, e, Shower.Ink.FAINT); e += c; n++ }
            // Ties: from the sheathing across the air space into a mortar joint.
            var t = bottomE + TIE_OC_IN
            n = 0
            while (t < topE - 2f && n < 100) { pen.seg(-SHEATHING_IN, t, inner - BRICK_IN * 0.5f, t, Shower.Ink.ACCENT); t += TIE_OC_IN; n++ }
        }
        val mid = (bottomE + topE) / 2f
        if (labels) {
            if (stone) {
                pen.label("${formatInches(STONE_IN)}\" ADHERED STONE VENEER, NO AIR SPACE", outer, minOf(topE - 3f, mid + 6f))
                pen.label("MORTAR SETTING BED, SCRATCH COAT, LATH OVER 2 LAYERS WRB", inner - 0.75f, minOf(topE - 6f, mid))
            } else {
                pen.label("BRICK VENEER", outer, minOf(topE - 3f, mid + 6f))
                pen.label("1\" AIR SPACE", inner + AIR_IN / 2f, minOf(topE - 6f, mid))
                if (topE - bottomE > TIE_OC_IN + 2f) pen.label("CORR. METAL BRICK TIES @ 16\" O.C. VERT., 24\" O.C. HORIZ.", inner, bottomE + TIE_OC_IN)
            }
        }
        if (ledgeAtBottom) {
            if (stone) {
                // A weep screed at the base, on the ledge.
                pen.path(listOf(-0.1f to bottomE + 3.5f, -0.1f to bottomE + 0.1f, outer - 0.5f to bottomE + 0.1f, outer - 0.5f to bottomE + 0.6f), Shower.Ink.ACCENT)
                pen.label("WEEP SCREED ON LEDGE", outer, bottomE + c / 4f)
            } else {
                // Through-wall flashing: up the wall behind, across the ledge under the first course, out past the face with a drip.
                pen.path(listOf(
                    -0.1f to bottomE + FLASH_UP_IN, -0.1f to bottomE + 0.1f,
                    outer - 0.5f to bottomE + 0.1f, outer - 0.75f to bottomE - 0.4f
                ), Shower.Ink.ACCENT)
                pen.label("THROUGH-WALL FLASHING, WEEP HOLES @ 24\" O.C. AT FIRST COURSE", outer, bottomE + c / 2f)
            }
        }
        val sill = s.exterior?.wainscotSillIn ?: 0f
        if (sillOnTop && sill > 0f) {
            pen.box(outer - 0.75f, topE, -SHEATHING_IN - 0.15f, topE + sill, Shower.Ink.LINE)
            pen.label("STONE SILL", outer - 0.75f, topE + sill / 2f)
            return topE + sill
        }
        return topE
    }
}
