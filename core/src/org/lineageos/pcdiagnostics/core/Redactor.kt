package org.lineageos.pcdiagnostics.core

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Masks personal data in one line of text: accounts, emails, locations, Wi-Fi names, names of devices on the
 * local network, MAC addresses, serials, IMEIs, phone numbers, public IP addresses and user names in home paths.
 * What is masked as a name or an address gets a short hash after it, salted per zip: the same access point
 * is recognizable inside one zip, and nothing can be looked up across zips.
 */
class Redactor(private val salt: ByteArray = SecureRandom().generateSeed(SALT_SIZE)) {
    private val rules: List<(String) -> String> = listOf(
        replacing(ACCOUNT) { "${it.groupValues[1]}[account]${it.groupValues[2]}" },
        replacing(SYNC_ACCOUNT) { "${it.groupValues[1].ifEmpty { it.groupValues[2] }}[account]" },
        replacing(EMAIL) { "[email]" },
        replacing(LOCATION_DUMP) { "[location]" },
        replacing(ADDRESS_DUMP) { "[location]" },
        replacing(COORDINATE_FIELD) { "${it.groupValues[1]}[location]" },
        replacingOn(PLACE_WORD, COORDINATES) { "[location]" },
        replacing(SCAN_ID) { "${it.groupValues[1]}${ssidCode(it.groupValues[2])}:${macCode(it.groupValues[3])}" },
        replacing(SCAN_ROW) { "${it.groupValues[1]}${ssidCode(it.groupValues[2])}" },
        replacing(CONFIG_KEY) { "\"${ssidCode(it.groupValues[1])}\"" },
        replacing(NAME_BEFORE_ID) { "\"${ssidCode(it.groupValues[1])}\"" },
        replacing(DISPLAY_SUMMARY) { "${it.groupValues[1]}${ssidCode(it.groupValues[2])}" },
        replacing(NAME_BEFORE_CAPABILITIES) { "${it.groupValues[1]}${ssidCode(it.groupValues[2])}" },
        replacing(WIFI_ENTRY_TITLE) { "${it.groupValues[1]}${ssidCode(it.groupValues[2])}" },
        replacing(ANQP_NAME) { "${it.groupValues[1]}${ssidCode(it.groupValues[2])}>" },
        replacing(PASSPOINT_NAME) { "${it.groupValues[1]}${ssidCode(it.groupValues[2])}" },
        replacing(MDNS_NAME) { "${it.groupValues[1]}[name-${hash(it.groupValues[2])}]" },
        replacing(NAME_QUOTED_BEFORE_MAC) { "\"${ssidCode(it.groupValues[1])}\"${it.groupValues[2]}" },
        replacing(CONNECT_TO_NAME) { "${it.groupValues[1]}\"${ssidCode(it.groupValues[2])}\"" },
        replacing(NAME_BEFORE_MAC) { ssidCode(it.groupValues[1]) },
        replacing(MAC) { macCode(it.value) },
        replacing(MAC_DOTTED) { macCode(it.value) },
        replacing(MAC_FIELD_BARE) { "${it.groupValues[1]}${macCode(it.groupValues[2])}" },
        replacing(SSID_QUOTED) { "${it.groupValues[1]}\"${ssidCode(it.groupValues[2])}\"" },
        replacing(SSID_SINGLE_QUOTED) { "${it.groupValues[1]}'${ssidCode(it.groupValues[2])}'" },
        replacing(SSID_PLAIN) { maskSsid(it) },
        replacing(SERIAL) { "${it.groupValues[1]}[serial]" },
        replacing(IMEI) { "${it.groupValues[1]}[imei]" },
        replacing(PHONE_FIELD) { "${it.groupValues[1]}[phone]" },
        replacing(PHONE_INTERNATIONAL) { "[phone]" },
        replacing(IPV4) { maskAddress(it.value) },
        replacing(IPV6_FULL) { maskAddress(it.value) },
        replacing(IPV6_SHORT) { maskAddress(it.value) },
        replacing(HOME_PATH) { "/home/[user]" },
    )

    fun redact(line: String): String = rules.fold(line) { text, rule -> rule(text) }

    private fun maskSsid(match: MatchResult): String {
        val name = match.groupValues[2].trim()
        return name.takeUnless { it.isEmpty() || KEPT_SSID_VALUE.matches(it) }?.let { "${match.groupValues[1]}${ssidCode(it)}" } ?: match.value
    }

    /** A name an earlier rule already turned into a code keeps that code. */
    private fun ssidCode(name: String): String = name.takeIf { CODE.matches(it) } ?: "[ssid-${hash(name)}]"

    /** Written as aa:bb:.., AA-BB-.., aabb.cc.. or aabbcc..: one access point, one code. */
    private fun macCode(mac: String): String = "[mac-${hash(mac.lowercase().filter { it.isLetterOrDigit() })}]"

    private fun maskAddress(text: String): String = if (isKept(text)) text else "[ip]"

    private fun hash(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").apply { update(salt) }.digest(value.toByteArray())
        return digest.take(HASH_BYTES).joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val SALT_SIZE = 8
        const val HASH_BYTES = 2
        val OPTIONS = RegexOption.IGNORE_CASE

        val ACCOUNT = Regex("""(Account\s*\{\s*name\s*=\s*)[^,}]+(\s*,\s*type\s*=)""", OPTIONS)
        // Sync wake lock tags end in the account: "*sync*" + /authority/account type/account name. In quotes the
        // name may have spaces and runs to the closing quote.
        val SYNC_ACCOUNT = Regex("""((?<=['"])\*sync\*/[^/'"\r\n]+/[^/'"\r\n]+/)[^'"\r\n]+|(\*sync\*/[^/\s'"]+/[^/\s'"]+/)[^\s'"]*[^\s'":]""")
        val EMAIL = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9\-]+(?:\.[A-Za-z0-9\-]+)*\.[A-Za-z]{2,}""")
        val LOCATION_DUMP = Regex("""\bLocation\[[^\]]*\]""")
        /** A geocoder result, `Address[addressLines=[0:"street",...],...,latitude=..,...,extras=null]`, or what is left of it. */
        val ADDRESS_DUMP = Regex("""\bAddress\[addressLines=(?:[^\r\n]*?,extras=(?:Bundle\[[^\r\n]*?]|[^\]\r\n]*)]|[^\r\n]*)""")
        /**
         * Two decimals with 4 or more places, a comma apart: a latitude and longitude, but also volumes
         * (`volumes [0.5011872, 0.5011872]`), refresh rates, ratios, dpi pairs and lmkd's `killinfo` values. Only lines
         * that speak of a place ([PLACE_WORD]) are masked.
         */
        val COORDINATES = Regex("""(?<![\d.])-?\d{1,3}\.\d{4,}\s*,\s*-?\d{1,3}\.\d{4,}(?![\d.])""")
        /**
         * Location, mLastLocation, onLocationChanged, LatLng, latitude, longitude, lat/lng, Geocoder, GeoPoint, a geo: URI,
         * GPS, GNSS, or a location already masked; never `Allocation` or `relocation`.
         */
        val PLACE_WORD = Regex(
            """\b(?i:location|lat(?:lng|lon|itude)|longitude|geocod|geopoint|geo:|gps|gnss|lat\b|lng\b|lon\b)""" +
                """|(?<=[a-z0-9_])(?:Location|Lat(?:Lng|Lon|lng|lon|itude)|Longitude|Geocod|GeoPoint|Gps|GPS|Gnss|GNSS)|\[location]""",
        )
        val COORDINATE_FIELD = Regex("""(\b(?:lat|latitude|lon|lng|long|longitude)\s*[=:]\s*)-?\d+(?:\.\d+)?""", OPTIONS)
        /** Six hex pairs that are not part of a longer run; a pair glued to a word (`Rede_AB:` + a MAC) is not. */
        const val MAC_TEXT = """(?<!(?<![0-9A-Za-z_])[0-9A-Fa-f]{2}[:\-])(?<![0-9A-Fa-f])[0-9A-Fa-f]{2}(?:[:\-][0-9A-Fa-f]{2}){5}(?![0-9A-Fa-f])(?![:\-][0-9A-Fa-f]{2})"""
        val MAC = Regex(MAC_TEXT)
        val MAC_DOTTED = Regex("""(?<![0-9A-Fa-f.])[0-9A-Fa-f]{4}\.[0-9A-Fa-f]{4}\.[0-9A-Fa-f]{4}(?![0-9A-Fa-f.])""")
        val MAC_FIELD_BARE = Regex("""(\b(?:\w*(?:bssid|mac|addr)\w*|bs)["']?\s*[=:]\s*["']?)([0-9A-Fa-f]{12})(?![0-9A-Fa-f])""", OPTIONS)
        /** `Networks filtered out due to ...: name:aa:bb:..(5GHz)-85 / name:aa:bb:.. / `, the selector's `SSID:BSSID` ids. */
        val SCAN_ID = Regex("""((?:\bdue to [^:\r\n]{1,80}: | / ))((?:(?! / )[^\r\n]){1,64}?):([0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5})(?=[(\s]|$)""")
        /** A row of the scan results table: BSSID, frequency, RSSI, age, then the name padded before the flags. */
        val SCAN_ROW = Regex("""^(\s*$MAC_TEXT\s+\d+\s+-?\d+(?:\([^)]*\))?\s+\S+ {4})(\S(?:[^\r\n]{0,62}?\S)?)(?=\s{2,}(?:\[|$)|\s*$)""")
        /** A saved network's key, the name in quotes glued to its security: `"name"WPA_PSK`, `"name"wpa2-psk`. */
        val CONFIG_KEY = Regex(""""([^"\r\n]{1,64})"(?=WPA|NONE|WEP|SAE|OWE|SUITE|WAPI|EAP|IEEE8021X|DPP|OSEN|PSK|FILS|PASSPOINT|wpa[23]|open|wep|owe|wapi|passpoint|dpp)""")
        /** WifiScoreCard: `network update SIGNAL_POLL "name" ID: 1300128986`. */
        val NAME_BEFORE_ID = Regex(""""([^"\r\n]{1,64})"(?= ID: -?\d)""")
        /** Settings' internet row: `DisplayInfo(summary=name, iconResId=...)`. */
        val DISPLAY_SUMMARY = Regex("""(\bDisplayInfo\(summary=)([^,)\r\n]+)(?=, iconResId)""")
        val NAME_BEFORE_CAPABILITIES = Regex("""(\bfor )([^\r\n\[\]]{1,64})(?=\[\[(?:WPA|RSN|WEP|OWE|SAE|EAP|WAPI|ESS|IBSS|DPP|PSK|MFP))""")
        val WIFI_ENTRY_TITLE = Regex("""(\[\w*WifiEntry]\[)([^\]\r\n]+)(?=])""")
        val ANQP_NAME = Regex("""((?:$MAC_TEXT|\[mac-[0-9a-f]+]):<)([^<>\r\n]{1,64})>""")
        val PASSPOINT_NAME = Regex("""(\bNo service provider found for )([^\r\n]*\S)""")
        /** mDNS service names and cast friendly names: what people call their TV or speaker. */
        val MDNS_NAME = Regex("""(\bName: (?=[^,\r\n]+, type: _)|\bresponse from service: (?=[^,\r\n]+, newInCache)|[\[,]\s?fn=)([^,\]\r\n]+)""")
        /** Wi-Fi's `connectToNetwork(...): Connect to "name" : aa:bb:..`, where a colon sits between the name and the MAC. */
        val CONNECT_TO_NAME = Regex("""(\bConnect to )"([^"\r\n]{1,64})"""")
        val NAME_QUOTED_BEFORE_MAC = Regex(""""([^"\r\n]{1,64})"(\s*[\[(]?\s*(?=$MAC_TEXT))""")
        val NAME_BEFORE_MAC = Regex("""(?<![\w\]])([^\s"'()\[\]\\,;=]{1,64})(?=[(\[]$MAC_TEXT)""")
        /** `ssid`, `SSID`, `mWifiSsid`, `ssid_str`, `HiddenSsid`; not `BSSID` (a MAC) nor `...SsidsInScanHistogram` (counters). */
        const val SSID_KEY = """\b(?!\w*bssid)\w*ssid(?:_?str)?\b"""
        val SSID_QUOTED = Regex("""($SSID_KEY"?\s*[=:]?\s*)"([^"]*)"""", OPTIONS)
        val SSID_SINGLE_QUOTED = Regex("""($SSID_KEY'?\s*[=:]?\s*)'([^'\r\n]*)'""", OPTIONS)
        val SSID_PLAIN = Regex("""($SSID_KEY"?\s*[=:]\s*)([^,"'\r\n}\]]+?)(?=\s+\w+=|[,"'\r\n}\]]|$)""", OPTIONS)
        /** Not a name: `<unknown ssid>`, a code already put there, a flag or a count. */
        val CODE = Regex("""\[[a-z]+-[0-9a-f]+]""")
        val KEPT_SSID_VALUE = Regex("""<.*|\[[a-z]+(?:-[0-9a-f]+)?|\{.*|true|false|null|none|any|-?\d{1,4}""", OPTIONS)
        val SERIAL = Regex("""(serial(?:no|number|_number)?\]?\s*[=:]\s*\[?)[^\]\s,;"]+""", OPTIONS)
        val IMEI = Regex("""(\bimei\w*\]?\W{0,4})\d{14,16}""", OPTIONS)
        val PHONE_FIELD = Regex("""(\b(?:msisdn|phone\w*|line1number)\]?\s*[=:]\s*\[?)\+?\d[\d\s().\-]{5,}\d""", OPTIONS)
        val PHONE_INTERNATIONAL = Regex("""(?<![\w.])\+\d{1,3}[\s\-]?\(?\d{2,3}\)?[\s\-]?\d{3,5}[\s\-]?\d{3,5}(?!\d)""")
        val IPV4 = Regex("""(?<![\d.])(?:\d{1,3}\.){3}\d{1,3}(?![\d]|\.\d)""")
        val IPV6_FULL = Regex("""(?<![0-9A-Fa-f:])(?:[0-9A-Fa-f]{1,4}:){7}[0-9A-Fa-f]{1,4}(?![0-9A-Fa-f:])""")
        val IPV6_SHORT = Regex("""(?<![0-9A-Fa-f:])(?:[0-9A-Fa-f]{1,4}(?::[0-9A-Fa-f]{1,4}){0,6})?::(?:[0-9A-Fa-f]{1,4}(?::[0-9A-Fa-f]{1,4}){0,6})?(?![0-9A-Fa-f:])""")
        val HOME_PATH = Regex("""/home/(?!\[user\])[^/\s"':]+""")

        fun replacing(regex: Regex, transform: (MatchResult) -> String): (String) -> String =
            { text -> regex.replace(text, transform) }

        /** [replacing] only on lines where [context] is found too. */
        fun replacingOn(context: Regex, regex: Regex, transform: (MatchResult) -> String): (String) -> String =
            { text -> text.takeUnless { context.containsMatchIn(it) } ?: regex.replace(text, transform) }

        /** Private, loopback and link-local ranges stay; so does what is not an address at all (a version, `std::x`). */
        fun isKept(text: String): Boolean = if (text.contains(':')) isKeptIpv6(text) else isKeptIpv4(text)

        fun isKeptIpv4(text: String): Boolean {
            val octets = text.split('.').map { it.toInt() }
            val (first, second) = octets
            return octets.any { it > MAX_OCTET } || first == 0 || first == 10 || first == 127 || first == 255 ||
                (first == 172 && second in 16..31) || (first == 192 && second == 168) ||
                (first == 169 && second == 254) || (first == 100 && second in 64..127)
        }

        /** The text has a colon, so it is read as a literal and never looked up. */
        fun isKeptIpv6(text: String): Boolean {
            val hasOneGroup = text.split(':').count { it.isNotEmpty() } < 2 && text != "::"
            val address = runCatching { InetAddress.getByName(text) }.getOrNull() ?: return true
            val first = address.address[0].toInt() and 0xff
            return hasOneGroup || address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
                address.isMulticastAddress || first and 0xfe == 0xfc
        }

        const val MAX_OCTET = 255
    }
}

/**
 * Lines go through [redactor] as they arrive, so a big logcat never sits in memory. Bytes are read as Latin-1,
 * which maps every byte to one character: what is not masked comes out byte for byte, binary files included.
 * A line longer than [MAX_LINE] is cut there, which at worst lets a value split across the cut through.
 */
class RedactingStream(private val target: OutputStream, private val redactor: Redactor) : OutputStream() {
    private val line = ByteArrayOutputStream()

    override fun write(b: Int) {
        line.write(b)
        if (b == NEWLINE || line.size() >= MAX_LINE) flushLine()
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        (off until off + len).forEach { write(b[it].toInt()) }
    }

    /** Writes what is left of the last line. */
    fun finish() = flushLine()

    override fun flush() = target.flush()

    override fun close() = finish()

    private fun flushLine() {
        if (line.size() == 0) return
        target.write(redactor.redact(line.toString(Charsets.ISO_8859_1)).toByteArray(Charsets.ISO_8859_1))
        line.reset()
    }

    private companion object {
        const val NEWLINE = '\n'.code
        const val MAX_LINE = 64 * 1024
    }
}

/** The note that goes in the zip when it was filtered. */
object PrivacyNote {
    const val FILE_NAME = "README-privacy.txt"

    val TEXT = """
        This zip was filtered to hide personal information.

        Hidden: email addresses, account names, locations, Wi-Fi names, names of devices on the network,
        MAC addresses, serial numbers, IMEI, phone numbers, public IP addresses and user names in file paths.
        A short code such as [mac-1a2b] lets you tell two different devices or networks apart. The code only
        means something inside this zip.

        The filter cannot catch everything. Apps can write personal data in forms it does not recognize.
        Look through the files before you share them.
    """.trimIndent() + "\n"
}
