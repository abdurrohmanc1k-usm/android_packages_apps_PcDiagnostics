package org.lineageos.pcdiagnostics.core

/**
 * The daily battery check: how worn the battery is (what it holds when full against its design), the small
 * history it keeps (one line a day) and when it warns. It warns once per level: again only when it gets worse.
 */
object BatteryWatch {
    /** Lines kept in the history file, about a year. */
    const val MAX_RECORDS = 400

    enum class Wear(val severity: Int) { GOOD(0), WORN(1), VERY_WORN(2) }

    /** Below each health, in percent, the battery is this worn; checked from the worst. */
    private val THRESHOLDS = listOf(60 to Wear.VERY_WORN, 80 to Wear.WORN)

    /** Null when the battery does not report its design capacity. */
    fun wearOf(healthPercent: Int?): Wear? {
        val health = healthPercent ?: return null
        return THRESHOLDS.firstOrNull { (below, _) -> health < below }?.second ?: Wear.GOOD
    }

    /** Whether to warn now, given the level last warned about (null: never). */
    fun shouldWarn(wear: Wear, lastWarned: Wear?): Boolean = wear.severity > (lastWarned?.severity ?: 0)

    data class Record(val day: Long, val healthPercent: Int?, val cycleCount: Int?) {
        fun toLine(): String = listOf(day, healthPercent ?: "-", cycleCount ?: "-").joinToString(" ")

        companion object {
            fun parse(line: String): Record? {
                val fields = line.trim().split(' ')
                if (fields.size != 3) return null
                val day = fields[0].toLongOrNull() ?: return null
                return Record(day, fields[1].toIntOrNull(), fields[2].toIntOrNull())
            }
        }
    }

    fun parseHistory(text: String): List<Record> = text.lineSequence().mapNotNull(Record::parse).toList()

    /** One record a day (a later reading the same day replaces the earlier one), the newest kept. */
    fun appendRecord(history: List<Record>, record: Record): List<Record> =
        (history.filterNot { it.day == record.day } + record).takeLast(MAX_RECORDS)

    fun formatHistory(history: List<Record>): String = history.joinToString("") { it.toLine() + "\n" }
}
