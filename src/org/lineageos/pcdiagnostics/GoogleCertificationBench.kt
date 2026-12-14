package org.lineageos.pcdiagnostics

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The Google certification page's state: the IDs, read each time the page opens and kept only in memory. */
class GoogleCertificationBench(application: Application, private val scope: CoroutineScope) {
    private val reader = GoogleCertificationReader(application)
    private val dataReset = GoogleDataReset(application)

    /** Whether the page is in the menu: only the Google apps edition has it. */
    val isAvailable: Boolean = reader.isGoogleEdition()

    private val _ids = MutableStateFlow<GoogleIds?>(null)
    val ids: StateFlow<GoogleIds?> = _ids.asStateFlow()

    private val _reset = MutableStateFlow(ResetState.IDLE)
    val reset: StateFlow<ResetState> = _reset.asStateFlow()

    fun refresh() {
        scope.launch(Dispatchers.IO) { _ids.value = reader.readIds() }
    }

    /** Clears Google's data, then reads the ID until the new one shows (it needs the network) or the wait ends. */
    fun resetData() {
        if (_reset.value == ResetState.RUNNING) return
        _reset.value = ResetState.RUNNING
        scope.launch(Dispatchers.IO) {
            val before = reader.readIds().own.value
            _reset.value = ResetState.DONE.takeIf { dataReset.reset() } ?: ResetState.FAILED
            repeat(WAIT_READS) {
                delay(WAIT_MILLIS)
                _ids.value = reader.readIds()
                if (_ids.value?.own?.value.let { it != null && it != before }) return@launch
            }
        }
    }

    private companion object {
        const val WAIT_READS = 24
        const val WAIT_MILLIS = 5_000L
    }
}

/** The data reset: not started, working, done (the new ID follows), or not cleared. */
enum class ResetState { IDLE, RUNNING, DONE, FAILED }
