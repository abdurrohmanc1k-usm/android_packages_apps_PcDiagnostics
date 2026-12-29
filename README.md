# PcDiagnostics

Hardware checks for LineageOS for PCs, in the style of ChromeOS Diagnostics: live CPU, memory, storage,
battery and network readings, testers for the keyboard, touchpad, touchscreen, speakers, microphone and
camera, and test suites that say what is wrong and what to do. Written from scratch
in Kotlin and Jetpack Compose (Material 3, wallpaper colors).

## What it shows

A sidebar (a rail of icons on a narrow window) with the pages below. Each page has a big header with its icon
and its cards in one or two columns; the overview starts with summary cards (CPU usage with a trend line,
memory, storage and, when there is one, the battery). Test results show as colored status labels (green
passed, tertiary warning, red failed) in the wallpaper's palette, light or dark.

The live numbers are read every 3 s (every 6 s on battery) and only while the overview or connectivity page is on
screen. A number or bar glides to its new value only when the change shows: whole percents for the numbers, half a
percent for the bars. Each glide redraws the screen at the panel's refresh rate for a few hundred milliseconds, so a
reading that changes nothing visible costs no frames (#351).

- **Overview**: the device model and Android version, then one card each for
  - **Battery** (only when the PC has one): level, status (charging, on battery, fully charged), time to
    empty or to full, design capacity, health (full charge against design), cycle count, current, power in watts and
    temperature (the last two only when the battery reports them).
    Test: charge test when plugged in, discharge test on battery (level read, 30 s wait, level read again).
  - **Graphics** (one card per Intel or AMD GPU): vendor, driver and PCI id, busy share, clock (current of
    maximum), idle share (RC6 or gtidle), temperature and power; "Suspended" when the GPU is powered down.
    Values the driver does not report are left out.
  - **CPU idle states**: share of the CPUs' time in each C-state since the last reading.
  - **CPU usage**: model and threads, a two-minute user/system chart, current usage, temperature and speed.
    Tests: stress (every core runs the same computation for 20 s; every result must match), cache
    (cache-sized buffers written and read back in line order), floating point (identities and a bit-exact
    fingerprint per round) and prime search (sieve against the known prime counts).
  - **Memory**: used of total, with a bar. Test: patterns (zeros, ones, alternating bits, walking ones,
    addresses, pseudo-random) over a quarter of the free memory, within the app's heap.
  - **Storage**: used of total on `/data`. Test: writes 256 MB in the app's cache, syncs it, reads it back,
    compares and removes it; reports write and read speed and warns below 10% free.
- **Connectivity**: the active network (Wi-Fi or Ethernet): SSID, BSSID, signal, security, channel, IP
  addresses, gateway and name servers. Tests: local network (gateway answers), name resolution (server
  present, answers, under 400 ms), internet (the captive portal check page answers 204, under 1 s) and,
  on Wi-Fi, the link (signal not weak, network not open). A button opens the network settings.
- **Input**: one card each for keyboards, touchpads and touchscreens, every device with a **Test** button,
  then every input device with its kind, built-in or external, and vendor:product id.
  - Keyboard tester: the keyboard drawn key by key (US ANSI, ISO or Brazilian ABNT2; the default follows
    the system's country, ABNT2 in Brazil), with the chosen device's own legends. Held keys light up,
    pressed ones stay marked; keys are placed by scan code, by key code when there is none. It counts the
    keys pressed and shows the last key code. Only the chosen keyboard counts. Alt + Esc closes it.
  - Touchpad tester: a click on the area captures the pointer, so the touchpad sends its raw fingers; each
    finger draws a trace in its own color, with left, right and middle clicks counted. Esc closes it.
  - Touchscreen tester: the whole window is the drawing area, several fingers at once in distinct colors.
  - Tests: input devices (a keyboard and something to point with: touchpad, mouse or touchscreen) and
    keyboard keys (every key of the layout pressed in the last keyboard tester session).
- **Audio**: outputs and inputs from `AudioManager` (built-in, headphones, USB, HDMI, Bluetooth, line;
  casting, call and tuner endpoints left out), each list with the device to use.
  - Speakers: a test tone button per channel of the chosen output (left, right and every other channel
    of its widest channel mask). Test: a tone on each channel in turn; warns when the volume is off.
  - Microphone: record up to 10 s with a live level meter, then play the take back on the chosen output.
    Test: records 2 s; fails when it cannot record, warns on silence, reports the loudest sound. A microphone that
    gives no sound data for 3 s ends the recording (and the test fails), and Stop works at any time (#628).
- **Camera**: the cameras from `CameraManager` (front, back, external for USB, with the largest size and
  its megapixels), kept up to date as USB cameras come and go, and a live preview of the chosen one.
  Test: frames arrive and the picture is not dark (a covered lens), judged from the preview's frames
  after a second for the exposure to settle.
  On a MacBook with a FaceTime HD camera (PCI `14e4:1570`) that has no firmware yet, the page starts with a
  **Download firmware** button: it starts (`ctl.start`) init's `pc-facetimehd-fw` service, which
  fetches Apple's firmware and sensor files (about 18 MB, checked against pinned SHA-256 sums) and starts the
  camera, and the page follows `vendor.pc.facetimehd.state` (`missing`, `downloading`, `installed`, `failed`).
  The properties are served by `device/pc/pc_x86_64` (`rootdir/pc-facetimehd-firmware.sh`).
- **Logs**: saves the system logs to a zip file for a bug report (see "Saving logs for a bug report"). The **Sleep trace**
  switch (shown when the kernel has `/sys/power/pm_trace`) sets `persist.sys.pc.pm_trace`, for a PC that freezes while
  it goes to sleep or wakes up (see "Sleep trace").
- **Google certification** (Google apps edition only): shows the device ID (GSF) of the person using the PC and,
  when it is another user, the system's, each with a Copy button, a button that opens
  `https://www.google.com/android/uncertified` in the browser, and the steps to register the ID so the Play
  Store accepts the PC. The IDs are read when the page opens and again every 3 s for up to a minute while one is
  missing; **Read again** starts that over. A row says "Reading the ID" while that runs, "Google has not given this
  PC an ID yet" when Play services answered without one (no check-in yet), and "Could not read this ID" when it
  did not answer; an ID read before stays on the page when a later read gets no answer. A **Reset Google data**
  button (with a confirmation) clears the data of Play services, the Play Store and the Services Framework for the
  current user (`CLEAR_APP_USER_DATA`, a signature permission this platform-signed app holds; user 10 on the
  headless system user), asks Play services to check in again, and reads the ID every 3 s for up to two minutes. It
  does not give a new ID: Play services keeps a copy of its check-in ID in `/data/misc_ce/<user>/checkin`, outside
  its app data (vold makes that folder for gmscore only and sepolicy forbids every other domain), and restores the
  same ID from it right after the clear, so the page says the ID stays the same. After an update it runs by itself once: `GoogleBootReceiver`
  (BOOT_COMPLETED, every user) schedules `GoogleBootJob`, which runs `GoogleUpdateGuard` for a user that finished
  setup. The guard keeps, per user, the build (fingerprint plus `ro.system.build.date.utc`, because the fingerprint
  is the same for every build) and a SHA-256 of the device ID, never the ID. On a boot of another build, if there is
  a record and an ID was read that is not the recorded one, it runs the button's reset and posts a notification; the
  build is stored first, so it runs at most once per build. An ID that cannot be read after 2 minutes is not a lost ID:
  nothing is reset, the build stays as it was so the next boot looks again, and after 3 boots the guard gives up and
  only records. No record (fresh
  install, first setup, first update onto a build that has the guard) only records. Google exposes no certification
  flag and no supported way to write an ID back, so the ID cannot be restored; the reset is the remedy. The IDs are
  read from the dump of Google's GServices provider (`dumpsys activity provider
  com.google.android.gms/.gservices.provider.GservicesProvider`, parsed by `core/GservicesDump`): one block per user,
  with `AndroidId: <hex>` (shown in decimal, the form Google's page takes) or `AndroidId not found.` before the first
  check-in. Google's Play services prints the ID there only on userdebug and eng builds. The framework gives each
  provider 2 s to answer, so a Play services that is not running or is busy prints nothing: the reader then starts
  that user's provider (`acquireUnstableContentProviderClient`, the system user's through `createContextAsUser`),
  holds it while it dumps again, and the page reads again a few seconds later. The IDs are
  kept only in memory, never logged, never added to the logs zip and never put in a URL. The page is hidden
  when `com.google.android.gms` is microG (it declares `org.microg.*` permissions or metadata) or when the Play
  Store or the Services Framework is missing.
- **Task Manager**: opens PcTaskManager when it is installed.

Every test reports Passed, Warning or Failed with a sentence; "See report" lists them. "Stop test" cancels
the suite. Settings gets two tiles: **System > Diagnostics** and **Battery > Battery health**.

**Settings > About** gets three rows under the device name, each opening the overview:

- **CPU**: model, cores and threads (`/proc/cpuinfo`; cores are the distinct physical and core ids).
- **RAM**: total memory, rounded up to whole GB (the kernel keeps part of the installed memory).
- **Storage**: used and total on `/data`.

They are injected tiles (`com.android.settings.category.ia.my_device_info`, group `basic_info_category`)
on activity aliases of the main activity; their summaries come from `HardwareSummaryProvider`, which
Settings calls with the method in each row's `summary_uri` (`cpu`, `memory`, `storage`; `HardwareRow` in
core).

## Where the numbers come from

`/proc/stat`, `/proc/cpuinfo`, `/proc/meminfo`, `/sys/devices/system/cpu/cpu*/cpufreq/scaling_cur_freq`,
temperature from `/sys/class/thermal` and `/sys/class/hwmon` (package sensors first: `x86_pkg_temp`,
`coretemp`, `k10temp`, `zenpower`), the battery from `/sys/class/power_supply/*/uevent` (charge or energy
units), storage from `StatFs`, the network from `ConnectivityManager` and `WifiManager`, input devices
from `InputManager`/`InputDevice` (source mask, keyboard type, vendor and product ids, `isExternal`), key
events from the tester's window (`KeyEvent` scan code and key code), touchpad fingers from captured
pointer events (`SOURCE_TOUCHPAD`, scaled by the device's axis ranges), audio devices from `AudioManager`
(`AudioTrack` for tones and playback, `AudioRecord` for the microphone), and cameras from `CameraManager`
(`LENS_FACING`, YUV stream sizes) with the preview from CameraX. The captive
portal check page is the system's own (`captive_portal_https_url`, AOSP default otherwise).

## Battery check

Once a day (`BatteryWatchJob`, `core/BatteryWatch.kt`: a periodic, persisted job in the person's user, scheduled by
`BatteryWatchReceiver` on `BOOT_COMPLETED`, never in the headless system user) the app reads the battery's health
(full against design capacity, the same number as the battery card) and its cycle count. It keeps one line a day in
the app's `files/battery_history` (`day health cycles`, `-` when not reported, the last 400 lines) and posts a
notification (channel "Battery health") when the health falls below 80%, and again below 60%, once per level. Tapping
it opens Diagnostics. On by default, as the warning is the point; the channel can be turned off in the app's
notification settings. A battery of scope Device (a wireless mouse, a pen) is never taken for the PC's.

## Saving logs for a bug report

Works without a network, so it is the way to report a Wi-Fi that does not work:

1. Plug in a USB drive (or use any folder the file picker offers).
2. Open **Diagnostics**, then **Logs** in the sidebar, and press **Save logs**.
3. The file picker opens with a name like `lineage-pc-logs-20261126-1432.zip`; pick the USB drive and save.
4. Android asks whether Diagnostics may access all device logs: allow it. Refused, `logcat.txt` and
   `kernel.txt` hold only Diagnostics' own lines.
5. Leave **Hide personal information** on (the default) unless a developer asks for the raw logs. The zip then
   goes through a filter (see below).
6. Wait for "Logs saved.", then attach the zip to the bug report.

**Without looking at the screen** (#540, for example when a screen reader stopped speaking): press
**Ctrl+Alt+Shift+L** anywhere. A short beep says it started; a rising double beep says the zip is saved in
**Download** as `lineage-pc-logs-<date>-<time>.zip`, and in Download of every USB drive plugged in (a low buzz: it
failed). A drive takes the zip to another computer without the screen, also out of a virtual machine: the zip is synced
to every drive before the double beep, so the drive can be pulled out right after it. The notification
names the file. The
privacy filter is on. The key gesture (`KEY_GESTURE_TYPE_PC_SAVE_LOGS`, frameworks/base `KeyGestureController`)
starts `SaveLogsActivity`, which has no window, behind the signature permission `SAVE_LOGS`; it starts
`LogSaveService` (foreground, `dataSync`), which writes the zip through MediaStore with the same `writeLogZip` as the
page and plays the tones on the accessibility stream. Android does not ask for log access without a window, so the
zip's top `logcat.txt` holds only Diagnostics' lines; the full logcat of this start and the two before is in
`boots/boot-1/` to `boot-3/`, which covers a problem from before a restart too.

The zip holds:

| File | Content |
| --- | --- |
| `logcat.txt` | `logcat -d -b all -v threadtime` (every buffer, the kernel's included) |
| `kernel.txt` | `logcat -d -b kernel`; `dmesg` when that fails or prints nothing |
| `getprop.txt` | `getprop` (every system property) |
| `modules.txt` | `/proc/modules` |
| `pci.txt` | every `/sys/bus/pci/devices` entry: vendor, device, subsystem ids, class, bound driver |
| `usb.txt` | every `/sys/bus/usb/devices` entry (devices and interfaces): ids, class, names, bound driver |
| `network.txt` | `/sys/class/net/*` (operstate, address, driver), `/sys/class/rfkill/*` (type, name, state, soft, hard), and Wi-Fi and Bluetooth enabled and state from `WifiManager` and `BluetoothAdapter` |
| `connectivity.txt` | the routing state, to see why a network that got an address has no internet: `ip addr show`, `ip -4 rule show` and `ip -6 rule show` (the rules that pick a routing table), `ip -4 route show table all` and `ip -6 route show table all` (every table: `main`, `local_network` and each interface's), `dumpsys connectivity --short` (the default network, every network with its link properties and capabilities, the requests; without the event logs) and `dumpsys netd --short` (netd's networks, their interfaces and the default network; without its command log). A command that the system does not allow says why in its section |
| `sound.txt` | `/proc/asound/cards` and `pcm`, the ELD (`eld#*`) and the codec pins (`codec#*`) of every sound card, and the display connectors in `/sys/class/drm` (status, enabled, dpms), to see why a monitor has no sound, `/proc/interrupts`, to see whether a codec raises its jack interrupt, and for a crackle the `hw_params`, `sw_params` and `status` of every PCM substream (period and buffer size, `avail_max`), `dumpsys media.audio_flinger` (each output's buffer, writes and underruns, its effects, each track's underrun frames) and `dumpsys audio` (volumes, audio focus and ducking) |
| `dumpsys-wifi.txt`, `dumpsys-bluetooth.txt` | `dumpsys wifi`, `dumpsys bluetooth_manager` |
| `dumpsys-alarm.txt`, `dumpsys-deviceidle.txt`, `dumpsys-suspend.txt`, `dumpsys-power.txt` | `dumpsys alarm` (pending alarms, next wakeup alarm, top wakeup alarms by package and tag), `dumpsys deviceidle`, `dumpsys suspend_control_internal`, `dumpsys power` (wake locks, wake and sleep reasons), to see what wakes the PC from sleep or keeps it awake |
| `power.txt` | a snapshot of what draws power: every `/sys/class/power_supply` entry (type, online, status, power_now, current_now, voltage_now, energy_now, capacity), each cpufreq `policy*` (driver, governor, energy_performance_preference, min and max frequency), `amd_pstate/status`, `intel_pstate/status` and `no_turbo`, the `pcie_aspm` policy, `platform_profile`, every PCI device's class, ids, `power/control`, `power/runtime_status` and `link/l1_aspm`, every USB device's ids, `power/control` and `power/runtime_status`, amdgpu's `panel_power_savings` of each `card*-eDP-*` connector, each card's `gpu_busy_percent`, `mem_sleep` and the cpuidle driver and governor, every CPU's idle states (`cpu*/cpuidle/state*` name, time, usage), every file of `/sys/power/suspend_stats` (attempts, failures, the last failed device, hardware sleep time), how long the PC reached its low power state (Intel's `low_power_idle_*_residency_us`, and from debugfs when it can be read `amd_pmc/s0ix_stats`, `pmc_core/slp_s0_residency_usec` and `package_cstate_show`), the `amd_pmc` devices' SMU firmware, the GPU clocks (amdgpu's `pp_dpm_sclk`, `mclk`, `fclk`, `socclk` with the current level marked `*` and `power_dpm_force_performance_level`, i915's `gt_*_freq_mhz`, xe's `freq0` current and actual), every connector's status and modes, each monitor's EDID in hex with its serial number zeroed (the modes the monitor offers, to tell them from the ones the driver drops), the mode each CRTC drives now and the connector it feeds (debugfs `dri/N/state`), and `dumpsys cpuinfo`, the busiest threads (`top -H`, two samples five seconds apart), `dumpsys window windows` and `dumpsys gfxinfo com.android.launcher3 framestats`; a 10 second perfetto trace of the same moment goes in `power-trace.pftrace` (left out, and perfetto not run, when personal data is hidden). Multi-line files are on one line, joined by ` \| ` |
| `dumpsys-surfaceflinger.txt` | `dumpsys SurfaceFlinger` (layers, composition, refresh rate) |
| `display.txt` | what keeps the screen busy while the PC looks idle: the visible windows (`dumpsys window visible`), `dumpsys gfxinfo` of each package with a visible window (up to five), `dumpsys SurfaceFlinger --latency` of the top app's layers (`package/activity#id` in `dumpsys SurfaceFlinger --list`, up to four: refresh period, then each recent frame's desired, actual and ready times), amdgpu's panel self refresh and panel replay of each `eDP-*` connector from debugfs (`dri/N/eDP-*/psr_capability`, `psr_state`, `psr_residency`, `replay_*`) with the `dcfeaturemask` and `dcdebugmask` parameters, and each card's GPU load sampled every second for ten seconds (amdgpu's `gpu_busy_percent`, i915's `rc6_residency_ms`, xe's `gtidle/idle_residency_ms`); without any of those files the save does not wait |
| `dumpsys-sensorservice.txt`, `dumpsys-window-displays.txt`, `dumpsys-input.txt` | `dumpsys sensorservice` (the sensors the HAL registered, their last events), `dumpsys window displays` (rotation, orientation and the display state), `dumpsys input` (input devices, switch states such as the tablet mode switch), to see why a convertible does not rotate or fold |
| `dumpsys-taskbar.txt`, `dumpsys-wmshell.txt`, `dumpsys-input-method.txt` | `dumpsys activity service` of Launcher3's `TouchInteractionService` (the taskbar's controllers: stash, keyguard flags, alpha), of SystemUI with `WMShell` (the Shell's desktop mode: desks, the full immersive and minimized tasks, window decorations) and `dumpsys input_method`, to see why a taskbar lost its icons, a window its header, or a shortcut does nothing |
| `settings-pc.txt` | the project's own options (`pc_*` keys of `dumpsys settings`) for each user, such as `pc_touchpad_four_finger_desks`, to see which options were on; the other settings are left out |
| `tombstones.txt` | the crash dumps the system keeps (`dumpsys dropbox --print SYSTEM_TOMBSTONE`, as text, oldest first, a few days' worth): the signal, the faulting address and the backtrace of each native crash, ARM apps' guest registers included. Read through the drop box because an app may open `/data/tombstones` only through a descriptor `tombstoned` hands it (system/sepolicy's `app.te`). Cut at 8 MiB |
| `wakeup-sources.txt` | `/sys/kernel/debug/wakeup_sources` when it can be read; else every `/sys/class/wakeup` entry: name, active_count, event_count, wakeup_count, total_time_ms, last_change_ms |
| `rtc.txt` | `/proc/driver/rtc` and `/sys/class/rtc/rtc0/wakealarm` (the alarm set in the RTC, `(none)` when empty) |
| `wakeup-reasons.txt` | `/sys/kernel/wakeup_reasons/last_resume_reason` and `last_suspend_time`, when the kernel has them |
| `build.txt` | fingerprint, display id, type, Android version, SDK, security patch, model, kernel version and `/proc/version` |
| `gpu-error-card0.txt`, ... | i915's GPU error state (`/sys/class/drm/card*/error`) when the GPU hung since the start: the engine, the process and pid behind the `GPU HANG` and what the driver captured. Only a card whose file holds a capture (not `No error state collected`), cut at 8 MiB. The kernel makes the file readable by root only; `device/pc/pc_x86_64`'s `ueventd.rc` lets the system user read it |
| `boots/boot-1/` to `boots/boot-3/` | the logs the system keeps of the last three starts (`/metadata/pc-logs`, boot-1 is the current one): `kernel.txt` (the kernel's, from the start), `logcat.txt*`, `pstore/` after a kernel panic, `pm-trace.on` in a start that had the sleep trace on and `pm-trace.txt` in the start before this one when it did (see "Sleep trace"); `boots.txt` instead when there are none to read |
| `acpi/dsdt.dat`, `acpi/ssdt1.dat`, ... | the firmware's ACPI tables that describe the devices (DSDT, every SSDT, `dynamic_ssdtN.dat` for those loaded at run time), copied at each start by `device/pc/pc_x86_64`'s `pc-bootlog.sh` into `/metadata/pc-logs/acpi` (only root can read `/sys/firmware/acpi/tables`); unchanged, since the privacy filter would damage binary files, and named as `acpidump -b` names them, so `iasl -d dsdt.dat ssdt*.dat` decompiles them. Other tables are left out (MSDM holds a Windows key). Absent on a system that does not copy them |
| `containers/<name>.txt` | the end (last 16 KiB) of each Linux container's sound and graphics install log, `/var/log/pc-base-packages.log` in the container, with its distribution: why the automatic install failed. PcTerminal's `pc-containerd` reads it for the user the app runs in (`base_logs`, PcTerminal's `containerd/PROTOCOL.md`); none without containers, and `containers.txt` instead when the daemon cannot be asked |
| `anr/data_app_anr_2026-12-22-23-51-58.txt`, ... | the newest reports of apps that stopped responding (ANR) the drop box keeps (`dumpsys dropbox --print <date> <time> <tag>` for each `*_anr` entry `dumpsys dropbox` lists, `data_app_anr` and `system_app_anr`): the app, the reason and, between `Data File: /data/anr/anr_*` and `End Data File`, the trace system_server wrote, every thread of the app, Java and native, where it stood at that moment. The drop box keeps each report under 192 KiB (`[[TRUNCATED]]` past that) for three days. At most five, each cut at 3 MiB; two reports with the same tag in the same second share a file. Read through the drop box because the files in `/data/anr` are `system:system` 0600 and the app runs as the system uid of the person's user (1001000 for user 10), not uid 1000; none when there was no ANR |

With **Hide personal information** on, every file but the ACPI tables is filtered line by line (`Redactor`, so a big logcat never
sits in memory) and the zip gets a `README-privacy.txt`. Masked: email addresses (`[email]`), account names in
`Account {name=..., type=...}` and at the end of sync wake lock tags `*sync*/authority/type/name` (`[account]`),
`Location[...]` and geocoder `Address[...]` dumps, `lat=`/`lon=` fields and, on lines that speak of a place
(`Location`, `onLocationChanged`, `LatLng`, `latitude`, `lat/lng`, `Geocoder`, `geo:`, `GPS`, `GNSS`, or a location
already masked), pairs of decimals with 4 or more places (`[location]`; elsewhere such pairs are volumes, refresh
rates, ratios or memory figures, as in `volumes [0.5011872, 0.5011872]`, and stay), Wi-Fi names (`[ssid-1a2b]`: after an `ssid`/`SSID` key in any form, quoted or not, in saved network
keys such as `"name"WPA_PSK`, in WifiScoreCard and RSSI lines, next to a BSSID, in the `name:BSSID` lists of the
"Networks filtered out due to ..." lines, in the scan results table, in Wi-Fi picker entries and Passpoint lines),
names of devices on the network from mDNS and cast records (`[name-1a2b]`), every MAC-looking token with `:`,
`-`, `.` or no separator (`[mac-1a2b]`, the same code however it is written), serial numbers
(`[serial]`), IMEI (`[imei]`), phone numbers (`[phone]`), public IPv4 and IPv6 addresses (`[ip]`; 10/8,
172.16/12, 192.168/16, 127/8, link-local and unique local stay) and `/home/<name>` (`/home/[user]`). The
code after a name is a hash salted per zip, so the same access point is recognizable inside one zip and
cannot be looked up elsewhere. The filter cannot know every form: apps can still log personal data it does
not recognize.

Every file is best effort: a collector that fails keeps what it wrote and its error (with the stack trace)
in its own file, and the other files are still written. Only a destination that fails (a USB drive pulled
out, a full disk) stops the save with "Could not save the logs.". The driver is the name the `driver` link
points to, `none` when nothing is bound.

### Sleep trace

For a PC that freezes while it goes to sleep or wakes up, where nothing reaches the logs because the system is
already frozen. The switch sets `persist.sys.pc.pm_trace` (`true` or `false`; SELinux type `pc_sleep_settings_prop`,
which this app may set), and `device/pc/pc_x86_64`'s `pc-wakeup.sh` turns the kernel's `pm_trace` on: every device
the kernel suspends or resumes leaves a hash in the RTC, which a hard reset keeps. After the freeze, the person
restarts and saves the logs: `boots/boot-2/pm-trace.txt` says whether that start stopped in a sleep or a wake, the
source line and the devices the next start's kernel matched to the hash ("hash matches"), and the drivers in
`/sys/power/pm_trace_dev_match`. While it is on, sleep and wake are slower (devices suspend one at a time), the
kernel sets no RTC wake alarm, so alarms and reminders do not wake the PC from sleep, and the clock stops counting the
time spent asleep; the system sets it from the network after each wake, and after a freeze the clock is wrong until
then. The hint asks the person to turn the switch off once the logs are saved. The device tree's README has the
details.

## Permissions

`INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` (normal) and `NETWORK_SETTINGS` (signature,
granted by the platform certificate): with it `WifiManager` returns the SSID and BSSID without location
access. `RECORD_AUDIO` and `CAMERA` are runtime permissions: the Audio and Camera pages ask for them, and
once refused they point to the app's settings; the tests fail with that sentence until they are granted.
The microphone and camera features are declared optional, so the app installs on a PC without them.
`READ_LOGS` (logcat) and `DUMP` (dumpsys) are for the logs. They are signature|privileged permissions: a
privileged app gets them only when `etc/privapp-permissions-pcdiagnostics.xml` lists them, even with the
platform certificate, so that file lists both. With `READ_LOGS`, Android still asks the person before an
app reads all device logs (`LogcatManagerService`, the answer kept for a minute); refused, logd gives the app
only its own lines.
`READ_GSERVICES` (declared by Google's Services Framework) reads the device ID (GSF) for the Google
certification page. `INTERACT_ACROSS_USERS` and `INTERACT_ACROSS_USERS_FULL` (signature|privileged, so also on
the allowlist) let it read the system user's ID next to the person's; when that read is refused, the row says
the ID could not be read.
`largeHeap` gives the memory test room. The app defines
`org.lineageos.pcdiagnostics.permission.READ_HARDWARE_SUMMARY` (signature) as the read permission of
`HardwareSummaryProvider`; Settings runs as the system uid and passes it.

## Code

- `core/`: plain Kotlin, no Android. `SuiteRunner`/`SuiteState` (tests in order, worst outcome wins,
  cancel), the checks (`StressTest`, `CacheTest`, `FloatingPointAccuracyTest`, `PrimeSearchTest`,
  `MemoryTest`, `StorageTest`, `BatteryRateTest`, `LocalNetworkTest`, `NameResolutionTest`,
  `InternetConnectivityTest`, `WifiTest`, `InputDevicesTest`, `KeyCoverageTest`, `SpeakerTest`,
  `MicrophoneTest`, `CameraTest`), `ConnectivitySuite`, `InputSuite`, `BatteryInfo`, readers,
  `CpuMonitor`, `HardwareRow`, and for the new pages:
  - `Input.kt`: `InputDeviceInfo` and its kind from the source mask, `InputDevices` (list, scaling).
  - `Keyboard.kt`: `KeyboardLayout` (`US_ANSI`, `ISO`, `ABNT2`; rows of slots, cells in key units, scan
    code then key code lookup, layout per country) and `KeyboardState` (held, pressed, last key).
  - `Touch.kt`: `TouchSession` (a trace per finger, a free color per finger down, clicks per button).
  - `Audio.kt`: device kinds, `SpeakerChannel` (channel masks), `TestTone`, `AudioLevel` (dBFS, meter).
  - `Camera.kt`: `CameraFacing`, `CameraDescription`, `Cameras`, `Luma` (average of a Y plane).
  - `LogBundle.kt`: `LogBundle` (the zip, a part's error kept in its file, progress, the file name),
    `LogPart`, `CommandRunner` and `ProcessCommandRunner`.
  - `LogCollectors.kt`: `LogCollectors` (the files in order, from `LogSources`: sysfs and proc roots,
    commands, the app's radio and build fields), `SysfsTable` (`PCI`, `USB`, `NET`, `RFKILL`: one line per
    sysfs entry with its attributes and driver).
- `src/`: `DiagnosticsViewModel` (readings every 3 s while the overview or connectivity page is visible, every 6 s
  on battery; the StateFlow drops a reading equal to the last one, one `SuiteController` per card,
  and one bench per device page), `SystemSource`, `NetworkReader`/`AndroidNetworkProbe`,
  `HardwareSummaryProvider` (Settings > About summaries), `InputBench`/`InputReader`,
  `AudioBench`/`AudioReader` (`AndroidTonePlayer`, `AndroidSoundRecorder`), `CameraBench`/`CameraReader`
  (`CameraFrames`), and the Compose UI in `ui/` (`InputPage` and `InputTesters`, `AudioPage`,
  `CameraPage`, `Permissions`), and `LogsBench`/`LogsReader` with `ui/LogsPage` (the logs zip), and `GoogleCertificationBench`/`GoogleCertificationReader` with `ui/GoogleCertificationPage`.

## Tests

```sh
core/run_tests.sh                        # JUnit tests of core/, with external/kotlinc and JUnit from prebuilts
python3 -m unittest discover -s tests    # UI strings (four languages, same placeholders, no em dash), Settings rows, runtime permissions in the manifest, privileged permissions allowlisted
tools/typecheck.sh                       # compiles core + Compose UI against the prebuilts, CameraX and the Bluetooth module included (needs a previous build's out/)
```

In Soong: `PcDiagnosticsCoreTests` (`java_test_host`, `atest`-able).

## Build integration

- local manifest: `<project path="packages/apps/PcDiagnostics" name="android_packages_apps_PcDiagnostics" remote="pc" revision="lineage-24.0" />`
- `device.mk`: `PRODUCT_PACKAGES += PcDiagnostics` (pulls `privapp-permissions-pcdiagnostics.xml`, which
  allowlists `READ_LOGS` and `DUMP`)

## Not done yet

- Not built or run on a device yet: only the host tests and the Compose typecheck have run.
- The keyboard tester sees only the keys the system passes to apps: shortcuts the system keeps (Meta,
  Alt + Tab and the like) do not reach it.
- Raw touchpad fingers need the touchpad input stack of Android 14 and later, which reports
  `SOURCE_TOUCHPAD` events while the pointer is captured.
- The speaker test cannot hear the tone: it passes when every channel played, and the sentence asks to
  check any speaker that stayed silent.
- "Learn more" links and a help page.
- SELinux: the device is permissive. Enforcing needs `system_app`/`platform_app` read access to
  `sysfs_thermal`, hwmon and power supply nodes, and for the logs running `logcat`, `dmesg`, `getprop` and
  `dumpsys` and reading the PCI, USB, net and rfkill nodes; the rules are not written.
- The storage read speed comes from the page cache right after writing, so it measures memory more than
  the disk; the check is about data coming back intact.

## Screenshots

Taken in QEMU/KVM at 1920x1080 from the live ISO.

![Diagnostics, overview page.](docs/screenshots/11-diagnostics.png)

Diagnostics, overview page.

![Settings > About device with the CPU, RAM and storage rows.](docs/screenshots/20-settings-about.png)

Settings > About device with the CPU, RAM and storage rows.

## License

Apache License 2.0, see [LICENSE](LICENSE). Copyright 2026 Mateus Seiboth. Third-party code keeps its own
license (see Credits).

## Credits

- [LineageOS](https://lineageos.org) ([GitHub](https://github.com/LineageOS)): the base system and build this is part of.
- [Android Open Source Project](https://source.android.com): the platform, its APIs and build system.
- [Android Jetpack](https://developer.android.com/jetpack): Compose for the UI and CameraX for the camera preview, used as libraries.

Thanks to everyone behind these projects. Files taken from them keep their original licenses and copyright notices.
