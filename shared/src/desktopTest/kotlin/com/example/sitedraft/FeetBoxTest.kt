package com.example.sitedraft

import com.example.sitedraft.ui.canvas.parseFeet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The Properties feet box (Nov 28, Dan: typing 10' read as nothing and shrank the guard rail). */
class FeetBoxTest {
    @Test fun `feet box takes the foot mark`() {
        assertEquals(10f, parseFeet("10")!!, 1e-4f)
        assertEquals(10f, parseFeet("10'")!!, 1e-4f)
        assertEquals(10f, parseFeet("10 ft")!!, 1e-4f)
        assertEquals(10.5f, parseFeet("10'6\"")!!, 1e-4f)
        assertNull(parseFeet("ten"))
    }
}
