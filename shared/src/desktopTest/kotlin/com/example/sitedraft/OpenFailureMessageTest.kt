package com.example.sitedraft

import androidx.compose.ui.graphics.drawscope.DrawScope
import com.example.sitedraft.platform.InMemoryPrefs
import com.example.sitedraft.platform.InMemoryStorage
import com.example.sitedraft.platform.KeyValuePrefs
import com.example.sitedraft.platform.PageSpec
import com.example.sitedraft.platform.Platform
import com.example.sitedraft.platform.ProjectStorage
import com.example.sitedraft.ui.canvas.CanvasState
import com.example.sitedraft.ui.canvas.DrawingManager
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Dan, Dec 2: the installed (older) app did nothing at all when he opened a project a newer version
 * had saved. Now it says so on screen.
 */
class OpenFailureMessageTest {
    private class Host : Platform {
        override val name = "test"
        override val storage: ProjectStorage = InMemoryStorage()
        override val prefs: KeyValuePrefs = InMemoryPrefs()
        val toasts = mutableListOf<String>()
        override fun toast(message: String) { toasts += message }
        override fun exportPage(fileName: String, page: PageSpec, draw: DrawScope.() -> Unit): String? = null
        override fun exportText(fileName: String, text: String): String? = null
    }

    @Test
    fun `a project this version can't read says so`() {
        val host = Host()
        // Not a project this app can decode (as a newer version's file can be).
        host.storage.write("project_Practice_House.json", """{"elements": 7}""")
        val m = DrawingManager(host)
        Thread.sleep(300) // the launch restore runs first
        host.toasts.clear()
        m.loadProjectByName("Practice House")
        assertTrue("message shown: ${host.toasts}", host.toasts.any {
            it.startsWith("Couldn't open Practice House.") && "newer version" in it
        })
    }

    @Test
    fun `a project whose file is missing says so`() {
        val host = Host()
        val m = DrawingManager(host)
        Thread.sleep(300)
        host.toasts.clear()
        m.loadProjectByName("Gone")
        assertTrue("message shown: ${host.toasts}", host.toasts.any { it.startsWith("Couldn't open Gone") })
    }

    @Test
    fun `a good project opens with no message`() {
        val host = Host()
        val st = CanvasState(projectName = "Fine")
        host.storage.write("project_Fine.json", Json { ignoreUnknownKeys = true }.encodeToString(CanvasState.serializer(), st))
        val m = DrawingManager(host)
        Thread.sleep(300)
        host.toasts.clear()
        m.loadProjectByName("Fine")
        assertEquals("Fine", m.state.value.projectName)
        assertTrue("no failure message: ${host.toasts}", host.toasts.none { it.startsWith("Couldn't open") })
    }
}
