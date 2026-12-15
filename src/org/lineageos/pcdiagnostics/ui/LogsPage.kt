package org.lineageos.pcdiagnostics.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.lineageos.pcdiagnostics.DiagnosticsViewModel
import org.lineageos.pcdiagnostics.LogSaveState
import org.lineageos.pcdiagnostics.LogSaveStatus
import org.lineageos.pcdiagnostics.R
import org.lineageos.pcdiagnostics.core.LogBundle

/** The row under the button for each status: progress while saving, then the result; none before. */
private val STATUS_ROWS: Map<LogSaveStatus, (@Composable (LogSaveState) -> Unit)?> = mapOf(
    LogSaveStatus.IDLE to null,
    LogSaveStatus.SAVING to { state -> SavingRow(state) },
    LogSaveStatus.SAVED to { _ -> ResultRow(R.string.logs_saved, Icons.Outlined.CheckCircle, Accent.PRIMARY) },
    LogSaveStatus.FAILED to { _ -> ResultRow(R.string.logs_failed, Icons.Outlined.ErrorOutline, Accent.ERROR) },
)

/** Saves the logs zip to a file the person picks (a USB drive when there is no network), for a bug report. */
@Composable
fun LogsPage(viewModel: DiagnosticsViewModel) {
    val bench = viewModel.logs
    val state by bench.state.collectAsStateWithLifecycle()
    val hidePersonal by bench.hidePersonal.collectAsStateWithLifecycle()
    val sleepTrace by bench.sleepTrace.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(LogBundle.MIME_TYPE)) { uri -> uri?.let(bench::save) }
    val saveRow: @Composable ColumnScope.() -> Unit = {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            IconTile(Icons.Outlined.FolderZip, Accent.TERTIARY, size = 64.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(R.string.logs_description), style = MaterialTheme.typography.bodyLarge)
                SwitchRow(hidePersonal, bench::setHidePersonal, state.status != LogSaveStatus.SAVING, R.string.logs_hide_personal, R.string.logs_hide_personal_hint)
                if (bench.canTraceSleep) {
                    SwitchRow(sleepTrace, bench::setSleepTrace, enabled = true, R.string.logs_sleep_trace, R.string.logs_sleep_trace_hint)
                }
                Button(
                    onClick = { picker.launch(bench.buildFileName()) },
                    enabled = state.status != LogSaveStatus.SAVING,
                    contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                ) {
                    Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Text(stringResource(R.string.logs_save), Modifier.padding(start = ButtonDefaults.IconSpacing))
                }
            }
        }
    }
    SurfaceGroup(listOfNotNull(saveRow, buildStatusRow(state)))
}

@Composable
private fun SwitchRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean, title: Int, hint: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        Column {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(hint), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun buildStatusRow(state: LogSaveState): (@Composable ColumnScope.() -> Unit)? {
    val row = STATUS_ROWS.getValue(state.status) ?: return null
    return { row(state) }
}

@Composable
private fun SavingRow(state: LogSaveState) {
    val done = state.progress?.done ?: 0
    val total = state.progress?.total ?: 1
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.logs_saving, done, total), style = MaterialTheme.typography.bodyMedium.tabular())
        LinearProgressIndicator(
            progress = { done.toFloat() / total.coerceAtLeast(1) },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            strokeCap = StrokeCap.Round,
        )
    }
}

@Composable
private fun ResultRow(text: Int, icon: ImageVector, accent: Accent) {
    Banner(icon, stringResource(text), Modifier.padding(16.dp), accent = accent)
}
