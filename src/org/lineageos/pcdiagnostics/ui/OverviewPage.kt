package org.lineageos.pcdiagnostics.ui

import android.os.Build
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Monitor
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import org.lineageos.pcdiagnostics.DiagnosticsViewModel
import org.lineageos.pcdiagnostics.LiveReadings
import org.lineageos.pcdiagnostics.R
import org.lineageos.pcdiagnostics.SuiteController
import org.lineageos.pcdiagnostics.SuiteKind
import org.lineageos.pcdiagnostics.core.BatteryInfo
import org.lineageos.pcdiagnostics.core.BatterySuite
import org.lineageos.pcdiagnostics.core.ChartScale
import org.lineageos.pcdiagnostics.core.GpuReading
import org.lineageos.pcdiagnostics.core.GpuVendor
import org.lineageos.pcdiagnostics.core.IdleShare

/** The CPU charts' span: as many readings as fit in two minutes at the current refresh interval. */
private const val CHART_MILLIS = 120_000L
private val AXIS_STEPS = listOf(100, 50, 0)

/** The device, a summary row, then battery (when there is one), CPU, memory and storage with their live numbers and tests. */
@Composable
fun OverviewPage(viewModel: DiagnosticsViewModel) {
    val readings by viewModel.readings.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
        TonalLabel(stringResource(R.string.device_summary, Build.MODEL, Build.VERSION.RELEASE), Accent.SECONDARY)
        SummaryStats(readings)
        CardColumns(
            buildList<@Composable () -> Unit> {
                readings.battery?.let { battery -> add { BatteryCard(battery, viewModel.suites.getValue(SuiteKind.BATTERY)) } }
                add { CpuCard(readings, viewModel.suites.getValue(SuiteKind.CPU)) }
                readings.cpuIdle.takeIf { it.isNotEmpty() }?.let { idle -> add { IdleCard(idle) } }
                readings.gpus.forEach { gpu -> add { GpuCard(gpu) } }
                add {
                    AmountCard(
                        title = stringResource(R.string.memory_title),
                        icon = Icons.Outlined.Memory,
                        accent = Accent.SECONDARY,
                        usedBytes = readings.memory.usedBytes,
                        totalBytes = readings.memory.totalBytes,
                        usedFraction = readings.memory.usedFraction,
                        suite = viewModel.suites.getValue(SuiteKind.MEMORY),
                        runLabel = stringResource(R.string.run_memory),
                    )
                }
                add {
                    AmountCard(
                        title = stringResource(R.string.storage_title),
                        icon = Icons.Outlined.Storage,
                        accent = Accent.TERTIARY,
                        usedBytes = readings.storage.usedBytes,
                        totalBytes = readings.storage.totalBytes,
                        usedFraction = readings.storage.usedFraction,
                        suite = viewModel.suites.getValue(SuiteKind.STORAGE),
                        runLabel = stringResource(R.string.run_storage),
                    )
                }
            },
        )
    }
}

/** The numbers at a glance: CPU with its trend, memory and storage with their bars, and the battery level. */
@Composable
private fun SummaryStats(readings: LiveReadings) {
    val colors = MaterialTheme.colorScheme
    val cpu = animateNumber(readings.cpuUsage.totalPercent.toFloat())
    val cards = buildList<@Composable (Modifier) -> Unit> {
        add { modifier ->
            StatCard(stringResource(R.string.cpu_title), stringResource(R.string.percent_value, cpu.roundToInt()), Icons.Outlined.DeveloperBoard, Accent.PRIMARY, modifier) {
                Sparkline(buildUnitPoints(readings.cpuHistory.map { it.totalPercent }, readings.refreshMillis), colors.primary)
            }
        }
        add { modifier ->
            AmountStat(R.string.memory_title, readings.memory.usedBytes, readings.memory.totalBytes, readings.memory.usedFraction, Icons.Outlined.Memory, Accent.SECONDARY, colors.secondary, modifier)
        }
        add { modifier ->
            AmountStat(R.string.storage_title, readings.storage.usedBytes, readings.storage.totalBytes, readings.storage.usedFraction, Icons.Outlined.Storage, Accent.TERTIARY, colors.tertiary, modifier)
        }
        readings.battery?.let { battery ->
            add { modifier ->
                StatCard(
                    stringResource(R.string.battery_title),
                    stringResource(R.string.percent_value, battery.levelPercent.roundToInt()),
                    Icons.Outlined.BatteryChargingFull,
                    Accent.PRIMARY,
                    modifier,
                    caption = stringResource(Texts.BATTERY_STATUSES.getValue(battery.status)),
                ) { UsagePill((battery.levelPercent / 100).toFloat(), color = colors.primary, height = 8.dp) }
            }
        }
    }
    StatGrid(cards)
}

@Composable
private fun AmountStat(label: Int, usedBytes: Long, totalBytes: Long, fraction: Float, icon: ImageVector, accent: Accent, color: Color, modifier: Modifier) {
    val context = LocalContext.current
    StatCard(
        stringResource(label),
        Formatter.formatFileSize(context, usedBytes),
        icon,
        accent,
        modifier,
        caption = stringResource(R.string.amount_total, Formatter.formatFileSize(context, totalBytes)),
    ) { UsagePill(fraction, color = color, height = 8.dp) }
}

@Composable
fun SuiteRowFor(suite: SuiteController, runLabel: String) {
    val state by suite.state.collectAsStateWithLifecycle()
    TestSuiteRow(state, runLabel, suite::start, suite::stop)
}

@Composable
private fun unavailable() = stringResource(R.string.value_unavailable)

@Composable
private fun BatteryCard(battery: BatteryInfo, suite: SuiteController) {
    val runLabel = stringResource(Texts.RATE_RUN_LABELS.getValue(BatterySuite.chooseKind(battery)))
    InformationGroup(
        title = stringResource(R.string.battery_title),
        subtitle = battery.designCapacityMah?.let { stringResource(R.string.battery_capacity, it) },
        icon = Icons.Outlined.BatteryChargingFull,
        rows = buildList<@Composable ColumnScope.() -> Unit> {
            add { BatteryLevel(battery) }
            add {
                CellRow(
                    listOf(
                        stringResource(R.string.battery_health) to (battery.healthPercent?.let { stringResource(R.string.percent_value, it) } ?: unavailable()),
                        stringResource(R.string.battery_cycles) to (battery.cycleCount?.toString() ?: unavailable()),
                        stringResource(R.string.battery_current) to (battery.currentMa?.let { stringResource(R.string.battery_current_value, it) } ?: unavailable()),
                    ),
                )
            }
            val cells = listOfNotNull(
                battery.powerWatts?.let { stringResource(R.string.battery_power) to stringResource(R.string.power_value, it) },
                battery.celsius?.let { stringResource(R.string.battery_temperature) to stringResource(R.string.cpu_temperature_value, it) },
            )
            if (cells.isNotEmpty()) add { CellRow(cells) }
            add { SuiteRowFor(suite, runLabel) }
        },
    )
}

/** Measured values side by side. Callers leave out what they could not read. */
@Composable
private fun CellRow(cells: List<Pair<String, String>>) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        cells.forEach { (label, value) -> MetricCell(label, value, Modifier.weight(1f)) }
    }
}

private val GPU_VENDOR_NAMES = mapOf(GpuVendor.INTEL to "Intel", GpuVendor.AMD to "AMD")
private const val GPU_CELLS_PER_ROW = 3

/** One GPU: its busy share, clock, idle share, temperature and power. A suspended one shows only that. */
@Composable
private fun GpuCard(gpu: GpuReading) {
    val clock = gpu.freqMhz?.let { current ->
        gpu.maxFreqMhz?.let { stringResource(R.string.gpu_clock_value, current, it) } ?: stringResource(R.string.gpu_clock_current_value, current)
    }
    val cells = listOfNotNull(
        gpu.busyPercent?.let { stringResource(R.string.gpu_busy) to stringResource(R.string.percent_value, it) },
        clock?.let { stringResource(R.string.gpu_clock) to it },
        gpu.idlePercent?.let { stringResource(R.string.gpu_idle) to stringResource(R.string.percent_value, it) },
        gpu.celsius?.let { stringResource(R.string.cpu_temperature) to stringResource(R.string.cpu_temperature_value, it) },
        gpu.watts?.let { stringResource(R.string.battery_power) to stringResource(R.string.power_value, it) },
    )
    val details: List<@Composable ColumnScope.() -> Unit> = when {
        gpu.isSuspended -> listOf { MetricCell(stringResource(R.string.gpu_state), stringResource(R.string.gpu_suspended)) }
        else -> cells.chunked(GPU_CELLS_PER_ROW).map { row ->
            val line: @Composable ColumnScope.() -> Unit = { CellRow(row) }
            line
        }
    }
    val unavailableRow: @Composable ColumnScope.() -> Unit = {
        MetricCell(stringResource(R.string.gpu_state), unavailable())
    }
    InformationGroup(
        title = stringResource(R.string.gpu_title, GPU_VENDOR_NAMES.getValue(gpu.vendor)),
        subtitle = stringResource(R.string.gpu_subtitle, gpu.driver.name.lowercase(), gpu.pciId),
        icon = Icons.Outlined.Monitor,
        accent = Accent.TERTIARY,
        rows = details.ifEmpty { listOf(unavailableRow) },
    )
}

/** The share of the CPUs' time in each idle state (C-state), as bars. */
@Composable
private fun IdleCard(shares: List<IdleShare>) {
    InformationGroup(
        title = stringResource(R.string.cstates_title),
        icon = Icons.Outlined.Bedtime,
        accent = Accent.SECONDARY,
        rows = listOf {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                shares.forEach { share ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(share.state, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                stringResource(R.string.percent_value, share.percent),
                                style = MaterialTheme.typography.bodyMedium.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        UsagePill(share.percent / 100f, color = MaterialTheme.colorScheme.secondary, height = 8.dp)
                    }
                }
            }
        },
    )
}

@Composable
private fun BatteryLevel(battery: BatteryInfo) {
    val minutes = battery.minutesLeft
    val timeText = Texts.BATTERY_TIMES[battery.status]?.takeIf { minutes != null }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.percent_value, battery.levelPercent.roundToInt()),
                style = MaterialTheme.typography.displaySmall.tabular(),
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(Texts.BATTERY_STATUSES.getValue(battery.status)),
                Modifier.padding(bottom = 6.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        UsagePill((battery.levelPercent / 100).toFloat(), height = 12.dp)
        timeText?.let { text ->
            val total = minutes ?: 0
            Text(stringResource(text, total / 60, total % 60), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CpuCard(readings: LiveReadings, suite: SuiteController) {
    val colors = MaterialTheme.colorScheme
    val usage = readings.cpuUsage
    val user = animateNumber(usage.userPercent.toFloat())
    val system = animateNumber(usage.systemPercent.toFloat())
    InformationGroup(
        title = stringResource(R.string.cpu_title),
        subtitle = stringResource(R.string.cpu_model_threads, readings.cpuModel.name, readings.cpuModel.threads),
        icon = Icons.Outlined.DeveloperBoard,
        rows = listOf(
            {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    AreaChart(
                        listOf(
                            UnitSeries(buildUnitPoints(readings.cpuHistory.map { it.userPercent }, readings.refreshMillis), colors.primary),
                            UnitSeries(buildUnitPoints(readings.cpuHistory.map { it.systemPercent }, readings.refreshMillis), colors.tertiary),
                        ),
                        axisLabels = AXIS_STEPS.map { stringResource(R.string.percent_value, it) },
                        timeLabels = listOf(stringResource(R.string.chart_start), stringResource(R.string.chart_now)),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LegendChip(stringResource(R.string.cpu_user), stringResource(R.string.percent_value, user.roundToInt()), colors.primary)
                        LegendChip(stringResource(R.string.cpu_system), stringResource(R.string.percent_value, system.roundToInt()), colors.tertiary)
                    }
                }
            },
            {
                CellRow(
                    listOf(
                        stringResource(R.string.cpu_current_usage) to stringResource(R.string.percent_value, usage.totalPercent.roundToInt()),
                        stringResource(R.string.cpu_temperature) to (readings.cpuMilliCelsius?.let { stringResource(R.string.cpu_temperature_value, it / 1000.0) } ?: unavailable()),
                        stringResource(R.string.cpu_speed) to (readings.cpuSpeedKhz?.let { stringResource(R.string.cpu_speed_value, it / 1_000_000.0) } ?: unavailable()),
                    ),
                )
            },
            { SuiteRowFor(suite, stringResource(R.string.run_cpu)) },
        ),
    )
}

/** Memory or storage: how much is used of the total, with a bar, and the card's tests. */
@Composable
private fun AmountCard(
    title: String,
    icon: ImageVector,
    accent: Accent,
    usedBytes: Long,
    totalBytes: Long,
    usedFraction: Float,
    suite: SuiteController,
    runLabel: String,
) {
    val context = LocalContext.current
    val color = accent.colors().strong
    InformationGroup(
        title = title,
        icon = icon,
        accent = accent,
        rows = listOf(
            {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(R.string.amount_used, Formatter.formatFileSize(context, usedBytes)),
                        style = MaterialTheme.typography.headlineSmall.tabular(),
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        stringResource(R.string.amount_total, Formatter.formatFileSize(context, totalBytes)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    UsagePill(usedFraction, Modifier.padding(top = 10.dp), color = color, height = 12.dp)
                }
            },
            { SuiteRowFor(suite, runLabel) },
        ),
    )
}

/** Percent values read every [refreshMillis] as chart points, newest on the right. */
private fun buildUnitPoints(values: List<Double>, refreshMillis: Long): List<Offset> =
    ChartScale((CHART_MILLIS / refreshMillis).toInt(), maxValue = 100.0).buildPoints(values).map { Offset(it.x, it.y) }
