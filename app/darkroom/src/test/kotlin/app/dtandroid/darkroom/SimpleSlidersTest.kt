// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.simple.MixerColour
import app.dtandroid.darkroom.simple.Planck
import app.dtandroid.darkroom.simple.SimpleGroup
import app.dtandroid.darkroom.simple.SimpleInput
import app.dtandroid.darkroom.simple.SimpleSliders
import app.dtandroid.darkroom.simple.SimpleState
import app.dtandroid.darkroom.simple.SimpleWrite
import app.dtandroid.engine.api.EnginePaths
import app.dtandroid.engine.api.ModuleInstance
import app.dtandroid.engine.api.paramAt
import app.dtandroid.engine.fake.FakeEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs
import kotlin.math.pow

/** Simplified mode (owner, 13 Dec 2026): the sliders read the modules and write them back, both ways. */
class SimpleSlidersTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun module(op: String, enabled: Boolean, vararg fields: Pair<String, Any>, priority: Int = 0) = ModuleInstance(
        op = op, name = op, priority = priority, instanceName = "", iopOrder = 100, enabled = enabled, canSwitch = true,
        defaultEnabled = false, hidden = false, deprecated = false, oneInstance = false, supportsBlending = true, version = 1,
        inHistory = enabled, params = JsonObject(fields.associate { (k, v) ->
            k to when (v) { is String -> JsonPrimitive(v); is Number -> JsonPrimitive(v.toDouble()); else -> JsonPrimitive(v.toString()) }
        }),
    )

    private fun zeroBands(enabled: Boolean = true, vararg bands: Double) =
        module("toneequal", enabled, *SimpleSliders.BANDS.mapIndexed { i, b -> b to (bands.getOrNull(i) ?: 0.0) }.toTypedArray())

    /** The writes applied to [m]'s fields (Params only). */
    private fun apply(m: ModuleInstance, ws: List<SimpleWrite>): ModuleInstance {
        var p = m.params
        var on = m.enabled
        for (w in ws) when (w) {
            is SimpleWrite.Params -> { p = JsonObject(p + w.values); on = true }
            is SimpleWrite.Enable -> on = w.on
            is SimpleWrite.Action -> {}
            is SimpleWrite.Instance -> {}
        }
        return m.copy(params = p, enabled = on)
    }

    private fun near(expected: Double, actual: Double, tol: Double = 1e-6) =
        assertTrue("expected $expected, got $actual", abs(expected - actual) <= tol)

    @Test fun slidersAreUniqueAndEveryGroupHasSome() {
        assertEquals(SimpleSliders.all.size, SimpleSliders.all.map { it.key }.toSet().size)
        assertEquals(SimpleSliders.all.indices.toList(), SimpleSliders.all.map { it.id })
        for (g in SimpleGroup.entries) assertTrue(g.name, SimpleSliders.of(g).isNotEmpty())
    }

    @Test fun toneSlidersRoundTripAndKeepEachOther() {
        var te = zeroBands()
        val hl = SimpleSliders.byKey("highlights")
        val sh = SimpleSliders.byKey("shadows")
        te = apply(te, hl.write(SimpleInput(listOf(te)), -35.0))
        te = apply(te, sh.write(SimpleInput(listOf(te)), 28.0))
        val inp = SimpleInput(listOf(te))
        near(-35.0, hl.read(inp).value, 1e-6)
        near(28.0, sh.read(inp).value, 1e-6)
        near(0.0, SimpleSliders.byKey("whites").read(inp).value, 1e-6)
        assertEquals(SimpleState.EXACT, hl.read(inp).state)
    }

    @Test fun aPresetShapeIsCustomAndAMoveKeepsItsLeftover() {
        // a shape no mix of the five sliders makes (a single band raised)
        val bands = doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0).also { it[1] = 0.8 }
        val te = zeroBands(true, *bands)
        val sh = SimpleSliders.byKey("shadows")
        assertEquals(SimpleState.CUSTOM, sh.read(SimpleInput(listOf(te))).state)
        val before = SimpleSliders.toneFit(bands)
        val moved = apply(te, sh.write(SimpleInput(listOf(te)), sh.read(SimpleInput(listOf(te))).value + 20.0))
        val after = SimpleSliders.BANDS.map { (moved.params[it] as JsonPrimitive).doubleOrNull!! }.toDoubleArray()
        // the leftover (bands minus the fitted sliders) is the same before and after the move
        val fitA = SimpleSliders.toneFit(after)
        near(before.second, fitA.second, 1e-6)
        near(before.first[1] + 0.2, fitA.first[1], 1e-6)
    }

    @Test fun contrastFollowsTheToneMapperThatIsOn() {
        val c = SimpleSliders.byKey("contrast")
        val sig = module("sigmoid", true, "middle_grey_contrast" to 3.0)
        near(100.0, c.read(SimpleInput(listOf(sig))).value)
        val w = c.write(SimpleInput(listOf(sig)), 0.0).single() as SimpleWrite.Params
        near(1.5, (w.values["middle_grey_contrast"] as JsonPrimitive).doubleOrNull!!)
        val agx = module("agx", true, "curve_contrast_around_pivot" to 3.0)
        near(0.0, c.read(SimpleInput(listOf(agx))).value)
        assertEquals(SimpleState.LOCKED, c.read(SimpleInput(listOf(sig, agx))).state)
        assertTrue(c.write(SimpleInput(listOf(sig, agx)), 10.0).isEmpty())
    }

    @Test fun contrastIsSpektrafilmsPrintContrastWhenItIsOn() {
        val sf = module("spektrafilm", true, "print_contrast" to 1.0)
        val sg = module("sigmoid", true, "middle_grey_contrast" to 1.5)
        val ct = SimpleSliders.byKey("contrast")
        val inp = SimpleInput(listOf(sg, sf))
        near(0.0, ct.read(inp).value)
        assertEquals(SimpleState.EXACT, ct.read(inp).state)
        val w = ct.write(inp, 100.0).single() as SimpleWrite.Params
        assertEquals("spektrafilm", w.op)
        near(2.0, (w.values["print_contrast"] as JsonPrimitive).doubleOrNull!!)
        // spektrafilm off: sigmoid again
        assertEquals("sigmoid", (ct.write(SimpleInput(listOf(sg, sf.copy(enabled = false))), 50.0).single() as SimpleWrite.Params).op)
    }

    @Test fun filmGroupShowsWhileSpektrafilmIsOnAndDrivesItsControls() {
        val sf = module("spektrafilm", true, "print_exposure_ev" to 0.5, "halation_on" to true, "halation_amount" to 1.0,
            "grain_on" to true, "grain_amount" to 2.0)
        val gr = module("grain", false, "strength" to 0.0, "scale" to 7.5)
        val on = SimpleInput(listOf(sf, gr))
        val off = SimpleInput(listOf(sf.copy(enabled = false), gr))
        val layout = app.dtandroid.darkroom.simple.SimpleLayouts.builtin
        // owner, 20 Dec 2026: the tone mapper group (was film) comes first
        val film = layout.groups.indexOfFirst { it.name == "tone mapper" }
        assertEquals(0, film)
        assertTrue(film in app.dtandroid.darkroom.simple.SimpleLayouts.shown(layout, on))
        // shown while no tone mapper is on too (the choice is there); not inside a mask
        assertTrue(film in app.dtandroid.darkroom.simple.SimpleLayouts.shown(layout, off))
        assertTrue(film !in app.dtandroid.darkroom.simple.SimpleLayouts.shown(layout, SimpleInput(listOf(sf, gr), scope = "mask 1")))
        // spektrafilm's sliders show while it is the tone mapper, the white point only with AgX or filmic rgb
        assertTrue(SimpleSliders.byKey("film_print_exposure").shownIf(on))
        assertTrue(!SimpleSliders.byKey("film_print_exposure").shownIf(off))
        assertTrue(!SimpleSliders.byKey("tone_white").shownIf(on))
        near(0.5, SimpleSliders.byKey("film_print_exposure").read(on).value)
        near(50.0, SimpleSliders.byKey("film_halation").read(on).value)
        near(100.0, SimpleSliders.byKey("film_grain").read(on).value)
        // 0 switches halation off; 25 is half darktable's strength
        assertEquals(JsonPrimitive(false), (SimpleSliders.byKey("film_halation").write(on, 0.0).single() as SimpleWrite.Params).values["halation_on"])
        val h = SimpleSliders.byKey("film_halation").write(on, 25.0).single() as SimpleWrite.Params
        near(0.5, (h.values["halation_amount"] as JsonPrimitive).doubleOrNull!!)
        // the effects group's grain is spektrafilm's grain while it is on, grain size is locked
        val g = SimpleSliders.byKey("grain")
        near(100.0, g.read(on).value)
        assertEquals("spektrafilm", (g.write(on, 40.0).single() as SimpleWrite.Params).op)
        assertEquals(SimpleState.LOCKED, SimpleSliders.byKey("grain_size").read(on).state)
        // spektrafilm off: the grain module again
        assertEquals("grain", (g.write(off, 40.0).single() as SimpleWrite.Params).op)
    }

    @Test fun amountModulesReadZeroWhenOffAndSwitchOffAtZero() {
        val cl = SimpleSliders.byKey("clarity")
        val off = module("bilat", false, "detail" to 0.25)
        near(0.0, cl.read(SimpleInput(listOf(off))).value)
        val on = module("bilat", true, "detail" to 0.25)
        near(25.0, cl.read(SimpleInput(listOf(on))).value)
        assertEquals(listOf<SimpleWrite>(SimpleWrite.Enable("bilat", 0, false)), cl.write(SimpleInput(listOf(on)), 0.0))
        val w = cl.write(SimpleInput(listOf(off)), 40.0).single() as SimpleWrite.Params
        near(0.4, (w.values["detail"] as JsonPrimitive).doubleOrNull!!)
    }

    @Test fun aMaskedInstanceIsLeftAloneAndTheSliderAddsItsOwn() {
        val cb = module("colorbalancergb", true, "vibrance" to 0.2)
        val key = InstanceKey("colorbalancergb", 0)
        val inp = SimpleInput(listOf(cb), maskModes = mapOf(key to "drawn"))
        val vib = SimpleSliders.byKey("vibrance")
        assertEquals(SimpleState.OFF, vib.read(inp).state)
        val w = vib.write(inp, 50.0).single() as SimpleWrite.Instance
        assertEquals(SimpleSliders.UNMASKED_INSTANCE, w.name)
        near(0.5, (w.values["vibrance"] as JsonPrimitive).doubleOrNull!!)
        // blending without a mask (opacity, blend mode) is not a mask
        near(20.0, vib.read(SimpleInput(listOf(cb), maskModes = mapOf(key to "uniform"))).value)
        assertTrue(vib.write(SimpleInput(listOf(cb), maskModes = mapOf(key to "uniform")), 50.0).single() is SimpleWrite.Params)
        // an unmasked later instance is the slider's; the masked first one is never written
        val cb1 = module("colorbalancergb", true, "vibrance" to -0.1, priority = 1)
        val two = SimpleInput(listOf(cb, cb1), maskModes = mapOf(key to "drawn"))
        near(-10.0, vib.read(two).value)
        assertEquals(1, (vib.write(two, 30.0).single() as SimpleWrite.Params).priority)
    }

    @Test fun exposureWithAMaskAddsAnInstanceAsOneUndoStep() = runBlocking<Unit> {
        val c = controller()
        val ex = SimpleSliders.byKey("exposure")
        val first = c.state.value.modules.first { it.op == "exposure" }
        c.engineRead { e -> e.blendSet("exposure", first.priority, mapOf("masks" to JsonPrimitive("drawn"))) }
        c.simpleSet(SimpleSliders.byKey("vibrance"), 10.0) // any change reads the modules and their masks again
        assertEquals("drawn", c.state.value.maskModes[first.key])
        assertEquals(SimpleState.OFF, ex.read(c.simpleInput(c.state.value)).state)
        c.simpleSet(ex, 1.0)
        val made = c.state.value.modules.filter { it.op == "exposure" && it.instanceName == SimpleSliders.UNMASKED_INSTANCE }
        assertEquals(1, made.size)
        near(1.0, ex.read(c.simpleInput(c.state.value)).value, 1e-6)
        assertEquals(first.params, c.state.value.modules.first { it.key == first.key }.params)
        // a second move writes the same instance
        c.simpleSet(ex, 0.5)
        assertEquals(1, c.state.value.modules.count { it.op == "exposure" && it.instanceName == SimpleSliders.UNMASKED_INSTANCE })
        c.undo(); c.undo()
        assertEquals(0, c.state.value.modules.count { it.op == "exposure" && it.instanceName == SimpleSliders.UNMASKED_INSTANCE })
    }

    @Test fun mixerSlidersRoundTripOnTheChosenColour() {
        var ce = module("colorequal", true, "hue_blue" to 0.0, "sat_blue" to 1.0, "bright_blue" to 1.0, "hue_red" to 0.0)
        val hue = SimpleSliders.byKey("mixer_hue")
        val lum = SimpleSliders.byKey("mixer_luminance")
        val blue = SimpleInput(listOf(ce), colour = MixerColour.BLUE)
        ce = apply(ce, hue.write(blue, 50.0))
        ce = apply(ce, lum.write(SimpleInput(listOf(ce), colour = MixerColour.BLUE), -40.0))
        near(15.0, (ce.params["hue_blue"] as JsonPrimitive).doubleOrNull!!)
        near(2.0.pow(-0.4), (ce.params["bright_blue"] as JsonPrimitive).doubleOrNull!!)
        near(50.0, hue.read(SimpleInput(listOf(ce), colour = MixerColour.BLUE)).value)
        near(-40.0, lum.read(SimpleInput(listOf(ce), colour = MixerColour.BLUE)).value)
        near(0.0, hue.read(SimpleInput(listOf(ce), colour = MixerColour.RED)).value)
    }

    @Test fun balanceAndBlendingComeBackFromTheWeights() {
        for (b in listOf(-0.6, 0.0, 0.3)) for (k in listOf(0.2, 0.5, 0.7)) {
            val (ws, wh) = SimpleSliders.weights(b, k)
            val (b2, k2) = SimpleSliders.balanceBlending(ws, wh)
            near(b, b2, 1e-9); near(k, k2, 1e-9)
        }
        val cb = module("colorbalancergb", true, "shadows_weight" to 1.0, "highlights_weight" to 1.0)
        near(0.0, SimpleSliders.byKey("grading_balance").read(SimpleInput(listOf(cb))).value)
        near(50.0, SimpleSliders.byKey("grading_blending").read(SimpleInput(listOf(cb))).value)
    }

    @Test fun temperatureAndDuvRoundTrip() {
        for (t in listOf(2500.0, 4000.0, 5000.0, 6500.0, 9000.0)) for (duv in listOf(-0.01, 0.0, 0.006)) {
            val (x, y) = Planck.xyAt(t, duv)
            val (t2, d2) = Planck.cctDuv(x, y)
            assertTrue("$t K: $t2", abs(t2 - t) / t < 0.002)
            near(duv, d2, 2e-4)
        }
    }

    @Test fun whiteBalanceModuleThroughItsActions() {
        val tm = module("temperature", true)
        val inp = SimpleInput(listOf(tm), actionValues = mapOf(InstanceKey("temperature", 0) to
            JsonObject(mapOf("temperature" to JsonPrimitive(5200.0), "tint" to JsonPrimitive(1.0)))))
        near(5200.0, SimpleSliders.byKey("temperature").read(inp).value)
        near(0.0, SimpleSliders.byKey("tint").read(inp).value)
        val w = SimpleSliders.byKey("tint").write(inp, 50.0).single() as SimpleWrite.Action
        assertEquals("set_wb", w.action)
        near(2.0.pow(-0.5), (w.args["tint"] as JsonPrimitive).doubleOrNull!!)
        near(5200.0, (w.args["temperature"] as JsonPrimitive).doubleOrNull!!)
        // a double tap goes back to as shot, not to a fixed temperature
        val r = SimpleSliders.byKey("temperature").reset!!(inp).single() as SimpleWrite.Action
        assertEquals("apply_preset", r.action)
        assertEquals("as shot", (r.args["name"] as JsonPrimitive).content)
        assertEquals(r, SimpleSliders.byKey("tint").reset!!(inp).single())
    }

    @Test fun colorCalibrationIlluminantRoundTrip() {
        val cm = module("channelmixerrgb", true, "illuminant" to "DT_ILLUMINANT_D", "adaptation" to "DT_ADAPTATION_CAT16",
            "temperature" to 6000.0, "x" to 0.33, "y" to 0.33)
        val temp = SimpleSliders.byKey("temperature")
        val tint = SimpleSliders.byKey("tint")
        val r0 = temp.read(SimpleInput(listOf(cm)))
        assertTrue("daylight 6000 K reads close to 6000 K: ${r0.value}", abs(r0.value - 6000.0) < 60.0)
        val moved = apply(cm, temp.write(SimpleInput(listOf(cm)), 4500.0))
        assertEquals("DT_ILLUMINANT_CUSTOM", (moved.params["illuminant"] as JsonPrimitive).content)
        near(4500.0, temp.read(SimpleInput(listOf(moved))).value, 5.0)
        val t0 = tint.read(SimpleInput(listOf(moved))).value
        val tinted = apply(moved, tint.write(SimpleInput(listOf(moved)), 30.0))
        near(30.0, tint.read(SimpleInput(listOf(tinted))).value, 0.5)
        near(4500.0, temp.read(SimpleInput(listOf(tinted))).value, 5.0)
        assertTrue(t0.isFinite())
        // double tap: colour calibration's illuminant back to "as shot in camera"
        val r = temp.reset!!(SimpleInput(listOf(tinted))).single() as SimpleWrite.Params
        assertEquals("DT_ILLUMINANT_CAMERA", (r.values["illuminant"] as JsonPrimitive).content)
    }

    @Test fun grainSizeScaleRoundTrip() {
        for (s in listOf(0.0, 25.0, 60.0, 100.0)) near(s, SimpleSliders.grainSize(SimpleSliders.grainScale(s)), 1e-9)
    }

    // ------------------------------------------------------------------ through the darkroom (stand-in engine)

    private fun controller(): DarkroomController {
        val dir = tmp.root
        val engine = InterfacePreview.engine(TestSetup.schemaText, FakeEngine.Timing.NONE)
        runBlocking { engine.init(EnginePaths(dir.path, dir.path, dir.path, dir.path, dir.path)) }
        val c = DarkroomController(engine, TestSetup.schema, TestSetup.builtins, TestSetup.layouts(dir),
            CoroutineScope(SupervisorJob() + Dispatchers.Default), previewMaxSize = 900)
        c.stylesPresets.settings = MemoryStyleSettings()
        runBlocking { c.start(InterfacePreview.series(File(dir, "series")), 0, filmstrip = false, thumbnails = false) }
        return c
    }

    @Test fun aSliderWritesItsModuleAsOneUndoableHistoryItem() = runBlocking<Unit> {
        val c = controller()
        val ex = SimpleSliders.byKey("exposure")
        val n0 = c.state.value.history.items.size
        c.simpleSet(ex, 1.25)
        near(1.25, ex.read(c.simpleInput(c.state.value)).value, 1e-6)
        assertEquals(n0 + 1, c.state.value.history.items.size)
        val hl = SimpleSliders.byKey("highlights")
        c.simpleSet(hl, -40.0)
        near(-40.0, hl.read(c.simpleInput(c.state.value)).value, 1e-4)
        assertTrue(c.state.value.modules.first { it.op == "toneequal" }.enabled)
        c.undo()
        near(0.0, hl.read(c.simpleInput(c.state.value)).value, 1e-4)
        near(1.25, ex.read(c.simpleInput(c.state.value)).value, 1e-6)
    }

    @Test fun theToneMapperIsChosenFromTheSliders() = runBlocking<Unit> {
        val c = controller()
        val before = SimpleSliders.toneMappersOn(c.simpleInput(c.state.value))
        c.simpleToneMapper("spektrafilm")
        assertEquals(listOf("spektrafilm"), SimpleSliders.toneMappersOn(c.simpleInput(c.state.value)))
        // one undo step, however many tone mappers were switched off
        c.undo()
        assertEquals(before, SimpleSliders.toneMappersOn(c.simpleInput(c.state.value)))
        c.simpleToneMapper("agx")
        var inp = c.simpleInput(c.state.value)
        assertEquals("agx", SimpleSliders.toneMapper(inp))
        val white = SimpleSliders.byKey("tone_white")
        assertTrue(white.shownIf(inp))
        assertTrue(!SimpleSliders.byKey("tone_balance").shownIf(inp))
        c.simpleSet(white, 8.0)
        inp = c.simpleInput(c.state.value)
        near(8.0, white.read(inp).value, 1e-4)
        near(8.0, (inp.first("agx")!!.params.paramAt("range_white_relative_ev") as JsonPrimitive).content.toDouble(), 1e-4)
        // the contrast of the light group and of the tone mapper group is AgX's
        c.simpleSet(SimpleSliders.byKey("tone_contrast"), 100.0)
        near(100.0, SimpleSliders.byKey("contrast").read(c.simpleInput(c.state.value)).value, 1e-3)
        c.simpleToneMapper(null)
        assertEquals(emptyList<String>(), SimpleSliders.toneMappersOn(c.simpleInput(c.state.value)))
    }

    @Test fun filmStockAndPrintExposureWriteSpektrafilm() = runBlocking<Unit> {
        val c = controller()
        assertTrue(SimpleSliders.toneMapper(c.simpleInput(c.state.value)) != "spektrafilm")
        c.simpleSet(SimpleSliders.byKey("film_print_exposure"), 1.0)
        val inp = c.simpleInput(c.state.value)
        assertEquals("spektrafilm", SimpleSliders.toneMapper(inp))
        near(1.0, SimpleSliders.byKey("film_print_exposure").read(inp).value, 1e-6)
        // the film stock list simplified mode shows is spektrafilm's own computed list
        val m = inp.first("spektrafilm")!!
        val film = c.schema.modules["spektrafilm"]!!.computed.values.filterIsInstance<app.dtandroid.schema.SpektrafilmStocks.Film>().single()
        val entries = film.entries(m.params)
        val pick = entries.indexOfLast { it.enabled && !it.section }
        c.chooseComputed(m.key, film.controlId, pick)
        val m2 = c.simpleInput(c.state.value).first("spektrafilm")!!
        assertEquals(pick, film.current(m2.params))
    }

    @Test fun maskNamesAreLabelledInstancesWithAMask() {
        val a = module("exposure", true, "exposure" to 0.0, priority = 1).copy(instanceName = "mask 1")
        val b = module("colorbalancergb", true, "vibrance" to 0.3, priority = 1).copy(instanceName = "mask 1")
        val t = module("bilat", true, "detail" to 0.2, priority = 1).copy(instanceName = SimpleSliders.TEXTURE_INSTANCE)
        val plain = module("exposure", true, "exposure" to 0.7)
        val modes = mapOf(a.key to "drawn", b.key to "drawn", t.key to "drawn", plain.key to "uniform")
        val mods = listOf(plain, a, b, t)
        assertEquals(listOf("mask 1"), app.dtandroid.darkroom.simple.SimpleMasks.names(mods, modes))
        assertEquals(a, app.dtandroid.darkroom.simple.SimpleMasks.carrier(mods, modes, "mask 1"))
        assertEquals("mask 2", app.dtandroid.darkroom.simple.SimpleMasks.nextName(mods))
        // inside the mask: its own instances, stand-ins for the rest, exposure's neutral is 0 EV
        val inside = app.dtandroid.darkroom.simple.SimpleMasks.scoped(mods + module("toneequal", false), "mask 1") { JsonObject(emptyMap()) }
        val inp = SimpleInput(inside, maskModes = modes, scope = "mask 1")
        near(30.0, SimpleSliders.byKey("vibrance").read(inp).value)
        assertEquals(app.dtandroid.darkroom.simple.SimpleMasks.PHANTOM, inp.first("toneequal")!!.priority)
        near(0.0, SimpleSliders.byKey("exposure").neutralIn(inp))
        assertEquals(SimpleState.LOCKED, SimpleSliders.byKey("texture").read(inp).state)
        assertEquals(SimpleSliders.NOTE_NOT_IN_MASK, SimpleSliders.byKey("temperature").read(inp).note)
    }

    @Test fun aSimplifiedMaskIsInstancesThatShareOneMask() = runBlocking<Unit> {
        val c = controller()
        c.simpleNewMask(app.dtandroid.darkroom.ShapeType.CIRCLE)
        c.masks.cancelDraw()
        val carrier = c.state.value.modules.single { it.op == "exposure" && it.instanceName == "mask 1" }
        // a shape, as the masks tab draws it
        c.engineChange { e ->
            val id = e.maskCreate("circle", Json.parseToJsonElement("""{"center":[0.5,0.5],"radius":0.1,"border":0.05}""") as JsonObject)
            e.maskAttach(carrier.op, carrier.priority, id)
            e.historySeal()
        }
        assertEquals(listOf("mask 1"), c.simpleMasks(c.state.value))
        assertEquals("mask 1", c.simpleInput(c.state.value).scope)
        val cbWhole = c.state.value.modules.first { it.op == "colorbalancergb" }
        val vib = SimpleSliders.byKey("vibrance")
        c.simpleSet(vib, 30.0)
        val cb = c.state.value.modules.single { it.op == "colorbalancergb" && it.instanceName == "mask 1" }
        near(30.0, vib.read(c.simpleInput(c.state.value)).value, 1e-6)
        assertEquals(cbWhole.params, c.state.value.modules.first { it.key == cbWhole.key }.params)
        // the new instance's mask holds the carrier's mask group: one set of shapes for the whole mask
        val forms = c.engineRead { it.masks() }
        val root = forms.first { f -> f.usedBy.any { it.root && it.op == carrier.op && it.priority == carrier.priority } }
        assertTrue(root.usedBy.any { it.op == "colorbalancergb" && it.priority == cb.priority })
        // one undo step takes the instance away again
        c.undo()
        assertEquals(0, c.state.value.modules.count { it.op == "colorbalancergb" && it.instanceName == "mask 1" })
        c.simpleSet(vib, 20.0)
        // the masks tab pins and unpins: an unpinned mask has no chip unless the sliders are in it
        assertTrue(c.simpleMaskPinned(c.state.value, "mask 1"))
        c.toggleSimpleMaskPin("mask 1")
        c.selectSimpleScope(null)
        assertEquals(emptyList<String>(), c.simpleMaskChips(c.state.value))
        assertEquals(listOf("mask 1"), c.simpleMasks(c.state.value))
        c.toggleSimpleMaskPin("mask 1")
        assertEquals(listOf("mask 1"), c.simpleMaskChips(c.state.value))
        // rename: every instance of the mask, one undo step
        c.selectSimpleScope("mask 1")
        assertEquals(null, c.simpleRenameMask("mask 1", "sky"))
        assertEquals(0, c.state.value.modules.count { it.instanceName == "mask 1" })
        assertEquals(2, c.state.value.modules.count { it.instanceName == "sky" })
        assertEquals("sky", c.simpleInput(c.state.value).scope)
        c.simpleDeleteMask()
        assertEquals(0, c.state.value.modules.count { it.instanceName == "sky" })
        assertEquals(null, c.simpleInput(c.state.value).scope)
    }

    @Test fun masksAreDraggedIntoAnOrderTheChipsFollow() = runBlocking<Unit> {
        val c = controller()
        c.simpleNewMask(app.dtandroid.darkroom.ShapeType.CIRCLE); c.masks.cancelDraw()
        c.simpleNewMask(app.dtandroid.darkroom.ShapeType.CIRCLE); c.masks.cancelDraw()
        val before = c.simpleMasks(c.state.value)
        assertEquals(setOf("mask 1", "mask 2"), before.toSet())
        c.moveSimpleMask(before[1], 0)
        val after = c.simpleMasks(c.state.value)
        assertEquals(listOf(before[1], before[0]), after)
        assertEquals(after, c.simpleMaskChips(c.state.value))
        // a renamed mask keeps its place
        assertEquals(null, c.simpleRenameMask(after[0], "sky"))
        assertEquals(listOf("sky", after[1]), c.simpleMasks(c.state.value))
    }

    private fun named(c: DarkroomController, op: String, name: String) =
        c.state.value.modules.filter { it.op == op && it.instanceName == name }

    @Test fun textureMakesItsOwnInstanceAsOneUndoStep() = runBlocking<Unit> {
        val c = controller()
        val tx = SimpleSliders.byKey("texture")
        val cl = SimpleSliders.byKey("clarity")
        near(0.0, tx.read(c.simpleInput(c.state.value)).value)
        c.simpleSet(tx, 40.0)
        val made = named(c, "bilat", SimpleSliders.TEXTURE_INSTANCE)
        assertEquals(1, made.size)
        assertEquals("s_mode_bilateral", (made[0].params["mode"] as JsonPrimitive).content)
        assertTrue(made[0].enabled)
        near(40.0, tx.read(c.simpleInput(c.state.value)).value, 1e-4)
        // clarity stays on the first instance, untouched
        near(0.0, cl.read(c.simpleInput(c.state.value)).value, 1e-6)
        // a second move writes the same instance
        c.simpleSet(tx, -20.0)
        assertEquals(1, named(c, "bilat", SimpleSliders.TEXTURE_INSTANCE).size)
        near(-20.0, tx.read(c.simpleInput(c.state.value)).value, 1e-4)
        // back to 0 switches it off
        c.simpleSet(tx, 0.0)
        assertTrue(!named(c, "bilat", SimpleSliders.TEXTURE_INSTANCE)[0].enabled)
        // undo three times: the instance (made, labelled and written in one move) is gone with one step
        c.undo(); c.undo()
        assertEquals(1, named(c, "bilat", SimpleSliders.TEXTURE_INSTANCE).size)
        c.undo()
        assertEquals(0, named(c, "bilat", SimpleSliders.TEXTURE_INSTANCE).size)
    }

    @Test fun colorNoiseIsAChromaOnlyDenoiseInstance() = runBlocking<Unit> {
        val c = controller()
        val cn = SimpleSliders.byKey("color_noise")
        val nr = SimpleSliders.byKey("noise")
        c.simpleSet(cn, 60.0)
        val m = named(c, "denoiseprofile", SimpleSliders.COLOR_NOISE_INSTANCE).single()
        assertEquals("MODE_WAVELETS", (m.params["mode"] as JsonPrimitive).content)
        assertEquals("MODE_Y0U0V0", (m.params["wavelet_color_mode"] as JsonPrimitive).content)
        for (b in 0 until 7) near(0.0, (m.params.paramAt("y[4][$b]") as JsonPrimitive).doubleOrNull!!)
        near(60.0, cn.read(c.simpleInput(c.state.value)).value, 1e-4)
        near(0.0, nr.read(c.simpleInput(c.state.value)).value, 1e-6)
    }

    @Test fun aDragIsOneUndoStepAndMakesOneInstance() = runBlocking<Unit> {
        val c = controller()
        val tx = SimpleSliders.byKey("texture")
        val undo0 = c.state.value.undo
        for (v in listOf(10.0, 20.0, 35.0, 50.0)) { c.simpleDrag(tx, v); kotlinx.coroutines.delay(30) }
        c.simpleEndDrag(tx)
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline &&
            abs(tx.read(c.simpleInput(c.state.value)).value - 50.0) > 1e-4) kotlinx.coroutines.delay(20)
        near(50.0, tx.read(c.simpleInput(c.state.value)).value, 1e-4)
        assertEquals(1, named(c, "bilat", SimpleSliders.TEXTURE_INSTANCE).size)
        c.undo()
        assertEquals(0, named(c, "bilat", SimpleSliders.TEXTURE_INSTANCE).size)
        assertEquals(undo0.canUndo, c.state.value.undo.canUndo)
    }

    @Test fun simplifiedIsChosenInTheLayoutsMenuAndLeftByAModuleLayout() = runBlocking<Unit> {
        val c = controller()
        c.chooseSimplified()
        assertTrue(c.l1.prefs.value.simplified)
        c.chooseLayout(c.state.value.layoutList.first().name)
        assertTrue(!c.l1.prefs.value.simplified)
        assertTrue(L1Prefs.fromJson(L1Prefs(simplified = true).toJson()).simplified)
    }

    // ------------------------------------------------------------------ simplified layouts (owner, 13 Dec 2026)

    @Test fun builtinLayoutHasEverySliderOnce() {
        val keys = app.dtandroid.darkroom.simple.SimpleLayouts.builtin.groups.flatMap { it.sliders }
        assertEquals(SimpleSliders.all.map { it.key }.sorted(), keys.sorted())
    }

    @Test fun layoutsAreEditedSavedRenamedAndRemoved() {
        val store = L1Store()
        val ed = app.dtandroid.darkroom.simple.SimpleLayoutEditor(store)
        ed.open()
        assertTrue(ed.state.value.readOnly)
        ed.removeGroup(0) // the built-in layout does not change
        assertEquals(8, ed.state.value.layout.groups.size)
        assertEquals(null, ed.applyName(app.dtandroid.darkroom.simple.SimpleLayoutEditor.NameAction.NEW, "mine"))
        assertTrue(ed.applyName(app.dtandroid.darkroom.simple.SimpleLayoutEditor.NameAction.NEW, "mine") != null) // taken
        ed.removeGroup(0) // the tone mapper
        ed.removeGroup(0) // white balance: light is first
        ed.moveSlider(0, "contrast", up = true)
        ed.addSlider(0, "vibrance")
        ed.save()
        val saved = store.prefs.value.simpleLayouts.single()
        assertEquals("mine", saved.name)
        assertEquals(listOf("contrast", "exposure"), saved.groups[0].sliders.take(2))
        assertEquals("vibrance", saved.groups[0].sliders.last())
        // shown, renamed (the choice follows), then removed (back to the built-in layout)
        ed.setCurrent("mine")
        assertEquals(null, ed.applyName(app.dtandroid.darkroom.simple.SimpleLayoutEditor.NameAction.RENAME, "ours"))
        assertEquals("ours", store.prefs.value.simpleLayout)
        assertEquals("ours", ed.current().name)
        ed.delete()
        assertEquals(app.dtandroid.darkroom.simple.SimpleLayouts.BUILTIN_NAME, store.prefs.value.simpleLayout)
        assertTrue(store.prefs.value.simpleLayouts.isEmpty())
        // the last group cannot be removed
        ed.applyName(app.dtandroid.darkroom.simple.SimpleLayoutEditor.NameAction.NEW, "one")
        repeat(10) { ed.removeGroup(0) }
        assertEquals(1, ed.state.value.layout.groups.size)
    }

    @Test fun layoutsSurviveTheSettingsFileAndExportImport() = runBlocking<Unit> {
        val l = app.dtandroid.darkroom.simple.SimpleLayout("travel", listOf(
            app.dtandroid.darkroom.simple.SimpleLayoutGroup("look", "groupTone", listOf("exposure", "texture", "future_slider"))))
        val p = L1Prefs.fromJson(L1Prefs(simpleLayouts = listOf(l), simpleLayout = "travel").toJson())
        assertEquals(listOf(l), p.simpleLayouts)
        assertEquals("travel", p.simpleLayout)
        // export and import through the module layout editor's import (the app shell's one picker)
        val c = controller()
        val bytes = app.dtandroid.darkroom.simple.SimpleLayouts.writeFile(l)
        assertTrue(app.dtandroid.darkroom.simple.SimpleLayouts.isFile(bytes))
        val out = c.layoutEditor.import(listOf("travel.simplified.json" to bytes, "junk.dtpreset" to "nothing".toByteArray()))
        assertTrue(out.toString(), out.any { it.contains("imported \"travel\"") })
        assertEquals(listOf(l), c.l1.prefs.value.simpleLayouts)
        // the built-in name is refused
        val builtin = app.dtandroid.darkroom.simple.SimpleLayouts.writeFile(l.copy(name = app.dtandroid.darkroom.simple.SimpleLayouts.BUILTIN_NAME))
        assertTrue(c.simpleLayouts.import(listOf("b.simplified.json" to builtin)).single().contains("built-in"))
        // chosen in the menu: simplified mode on that layout; an unknown slider key is skipped when shown
        c.chooseSimpleLayout("travel")
        assertTrue(c.l1.prefs.value.simplified)
        assertEquals(listOf("exposure", "texture"), app.dtandroid.darkroom.simple.SimpleLayouts.sliders(c.simpleLayouts.current().groups[0]).map { it.key })
    }
}
