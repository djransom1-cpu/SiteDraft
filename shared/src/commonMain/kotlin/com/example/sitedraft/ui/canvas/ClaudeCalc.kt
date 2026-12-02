package com.example.sitedraft.ui.canvas

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Beam and post options for Claude (connector beam_options, Nov 28): the app's own beam engine ([StructuralDesign],
 * from the Structural Engineering Suite) run on the open project with changed choices, without saving anything. Not an
 * app event: the bridge answers a lone `StructureOptions` action with the calc rows for the choices asked, and the
 * beam and posts the engine picks at each post spacing from 8' to 16'.
 */
object ClaudeCalc {
    const val ACTION = "StructureOptions"

    /** A lone StructureOptions action: its args (maybe empty), else null. */
    fun asked(actions: String): JsonObject? = runCatching {
        val list = Json.parseToJsonElement(actions) as? JsonArray ?: return null
        val one = list.singleOrNull() as? JsonObject ?: return null
        if ((one["action"] as? JsonPrimitive)?.content != ACTION) return null
        one["args"] as? JsonObject ?: JsonObject(emptyMap())
    }.getOrNull()

    /** The project's structure with [args] applied: postSpacingFt, beamShape ("" = the engine picks), w8Only, standardPosts, maxTotalDeflectionIn. */
    fun withChoices(state: CanvasState, args: JsonObject): CanvasState {
        var sp = state.building.structure
        fun num(k: String) = (args[k] as? JsonPrimitive)?.floatOrNull
        fun bool(k: String) = (args[k] as? JsonPrimitive)?.booleanOrNull
        num("postSpacingFt")?.let { sp = sp.copy(postSpacingFt = it.coerceIn(4f, 30f), standardPosts = false) }
        bool("standardPosts")?.let { sp = sp.copy(standardPosts = it) }
        bool("w8Only")?.let { sp = sp.copy(w8Only = it) }
        num("maxTotalDeflectionIn")?.let { sp = sp.copy(maxTotalDeflectionIn = it.coerceAtLeast(0f)) }
        (args["beamShape"] as? JsonPrimitive)?.content?.let { sp = sp.copy(beamShape = it.trim().ifEmpty { null }) }
        return state.copy(building = state.building.copy(structure = sp))
    }

    fun run(state: CanvasState, args: JsonObject): JsonObject {
        val st = withChoices(state, args)
        return buildJsonObject {
            put("project", state.projectName)
            put("saved", false)
            putJsonArray("asAsked") { for ((k, v) in StructuralDesign.rows(st)) addJsonObject { put("item", k); put("value", v) } }
            putJsonArray("bySpacing") {
                for (ft in listOf(8f, 10f, 12f, 14f, 16f)) {
                    val trial = withChoices(st, buildJsonObject { put("postSpacingFt", ft); put("beamShape", "") })
                    val b = StructuralDesign.design(trial)?.beams?.firstOrNull()
                    addJsonObject {
                        put("postsNoMoreThanFt", ft)
                        if (b == null) put("beam", "none needed") else {
                            put("beam", b.shape?.name ?: "none passes")
                            put("spans", b.spans); put("interiorPosts", (b.spans - 1).coerceAtLeast(0))
                            put("postKips", (b.postLoadKips * 10).toLong() / 10.0)
                            b.post?.let { put("post", it.name) }
                            put("padIn", b.padIn)
                        }
                    }
                }
            }
        }
    }
}
