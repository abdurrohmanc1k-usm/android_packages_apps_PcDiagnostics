package org.lineageos.pcdiagnostics

import android.app.Application
import android.net.Uri
import android.os.SystemProperties
import android.util.Log
import java.io.File
import java.io.FileNotFoundException
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.lineageos.pcdiagnostics.core.LogBundle
import org.lineageos.pcdiagnostics.core.LogCollectors
import org.lineageos.pcdiagnostics.core.LogProgress
import org.lineageos.pcdiagnostics.core.Redactor

enum class LogSaveStatus { IDLE, SAVING, SAVED, FAILED }

data class LogSaveState(val status: LogSaveStatus = LogSaveStatus.IDLE, val progress: LogProgress? = null)

/** The logs page's state: writes the logs zip into the file the person picked. */
class LogsBench(private val application: Application, private val scope: CoroutineScope) {
    private val reader = LogsReader(application)

    private val _state = MutableStateFlow(LogSaveState())
    val state: StateFlow<LogSaveState> = _state.asStateFlow()

    private val _hidePersonal = MutableStateFlow(true)
    val hidePersonal: StateFlow<Boolean> = _hidePersonal.asStateFlow()

    fun setHidePersonal(hide: Boolean) {
        _hidePersonal.value = hide
    }

    /**
     * The sleep trace (#326): device/pc/pc_x86_64's pc-wakeup.sh turns the kernel's pm_trace on with this property, and
     * the boot after a PC froze in a sleep or a wake writes the device it stopped at into boots/boot-2/pm-trace.txt.
     * Offered only when the kernel has pm_trace.
     */
    val canTraceSleep: Boolean = File(PM_TRACE).exists()

    private val _sleepTrace = MutableStateFlow(readSleepTrace())
    val sleepTrace: StateFlow<Boolean> = _sleepTrace.asStateFlow()

    fun setSleepTrace(on: Boolean) {
        runCatching { SystemProperties.set(SLEEP_TRACE, on.toString()) }.onFailure { Log.w(TAG, "Could not set $SLEEP_TRACE", it) }
        _sleepTrace.value = readSleepTrace()
    }

    private fun readSleepTrace() = SystemProperties.getBoolean(SLEEP_TRACE, false)

    fun buildFileName() = LogBundle.buildFileName(LocalDateTime.now())

    fun save(uri: Uri) {
        if (_state.value.status == LogSaveStatus.SAVING) return
        _state.value = LogSaveState(LogSaveStatus.SAVING)
        scope.launch(Dispatchers.IO) {
            val saved = runCatching { writeZip(uri) }.onFailure { Log.w(TAG, "Could not save the logs to $uri", it) }.isSuccess
            _state.value = LogSaveState(RESULTS.getValue(saved))
        }
    }

    private fun writeZip(uri: Uri) {
        val destination = application.contentResolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException(uri.toString())
        val redactor = Redactor().takeIf { _hidePersonal.value }
        val failed = destination.use { LogBundle.write(LogCollectors.build(reader.buildSources(), withTrace = redactor == null), it, ::onProgress, redactor) }
        Log.i(TAG, "Logs saved; parts that failed: $failed")
    }

    private fun onProgress(progress: LogProgress) {
        _state.value = LogSaveState(LogSaveStatus.SAVING, progress)
    }

    private companion object {
        const val TAG = "PcDiagnosticsLogs"
        const val SLEEP_TRACE = "persist.sys.pc.pm_trace"
        const val PM_TRACE = "/sys/power/pm_trace"
        val RESULTS = mapOf(true to LogSaveStatus.SAVED, false to LogSaveStatus.FAILED)
    }
}
