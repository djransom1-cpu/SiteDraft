package com.example.sitedraft.ui.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect

/**
 * The header detail (Dan, Nov 28), for the S structural detail sheet: a cut through the wall at a door or window head,
 * one for each wall:
 *  - 2x4 wall: (2) 2x plies with 1/2" plywood between (3-1/2")
 *  - 2x6 wall: (2) 2x plies and a 2x ripped to 2-1/2" nailed to them (5-1/2")
 * under the double top plate. The plies' depth is sized for the span (door/window schedule); a 2x10 is drawn.
 * Cut lumber gets an X corner to corner (Dan's drafting convention).
 *
 * Real inches: x across the wall; y = minus the height above the bottom of the header.
 */
object HeaderDetail {
    private const val NOTE_GAP_IN = 16f
    private const val DEPTH_IN = 9.25f          // a 2x10 drawn; sized for the span
    private const val GAP_IN = 30f              // between the two headers

    fun geometry(state: CanvasState): DetailKit.Geometry {
        val parts = mutableListOf<Shower.Part>()
        val notes = mutableListOf<DetailKit.Note>()
        fun pt(x: Float, e: Float) = Offset(x, -e)
        fun rect(x1: Float, e1: Float, x2: Float, e2: Float, ink: Shower.Ink = Shower.Ink.LINE) =
            parts.add(Shower.Part.Poly(listOf(pt(x1, e1), pt(x2, e1), pt(x2, e2), pt(x1, e2)), true, ink))
        fun line(x1: Float, e1: Float, x2: Float, e2: Float, ink: Shower.Ink = Shower.Ink.THIN) = parts.add(Shower.Part.Seg(pt(x1, e1), pt(x2, e2), ink))
        fun cut(x1: Float, e1: Float, x2: Float, e2: Float) { rect(x1, e1, x2, e2); line(x1, e1, x2, e2); line(x1, e2, x2, e1) }
        fun note(text: String, x: Float, e: Float, left: Boolean) { notes += DetailKit.Note(text, pt(x, e), left) }
        fun title(text: String, x: Float) { parts.add(Shower.Part.Label(text, pt(x, -4f), 1.6f, Shower.Ink.LINE)) }

        val d = DEPTH_IN
        // ---- 2x4 wall: ply, 1/2" plywood, ply ----
        val a = 0f
        cut(a, 0f, a + 1.5f, d); rect(a + 1.5f, 0f, a + 2f, d, Shower.Ink.THIN); cut(a + 2f, 0f, a + 3.5f, d)
        cut(a, d, a + 3.5f, d + 1.5f); cut(a, d + 1.5f, a + 3.5f, d + 3f)
        note("(2) 2x10 HEADER PLIES (SIZED FOR THE SPAN)", a, d * 0.7f, true)
        note("1/2\" PLYWOOD BETWEEN, GLUED AND NAILED", a + 1.75f, d * 0.35f, true)
        note("DOUBLE TOP PLATE", a, d + 1.5f, true)
        title("2x4 WALL (3-1/2\")", a + 1.75f)
        // ---- 2x6 wall: ply, ply, 2x ripped to 2-1/2" ----
        val b = a + 3.5f + GAP_IN
        cut(b, 0f, b + 1.5f, d); cut(b + 1.5f, 0f, b + 3f, d); cut(b + 3f, 0f, b + 5.5f, d)
        cut(b, d, b + 5.5f, d + 1.5f); cut(b, d + 1.5f, b + 5.5f, d + 3f)
        note("(2) 2x10 HEADER PLIES (SIZED FOR THE SPAN)", b + 5.5f, d * 0.7f, false)
        note("2x RIPPED TO 2-1/2\", NAILED TO THE PLIES", b + 5.5f, d * 0.35f, false)
        note("DOUBLE TOP PLATE", b + 5.5f, d + 1.5f, false)
        title("2x6 WALL (5-1/2\")", b + 2.75f)
        note("HEADERS BEAR ON JACK STUDS, KING STUD EACH SIDE; SIZE PER SPAN (DOOR / WINDOW SCHEDULE)", a + 1.75f, -2f, true)

        val leftCol = a - 4f
        val rightCol = b + 5.5f + 4f
        val extent = Rect(leftCol - NOTE_GAP_IN - 52f, -(d + 3f + 6f), rightCol + NOTE_GAP_IN + 52f, 8f)
        return DetailKit.Geometry(parts, notes, extent, leftCol, rightCol)
    }
}
