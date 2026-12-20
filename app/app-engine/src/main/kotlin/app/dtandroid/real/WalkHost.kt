// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.speed.TestRaw
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/**
 * Brief P13c-2: the walk's "try it with a sample photo". Fetches the CC0 raw the setup's tone mapper samples were made
 * from (docs/credits/tone-samples.md: raw.pixls.us file 3570), checks its size and SHA-256 ([TestRaw.sample]), keeps it in
 * the app's own folder of copied photos (`files/work/sample/`) and has the library read that folder, so it shows in the
 * lighttable as a copied photo. Nothing is sent anywhere; settings › about credits the sample photos.
 */
object WalkSample {
    /** [busy]: the progress line while it runs; [error]: why the last try failed */
    data class State(val busy: String? = null, val error: String? = null)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val dir: File get() = File(AppHost.app.filesDir, "work/sample")

    fun fetch() {
        if (_state.value.busy != null) return
        _state.value = State(busy = AppText.get(R.string.walk_sample_busy, 0))
        AppEngine.scope.launch(Dispatchers.IO) {
            try {
                var shown = 0
                TestRaw.sample(dir).ensure { n ->
                    val pct = (n * PERCENT / TestRaw.SAMPLE_SIZE).toInt()
                    if (pct != shown) { shown = pct; _state.value = State(busy = AppText.get(R.string.walk_sample_busy, pct)) }
                }
                _state.value = State(busy = AppText.get(R.string.walk_sample_adding))
                AppLibrary.rescan(ownOnly = true)
                _state.value = State()
            } catch (e: IOException) {
                _state.value = State(error = AppText.get(R.string.walk_sample_failed, e.message ?: ""))
            }
        }
    }

    private const val PERCENT = 100L
}
