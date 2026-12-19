package org.lineageos.pcdiagnostics.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.FilterOutputStream
import java.io.OutputStream
import java.nio.file.Files

/**
 * One line per entry of a sysfs folder: its name, the [attributes] it has (`name=value`, quoted when the value
 * has spaces) and, when [driverLink] is set, the driver bound to it (the name the link points to, or `none`).
 * An attribute can sit in a subfolder of the entry (`power/control`).
 */
class SysfsTable(private val attributes: List<String>, private val driverLink: String? = null) {
    /** Only the entries whose name [isListed] takes. */
    fun describe(folder: File, isListed: (String) -> Boolean = { true }): String {
        val entries = folder.listFiles()?.sortedBy { it.name } ?: throw FileNotFoundException("${folder.path} cannot be listed")
        return entries.filter { isListed(it.name) }.map(::describeEntry).ifEmpty { listOf(NONE) }.joinToString("") { "$it\n" }
    }

    private fun describeEntry(entry: File): String {
        val values = attributes.mapNotNull { name -> readValue(File(entry, name))?.let { "$name=${quote(it)}" } }
        val driver = driverLink?.let { "driver=${readDriver(File(entry, it))}" }
        return (listOf(entry.name) + values + listOfNotNull(driver)).joinToString(" ")
    }

    private fun readValue(file: File): String? = runCatching { file.readText().trim() }.getOrNull()

    private fun readDriver(link: File): String = runCatching { Files.readSymbolicLink(link.toPath()).fileName.toString() }.getOrDefault(NONE_DRIVER)

    private fun quote(value: String) = value.takeUnless { WHITESPACE.containsMatchIn(it) } ?: "\"$value\""

    companion object {
        private const val NONE = "(none)"
        private const val NONE_DRIVER = "none"

        val PCI = SysfsTable(listOf("vendor", "device", "subsystem_vendor", "subsystem_device", "class"), driverLink = "driver")

        /** Devices (ids, class, names) and their interfaces (class), each with its driver. */
        val USB = SysfsTable(listOf("idVendor", "idProduct", "bDeviceClass", "bInterfaceClass", "manufacturer", "product"), driverLink = "driver")

        val NET = SysfsTable(listOf("operstate", "address"), driverLink = "device/driver")

        val RFKILL = SysfsTable(listOf("type", "name", "state", "soft", "hard"))

        /** The display connectors: plugged or not, and whether the kernel drives them. */
        val DRM = SysfsTable(listOf("status", "enabled", "dpms"))

        /** The kernel's wakeup sources, to name what woke the PC or kept it awake. */
        val WAKEUP = SysfsTable(listOf("name", "active_count", "event_count", "wakeup_count", "total_time_ms", "last_change_ms"))

        /** Batteries and chargers: what the PC draws now (µW, µA, µV) and how full the battery is. */
        val POWER_SUPPLY = SysfsTable(listOf("type", "online", "status", "power_now", "current_now", "voltage_now", "energy_now", "capacity"))

        val CPUFREQ = SysfsTable(
            listOf("scaling_driver", "scaling_governor", "energy_performance_preference", "scaling_min_freq", "scaling_max_freq"),
        )

        /** Runtime PM of each PCI device, and whether its link may use ASPM L1. */
        val PCI_POWER = SysfsTable(listOf("class", "vendor", "device", "power/control", "power/runtime_status", "link/l1_aspm"))

        val USB_POWER = SysfsTable(listOf("idVendor", "idProduct", "power/control", "power/runtime_status"))

        /** amdgpu's adaptive backlight level (0 off to 4) of a built-in panel. */
        val PANEL_POWER = SysfsTable(listOf("amdgpu/panel_power_savings"))

        val GPU_BUSY = SysfsTable(listOf("device/gpu_busy_percent"))

        /** A CPU's idle states: how long it spent in each (µs) and how often it went there. */
        val CPUIDLE_STATE = SysfsTable(listOf("name", "time", "usage"))

        /** AMD's power management controller (amd_pmc): the SMU firmware that runs s0ix. */
        val AMD_PMC = SysfsTable(listOf("smu_fw_version", "smu_program"))
    }
}

/**
 * Where the logs come from: the sysfs and proc roots (`/sys` and `/proc` on the device), the commands, and what
 * the app reads from Android (radios as WifiManager and BluetoothAdapter report them, build fields).
 * [bootLogs] is where the system keeps the logs of the last starts (a folder per start, boot-1 is this one).
 * [sleep] waits between the GPU load samples. [readContainerLogs] asks pc-containerd for the Linux containers' logs.
 */
class LogSources(
    val sysfs: File,
    val proc: File,
    val runner: CommandRunner,
    val readRadios: () -> List<Pair<String, String>>,
    val readBuild: () -> List<Pair<String, String>>,
    val bootLogs: File,
    val sleep: (millis: Long) -> Unit = Thread::sleep,
    val readContainerLogs: () -> List<ContainerLog> = { emptyList() },
)

/** The end of a Linux container's sound and graphics install log (PcTerminal's `/var/log/pc-base-packages.log`). */
class ContainerLog(val name: String, val distro: String, val log: String)

/** The files of the logs zip, in order. */
object LogCollectors {
    private val LOGCAT = listOf("logcat", "-d", "-b", "all", "-v", "threadtime")
    private val KERNEL_LOGCAT = listOf("logcat", "-d", "-b", "kernel")
    private val DMESG = listOf("dmesg")
    private const val NONE = "(none)\n"
    /** The firmware's ACPI tables, beside the boot folders (device/pc/pc_x86_64's pc-bootlog.sh copies them each start). */
    private const val ACPI = "acpi"
    /** What i915's `error` file says when the GPU has not hung since the start (or since the file was cleared). */
    private const val NO_GPU_ERROR = "No error state collected"
    private const val MIB = 1024L * 1024
    private const val MAX_GPU_ERROR_BYTES = 8 * MIB

    /**
     * [withTrace] false (privacy mode) leaves out the perfetto trace and never runs perfetto: a binary trace holds
     * window and process names and cannot be redacted.
     */
    fun build(sources: LogSources, withTrace: Boolean = true): List<LogPart> =
        buildParts(sources, PowerTrace(sources.runner).takeIf { withTrace })

    private fun buildParts(sources: LogSources, trace: PowerTrace?): List<LogPart> = listOf(
        buildCommandPart("logcat.txt", sources.runner, LOGCAT),
        buildCommandPart("kernel.txt", sources.runner, KERNEL_LOGCAT, DMESG),
        buildCommandPart("getprop.txt", sources.runner, listOf("getprop")),
        buildTextPart("modules.txt") { File(sources.proc, "modules").readText() },
        buildTextPart("pci.txt") { SysfsTable.PCI.describe(File(sources.sysfs, "bus/pci/devices")) },
        buildTextPart("usb.txt") { SysfsTable.USB.describe(File(sources.sysfs, "bus/usb/devices")) },
        buildTextPart("network.txt") { buildNetworkReport(sources) },
        buildTextPart("connectivity.txt") { buildConnectivityReport(sources) },
        buildTextPart("sound.txt") { buildSoundReport(sources) },
        buildCommandPart("dumpsys-wifi.txt", sources.runner, listOf("dumpsys", "wifi")),
        buildCommandPart("dumpsys-bluetooth.txt", sources.runner, listOf("dumpsys", "bluetooth_manager")),
        buildCommandPart("dumpsys-alarm.txt", sources.runner, listOf("dumpsys", "alarm")),
        buildCommandPart("dumpsys-deviceidle.txt", sources.runner, listOf("dumpsys", "deviceidle")),
        buildCommandPart("dumpsys-suspend.txt", sources.runner, listOf("dumpsys", "suspend_control_internal")),
        buildCommandPart("dumpsys-power.txt", sources.runner, listOf("dumpsys", "power")),
        buildTextPart("power.txt") { buildPowerReport(sources, trace) },
        buildCommandPart("dumpsys-surfaceflinger.txt", sources.runner, listOf("dumpsys", "SurfaceFlinger")),
        buildTextPart("display.txt") { buildDisplayReport(sources) },
        buildCommandPart("dumpsys-sensorservice.txt", sources.runner, listOf("dumpsys", "sensorservice")),
        buildCommandPart("dumpsys-window-displays.txt", sources.runner, listOf("dumpsys", "window", "displays")),
        buildCommandPart("dumpsys-input.txt", sources.runner, listOf("dumpsys", "input")),
        buildTextPart("wakeup-sources.txt") { readWakeupSources(sources) },
        buildTextPart("rtc.txt") { buildRtcReport(sources) },
        buildTextPart("wakeup-reasons.txt") { buildWakeupReasonsReport(sources) },
        buildTextPart("build.txt") { formatFields(sources.readBuild() + ("/proc/version" to readProcVersion(sources))) },
    ) + listOfNotNull(trace?.let { LogPart("power-trace.pftrace") { out -> it.copyTo(out) } }) +
        buildGpuErrorParts(File(sources.sysfs, "class/drm")) + buildBootParts(sources.bootLogs) + buildAcpiParts(File(sources.bootLogs, ACPI)) +
        buildContainerParts(sources)

    /**
     * Each Linux container's install log as `containers/<name>.txt`, to see why its sound and graphics did not
     * install. No file without containers; `containers.txt` says why when pc-containerd cannot be asked.
     */
    private fun buildContainerParts(sources: LogSources): List<LogPart> =
        runCatching(sources.readContainerLogs).fold(
            onSuccess = { logs -> logs.map { buildTextPart("containers/${it.name}.txt") { "distro: ${it.distro}\n\n${it.log}" } } },
            onFailure = { error -> listOf(buildTextPart("containers.txt") { "Could not ask pc-containerd: $error\n" }) },
        )

    /**
     * i915's GPU error state of each card as `gpu-error-card0.txt` (#387): the engine that hung, the process and pid
     * behind the GPU HANG, and the registers and buffers the driver captured. Only a card whose file holds a capture:
     * without one it says "No error state collected", and a file that cannot be read is left out too. A capture can
     * be large, so the file is cut at [MAX_GPU_ERROR_BYTES].
     */
    private fun buildGpuErrorParts(drm: File): List<LogPart> =
        drm.listFiles().orEmpty().filter { DRM_CARD.matches(it.name) }.sortedBy { it.name }
            .map { File(it, "error") }.filter(::hasGpuError)
            .map { file -> LogPart("gpu-error-${file.parentFile?.name}.txt") { out -> copyAtMost(file, out, MAX_GPU_ERROR_BYTES) } }

    private fun hasGpuError(file: File): Boolean =
        runCatching { file.bufferedReader().use { it.readLine() } }.getOrNull()?.trim().let { !it.isNullOrEmpty() && it != NO_GPU_ERROR }

    /** The file's first [limit] bytes, and a line saying it was cut when there was more. */
    private fun copyAtMost(file: File, out: OutputStream, limit: Long) {
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var copied = 0L
            generateSequence { input.read(buffer, 0, minOf(buffer.size.toLong(), limit - copied).toInt()).takeIf { it > 0 } }
                .forEach { count ->
                    out.write(buffer, 0, count)
                    copied += count
                }
            input.read().takeIf { it >= 0 }?.let { out.write("\n# cut at ${limit / MIB} MiB\n".toByteArray()) }
        }
    }

    /** The files of every start, as `boots/boot-2/kernel.txt`; when there are none, why. */
    private fun buildBootParts(folder: File): List<LogPart> =
        findFiles(folder).filterNot { it.startsWith(File(folder, ACPI)) }.map { buildFilePart("boots/${it.relativeTo(folder).path}", it) }
            .ifEmpty { listOf(buildTextPart("boots.txt") { "No logs of earlier starts in ${folder.path}\n" }) }

    /**
     * The DSDT and SSDTs as `acpi/dsdt.dat`, `acpi/ssdt1.dat`, unchanged so that `iasl -d` reads them: binary tables,
     * which the privacy filter would only damage. None on a system that does not copy them.
     */
    private fun buildAcpiParts(folder: File): List<LogPart> = findFiles(folder).map { buildFilePart("acpi/${it.name}", it, raw = true) }

    private fun findFiles(folder: File): List<File> = folder.walkTopDown().filter(File::isFile).sortedBy { it.path }.toList()

    private fun buildFilePart(fileName: String, file: File, raw: Boolean = false) =
        LogPart(fileName, raw) { out -> file.inputStream().use { it.copyTo(out) } }

    private fun readProcVersion(sources: LogSources) = readOrExplain { File(sources.proc, "version").readText() }.trim()

    /**
     * The sound cards, what each display's sound gives (the ELD the kernel keeps for every HDMI and DisplayPort pin)
     * and the pins of the HD Audio codecs, with the display connectors, to see why a monitor plays no sound.
     */
    private fun buildSoundReport(sources: LogSources) = formatSections(
        listOf(
            "cards" to { File(sources.proc, "asound/cards").readText() },
            "pcm" to { File(sources.proc, "asound/pcm").readText() },
            "eld" to { readSoundFiles(sources, "eld#") },
            "codec" to { readSoundFiles(sources, "codec#") },
            "connectors" to { SysfsTable.DRM.describe(File(sources.sysfs, "class/drm")) },
        ),
    )

    private fun readSoundFiles(sources: LogSources, prefix: String): String =
        File(sources.proc, "asound").listFiles { card -> card.name.startsWith("card") }.orEmpty()
            .sortedBy { it.name }
            .flatMap { card -> card.listFiles { file -> file.name.startsWith(prefix) }.orEmpty().sortedBy { it.name } }
            .joinToString("") { file -> "${file.parentFile?.name}/${file.name}\n${readOrExplain { file.readText() }}\n" }
            .ifEmpty { "(none)\n" }

    /** The kernel's full table from debugfs; when it cannot be read (not mounted, not allowed), `/sys/class/wakeup`. */
    private fun readWakeupSources(sources: LogSources): String {
        val debugfs = File(sources.sysfs, "kernel/debug/wakeup_sources")
        val wakeup = File(sources.sysfs, "class/wakeup")
        return runCatching { "[${debugfs.path}]\n${debugfs.readText()}" }
            .getOrElse { error -> "# ${debugfs.path}: $error\n[${wakeup.path}]\n${SysfsTable.WAKEUP.describe(wakeup)}" }
    }

    /** The RTC's time and the alarm set in it (epoch seconds, empty when none): the alarm that wakes the PC from sleep. */
    private fun buildRtcReport(sources: LogSources) = formatSections(
        listOf(
            "/proc/driver/rtc" to { File(sources.proc, "driver/rtc").readText() },
            "wakealarm" to { readOrNone(File(sources.sysfs, "class/rtc/rtc0/wakealarm")) },
        ),
    )

    /** Why the PC woke up last and how long it slept, when the kernel keeps them. */
    private fun buildWakeupReasonsReport(sources: LogSources) = formatSections(
        listOf("last_resume_reason", "last_suspend_time").map { name ->
            name to { readOrNone(File(sources.sysfs, "kernel/wakeup_reasons/$name")) }
        },
    )

    private fun readOrNone(file: File): String = file.readText().ifBlank { NONE }

    /** Single files under /sys that set how much power the PC may draw. */
    private val POWER_FILES = listOf(
        "devices/system/cpu/amd_pstate/status",
        "devices/system/cpu/intel_pstate/status",
        "devices/system/cpu/intel_pstate/no_turbo",
        "module/pcie_aspm/parameters/policy",
        "firmware/acpi/platform_profile",
        "power/mem_sleep",
        "devices/system/cpu/cpuidle/current_driver",
        "devices/system/cpu/cpuidle/current_governor",
    )

    /**
     * How long the PC really reached its low power state while asleep or idle: Intel's LPIT counters, and what
     * debugfs keeps when it is mounted and readable (AMD's s0ix statistics from the SMU, Intel's SLP_S0 residency).
     */
    private val S0IX_FILES = listOf(
        "devices/system/cpu/cpuidle/low_power_idle_system_residency_us",
        "devices/system/cpu/cpuidle/low_power_idle_cpu_residency_us",
        "kernel/debug/amd_pmc/s0ix_stats",
        "kernel/debug/pmc_core/slp_s0_residency_usec",
        "kernel/debug/pmc_core/package_cstate_show",
    )

    /** The GPU clocks: amdgpu's DPM levels (the current one marked `*`), i915's and xe's frequencies (MHz). */
    private val GPU_CLOCK_FILES = listOf(
        "device/power_dpm_force_performance_level",
        "device/pp_dpm_sclk",
        "device/pp_dpm_mclk",
        "device/pp_dpm_fclk",
        "device/pp_dpm_socclk",
        "gt_cur_freq_mhz",
        "gt_act_freq_mhz",
        "gt_min_freq_mhz",
        "gt_max_freq_mhz",
        "gt_boost_freq_mhz",
        "device/tile0/gt0/freq0/cur_freq",
        "device/tile0/gt0/freq0/act_freq",
    )
    private val CONNECTOR_FILES = listOf("status", "enabled", "modes")
    private val DRM_CARD = Regex("card[0-9]+")
    private val DRM_CONNECTOR = Regex("card[0-9]+-.+")
    private val CPU = Regex("cpu[0-9]+")
    private val DRI_MINOR = Regex("[0-9]+")
    /** The blocks of debugfs' dri/N/state that say which mode each CRTC drives and which connector it feeds. */
    private val DRI_STATE_BLOCKS = listOf("crtc[", "connector[")

    private fun readValueOrNone(file: File): String = runCatching { file.readText().trim() }.getOrDefault(NONE.trim())

    /** The file's lines on one line, joined by " | "; null when it cannot be read or is empty. */
    private fun readJoined(file: File): String? =
        runCatching { file.readLines().map(String::trim).filter(String::isNotEmpty).joinToString(" | ") }.getOrNull()?.ifEmpty { null }

    /**
     * A snapshot of what draws power: the batteries, the CPU frequency policies and idle states, how deep and how
     * long the PC slept, ASPM and runtime PM of every PCI and USB device, the panel's power savings, the GPU's load
     * and clocks, the display modes and the busiest processes.
     */
    private fun buildPowerReport(sources: LogSources, trace: PowerTrace?) = formatSections(
        listOf(
            "power_supply" to { SysfsTable.POWER_SUPPLY.describe(File(sources.sysfs, "class/power_supply")) },
            "cpufreq" to { SysfsTable.CPUFREQ.describe(File(sources.sysfs, "devices/system/cpu/cpufreq")) { it.startsWith("policy") } },
            "files" to { formatFields(POWER_FILES.map { it to readValueOrNone(File(sources.sysfs, it)) }) },
            "cpuidle" to { describeCpuIdle(File(sources.sysfs, "devices/system/cpu")) },
            "suspend_stats" to { describeFolderFiles(File(sources.sysfs, "power/suspend_stats")) },
            "s0ix" to { formatFields(S0IX_FILES.map { it to (readJoined(File(sources.sysfs, it)) ?: NONE.trim()) }) },
            "amd_pmc" to { describeIfPresent(SysfsTable.AMD_PMC, File(sources.sysfs, "bus/platform/drivers/amd_pmc")) { ':' in it } },
            "pci" to { SysfsTable.PCI_POWER.describe(File(sources.sysfs, "bus/pci/devices")) },
            // Interfaces ("1-2:1.0") have no power control of their own.
            "usb" to { SysfsTable.USB_POWER.describe(File(sources.sysfs, "bus/usb/devices")) { ':' !in it } },
            "panel_power_savings" to { SysfsTable.PANEL_POWER.describe(File(sources.sysfs, "class/drm")) { it.startsWith("card") && "-eDP-" in it } },
            "gpu_busy_percent" to { SysfsTable.GPU_BUSY.describe(File(sources.sysfs, "class/drm")) { DRM_CARD.matches(it) } },
            "gpu_clocks" to { describeFiles(File(sources.sysfs, "class/drm"), GPU_CLOCK_FILES) { DRM_CARD.matches(it) } },
            "drm_modes" to { describeFiles(File(sources.sysfs, "class/drm"), CONNECTOR_FILES) { DRM_CONNECTOR.matches(it) } },
            "drm_current_mode" to { readDriStates(File(sources.sysfs, "kernel/debug/dri")) },
            "dumpsys cpuinfo" to { runToText(sources.runner, listOf("dumpsys", "cpuinfo")) },
            // The trace records in the background while top takes its two samples, so the report stays short.
            "top -H" to {
                trace?.start()
                // Two samples five seconds apart: the second shows which thread of a busy process spins.
                runToText(sources.runner, listOf("top", "-H", "-b", "-n", "2", "-d", "5", "-m", "40"))
            },
            "dumpsys window windows" to { runToText(sources.runner, listOf("dumpsys", "window", "windows")) },
            "dumpsys gfxinfo com.android.launcher3 framestats" to {
                runToText(sources.runner, listOf("dumpsys", "gfxinfo", "com.android.launcher3", "framestats"))
            },
        ),
    )

    /** Each CPU's idle states, `cpu0 state1 name=C1 time=... usage=...`. */
    private fun describeCpuIdle(cpus: File): String =
        cpus.listFiles().orEmpty().filter { CPU.matches(it.name) && File(it, "cpuidle").isDirectory }
            .sortedBy { it.name.removePrefix("cpu").toInt() }
            .joinToString("") { cpu ->
                SysfsTable.CPUIDLE_STATE.describe(File(cpu, "cpuidle")) { it.startsWith("state") }.lines()
                    .filter(String::isNotEmpty).joinToString("") { "${cpu.name} $it\n" }
            }
            .ifEmpty { NONE }

    /** Every file of [folder] as `name: value`. */
    private fun describeFolderFiles(folder: File): String {
        val files = folder.listFiles()?.filter(File::isFile)?.sortedBy { it.name } ?: throw FileNotFoundException("${folder.path} cannot be listed")
        return formatFields(files.map { it.name to (readJoined(it) ?: NONE.trim()) }).ifEmpty { NONE }
    }

    /** `entry/file: value` for each entry of [folder] that [isListed] takes and each of [files] it can read. */
    private fun describeFiles(folder: File, files: List<String>, isListed: (String) -> Boolean): String {
        val entries = folder.listFiles()?.filter { isListed(it.name) }?.sortedBy { it.name } ?: throw FileNotFoundException("${folder.path} cannot be listed")
        val lines = entries.flatMap { entry -> files.mapNotNull { name -> readJoined(File(entry, name))?.let { "${entry.name}/$name: $it" } } }
        return lines.joinToString("") { "$it\n" }.ifEmpty { NONE }
    }

    /** A driver's devices when the driver is loaded; `(none)` on a PC without it. */
    private fun describeIfPresent(table: SysfsTable, folder: File, isListed: (String) -> Boolean): String =
        folder.takeIf(File::isDirectory)?.let { table.describe(it, isListed) } ?: NONE

    /**
     * The mode each CRTC drives now and the connector it feeds, from debugfs' atomic state (`mode: "2560x1600": 120
     * ...`, the name then the refresh rate). Sysfs only lists the modes a connector offers.
     */
    private fun readDriStates(dri: File): String = listDriMinors(dri).joinToString("") { minor ->
        "dri/${minor.name}\n${readOrExplain { selectStateBlocks(File(minor, "state").readLines()) }}"
    }.ifEmpty { NONE }

    /** debugfs' DRM minors (`dri/0`, `dri/128`), in order. */
    private fun listDriMinors(dri: File): List<File> =
        dri.listFiles()?.filter { DRI_MINOR.matches(it.name) }?.sortedBy { it.name.toInt() } ?: throw FileNotFoundException("${dri.path} cannot be listed")

    // A block is an unindented line (a plane, a CRTC, a connector) and the indented lines after it.
    private fun selectStateBlocks(lines: List<String>): String {
        var isKept = false
        return lines.filter { line ->
            if (!line.startsWith("\t") && !line.startsWith(" ")) isKept = DRI_STATE_BLOCKS.any(line::startsWith)
            isKept
        }.joinToString("") { "$it\n" }.ifEmpty { NONE }
    }

    private val VISIBLE_WINDOWS = listOf("dumpsys", "window", "visible")
    private val SURFACE_FLINGER_LAYERS = listOf("dumpsys", "SurfaceFlinger", "--list")
    private val WINDOW_START = Regex("""(?m)^\s*Window #[0-9]+ """)
    private val WINDOW_PACKAGE = Regex(""" package=(\S+)""")
    /** `RequestedLayerState{name parentId=3 z=1}`: the name ends at the first field or at the closing brace. */
    private val LAYER_NAME = Regex("""^RequestedLayerState\{(.+?)(?: parentId=| relativeParentId=| mirrorId=| !handle| z=| layerStack=|\}$)""")
    private const val MAX_GFXINFO_PACKAGES = 5
    private const val MAX_LATENCY_LAYERS = 4

    /** amdgpu's panel self refresh (PSR) and panel replay of each built-in panel, from debugfs. */
    private val PANEL_REFRESH_FILES = listOf(
        "psr_capability", "psr_state", "psr_residency", "replay_capability", "replay_state", "replay_residency",
    )
    /** amdgpu's display feature and debug masks: PSR and replay can be turned off there. */
    private val AMDGPU_DC_PARAMETERS = listOf("module/amdgpu/parameters/dcfeaturemask", "module/amdgpu/parameters/dcdebugmask")

    /** amdgpu's load (%), i915's and xe's time in their idle state (ms): the GPU's work, sample by sample. */
    private val GPU_LOAD_FILES = listOf(
        "device/gpu_busy_percent",
        "gt/gt0/rc6_residency_ms",
        "power/rc6_residency_ms",
        "device/tile0/gt0/gtidle/idle_residency_ms",
    )
    private const val GPU_LOAD_SAMPLES = 11
    private const val GPU_LOAD_INTERVAL_MILLIS = 1_000L

    /**
     * What keeps the screen busy while the PC looks idle (#351): the visible windows, each visible app's frame
     * statistics, the frame times SurfaceFlinger keeps for the top app's layers, the panel's self refresh and the
     * GPU's load over ten seconds.
     */
    private fun buildDisplayReport(sources: LogSources): String {
        val windows = runCatching { runToText(sources.runner, VISIBLE_WINDOWS) }
        val visible = windows.map(::findVisibleWindows).getOrDefault(emptyList())
        val packages = visible.map { it.packageName }.distinct().take(MAX_GFXINFO_PACKAGES)
        val topApp = visible.firstOrNull { it.isApp }?.packageName
        return formatSections(
            listOf<Pair<String, () -> String>>("dumpsys window visible" to { windows.getOrThrow() }) +
                packages.map { name -> "dumpsys gfxinfo $name" to { runToText(sources.runner, listOf("dumpsys", "gfxinfo", name)) } } +
                listOf(
                    "SurfaceFlinger --latency (top app: ${topApp ?: "none"})" to { readLayerLatency(sources.runner, topApp) },
                    "panel_self_refresh" to { readPanelSelfRefresh(File(sources.sysfs, "kernel/debug/dri")) },
                    "amdgpu dc parameters" to { formatFields(AMDGPU_DC_PARAMETERS.map { it to readValueOrNone(File(sources.sysfs, it)) }) },
                    "gpu load, every ${GPU_LOAD_INTERVAL_MILLIS / 1000} s" to { sampleGpuLoad(sources) },
                ),
        )
    }

    private fun runToText(runner: CommandRunner, command: List<String>): String =
        ByteArrayOutputStream().also { runner.run(command, it) }.toString()

    private class VisibleWindow(val packageName: String, val isApp: Boolean)

    /** The windows of `dumpsys window visible`, top first; an app's window names its activity. */
    private fun findVisibleWindows(dump: String): List<VisibleWindow> = dump.split(WINDOW_START).drop(1).mapNotNull { block ->
        WINDOW_PACKAGE.find(block)?.let { VisibleWindow(it.groupValues[1], "mActivityRecord=" in block) }
    }

    /**
     * `dumpsys SurfaceFlinger --latency` of the app's layers (named `package/activity#id`): the refresh period (ns),
     * then each recent frame's desired present, actual present and ready times.
     */
    private fun readLayerLatency(runner: CommandRunner, packageName: String?): String {
        packageName ?: return NONE
        val layers = runToText(runner, SURFACE_FLINGER_LAYERS).lineSequence()
            .mapNotNull { LAYER_NAME.find(it.trim())?.groupValues?.get(1) }
            .filter { it.startsWith("$packageName/") }
            .distinct().take(MAX_LATENCY_LAYERS).toList()
        return layers.joinToString("") { layer ->
            "$layer\n${readOrExplain { runToText(runner, listOf("dumpsys", "SurfaceFlinger", "--latency", layer)) }}"
        }.ifEmpty { NONE }
    }

    /** `eDP-1/psr_state: 1` for each built-in panel of each DRM minor. */
    private fun readPanelSelfRefresh(dri: File): String = listDriMinors(dri).joinToString("") { minor ->
        "dri/${minor.name}\n${readOrExplain { describeFiles(minor, PANEL_REFRESH_FILES) { it.startsWith("eDP-") } }}"
    }.ifEmpty { NONE }

    /**
     * The GPU load files every second for ten seconds, a line per sample (`+3 s: card1/device/gpu_busy_percent=2`).
     * Without any, nothing is sampled and the save does not wait.
     */
    private fun sampleGpuLoad(sources: LogSources): String {
        val drm = File(sources.sysfs, "class/drm")
        val cards = drm.listFiles()?.filter { DRM_CARD.matches(it.name) }?.sortedBy { it.name } ?: throw FileNotFoundException("${drm.path} cannot be listed")
        val files = cards.flatMap { card -> GPU_LOAD_FILES.map { File(card, it) } }.filter { readJoined(it) != null }
        files.ifEmpty { return NONE }
        return (0 until GPU_LOAD_SAMPLES).joinToString("") { index ->
            index.takeIf { it > 0 }?.let { sources.sleep(GPU_LOAD_INTERVAL_MILLIS) }
            val values = files.joinToString(" ") { "${it.relativeTo(drm).path}=${readJoined(it) ?: NONE.trim()}" }
            "+${index * GPU_LOAD_INTERVAL_MILLIS / 1000} s: $values\n"
        }
    }

    private fun buildNetworkReport(sources: LogSources) = formatSections(
        listOf(
            "interfaces" to { SysfsTable.NET.describe(File(sources.sysfs, "class/net")) },
            "rfkill" to { SysfsTable.RFKILL.describe(File(sources.sysfs, "class/rfkill")) },
            "android" to { formatFields(sources.readRadios()) },
        ),
    )

    /**
     * The kernel's addresses, policy rules and routing tables (Android keeps each network's routes in a table of its
     * own and picks the table with the rules), then how Android and netd see the networks: the default network, the
     * requests and the interfaces of each network (#442: a link with an address but no default route).
     */
    private val CONNECTIVITY_COMMANDS = listOf(
        listOf("ip", "addr", "show"),
        listOf("ip", "-4", "rule", "show"),
        listOf("ip", "-6", "rule", "show"),
        listOf("ip", "-4", "route", "show", "table", "all"),
        listOf("ip", "-6", "route", "show", "table", "all"),
        // --short leaves out the event logs, which make up most of the full dumps.
        listOf("dumpsys", "connectivity", "--short"),
        listOf("dumpsys", "netd", "--short"),
    )

    private fun buildConnectivityReport(sources: LogSources) =
        formatSections(CONNECTIVITY_COMMANDS.map { command -> command.joinToString(" ") to { runToText(sources.runner, command) } })

    private fun buildTextPart(fileName: String, read: () -> String) = LogPart(fileName) { it.write(read().toByteArray()) }

    /** Runs the [commands] in turn until one prints something; the ones that did not are noted in the file. */
    private fun buildCommandPart(fileName: String, runner: CommandRunner, vararg commands: List<String>) = LogPart(fileName) { out ->
        val worked = commands.any { command -> runCommand(runner, command, out) }
        if (!worked) throw CommandFailedException("no command printed anything")
    }

    private fun runCommand(runner: CommandRunner, command: List<String>, out: OutputStream): Boolean {
        val counted = CountingStream(out)
        val error = runCatching { runner.run(command, counted) }.exceptionOrNull()
        error?.let(::rethrowDestinationFailure)
        val note = error?.let { "failed: ${it.message}" } ?: "printed nothing".takeIf { counted.count == 0L }
        note?.let { out.write("# ${command.joinToString(" ")} $it\n".toByteArray()) }
        return note == null
    }
}

/** "key: value" lines. */
internal fun formatFields(fields: List<Pair<String, String>>) = fields.joinToString("") { (key, value) -> "$key: $value\n" }

/** "[title]" sections, a blank line apart; a section that cannot be read says why and the others stay. */
internal fun formatSections(sections: List<Pair<String, () -> String>>) =
    sections.joinToString("\n") { (title, read) -> "[$title]\n${readOrExplain(read)}" }

private fun readOrExplain(read: () -> String): String = runCatching(read).getOrElse { "Could not read: $it\n" }

private class CountingStream(out: OutputStream) : FilterOutputStream(out) {
    var count = 0L
        private set

    override fun write(b: Int) {
        out.write(b)
        count += 1
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len)
        count += len
    }
}

/**
 * A 10 second perfetto trace of what asks for frames (scheduler, frequency, graphics, views, activity, window and
 * input), taken in the background so it overlaps the other samples. The file lives in perfetto's own folder, is
 * copied into the zip by [copyTo] and deleted afterwards. A failed trace is noted in its zip entry.
 */
internal class PowerTrace(private val runner: CommandRunner, private val file: File = File(TRACE_PATH)) {
    private var recording: Thread? = null
    private var failure: Throwable? = null

    @Synchronized
    fun start() {
        if (recording != null) return
        recording = Thread {
            failure = runCatching { runner.run(command(), ByteArrayOutputStream()) }.exceptionOrNull()
        }.also(Thread::start)
    }

    private fun command() = listOf("perfetto", "-o", file.path, "-t", "10s") + CATEGORIES

    /** Waits for the trace (starting it when nothing did), copies it to [out] and deletes it. */
    fun copyTo(out: OutputStream) {
        start()
        recording?.join()
        failure?.let { throw CommandFailedException("perfetto failed: ${it.message}") }
        try {
            file.inputStream().use { it.copyTo(out) }
        } finally {
            file.delete()
        }
    }

    private companion object {
        const val TRACE_PATH = "/data/misc/perfetto-traces/pc-power.pftrace"
        // Everything after the options is read as an atrace category.
        val CATEGORIES = listOf("sched", "freq", "gfx", "view", "am", "wm", "input")
    }
}
