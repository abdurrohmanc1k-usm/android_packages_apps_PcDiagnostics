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
    }
}

/**
 * Where the logs come from: the sysfs and proc roots (`/sys` and `/proc` on the device), the commands, and what
 * the app reads from Android (radios as WifiManager and BluetoothAdapter report them, build fields).
 * [bootLogs] is where the system keeps the logs of the last starts (a folder per start, boot-1 is this one).
 */
class LogSources(
    val sysfs: File,
    val proc: File,
    val runner: CommandRunner,
    val readRadios: () -> List<Pair<String, String>>,
    val readBuild: () -> List<Pair<String, String>>,
    val bootLogs: File,
)

/** The files of the logs zip, in order. */
object LogCollectors {
    private val LOGCAT = listOf("logcat", "-d", "-b", "all", "-v", "threadtime")
    private val KERNEL_LOGCAT = listOf("logcat", "-d", "-b", "kernel")
    private val DMESG = listOf("dmesg")
    private const val NONE = "(none)\n"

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
        buildTextPart("sound.txt") { buildSoundReport(sources) },
        buildCommandPart("dumpsys-wifi.txt", sources.runner, listOf("dumpsys", "wifi")),
        buildCommandPart("dumpsys-bluetooth.txt", sources.runner, listOf("dumpsys", "bluetooth_manager")),
        buildCommandPart("dumpsys-alarm.txt", sources.runner, listOf("dumpsys", "alarm")),
        buildCommandPart("dumpsys-deviceidle.txt", sources.runner, listOf("dumpsys", "deviceidle")),
        buildCommandPart("dumpsys-suspend.txt", sources.runner, listOf("dumpsys", "suspend_control_internal")),
        buildCommandPart("dumpsys-power.txt", sources.runner, listOf("dumpsys", "power")),
        buildTextPart("power.txt") { buildPowerReport(sources, trace) },
        buildTextPart("wakeup-sources.txt") { readWakeupSources(sources) },
        buildTextPart("rtc.txt") { buildRtcReport(sources) },
        buildTextPart("wakeup-reasons.txt") { buildWakeupReasonsReport(sources) },
        buildTextPart("build.txt") { formatFields(sources.readBuild() + ("/proc/version" to readProcVersion(sources))) },
    ) + listOfNotNull(trace?.let { LogPart("power-trace.pftrace") { out -> it.copyTo(out) } }) + buildBootParts(sources.bootLogs)

    /** The files of every start, as `boots/boot-2/kernel.txt`; when there are none, why. */
    private fun buildBootParts(folder: File): List<LogPart> =
        findFiles(folder).map { buildFilePart("boots/${it.relativeTo(folder).path}", it) }
            .ifEmpty { listOf(buildTextPart("boots.txt") { "No logs of earlier starts in ${folder.path}\n" }) }

    private fun findFiles(folder: File): List<File> = folder.walkTopDown().filter(File::isFile).sortedBy { it.path }.toList()

    private fun buildFilePart(fileName: String, file: File) = LogPart(fileName) { out -> file.inputStream().use { it.copyTo(out) } }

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
    )
    private val DRM_CARD = Regex("card[0-9]+")

    private fun readValueOrNone(file: File): String = runCatching { file.readText().trim() }.getOrDefault(NONE.trim())

    /**
     * A snapshot of what draws power: the batteries, the CPU frequency policies, ASPM and runtime PM of every PCI
     * and USB device, the panel's power savings, how busy the GPU is and the busiest processes.
     */
    private fun buildPowerReport(sources: LogSources, trace: PowerTrace?) = formatSections(
        listOf(
            "power_supply" to { SysfsTable.POWER_SUPPLY.describe(File(sources.sysfs, "class/power_supply")) },
            "cpufreq" to { SysfsTable.CPUFREQ.describe(File(sources.sysfs, "devices/system/cpu/cpufreq")) { it.startsWith("policy") } },
            "files" to { formatFields(POWER_FILES.map { it to readValueOrNone(File(sources.sysfs, it)) }) },
            "pci" to { SysfsTable.PCI_POWER.describe(File(sources.sysfs, "bus/pci/devices")) },
            // Interfaces ("1-2:1.0") have no power control of their own.
            "usb" to { SysfsTable.USB_POWER.describe(File(sources.sysfs, "bus/usb/devices")) { ':' !in it } },
            "panel_power_savings" to { SysfsTable.PANEL_POWER.describe(File(sources.sysfs, "class/drm")) { it.startsWith("card") && "-eDP-" in it } },
            "gpu_busy_percent" to { SysfsTable.GPU_BUSY.describe(File(sources.sysfs, "class/drm")) { DRM_CARD.matches(it) } },
            "dumpsys cpuinfo" to { ByteArrayOutputStream().also { sources.runner.run(listOf("dumpsys", "cpuinfo"), it) }.toString() },
            // The trace records in the background while top takes its two samples, so the report stays short.
            "top -H" to {
                trace?.start()
                // Two samples five seconds apart: the second shows which thread of a busy process spins.
                runToText(sources, "top", "-H", "-b", "-n", "2", "-d", "5", "-m", "40")
            },
            "dumpsys window windows" to { runToText(sources, "dumpsys", "window", "windows") },
            "dumpsys gfxinfo com.android.launcher3 framestats" to { runToText(sources, "dumpsys", "gfxinfo", "com.android.launcher3", "framestats") },
        ),
    )

    private fun runToText(sources: LogSources, vararg command: String): String =
        ByteArrayOutputStream().also { sources.runner.run(command.toList(), it) }.toString()

    private fun buildNetworkReport(sources: LogSources) = formatSections(
        listOf(
            "interfaces" to { SysfsTable.NET.describe(File(sources.sysfs, "class/net")) },
            "rfkill" to { SysfsTable.RFKILL.describe(File(sources.sysfs, "class/rfkill")) },
            "android" to { formatFields(sources.readRadios()) },
        ),
    )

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
