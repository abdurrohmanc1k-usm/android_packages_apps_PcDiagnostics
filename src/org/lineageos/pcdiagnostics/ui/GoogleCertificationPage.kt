package org.lineageos.pcdiagnostics.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.lineageos.pcdiagnostics.DiagnosticsViewModel
import org.lineageos.pcdiagnostics.GoogleIds
import org.lineageos.pcdiagnostics.GsfId
import org.lineageos.pcdiagnostics.R
import org.lineageos.pcdiagnostics.ResetState

private val REGISTRATION_PAGE: Uri = Uri.parse("https://www.google.com/android/uncertified")

private val TUTORIAL_STEPS = listOf(
    R.string.google_cert_step_1,
    R.string.google_cert_step_2,
    R.string.google_cert_step_3,
    R.string.google_cert_step_4,
    R.string.google_cert_step_5,
)

/** The device ID (GSF) to register with Google for the Play Store to accept this PC, and how to do it, side by side. */
@Composable
fun GoogleCertificationPage(viewModel: DiagnosticsViewModel, onOpen: (Intent) -> Unit) {
    val bench = viewModel.googleCertification
    val ids by bench.ids.collectAsStateWithLifecycle()
    val reset by bench.reset.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { bench.refresh() }
    CardColumns(
        listOf<@Composable () -> Unit>(
            { SurfaceGroup(buildRows(ids, onOpen, reset, bench::resetData)) },
            {
                InformationGroup(
                    title = stringResource(R.string.google_cert_tutorial_title),
                    icon = Icons.Outlined.Checklist,
                    accent = Accent.SECONDARY,
                    rows = listOf { TutorialRow() },
                )
            },
        ),
    )
}

private fun buildRows(ids: GoogleIds?, onOpen: (Intent) -> Unit, reset: ResetState, onReset: () -> Unit): List<@Composable ColumnScope.() -> Unit> {
    val idRows = listOfNotNull(
        buildIdRow(R.string.google_cert_own_id, ids?.own),
        buildIdRow(R.string.google_cert_system_id, ids?.system),
    )
    return listOf<@Composable ColumnScope.() -> Unit>({ DescriptionRow() }) + idRows + listOf<@Composable ColumnScope.() -> Unit>({ OpenRow(onOpen) }, { ResetRow(reset, onReset) })
}

private fun buildIdRow(label: Int, id: GsfId?): (@Composable ColumnScope.() -> Unit)? {
    id ?: return null
    return { IdRow(label, id) }
}

@Composable
private fun DescriptionRow() {
    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        IconTile(Icons.Outlined.VerifiedUser, Accent.PRIMARY, size = 48.dp)
        Text(stringResource(R.string.google_cert_description), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
}

/** An ID in big even digits on a tonal block, with the button that copies it. */
@Composable
private fun IdRow(label: Int, id: GsfId) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SelectionContainer(Modifier.weight(1f)) {
                Text(
                    id.value ?: stringResource(R.string.google_cert_unreadable),
                    style = MaterialTheme.typography.titleLarge.tabular(),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                )
            }
            id.value?.let { value ->
                FilledTonalButton(onClick = { copy(context, value).also { copied = true } }, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                    Icon(COPY_ICONS.getValue(copied), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Text(stringResource(R.string.google_cert_copied.takeIf { copied } ?: R.string.google_cert_copy), Modifier.padding(start = ButtonDefaults.IconSpacing))
                }
            }
        }
    }
}

private val COPY_ICONS = mapOf(false to Icons.Outlined.ContentCopy, true to Icons.Outlined.Check)

@Composable
private fun OpenRow(onOpen: (Intent) -> Unit) {
    Row(Modifier.padding(16.dp)) {
        Button(onClick = { onOpen(Intent(Intent.ACTION_VIEW, REGISTRATION_PAGE)) }, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Text(stringResource(R.string.google_cert_open), Modifier.padding(start = ButtonDefaults.IconSpacing))
        }
    }
}

private val RESET_MESSAGES = mapOf(
    ResetState.DONE to R.string.google_cert_reset_done,
    ResetState.FAILED to R.string.google_cert_reset_failed,
)

/** Clears Google's data and asks for a new ID, after the person confirms. The answer shows under the button. */
@Composable
private fun ResetRow(state: ResetState, onReset: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.google_cert_reset_description), style = MaterialTheme.typography.bodyMedium)
        FilledTonalButton(onClick = { asking = true }, enabled = state != ResetState.RUNNING, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
            Icon(Icons.Outlined.RestartAlt, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Text(stringResource(R.string.google_cert_reset), Modifier.padding(start = ButtonDefaults.IconSpacing))
        }
        RESET_MESSAGES[state]?.let { Banner(Icons.Outlined.Info, stringResource(it), accent = Accent.NEUTRAL) }
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.google_cert_reset_confirm_title)) },
            text = { Text(stringResource(R.string.google_cert_reset_confirm)) },
            confirmButton = { TextButton(onClick = { asking = false; onReset() }) { Text(stringResource(R.string.google_cert_reset)) } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.google_cert_cancel)) } },
        )
    }
}

/** The steps, each with its number on a tonal circle, then what to expect. */
@Composable
private fun TutorialRow() {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TUTORIAL_STEPS.forEachIndexed { index, step ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                    Text(
                        "${index + 1}",
                        style = MaterialTheme.typography.labelLarge.tabular(),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                Text(stringResource(step), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Banner(Icons.Outlined.Info, stringResource(R.string.google_cert_changes), accent = Accent.NEUTRAL)
    }
}

/** The ID goes only to the clipboard, flagged sensitive so the keyboard and the overlay do not show it. */
private fun copy(context: Context, value: String) {
    val clip = ClipData.newPlainText("", value).apply {
        description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}
