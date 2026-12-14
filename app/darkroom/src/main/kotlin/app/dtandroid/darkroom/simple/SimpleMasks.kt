// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.simple

import app.dtandroid.darkroom.InstanceKey
import app.dtandroid.darkroom.key
import app.dtandroid.engine.api.ModuleInstance
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Masks in simplified mode (owner, 13 Dec 2026; mockup M2): Lightroom-style masks made of plain darktable instances.
 *
 * A mask named N is the set of instances labelled N (desktop's instance name) that have a mask. The first of them is
 * made by "+ mask": an exposure instance at 0 EV that holds the drawn shapes (the carrier, [carrier]). Every other
 * instance a slider adds inside the mask gets the carrier's mask group as a member of its own mask, so they all share
 * one set of shapes: moving a shape moves the mask of every slider. Styles, presets, copy/paste and full mode see
 * ordinary instances with drawn masks.
 */
object SimpleMasks {
    /** The modules a slider may use inside a mask (the whole photo's white balance, tone mapper, effects stay outside). */
    val SCOPE_OPS = listOf("exposure", "colorbalancergb", "toneequal", "bilat", "hazeremoval", "colorequal", "sharpen", "denoiseprofile")

    /** Priority of a stand-in instance (no real instance has a negative one). */
    const val PHANTOM = -1

    /** The op of the instance that holds a new mask's shapes. */
    const val CARRIER_OP = "exposure"

    private val NOT_MASKS = SimpleSliders.OWN_INSTANCES + SimpleSliders.UNMASKED_INSTANCE

    private fun hasMask(mode: String?) = mode != null && mode != "off" && mode != "uniform"

    /** The masks of the edit, in pipe order of their first instance: names of labelled instances with a mask. */
    fun names(modules: List<ModuleInstance>, maskModes: Map<InstanceKey, String>): List<String> =
        modules.filter { it.op in SCOPE_OPS && it.instanceName.isNotBlank() && it.instanceName !in NOT_MASKS && hasMask(maskModes[it.key]) }
            .sortedBy { it.iopOrder }.map { it.instanceName }.distinct()

    /** The instances of mask [name]. */
    fun members(modules: List<ModuleInstance>, name: String): List<ModuleInstance> =
        modules.filter { it.op in SCOPE_OPS && it.instanceName == name }

    /** The instance whose mask the others share: the exposure instance of the mask, else its first one with a mask. */
    fun carrier(modules: List<ModuleInstance>, maskModes: Map<InstanceKey, String>, name: String): ModuleInstance? {
        val all = members(modules, name).filter { hasMask(maskModes[it.key]) }
        return all.firstOrNull { it.op == CARRIER_OP } ?: all.minByOrNull { it.iopOrder }
    }

    /** A name for a new mask: "mask 1", "mask 2", ... the first not used by an instance. */
    fun nextName(modules: List<ModuleInstance>): String {
        val used = modules.map { it.instanceName }.toSet()
        return generateSequence(1) { it + 1 }.map { "mask $it" }.first { it !in used }
    }

    /**
     * The modules the sliders read inside mask [name]: for each [SCOPE_OPS] module, its instance labelled [name], else
     * a stand-in at the module's defaults ([defaults]), switched off, with priority [PHANTOM].
     */
    fun scoped(modules: List<ModuleInstance>, name: String, defaults: (String) -> JsonObject): List<ModuleInstance> =
        SCOPE_OPS.mapNotNull { op ->
            modules.filter { it.op == op && it.instanceName == name }.minByOrNull { it.priority }
                ?: modules.filter { it.op == op }.minByOrNull { it.priority }?.copy(
                    priority = PHANTOM, instanceName = name, enabled = false, inHistory = false, params = defaults(op))
        }

    /** Fields a new instance inside a mask gets besides the slider's own: exposure does not add the camera's bias again. */
    fun creationExtras(op: String): Map<String, JsonPrimitive> = when (op) {
        "exposure" -> mapOf("compensate_exposure_bias" to JsonPrimitive(false))
        else -> emptyMap()
    }
}
