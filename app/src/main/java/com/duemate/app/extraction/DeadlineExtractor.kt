package com.duemate.app.extraction

import java.text.Normalizer
import java.time.LocalDate

/**
 * Rule-based, fully offline extractor. Pipeline:
 *  1. normalise text (NFC, Bangla digits -> ASCII)
 *  2. DateParser finds every date
 *  3. each date is classified from the words nearest to it (same sentence only)
 *  4. a deadline is chosen only among dates classified as deadlines; event/interview/etc. dates are never promoted
 */
class DeadlineExtractor {

    private class Rule(val regex: Regex, val kind: DateKind, val strength: Float)

    private fun nfc(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)
    private fun rule(p: String, kind: DateKind, strength: Float) =
        Rule(Regex(nfc(p), RegexOption.IGNORE_CASE), kind, strength)

    // Ordered by specificity: on equal distance the earlier rule wins.
    private val rules: List<Rule> = listOf(
        rule("payment\\s+(?:deadline|due|by|before)|payment|fees?\\s+(?:deadline|due|by)|pay\\s+(?:by|before)|পেমেন্ট|ফি\\s*জমা", DateKind.PAYMENT_DEADLINE, 0.85f),
        rule(
            "regist\\w*\\s*(?:deadline|closes?|closing|ends?|due|by|before|last\\s+date)|last\\s+(?:date|day)\\s+(?:of|to|for)\\s+regist\\w*|" +
                "regist\\w*\\s+(?:until|till)|রেজিস্ট্রেশন(?:ের)?\\s*(?:শেষ|সময়)|নিবন্ধন(?:ের)?\\s*শেষ",
            DateKind.REGISTRATION_DEADLINE, 0.95f,
        ),
        rule(
            "submi\\w*\\s*(?:deadline|by|before|closes?|date|until)|submi\\w*\\s*[:\\-–]|submit\\s+(?:\\w+\\s+){0,4}(?:by|before)|final\\s+submission|(?:deadline|last\\s+date)\\s+(?:for|of)\\s+submission|জমা(?:র|দানের)?\\s*(?:শেষ|তারিখ)",
            DateKind.SUBMISSION_DEADLINE, 0.9f,
        ),
        rule(
            "application\\s+(?:deadline|closes?|closing|due|ends?)|applications?\\s+(?:close|due|end)|closing\\s+date|" +
                "last\\s+(?:date|day)(?:\\s+(?:of|to|for)\\s+(?:application|apply|applying))?|apply\\s+(?:by|before|until|till)|" +
                "no\\s+later\\s+than|due\\s+(?:date|on|by)|deadline|closes?(?:\\s+on)?|" +
                "শেষ\\s*(?:তারিখ|সময়|দিন)|আবেদন(?:ের)?\\s*(?:করার\\s*)?(?:শেষ|সময়সীমা)|ডেডলাইন|সময়সীমা",
            DateKind.APPLICATION_DEADLINE, 0.92f,
        ),
        rule("interview|ইন্টারভিউ|সাক্ষাৎকার|\\bviva\\b", DateKind.INTERVIEW_DATE, 0.9f),
        rule("meeting|মিটিং|\\bসভা", DateKind.MEETING_DATE, 0.9f),
        rule("results?\\b|announce\\w*|published|will\\s+be\\s+notified|notification\\s+date|notif\\w*\\s*:|ফলাফল|ঘোষণা", DateKind.ANNOUNCEMENT_DATE, 0.8f),
        rule(
            "event\\s+date|event\\s*[:\\-–]|date\\s+of\\s+(?:the\\s+)?event|will\\s+be\\s+held|(?:is|are)\\s+(?:being\\s+)?held|held\\s+on|take[s]?\\s+place|taking\\s+place|" +
                "starts?|begins?|commences?|kick[- ]?off|venue|" +
                "(?:summit|conference|workshop|seminar|hackathon|webinar|festival|competition|contest|ceremony|training|session|event)\\s+(?:is\\s+)?(?:on|date)|" +
                "অনুষ্ঠিত|ইভেন্ট|আয়োজন|অনুষ্ঠান|কর্মশালা",
            DateKind.EVENT_DATE, 0.85f,
        ),
    )

    /** "by/until/before <date>" directly in front of a date, with no better label. */
    private val weakBefore = Regex("(?:until|till|by|before|prior\\s+to)[\\s:]*$", RegexOption.IGNORE_CASE)
    private val weakAfter = Regex(nfc("^[\\s,]*(?:তারিখ(?:ের)?\\s*)?(?:এর\\s*)?(?:মধ্যে|পর্যন্ত)"))
    private val rangeJoiner = Regex("^\\s*(?:-|–|—|to|till|until|through)\\s*$", RegexOption.IGNORE_CASE)
    private val windowWords = Regex(nfc("appl|regist|submi|admission|enrol|nominat|আবেদন|রেজিস্ট্রেশন|নিবন্ধন|জমা"), RegexOption.IGNORE_CASE)

    fun extract(rawText: String, sourceUrl: String? = null, today: LocalDate = LocalDate.now()): ExtractionResult {
        val text = DateParser.normalize(rawText)
        val warnings = mutableListOf<String>()

        // ---- dates -----------------------------------------------------------------------------
        val raws = DateParser.find(text, today).toMutableList()

        // "Jan 1 – Jan 15, 2027": the start inherits the year that was written on the end.
        for (i in 0 until raws.size - 1) {
            val a = raws[i]; val b = raws[i + 1]
            if (a.yearInferred && !b.yearInferred && joined(text, a, b)) {
                var start = runCatching { a.date.withYear(b.date.year) }.getOrDefault(a.date)
                if (start.isAfter(b.date)) start = runCatching { start.minusYears(1) }.getOrDefault(start)
                raws[i] = a.copy(date = start, yearInferred = false)
            }
        }

        var previousEnd = 0
        val dates = raws.map { raw ->
            val d = classify(text, raw, previousEnd)
            previousEnd = raw.end
            d
        }.toMutableList()

        // "Applications open Jan 1 – Jan 15": the end of an application window is the deadline.
        for (i in 0 until raws.size - 1) {
            val a = raws[i]; val b = raws[i + 1]
            if (!joined(text, a, b) || dates[i + 1].kind != DateKind.UNKNOWN) continue
            var lead = text.substring(maxOf(0, a.start - 80), a.start)
            sentenceEnd.findAll(lead).lastOrNull()?.let { lead = lead.substring(it.range.last + 1) }
            if (windowWords.containsMatchIn(lead)) {
                val penalty = if (b.yearInferred) 0.15f else 0f
                dates[i + 1] = dates[i + 1].copy(
                    kind = DateKind.APPLICATION_DEADLINE, confidence = 0.72f - penalty,
                    reason = "End of the application window “${text.substring(a.start, b.end)}”.",
                )
                dates[i] = dates[i].copy(reason = "Start of the date range — not the deadline.")
            }
        }

        val deadlineCandidates = dates.filter { it.kind.isDeadline }
        var deadline: DetectedDate? = deadlineCandidates
            .sortedWith(compareByDescending<DetectedDate> { it.confidence - if (it.kind == DateKind.PAYMENT_DEADLINE) 0.1f else 0f }.thenBy { it.date })
            .firstOrNull()

        if (deadline == null) {
            val unknown = dates.filter { it.kind == DateKind.UNKNOWN }
            if (dates.size == 1 && unknown.size == 1) {
                // A single bare date is a plausible deadline, but only a suggestion: never presented as certain.
                deadline = unknown.first().copy(
                    kind = DateKind.APPLICATION_DEADLINE,
                    confidence = 0.45f,
                    reason = "The only date in the text — it may be the deadline, please confirm.",
                )
            }
        }

        val distinctDeadlines = deadlineCandidates.map { it.date }.distinct()
        if (distinctDeadlines.size > 1) {
            warnings += "Several possible deadlines were found (${distinctDeadlines.joinToString { it.toString() }}). Check that the highlighted one is right."
        }
        if (deadline == null) {
            warnings += if (dates.isEmpty()) "No dates were found in this text. Enter the deadline manually."
            else "No reliable application deadline was detected. The dates found are listed below — pick one or enter it manually."
        } else {
            if (deadline.yearInferred) warnings += "The year was not written; ${deadline.date.year} was assumed. Please verify."
            if (deadline.ambiguous) warnings += "The date ${deadline.matchedText} could be day/month or month/day. Day-first was assumed — please verify."
            if (deadline.date.isBefore(today)) warnings += "This deadline has already passed."
            if (dates.any { it.kind == DateKind.EVENT_DATE } && deadlineCandidates.isEmpty()) {
                warnings += "Only an event date was found, not an application deadline."
            }
        }

        val eventDate = dates.filter { it.kind == DateKind.EVENT_DATE }.maxByOrNull { it.confidence }

        // ---- links -----------------------------------------------------------------------------
        val urls = TextHeuristics.findUrls(text)
        val appUrl = TextHeuristics.pickApplicationUrl(text, urls)
        val social = sourceUrl ?: urls.firstOrNull { TextHeuristics.isSocial(it.url) }?.url
        val others = urls.map { it.url }.filter { it != appUrl && it != social }.distinct()

        // ---- title / description / category ----------------------------------------------------
        // Title/description come from the user's own text (only NFC-normalised) so Bangla digits are not rewritten.
        val display = Normalizer.normalize(rawText, Normalizer.Form.NFC)
        val title = tidyTitle(TextHeuristics.extractTitle(display), today)
        val description = TextHeuristics.extractDescription(display, title) { sentence ->
            DateParser.find(DateParser.normalize(sentence), today).isNotEmpty() ||
                Regex("deadline|last\\s+date", RegexOption.IGNORE_CASE).containsMatchIn(sentence)
        }
        val (category, catConf) = TextHeuristics.classify(text)

        return ExtractionResult(
            title = title,
            description = description,
            category = category,
            categoryConfidence = catConf,
            dates = dates,
            deadline = deadline,
            eventDate = eventDate,
            applicationUrl = appUrl,
            sourceUrl = social,
            otherUrls = others,
            warnings = warnings,
        )
    }

    // ---- context classification ---------------------------------------------------------------

    private val sentenceEnd = Regex("""[.!?।]\s+|\n""")

    /** Keeps the name part of a headline: drops "| tagline" segments and a trailing "on <date> at …". */
    private fun tidyTitle(raw: String, today: LocalDate): String {
        var t = raw.split(Regex("\\s[|•·]\\s")).first().trim().takeIf { it.length >= 6 } ?: raw
        val firstDate = DateParser.find(DateParser.normalize(t), today).firstOrNull()
        if (firstDate != null && firstDate.start <= t.length) {
            val cut = t.substring(0, firstDate.start).trim()
                .replace(Regex("(?i)\\s*(?:on|at|by|before|from|until|till|to|-|–|:)$"), "").trim()
            // Only cut when a real multi-word name remains ("Global Coding Cup"), not a lone generic word ("webinar").
            if (cut.length >= 6 && cut.split(Regex("\\s+")).size >= 2) t = cut
        }
        return t.trimEnd('!', '.', ':', ',', ';', '-', '–').trim()
    }

    private fun joined(text: String, a: DateParser.RawDate, b: DateParser.RawDate): Boolean =
        b.start >= a.end && b.start - a.end <= 8 && rangeJoiner.matches(text.substring(a.end, b.start))

    private fun classify(text: String, raw: DateParser.RawDate, previousEnd: Int): DetectedDate {
        val beforeStart = maxOf(previousEnd, raw.start - 70, 0)
        var before = text.substring(beforeStart, raw.start)
        sentenceEnd.findAll(before).lastOrNull()?.let { before = before.substring(it.range.last + 1) }

        var after = text.substring(raw.end, minOf(text.length, raw.end + 45))
        sentenceEnd.find(after)?.let { after = after.substring(0, it.range.first) }

        data class Hit(
            val rule: Rule?, val kind: DateKind, val strength: Float, val distance: Int, val text: String,
            val inFront: Boolean, val lo: Int, val hi: Int,
        )

        val hits = mutableListOf<Hit>()
        for (r in rules) {
            r.regex.findAll(before).lastOrNull()?.let {
                hits += Hit(r, r.kind, r.strength, before.length - it.range.last - 1, it.value, true, it.range.first, it.range.last)
            }
            r.regex.find(after)?.takeIf { it.range.first <= 25 }?.let {
                // keywords after the date count slightly less than labels in front of it
                hits += Hit(r, r.kind, r.strength - 0.03f, it.range.first + 10, it.value, false, it.range.first, it.range.last)
            }
        }
        // Bare "by <date>" / "<date> এর মধ্যে" are only fallbacks: a labelled rule always outranks them.
        if (hits.isEmpty()) {
            weakBefore.find(before)?.let { hits += Hit(null, DateKind.APPLICATION_DEADLINE, 0.6f, 0, it.value.trim(), true, it.range.first, it.range.last) }
            weakAfter.find(after)?.let { hits += Hit(null, DateKind.APPLICATION_DEADLINE, 0.8f, 0, it.value.trim(), false, it.range.first, it.range.last) }
        }

        val nearest = hits.minWithOrNull(compareBy<Hit> { it.distance }.thenBy { rules.indexOf(it.rule).let { i -> if (i < 0) 99 else i } })
        // Overlapping matches describe the same phrase ("Registration closes" vs. just "closes"): the longer one is more specific.
        val best = nearest?.let { n ->
            hits.filter { it.inFront == n.inFront && it.lo <= n.hi && n.lo <= it.hi }.maxByOrNull { it.hi - it.lo } ?: n
        }

        var confidence: Float
        var kind: DateKind
        val reason: String
        if (best == null) {
            kind = DateKind.UNKNOWN; confidence = 0.3f
            reason = "No label such as “deadline” or “event” appears next to this date."
        } else {
            kind = best.kind
            confidence = best.strength - if (best.distance > 40) 0.15f else 0f
            reason = "Found “${best.text.trim()}” ${if (best.inFront) "just before" else "right after"} this date."
        }
        if (raw.yearInferred) confidence -= 0.15f
        if (raw.ambiguous) confidence -= 0.2f
        confidence = confidence.coerceIn(0.05f, 0.99f)

        return DetectedDate(
            date = raw.date, time = raw.time, kind = kind, confidence = confidence,
            matchedText = raw.text, reason = reason,
            yearInferred = raw.yearInferred, ambiguous = raw.ambiguous,
            start = raw.start, end = raw.end,
        )
    }
}
