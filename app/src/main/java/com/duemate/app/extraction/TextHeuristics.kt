package com.duemate.app.extraction

import com.duemate.app.data.TaskCategory
import java.net.URI
import java.text.Normalizer

object TextHeuristics {

    // ---- URLs ----------------------------------------------------------------------------------

    private val urlRegex = Regex("""(?:https?://|(?<![@\w/.])www\.)[^\s<>"'\]\[(){}]+""", RegexOption.IGNORE_CASE)
    private val socialHosts = listOf(
        "facebook.com", "fb.com", "fb.me", "fb.watch", "instagram.com", "linkedin.com", "lnkd.in",
        "t.me", "telegram.me", "twitter.com", "x.com", "whatsapp.com", "wa.me", "chat.whatsapp.com", "threads.net",
    )

    data class UrlHit(val url: String, val start: Int, val end: Int)

    fun findUrls(text: String): List<UrlHit> = urlRegex.findAll(text).map { m ->
        var u = m.value.trimEnd('.', ',', ';', ':', '!', '?', '"', '\'', '।')
        if (u.startsWith("www.", ignoreCase = true)) u = "https://$u"
        UrlHit(u, m.range.first, m.range.first + m.value.trimEnd('.', ',', ';', ':', '!', '?', '"', '\'', '।').length)
    }.toList()

    fun hostOf(url: String): String? =
        runCatching { URI(url).host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") }.getOrNull()

    fun isSocial(url: String): Boolean {
        val h = hostOf(url) ?: return false
        return socialHosts.any { h == it || h.endsWith(".$it") }
    }

    fun isHttpUrl(s: String): Boolean = runCatching {
        val u = URI(s.trim()); (u.scheme == "http" || u.scheme == "https") && !u.host.isNullOrBlank()
    }.getOrDefault(false)

    private val applyContext = Regex(
        Normalizer.normalize(
            "apply|application|register|registration|sign\\s*up|enrol|form|link|details|submit|আবেদন|রেজিস্ট্রেশন|ফর্ম|লিংক|লিঙ্ক",
            Normalizer.Form.NFC,
        ),
        RegexOption.IGNORE_CASE,
    )
    private val applyUrlHints = Regex(
        "apply|register|signup|sign-up|form|forms\\.gle|docs\\.google\\.com/forms|typeform|airtable|eventbrite|lu\\.ma|tally\\.so|careers|jobs",
        RegexOption.IGNORE_CASE,
    )

    /** Picks the most likely "apply / register here" link among the URLs in [text] (never a social-media post). */
    fun pickApplicationUrl(text: String, urls: List<UrlHit>): String? {
        val candidates = urls.filterNot { isSocial(it.url) }
        if (candidates.isEmpty()) return null
        val scored = candidates.map { hit ->
            val lineStart = text.lastIndexOf('\n', hit.start - 1).let { if (it < 0) 0 else it + 1 }
            val before = text.substring(maxOf(lineStart, hit.start - 50), hit.start)
            var score = 0
            if (applyContext.containsMatchIn(before)) score += 2
            if (applyUrlHints.containsMatchIn(hit.url)) score += 2
            hit to score
        }
        val best = scored.maxByOrNull { it.second }!!
        // With several unlabeled links we would only be guessing; with exactly one, it is a fair low-confidence pick.
        return if (best.second > 0 || candidates.size == 1) best.first.url else null
    }

    /**
     * The link worth opening when the text is essentially just a link. Browsers and many apps share
     * "page title + URL", so a short lead-in is allowed. Returns null when the text already has a date
     * or is long enough to be an announcement itself.
     */
    fun linkToFetch(text: String, today: java.time.LocalDate): String? {
        val urls = findUrls(text)
        if (urls.isEmpty()) return null
        val rest = textWithoutUrls(text)
        if (rest.length > 200) return null
        if (DateParser.find(DateParser.normalize(rest), today).isNotEmpty()) return null
        return urls.first().url
    }

    fun textWithoutUrls(text: String): String =
        findUrls(text).sortedByDescending { it.start }
            .fold(text) { acc, hit -> acc.removeRange(hit.start, hit.end) }
            .trim()

    // ---- title & description -------------------------------------------------------------------

    private val labelled = Regex("""^(?:title|event|name|opportunity|program(?:me)?|scholarship|competition|position|role)\s*[:\-–]\s*(.{4,120})$""", RegexOption.IGNORE_CASE)
    private val quoted = Regex("""["“]([^"”]{6,100})["”]""")
    private val leadIns = listOf(
        Regex("""(?:registrations?|applications?|admissions?)\s+(?:is|are)\s+(?:now\s+)?open(?:ed)?\s+(?:for|to)\s+(?:the\s+)?(.+?)(?:[!?.]|$)""", RegexOption.IGNORE_CASE),
        Regex("""(?:call\s+for\s+applications?\s+(?:for|to)|apply\s+(?:now\s+)?(?:for|to)|register\s+(?:now\s+)?(?:for|to)|join\s+(?:us\s+(?:at|for)\s+)?(?:the\s+)?)\s*(?:the\s+)?(.+?)(?:[!?.]|$)""", RegexOption.IGNORE_CASE),
        Regex("""(?:excited|pleased|happy|thrilled|proud)\s+to\s+(?:announce|invite|present)\s+(?:the\s+|our\s+)?(.+?)(?:[!?.]|$)""", RegexOption.IGNORE_CASE),
        Regex("""(?:announcing|introducing|presenting|invitation\s+to|call\s+for\s+participation\s+in)\s+(?:the\s+)?(.+?)(?:[!?.]|$)""", RegexOption.IGNORE_CASE),
    )
    private val leadingJunk = Regex("""^[^\p{L}\p{N}"“]+""")

    fun extractTitle(rawText: String): String {
        val lines = rawText.lines().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && findUrls(it).none { u -> u.url.length >= it.length - 2 } }
        if (lines.isEmpty()) return ""
        val head = lines.take(3)
        head.forEach { line -> labelled.find(line)?.let { return clean(it.groupValues[1]) } }
        head.take(2).forEach { line -> quoted.find(line)?.let { return clean(it.groupValues[1]) } }
        head.forEach { line ->
            val stripped = line.replace(leadingJunk, "")
            for (re in leadIns) {
                re.find(stripped)?.let { m ->
                    val t = clean(m.groupValues[1])
                    if (t.length in 6..100) return t
                }
            }
        }
        return clean(lines.first().replace(leadingJunk, ""))
    }

    private fun clean(s: String): String {
        var t = s.trim().trimEnd('!', '.', ':', ',', ';', '-', '–', '।').trim()
        if (t.length > 90) t = t.take(90).substringBeforeLast(' ', t.take(90)).trim() + "…"
        return t
    }

    private val ctaSentence = Regex(
        Normalizer.normalize("apply\\s+(?:now|here|today)|don'?t\\s+miss|click|link\\s+in|follow\\s+us|like\\s+and|share\\s+(?:this|with)|dm\\s+us|আবেদন\\s+করুন|এখনই", Normalizer.Form.NFC),
        RegexOption.IGNORE_CASE,
    )

    /** Extractive summary: the first couple of informative sentences that are not the title, links or call-to-action. */
    fun extractDescription(rawText: String, title: String, skip: (String) -> Boolean = { false }): String {
        val body = rawText.lines().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && findUrls(it).isEmpty() }
            .filterNot { title.isNotBlank() && it.contains(title, ignoreCase = true) && it.length < title.length + 60 && !it.contains('?') && it.length < 120 }
            .joinToString(" ")
        val sentences = body.split(Regex("""(?<=[.!?।])\s+""")).map { it.trim() }
            .filter { it.length > 15 && !ctaSentence.containsMatchIn(it) && !skip(it) }
        val sb = StringBuilder()
        for (s in sentences) {
            if (sb.length + s.length > 280 && sb.isNotEmpty()) break
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(s)
            if (sb.length >= 160) break
        }
        return sb.toString().ifBlank { title }
    }

    // ---- category ------------------------------------------------------------------------------

    private fun nfc(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)

    private val categoryKeywords: List<Triple<TaskCategory, Regex, Float>> = listOf(
        Triple(TaskCategory.HACKATHONS, Regex("hackathon|codefest|datathon|code\\s*jam", RegexOption.IGNORE_CASE), 3f),
        Triple(TaskCategory.SCHOLARSHIPS, Regex(nfc("scholarship|fellowship|stipend|bursary|financial\\s+aid|বৃত্তি|স্কলারশিপ"), RegexOption.IGNORE_CASE), 3f),
        Triple(TaskCategory.INTERNSHIPS, Regex(nfc("internship|\\bintern\\b|traineeship|ইন্টার্ন"), RegexOption.IGNORE_CASE), 3f),
        Triple(TaskCategory.JOBS, Regex(nfc("\\bjobs?\\b|vacanc|hiring|recruitment|job\\s+circular|we\\s+are\\s+looking\\s+for|নিয়োগ|চাকরি|চাকুরী"), RegexOption.IGNORE_CASE), 3f),
        Triple(TaskCategory.COMPETITIONS, Regex(nfc("competition|contest|olympiad|championship|challenge|প্রতিযোগিতা|অলিম্পিয়াড"), RegexOption.IGNORE_CASE), 2.5f),
        Triple(TaskCategory.CONFERENCES, Regex(nfc("conference|summit|symposium|congress|\\bforum\\b|সম্মেলন"), RegexOption.IGNORE_CASE), 2.5f),
        Triple(TaskCategory.WORKSHOPS, Regex(nfc("workshop|bootcamp|seminar|masterclass|webinar|কর্মশালা|সেমিনার"), RegexOption.IGNORE_CASE), 2.5f),
        Triple(TaskCategory.COURSES, Regex(nfc("\\bcourse\\b|certificate|certification|\\bclasses\\b|কোর্স"), RegexOption.IGNORE_CASE), 2f),
        Triple(TaskCategory.UNIVERSITY_EVENTS, Regex(nfc("university|campus|admission|undergraduate|postgraduate|ভর্তি|বিশ্ববিদ্যালয়"), RegexOption.IGNORE_CASE), 1.5f),
        Triple(TaskCategory.MEETINGS, Regex(nfc("\\bmeeting\\b|মিটিং|\\bসভা"), RegexOption.IGNORE_CASE), 2f),
        Triple(TaskCategory.APPLICATIONS, Regex(nfc("\\bapply\\b|application|registration|আবেদন"), RegexOption.IGNORE_CASE), 0.6f),
    )

    fun classify(text: String): Pair<TaskCategory, Float> {
        val norm = nfc(text)
        val scores = categoryKeywords.map { (cat, re, w) -> cat to re.findAll(norm).count().coerceAtMost(3) * w }
        val best = scores.filter { it.second > 0f }.maxByOrNull { it.second } ?: return TaskCategory.OTHERS to 0f
        return best.first to (best.second / 6f).coerceIn(0.2f, 0.95f)
    }
}
