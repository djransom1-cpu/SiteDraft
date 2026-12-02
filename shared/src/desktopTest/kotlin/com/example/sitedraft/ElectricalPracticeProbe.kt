package com.example.sitedraft

import com.example.sitedraft.ui.canvas.CanvasState
import com.example.sitedraft.ui.canvas.ClaudePicture
import com.example.sitedraft.ui.canvas.ElectricalCode
import com.example.sitedraft.ui.canvas.inchesToPx
import kotlinx.serialization.json.Json
import org.junit.Test
import java.io.File

/**
 * Not a check: Whole floor on a copy of Dan's Practice House (read from his Documents, never written), pictured to
 * build/electrical-practice-house.png for a look by eye. Skipped when the file isn't on this computer.
 */
class ElectricalPracticeProbe {
    @Test
    fun `picture Whole floor on Practice House`() {
        val f = File(System.getProperty("user.home"), "Documents/SiteDraft/project_Practice_House_Project.json")
        if (!f.exists()) return
        val st = Json { ignoreUnknownKeys = true }.decodeFromString(CanvasState.serializer(), f.readText())
        val inch = st.inchesToPx(1f)
        val rooms = ElectricalCode.rooms(st)
        val report = StringBuilder()
        for (r in rooms) report.appendLine("${r.name} [${r.type}] main ${r.rect.left / inch},${r.rect.top / inch} ${r.rect.width / inch}x${r.rect.height / inch}" +
            r.parts.joinToString("") { " + part ${it.left / inch},${it.top / inch} ${it.width / inch}x${it.height / inch}" })
        val out = ElectricalCode.apply(st)
        report.appendLine(ElectricalCode.summary(st, out))
        ElectricalCode.lastNotes.forEach { report.appendLine(it) }
        File("build/electrical-practice-house.txt").writeText(report.toString())
        File("build/electrical-practice-house.png").writeBytes(ClaudePicture.render(out, "plan", 9000).png)
    }
}
