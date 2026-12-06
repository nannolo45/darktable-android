// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.AppPrefs
import app.dtandroid.darkroom.ExportSettings
import app.dtandroid.darkroom.ExportSize
import app.dtandroid.darkroom.ExportTarget
import app.dtandroid.darkroom.speed.ProcessingResources
import app.dtandroid.engine.api.ExportFormat
import app.dtandroid.engine.api.ExportProfile
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme
import java.util.Locale

/** Brief P8a: a library folder as the settings list it: its path and how many photos the index has from it. */
data class FolderLine(val path: String, val photos: Int)

/** Brief P8a: a LightPhotoLibrary server as the settings list it ([key] identifies it for the callbacks). */
data class ServerLine(val key: String, val title: String, val line: String)

/**
 * Brief P8a: what the settings page shows. One page with collapsible groups in darktable's wording (lowercase labels);
 * it replaces the "…" menu of the photo list. [allFilesAccess]: whether the app may read folders in place (Android's
 * "all files access"); null = this build has no folder library. [cacheBytes] / [copiedBytes]: storage numbers, null
 * while being counted.
 */
data class SettingsUi(
    val prefs: AppPrefs = AppPrefs(),
    /** brief P9b: false in the build without the LightPhotoLibrary add-on (no LightPhotoLibrary group, one line in add-ons) */
    val lplIncluded: Boolean = true,
    val processing: ProcessingUi = ProcessingUi(),
    val export: ExportSettings = ExportSettings(),
    val folders: List<FolderLine> = emptyList(),
    val allFilesAccess: Boolean? = null,
    val servers: List<ServerLine> = emptyList(),
    val autoSync: Boolean = true,
    val cacheBytes: Long? = null,
    val copiedBytes: Long? = null,
    val appVersion: String = "",
    val engineVersion: String = "",
    val message: String? = null,
    /** brief P8b: the modern darkroom's bottom bar (interface group, shown with that skin); null: not offered */
    val l1: app.dtandroid.darkroom.L1Prefs? = null,
    /** brief P10a: the AI benchmark's progress or result (about group); null: not run yet */
    val aiBench: String? = null,
    val aiBenchBusy: Boolean = false,
    /** brief P10b: settings › AI (null: the group is not shown) */
    val ai: AiUi? = null,
)

/** Brief P8a: what the settings page's controls do; the app fills what it offers (an action left null is not shown). */
class SettingsActions(
    val onBack: () -> Unit = {},
    val onPrefs: ((AppPrefs) -> AppPrefs) -> Unit = {},
    val onLayouts: () -> Unit = {},
    val onAddFolder: (() -> Unit)? = null,
    val onRemoveFolder: ((String) -> Unit)? = null,
    val onRescan: (() -> Unit)? = null,
    val onAllFilesAccess: (() -> Unit)? = null,
    /** brief P8a-2: settings › library › "show the first run again" */
    val onFirstRun: (() -> Unit)? = null,
    val onServer: (String) -> Unit = {},
    val onAddServer: () -> Unit = {},
    val onAutoSync: (Boolean) -> Unit = {},
    val onGpu: (Boolean) -> Unit = {},
    val onMemory: (ProcessingResources.Choice) -> Unit = {},
    val onCopyGpu: () -> Unit = {},
    val onGpuForce: () -> Unit = {},
    val onExport: ((ExportSettings) -> ExportSettings) -> Unit = {},
    val onImportStyles: () -> Unit = {},
    val onLuts: () -> Unit = {},
    val onClearCache: () -> Unit = {},
    val onProblemReport: () -> Unit = {},
    val onCrashLog: () -> Unit = {},
    /** brief P8b: a change of the modern darkroom's bottom bar */
    val onL1: ((app.dtandroid.darkroom.L1Prefs) -> app.dtandroid.darkroom.L1Prefs) -> Unit = {},
    /** brief P8h item 6: settings › add-ons › "LightPhotoLibrary bridge" switched */
    val onLplBridge: (Boolean) -> Unit = {},
    /** brief P10a: settings › about › "run AI benchmark" (null: not offered) and copying its result */
    val onAiBench: (() -> Unit)? = null,
    val onCopyAiBench: () -> Unit = {},
    /** brief P10b: settings › AI */
    val ai: AiActions = AiActions(),
)

/** The groups of the settings page, in order (brief P8a). */
enum class SettingsGroup(val label: String) {
    INTERFACE("interface"), LIBRARY("library"), LPL("LightPhotoLibrary"), PROCESSING("darkroom & processing"),
    EXPORT("export"), STYLES("styles, presets & LUTs"), STORAGE("storage"), ADDONS("add-ons"), AI("AI"), ABOUT("about"),
}

private class SettingsList(val title: String, val entries: List<String>, val chosen: Int, val choose: (Int) -> Unit)

@Composable
fun SettingsScreen(ui: SettingsUi, actions: SettingsActions, modifier: Modifier = Modifier, initiallyOpen: Set<SettingsGroup> = setOf(SettingsGroup.INTERFACE)) {
    val c = DtTheme.colors
    var open by rememberSaveable { mutableStateOf(initiallyOpen.map { it.name }.toSet()) }
    var list by remember { mutableStateOf<SettingsList?>(null) }
    Box(modifier.fillMaxSize().background(c.bg)) {
        Column(Modifier.fillMaxSize()) {
            DtTopBar {
                DtIconButton(DtIcon.Back, "Back", c.text, actions.onBack, iconSize = DtTheme.sizes.iconLarge)
                DtTopBarTitle("settings")
            }
            Divider()
            ui.message?.let { Line(it, Modifier.semantics { contentDescription = "settings message" }) }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).widthIn(max = DtTheme.sizes.formMaxWidth)) {
                val bridge = ui.lplIncluded && ui.prefs.lplBridgeOn(ui.servers.isNotEmpty())
                for (g in SettingsGroup.entries) {
                    // brief P8h item 6: LightPhotoLibrary's settings only while its bridge add-on is on
                    if (g == SettingsGroup.LPL && !bridge) continue
                    // brief P10b: settings › AI where the app offers it
                    if (g == SettingsGroup.AI && ui.ai == null) continue
                    val isOpen = g.name in open
                    GroupHeader(g.label, isOpen) { open = if (isOpen) open - g.name else open + g.name }
                    if (isOpen) Column(Modifier.fillMaxWidth().padding(bottom = DtTheme.space.s2)) {
                        when (g) {
                            SettingsGroup.INTERFACE -> InterfaceGroup(ui, actions) { list = it }
                            SettingsGroup.LIBRARY -> LibraryGroup(ui, actions) { list = it }
                            SettingsGroup.LPL -> LplGroup(ui, actions)
                            SettingsGroup.PROCESSING -> ProcessingSettings(ui.processing, actions.onGpu, actions.onMemory, actions.onCopyGpu, actions.onGpuForce)
                            SettingsGroup.EXPORT -> ExportGroup(ui.export, actions) { list = it }
                            SettingsGroup.STYLES -> StylesGroup(actions)
                            SettingsGroup.STORAGE -> StorageGroup(ui, actions)
                            SettingsGroup.ADDONS -> AddonsGroup(ui, actions, bridge) { open = open + SettingsGroup.LPL.name }
                            SettingsGroup.AI -> ui.ai?.let { AiSettingsGroup(it, actions.ai) }
                            SettingsGroup.ABOUT -> AboutGroup(ui, actions)
                        }
                    }
                }
            }
        }
        list?.let { l ->
            Sheet(l.title, { list = null }, DtTheme.sizes.formMaxWidth) {
                for ((i, e) in l.entries.withIndex()) SheetItem(e, enabled = true, selected = i == l.chosen) { l.choose(i); list = null }
            }
        }
    }
}

/** brief P8d item 10: the shared section header (accent while open) */
@Composable
private fun GroupHeader(label: String, open: Boolean, onToggle: () -> Unit) =
    DtSectionHeader(label, open, "group $label ${if (open) "open" else "closed"}", onToggle)

@Composable
private fun InterfaceGroup(ui: SettingsUi, a: SettingsActions, choose: (SettingsList) -> Unit) {
    SubHeading("look")
    SkinChooser(ui.prefs.skin, { s -> a.onPrefs { it.copy(skin = s) } })
    Note("darktable: the look and darkroom of the desktop application. " +
        "modern: softer corners, an accent colour and a phone darkroom: tabs at the bottom, modules in groups.")
    // brief P8d item 8: light or dark, for either look
    SubHeading("theme")
    ThemeChooser(ui.prefs.theme) { m -> a.onPrefs { it.copy(theme = m) } }
    // brief P8b: the modern darkroom's bottom bar
    if (ui.prefs.skin == app.dtandroid.ui.theme.Skin.MODERN && ui.l1 != null) {
        SubHeading("darkroom bottom bar")
        app.dtandroid.darkroom.ui.l1.L1BarSettings(ui.l1, a.onL1)
    }
    SubHeading("module layout")
    Buttons { DtTextButton("manage module layouts…", a.onLayouts) }
    Note("Groups, the modules in each and the quick access panel's controls, as darktable's \"manage module layouts\". " +
        "The quick access panel is part of each layout.")
    SubHeading("lighttable start view")
    Line("last collection")
    // brief P8i item 2: what a long press on a photo does in the lighttable
    SubHeading("lighttable")
    Column(Modifier.padding(horizontal = DtTheme.space.page)) {
        val lp = app.dtandroid.darkroom.LongPressAction.entries
        ListControl("long press on a photo", ui.prefs.longPress.label, true) {
            choose(SettingsList("long press on a photo", lp.map { it.label }, lp.indexOf(ui.prefs.longPress)) { i -> a.onPrefs { it.copy(longPress = lp[i]) } })
        }
    }
    Note("select: the photo is selected; keep the finger down and drag over other photos to select them too. " +
        "The quick sheet (rating, labels, tags) is then in the ⋮ of the \"n selected\" header.")
}

@Composable
private fun LibraryGroup(ui: SettingsUi, a: SettingsActions, choose: (SettingsList) -> Unit) {
    val p = ui.prefs
    if (ui.allFilesAccess != null) {
        SubHeading("folders")
        if (ui.folders.isEmpty()) Line("no folders yet")
        for (f in ui.folders) Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page), verticalAlignment = Alignment.CenterVertically) {
            DtText("${f.path} · ${f.photos}", DtTheme.type.small, DtTheme.colors.text, Modifier.weight(1f), middle = true)
            a.onRemoveFolder?.let { r -> DtTextButton("remove", { r(f.path) }, compact = true) }
        }
        Buttons {
            a.onAddFolder?.let { DtTextButton("add folder…", it) }
            a.onRescan?.let { DtTextButton("rescan", it, enabled = ui.folders.isNotEmpty()) }
        }
        if (ui.allFilesAccess) Note("Folders are read where they are: the original files stay in place and the edit is written next to each photo.")
        else {
            Note("Without \"all files access\" the app cannot read folders in place: photos you open are copied into the app's own folder " +
                "(copy mode), and their edits stay there.")
            a.onAllFilesAccess?.let { Buttons { DtTextButton("allow all files access…", it) } }
        }
    }
    a.onFirstRun?.let { Buttons { DtTextButton("show the first run again", it) } }
    Column(Modifier.padding(horizontal = DtTheme.space.page)) {
        ToggleControl("write .xmp next to the photo", p.writeXmpNextToPhoto, true) { a.onPrefs { it.copy(writeXmpNextToPhoto = !it.writeXmpNextToPhoto) } }
        ToggleControl("check folders for new photos when the app opens", p.checkFoldersOnOpen, true) { a.onPrefs { it.copy(checkFoldersOnOpen = !it.checkFoldersOnOpen) } }
        val choices = AppPrefs.THUMBNAIL_CACHE_CHOICES_MB
        ListControl("thumbnails cache", mb(p.thumbnailCacheMb), true) {
            choose(SettingsList("thumbnails cache", choices.map { mb(it) }, choices.indexOf(p.thumbnailCacheMb)) { i -> a.onPrefs { it.copy(thumbnailCacheMb = choices[i]) } })
        }
    }
}

private fun mb(v: Int) = if (v >= 1024) "${v / 1024} GB" else "$v MB"

@Composable
private fun LplGroup(ui: SettingsUi, a: SettingsActions) {
    SubHeading("servers")
    if (ui.servers.isEmpty()) Line("no server added")
    for (s in ui.servers) Column(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { a.onServer(s.key) }
            .padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1),
    ) {
        DtText(s.title, DtTheme.type.label, DtTheme.colors.text, middle = true)
        DtText(s.line, DtTheme.type.small, DtTheme.colors.textMuted, maxLines = 2)
    }
    Buttons { DtTextButton("add server…", a.onAddServer) }
    Column(Modifier.padding(horizontal = DtTheme.space.page)) {
        ToggleControl("sync automatically", ui.autoSync, true) { a.onAutoSync(!ui.autoSync) }
        // brief P8h item 2: the activity strip under the lighttable's header
        ToggleControl("show LightPhotoLibrary progress in the lighttable", ui.prefs.lplProgressInLighttable, true) {
            a.onPrefs { it.copy(lplProgressInLighttable = !it.lplProgressInLighttable) }
        }
    }
    Note("Styles, presets, module layouts and LUT files shared through LightPhotoLibrary are switched on and off in each server's page.")
}

/**
 * Brief P8h item 6: the add-ons: today the LightPhotoLibrary bridge (a switch; "bridge settings…" opens its group while
 * it is on).
 */
@Composable
private fun AddonsGroup(ui: SettingsUi, a: SettingsActions, bridge: Boolean, openBridgeSettings: () -> Unit) {
    // brief P9b: the build without the add-on says so in one line
    if (!ui.lplIncluded) { Line("LightPhotoLibrary: not included in this build"); return }
    Column(Modifier.padding(horizontal = DtTheme.space.page)) {
        ToggleControl("LightPhotoLibrary bridge", bridge, true) { a.onLplBridge(!bridge) }
    }
    Note("Edits photos kept in LightPhotoLibrary on your own server: photos come to the phone, edits go back. " +
        "Off: the app never contacts LightPhotoLibrary and nothing runs in the background for it; photos already on the phone stay.")
    if (bridge) Buttons { DtTextButton("bridge settings…", openBridgeSettings) }
}

@Composable
private fun ExportGroup(set: ExportSettings, a: SettingsActions, choose: (SettingsList) -> Unit) {
    Note("What the export screen starts with.")
    Column(Modifier.padding(horizontal = DtTheme.space.page)) {
        val targets = listOf(ExportTarget.DEVICE, ExportTarget.SHARE)
        ListControl("target storage", set.target.label, true) {
            choose(SettingsList("target storage", targets.map { it.label }, targets.indexOf(set.target)) { i -> a.onExport { it.copy(target = targets[i]) } })
        }
        val formats = ExportFormat.entries
        ListControl("file format", ExportSettings.formatLabel(set.format), true) {
            choose(SettingsList("file format", formats.map { ExportSettings.formatLabel(it) }, formats.indexOf(set.format)) { i -> a.onExport { it.withFormat(formats[i]) } })
        }
        val depths = ExportSettings.bitDepths(set.format)
        if (depths.size > 1) ListControl("bit depth", "${set.bitDepth} bit", true) {
            choose(SettingsList("bit depth", depths.map { "$it bit" }, depths.indexOf(set.bitDepth)) { i -> a.onExport { it.copy(bitDepth = depths[i]) } })
        }
        if (set.lossy) QualitySlider(set.quality, true) { q -> a.onExport { it.withQuality(q) } }
        val sizes = ExportSize.entries
        ListControl("set size", set.size.label, true) {
            choose(SettingsList("set size", sizes.map { it.label }, sizes.indexOf(set.size)) { i -> a.onExport { it.copy(size = sizes[i]) } })
        }
        val profiles = listOf(ExportProfile.IMAGE, ExportProfile.SRGB, ExportProfile.ADOBERGB, ExportProfile.DISPLAYP3)
        ListControl("profile", ExportSettings.profileLabel(set.profile), true) {
            choose(SettingsList("profile", profiles.map { ExportSettings.profileLabel(it) }, profiles.indexOf(set.profile)) { i -> a.onExport { it.copy(profile = profiles[i]) } })
        }
    }
}

@Composable
private fun StylesGroup(a: SettingsActions) {
    Buttons {
        DtTextButton("import styles and presets…", a.onImportStyles)
        DtTextButton("LUT files…", a.onLuts)
    }
    Note(".dtstyle and .dtpreset files, one or many at once, as darktable's import. LUT files are lut 3D's folder.")
}

@Composable
private fun StorageGroup(ui: SettingsUi, a: SettingsActions) {
    Line("cache: " + (ui.cacheBytes?.let { bytes(it) } ?: "counting…"))
    Buttons { DtTextButton("clear", a.onClearCache, enabled = (ui.cacheBytes ?: 0L) > 0L) }
    Note("Thumbnails and temporary files; they are made again when needed. Edits and photos are not touched.")
    Line("copied photos: " + (ui.copiedBytes?.let { bytes(it) } ?: "counting…"))
}

private fun bytes(b: Long) = when {
    b >= 1L shl 30 -> String.format(Locale.ROOT, "%.1f GB", b / 1073741824.0)
    else -> String.format(Locale.ROOT, "%.1f MB", b / 1048576.0)
}

@Composable
private fun AboutGroup(ui: SettingsUi, a: SettingsActions) {
    Line("dt-android ${ui.appVersion}")
    Line("darktable engine ${ui.engineVersion}")
    Note("An unofficial Android port of darktable, not a darktable release. Licence GPL-3.0-or-later, like darktable; " +
        "the engine's libraries keep their own licences (LGPL, MIT, BSD and others), listed in the source repository.")
    Buttons {
        DtTextButton("problem report", a.onProblemReport)
        DtTextButton("crash log", a.onCrashLog)
    }
    Note("\"problem report\" shares the last crash and the app's log through Android's share sheet, nothing else. Nothing is sent by itself; " +
        "the only network use of the app without the LightPhotoLibrary add-on is downloading darktable's AI models when you ask (settings › AI).")
    // brief P10a: darktable's AI features, a measurement only (no interface for them yet)
    a.onAiBench?.let { run ->
        SubHeading("AI benchmark (experimental)")
        Note("Measures darktable's AI features on this phone: object mask, denoise, upscale, raw denoise. The first run gets " +
            "darktable's four default models (about 340 MB) into the app's storage. It takes several minutes and the phone may get warm.")
        Buttons {
            DtTextButton("run AI benchmark", run, enabled = !ui.aiBenchBusy)
            DtTextButton("copy result", a.onCopyAiBench, enabled = ui.aiBench != null && !ui.aiBenchBusy)
        }
        ui.aiBench?.let {
            DtText(it, DtTheme.type.small, DtTheme.colors.text,
                Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.hair), maxLines = 200)
        }
    }
}

@Composable
private fun SubHeading(text: String) = DtSubHeading(text, Modifier.padding(horizontal = DtTheme.space.page)) // brief P8k: the shared subheading

@Composable
private fun Buttons(content: @Composable () -> Unit) {
    Row(Modifier.padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) { content() }
}

@Composable
private fun Note(text: String) = DtNote(text, Modifier.padding(horizontal = DtTheme.space.page)) // brief P8k: the shared help note

@Composable
private fun Line(text: String, modifier: Modifier = Modifier) {
    DtText(text, DtTheme.type.small, DtTheme.colors.text,
        modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.hair), maxLines = 4)
}

/** Brief P8d item 8: dark, light or follow system, the chosen one in the accent (as every tab-like choice). */
@Composable
fun ThemeChooser(chosen: app.dtandroid.ui.theme.ThemeMode, onChoose: (app.dtandroid.ui.theme.ThemeMode) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
        for (m in app.dtandroid.ui.theme.ThemeMode.entries) DtChoice(m.label, if (m == chosen) ChoiceState.ON else ChoiceState.OFF, { onChoose(m) },
            Modifier.weight(1f), description = "theme ${m.label}")
    }
}
