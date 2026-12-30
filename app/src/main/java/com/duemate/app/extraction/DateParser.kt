package com.duemate.app.extraction

import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalTime

/**
 * Finds calendar dates (and nearby clock times) in English, Bangla and mixed text.
 * It only finds dates; deciding what a date *means* is DeadlineExtractor's job.
 */
object DateParser {

    data class RawDate(
        val date: LocalDate,
        val time: LocalTime?,
        val start: Int,
        val end: Int,
        val text: String,
        val yearInferred: Boolean,
        val ambiguous: Boolean,
    )

    /** Canonical form used for every offset: NFC-normalised, Bangla digits turned into ASCII digits. */
    fun normalize(text: String): String {
        val nfc = Normalizer.normalize(text, Normalizer.Form.NFC)
        val sb = StringBuilder(nfc.length)
        for (ch in nfc) sb.append(if (ch in '\u09E6'..'\u09EF') ('0' + (ch - '\u09E6')) else ch)
        return sb.toString()
    }

    private fun nfc(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)

    // month number -> spellings. Bangla names may carry a trailing "র" (genitive), handled in the regex.
    private val englishMonths = listOf(
        listOf("january", "jan"), listOf("february", "feb"), listOf("march", "mar"),
        listOf("april", "apr"), listOf("may"), listOf("june", "jun"), listOf("july", "jul"),
        listOf("august", "aug"), listOf("september", "sept", "sep"), listOf("october", "oct"),
        listOf("november", "nov"), listOf("december", "dec"),
    )
    private val banglaMonths = listOf(
        listOf("জানুয়ারি", "জানুয়ারী"), listOf("ফেব্রুয়ারি", "ফেব্রুয়ারী"), listOf("মার্চ"),
        listOf("এপ্রিল"), listOf("মে"), listOf("জুন"), listOf("জুলাই"),
        listOf("আগস্ট", "আগষ্ট"), listOf("সেপ্টেম্বর"), listOf("অক্টোবর"),
        listOf("নভেম্বর"), listOf("ডিসেম্বর"),
    )

    private val monthLookup: Map<String, Int> = buildMap {
        englishMonths.forEachIndexed { i, names -> names.forEach { put(it, i + 1) } }
        banglaMonths.forEachIndexed { i, names -> names.forEach { put(nfc(it), i + 1) } }
    }

    private val monthAlt: String = run {
        val en = englishMonths.flatten().sortedByDescending { it.length }.joinToString("|")
        val bn = banglaMonths.flatten().map { nfc(it) }.sortedByDescending { it.length }.joinToString("|") { nfc("$it(?:র|তে)?") }
        // the lookahead stops "15 may" inside longer words and keeps Bangla suffixes (র, তে) attached
        "(?:$bn|$en)(?![\\p{L}\\p{M}])"
    }

    private const val LB = """(?<![\p{L}\p{M}\p{N}])"""
    private val daySuffix = nfc("(?:st|nd|rd|th|ই|শে|রা|লা|ঠা)?")

    private val iso = Regex("""$LB(?<y>\d{4})-(?<m>\d{1,2})-(?<d>\d{1,2})(?!\d)""")
    private val numeric = Regex("""$LB(?<d>\d{1,2})[/.\-](?<m>\d{1,2})[/.\-](?<y>\d{4}|\d{2})(?!\d)""")
    // "January 20-21, 2027" keeps the first day (the start of the range).
    private val monthFirst = Regex(
        """$LB(?<m>$monthAlt)\.?\s*(?<d>\d{1,2})$daySuffix(?:\s*(?:-|–|—|to)\s*\d{1,2}$daySuffix(?!\d))?(?:\s*,?\s*(?<y>\d{4}))?(?!\d)""",
        RegexOption.IGNORE_CASE,
    )
    // "10-12 June 2027" keeps the first day too.
    private val dayFirst = Regex(
        """$LB(?:(?<d0>\d{1,2})$daySuffix\s*(?:-|–|—|to)\s*)?(?<d>\d{1,2})$daySuffix\s*(?:of\s+)?(?<m>$monthAlt)\.?(?:\s*,?\s*(?<y>\d{4}))?(?!\d)""",
        RegexOption.IGNORE_CASE,
    )

    /** `text` must already be normalised with [normalize]. */
    fun find(text: String, today: LocalDate): List<RawDate> {
        val found = mutableListOf<RawDate>()

        for (m in iso.findAll(text)) {
            build(text, m, today, y = m.int("y"), mo = m.int("m"), d = m.int("d"), ambiguous = false)?.let(found::add)
        }
        for (m in numeric.findAll(text)) {
            val d = m.int("d"); val mo = m.int("m")
            var y = m.int("y") ?: continue
            if (y < 100) y += 2000
            // Day-first is the norm in Bangladesh; flag it when month-first would also be a valid reading.
            val ambiguous = d != null && mo != null && d <= 12 && mo <= 12 && d != mo
            build(text, m, today, y = y, mo = mo, d = d, ambiguous = ambiguous)?.let(found::add)
        }
        for (m in monthFirst.findAll(text)) {
            build(text, m, today, y = m.int("y"), mo = monthOf(m), d = m.int("d"), ambiguous = false)?.let(found::add)
        }
        for (m in dayFirst.findAll(text)) {
            val end = m.int("d"); val start = m.int("d0")
            val day = if (start != null && end != null && start in 1..31 && start < end) start else end
            build(text, m, today, y = m.int("y"), mo = monthOf(m), d = day, ambiguous = false)?.let(found::add)
        }
        return dropOverlaps(found).sortedBy { it.start }
    }

    private fun MatchResult.int(name: String): Int? =
        runCatching { groups[name]?.value?.toIntOrNull() }.getOrNull()

    private fun monthOf(m: MatchResult): Int? {
        val raw = nfc(m.groups["m"]?.value ?: return null).lowercase().trimEnd('.')
        monthLookup[raw]?.let { return it }
        // Bangla genitive: জানুয়ারির -> জানুয়ারি
        if (raw.endsWith("র")) monthLookup[raw.dropLast(1)]?.let { return it }
        if (raw.endsWith(nfc("তে"))) monthLookup[raw.dropLast(2)]?.let { return it }
        return null
    }

    private fun build(
        text: String, m: MatchResult, today: LocalDate,
        y: Int?, mo: Int?, d: Int?, ambiguous: Boolean,
    ): RawDate? {
        if (mo == null || d == null || mo !in 1..12 || d !in 1..31) return null
        var year = y
        var inferred = false
        if (year == null) {
            inferred = true
            val thisYear = runCatching { LocalDate.of(today.year, mo, d) }.getOrNull() ?: return null
            year = when {
                !thisYear.isBefore(today) -> today.year
                // Passed only a few days ago: more likely an already-expired post than "next year".
                thisYear.plusDays(14).isAfter(today) -> today.year
                else -> today.year + 1
            }
        }
        val date = runCatching { LocalDate.of(year, mo, d) }.getOrNull() ?: return null
        val range = m.range
        val time = findTime(text, range.first, range.last + 1)
        return RawDate(date, time, range.first, range.last + 1, m.value, inferred, ambiguous)
    }

    private fun dropOverlaps(all: List<RawDate>): List<RawDate> {
        val sorted = all.sortedWith(compareBy({ it.start }, { -(it.end - it.start) }))
        val kept = mutableListOf<RawDate>()
        for (c in sorted) if (kept.none { c.start < it.end && it.start < c.end }) kept += c
        return kept
    }

    // ---- times ---------------------------------------------------------------------------------

    private val periodWords = nfc("সকাল|দুপুর|বিকাল|বিকেল|সন্ধ্যা|রাত")
    private val afterTime = Regex(
        """^[\s,;:\-–—@]*(?:(?:at|by|before|till|until|time|from)\s*:?\s*)?(?:(?<per>$periodWords)\s*)?""" +
            """(?<h>\d{1,2})(?:[:.](?<mi>\d{2}))?\s*(?<ap>a\.?m\.?|p\.?m\.?|${nfc("টা|ঘটিকা")})?""",
        RegexOption.IGNORE_CASE,
    )
    private val beforeTime = Regex(
        """(?<![\d:.])(?<h>\d{1,2})(?:[:.](?<mi>\d{2}))?\s*(?<ap>a\.?m\.?|p\.?m\.?)\s*(?:on|,|of)?\s*$""",
        RegexOption.IGNORE_CASE,
    )

    private fun findTime(text: String, start: Int, end: Int): LocalTime? {
        // time written after the date: "January 15, 2027 at 11:59 PM", "১৫ জানুয়ারি রাত ১১:৫৯"
        val after = text.substring(end, minOf(text.length, end + 40)).substringBefore('\n')
        afterTime.find(after)?.let { m ->
            val h = m.groups["h"]?.value?.toIntOrNull()
            val mi = m.groups["mi"]?.value?.toIntOrNull()
            val ap = m.groups["ap"]?.value?.lowercase()?.replace(".", "")
            val per = m.groups["per"]?.value
            // A bare number is not a time. Require am/pm, a clock-style "HH:MM", a Bangla period word or "টা".
            val explicit = ap != null || per != null || (mi != null && m.value.contains(':'))
            if (h != null && explicit) toTime(h, mi ?: 0, ap, per)?.let { return it }
        }
        // time written before the date: "11:59 PM on 15 January"
        val before = text.substring(maxOf(0, start - 25), start).substringAfterLast('\n')
        beforeTime.find(before)?.let { m ->
            val h = m.groups["h"]?.value?.toIntOrNull() ?: return null
            val mi = m.groups["mi"]?.value?.toIntOrNull() ?: 0
            val ap = m.groups["ap"]?.value?.lowercase()?.replace(".", "")
            return toTime(h, mi, ap, null)
        }
        return null
    }

    private fun toTime(hour: Int, minute: Int, ap: String?, period: String?): LocalTime? {
        if (minute !in 0..59 || hour !in 0..24) return null
        var h = hour
        when {
            ap == "pm" -> if (h in 1..11) h += 12
            ap == "am" -> if (h == 12) h = 0
            period != null -> when (nfc(period)) {
                nfc("সকাল") -> if (h == 12) h = 0
                nfc("দুপুর") -> if (h in 1..4) h += 12
                nfc("বিকাল"), nfc("বিকেল"), nfc("সন্ধ্যা") -> if (h in 1..11) h += 12
                nfc("রাত") -> if (h in 6..11) h += 12 else if (h == 12) h = 0
            }
        }
        if (h == 24) h = 0
        if (h !in 0..23) return null
        return LocalTime.of(h, minute)
    }
}
