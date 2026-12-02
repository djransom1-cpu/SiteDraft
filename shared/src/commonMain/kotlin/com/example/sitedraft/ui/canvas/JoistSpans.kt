package com.example.sitedraft.ui.canvas

/**
 * Floor joist spans from the 2015 IRC Table R502.3.1(2) (Michigan's code in force: the 2015 Michigan Residential Code
 * uses it), residential living areas, 40 psf live load, L/360 (Dan, Nov 28). The #2 grades of the four common species,
 * checked number by number against two published copies of the 2015 table (ICC's own and the 2015 Seattle Residential
 * Code), Doug fir-larch also against a third. One cell differed between them (southern pine #2, 2x12 at 19.2" o.c.,
 * 20 psf dead: 13-6 / 13-9): the shorter is used.
 *
 * Dead load 10 or 20 psf columns; a dead load over 20 is beyond the table (an engineer, or the AWC span tables).
 */
object JoistSpans {
    val SPECIES = listOf("Douglas fir-larch #2", "Hem-fir #2", "Southern pine #2", "Spruce-pine-fir #2")
    const val DEFAULT = "Douglas fir-larch #2"
    val SPACINGS = listOf(12f, 16f, 19.2f, 24f)
    val SIZES = listOf("2x6", "2x8", "2x10", "2x12")

    // species -> spacing row -> "2x6 2x8 2x10 2x12 @10 | 2x6 2x8 2x10 2x12 @20" in feet-inches.
    private val table: Map<String, List<String>> = mapOf(
        "Douglas fir-larch #2" to listOf(
            "10-9 14-2 18-0 20-11 | 10-8 13-6 16-5 19-1",
            "9-9 12-9 15-7 18-1 | 9-3 11-8 14-3 16-6",
            "9-2 11-8 14-3 16-6 | 8-5 10-8 13-0 15-1",
            "8-3 10-5 12-9 14-9 | 7-6 9-6 11-8 13-6"),
        "Hem-fir #2" to listOf(
            "10-0 13-2 16-10 20-4 | 10-0 13-1 16-0 18-6",
            "9-1 12-0 15-2 17-7 | 8-11 11-4 13-10 16-1",
            "8-7 11-3 13-10 16-1 | 8-2 10-4 12-8 14-8",
            "7-11 10-2 12-5 14-4 | 7-4 9-3 11-4 13-1"),
        "Southern pine #2" to listOf(
            "10-3 13-6 16-2 19-1 | 9-10 12-6 14-9 17-5",
            "9-4 11-10 14-0 16-6 | 8-6 10-10 12-10 15-1",
            "8-6 10-10 12-10 15-1 | 7-9 9-10 11-8 13-6",
            "7-7 9-8 11-5 13-6 | 7-0 8-10 10-5 12-4"),
        "Spruce-pine-fir #2" to listOf(
            "10-3 13-6 17-3 20-7 | 10-3 13-3 16-3 18-10",
            "9-4 12-3 15-5 17-10 | 9-1 11-6 14-1 16-3",
            "8-9 11-6 14-1 16-3 | 8-3 10-6 12-10 14-10",
            "8-1 10-3 12-7 14-7 | 7-5 9-5 11-6 13-4")
    )

    private fun inches(fi: String): Float { val (f, i) = fi.split("-"); return f.toFloat() * 12f + i.toFloat() }

    /** The table's max span, inches; null off the table (unknown species, spacing or size, dead load over 20). */
    fun maxSpanIn(species: String, size: String, spacingIn: Float, deadPsf: Float): Float? {
        val rows = table[species] ?: return null
        val r = SPACINGS.indexOfFirst { kotlin.math.abs(it - spacingIn) < 0.05f }.takeIf { it >= 0 } ?: return null
        val c = SIZES.indexOf(size).takeIf { it >= 0 } ?: return null
        if (deadPsf > 20f) return null
        val half = rows[r].split("|")[if (deadPsf <= 10f) 0 else 1].trim().split(" ")
        return inches(half[c])
    }

    /** The smallest size that spans [spanIn], or null when even a 2x12 won't. */
    fun smallestFor(species: String, spanIn: Float, spacingIn: Float, deadPsf: Float): String? =
        SIZES.firstOrNull { (maxSpanIn(species, it, spacingIn, deadPsf) ?: 0f) >= spanIn - 0.01f }
}
