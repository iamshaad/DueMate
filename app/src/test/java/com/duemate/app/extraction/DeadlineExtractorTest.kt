package com.duemate.app.extraction

import com.duemate.app.data.TaskCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class DeadlineExtractorTest {
    private val extractor = DeadlineExtractor()
    private val today = LocalDate.of(2026, 12, 21)
    private fun run(text: String, source: String? = null) = extractor.extract(text, source, today)

    private val specExample = """
        Registration is now open for the National Youth Leadership Summit 2027!

        Are you interested in leadership, public speaking, and networking with young leaders from across the country?

        Apply now and become part of this exciting opportunity.

        Application deadline: January 15, 2027.

        Apply here: https://example.com/apply

        Don't miss this opportunity!
    """.trimIndent()

    // ---- English ----------------------------------------------------------------------------

    @Test fun english_specExample_titleDeadlineUrlCategory() {
        val r = run(specExample)
        assertEquals("National Youth Leadership Summit 2027", r.title)
        assertEquals(LocalDate.of(2027, 1, 15), r.deadline?.date)
        assertEquals(DateKind.APPLICATION_DEADLINE, r.deadline?.kind)
        assertEquals("https://example.com/apply", r.applicationUrl)
        assertEquals(TaskCategory.CONFERENCES, r.category)
        assertFalse("explicit year + label should not need confirmation", r.deadlineNeedsConfirmation)
        assertTrue(r.description.isNotBlank())
    }

    @Test fun english_dateFormats() {
        val cases = mapOf(
            "Deadline: January 15, 2027" to LocalDate.of(2027, 1, 15),
            "Deadline: 15 January 2027" to LocalDate.of(2027, 1, 15),
            "Deadline: 15/01/2027" to LocalDate.of(2027, 1, 15),
            "Deadline: 2027-01-15" to LocalDate.of(2027, 1, 15),
            "Deadline: Jan 15 2027" to LocalDate.of(2027, 1, 15),
            "Deadline: 15th January, 2027" to LocalDate.of(2027, 1, 15),
            "Apply before 15 January 2027" to LocalDate.of(2027, 1, 15),
            "Last date of application: 1st March 2027" to LocalDate.of(2027, 3, 1),
        )
        cases.forEach { (text, expected) ->
            assertEquals("for: $text", expected, run(text).deadline?.date)
        }
    }

    @Test fun english_missingYear_isInferredAndMustBeConfirmed() {
        val r = run("Apply by 15 January")
        assertEquals(LocalDate.of(2027, 1, 15), r.deadline?.date)
        assertTrue(r.deadline!!.yearInferred)
        assertTrue(r.deadlineNeedsConfirmation)
        assertTrue(r.warnings.any { it.contains("year", ignoreCase = true) })
    }

    @Test fun english_timeIsPickedUp_andDateOnlyHasNoTime() {
        assertEquals(LocalTime.of(17, 0), run("Deadline: January 15, 2027 at 5:00 PM").deadline?.time)
        assertEquals(LocalTime.of(23, 59), run("Deadline: January 15, 2027, 11:59 PM").deadline?.time)
        assertNull(run("Deadline: January 15, 2027").deadline?.time)
    }

    // ---- deadline vs event -----------------------------------------------------------------

    @Test fun eventDateIsNeverUsedAsDeadline() {
        val r = run("The workshop will be held on March 10, 2027. Application deadline: February 20, 2027.")
        assertEquals(LocalDate.of(2027, 2, 20), r.deadline?.date)
        assertEquals(LocalDate.of(2027, 3, 10), r.eventDate?.date)
        assertEquals(DateKind.EVENT_DATE, r.dates.first { it.date == LocalDate.of(2027, 3, 10) }.kind)
    }

    @Test fun eventFirstThenDeadline_orderDoesNotMatter() {
        val r = run("Application deadline: February 20, 2027. Event date: March 10, 2027.")
        assertEquals(LocalDate.of(2027, 2, 20), r.deadline?.date)
        assertEquals(LocalDate.of(2027, 3, 10), r.eventDate?.date)
    }

    @Test fun onlyAnEventDate_meansNoDeadline() {
        val r = run("Join our hackathon! The event will be held on March 10, 2027 at the main campus.")
        assertNull(r.deadline)
        assertTrue(r.deadlineNeedsConfirmation)
        assertEquals(LocalDate.of(2027, 3, 10), r.eventDate?.date)
        assertEquals(TaskCategory.HACKATHONS, r.category)
        assertTrue(r.warnings.isNotEmpty())
    }

    @Test fun interviewAndResultDatesAreNotDeadlines() {
        val r = run("Apply by February 1, 2027. Interviews on February 10, 2027. Results will be announced on February 20, 2027.")
        assertEquals(LocalDate.of(2027, 2, 1), r.deadline?.date)
        assertEquals(DateKind.INTERVIEW_DATE, r.dates.first { it.date == LocalDate.of(2027, 2, 10) }.kind)
        assertEquals(DateKind.ANNOUNCEMENT_DATE, r.dates.first { it.date == LocalDate.of(2027, 2, 20) }.kind)
    }

    @Test fun registrationDeadlineIsRecognised() {
        val r = run("Registration closes on March 5, 2027. Competition day: March 20, 2027.")
        assertEquals(LocalDate.of(2027, 3, 5), r.deadline?.date)
        assertEquals(DateKind.REGISTRATION_DEADLINE, r.deadline?.kind)
    }

    // ---- no deadline / multiple / ambiguous ------------------------------------------------

    @Test fun noDates_noDeadline() {
        val r = run("Exciting scholarship opportunity for students. Apply soon!")
        assertNull(r.deadline)
        assertTrue(r.dates.isEmpty())
        assertEquals(TaskCategory.SCHOLARSHIPS, r.category)
    }

    @Test fun singleBareDate_isOnlyASuggestion() {
        val r = run("Reminder: March 5, 2027")
        assertNotNull(r.deadline)
        assertTrue(r.deadline!!.confidence < 0.75f)
        assertTrue(r.deadlineNeedsConfirmation)
    }

    @Test fun multipleDeadlines_warnsAndPrefersHighestConfidence() {
        val r = run("Registration deadline: February 1, 2027. Final submission: March 1, 2027.")
        assertEquals(2, r.dates.count { it.kind.isDeadline })
        assertTrue(r.warnings.any { it.contains("Several possible deadlines") })
        assertNotNull(r.deadline)
    }

    @Test fun ambiguousNumericDate_isFlagged_dayFirstAssumed() {
        val r = run("Deadline: 03/04/2027")
        assertEquals(LocalDate.of(2027, 4, 3), r.deadline?.date)
        assertTrue(r.deadline!!.ambiguous)
        assertTrue(r.deadlineNeedsConfirmation)
    }

    @Test fun unambiguousNumericDate_isNotFlagged() {
        val r = run("Deadline: 25/04/2027")
        assertFalse(r.deadline!!.ambiguous)
    }

    @Test fun expiredDeadline_isWarnedAbout() {
        val r = run("Deadline: 10 November 2026")
        assertEquals(LocalDate.of(2026, 11, 10), r.deadline?.date)
        assertTrue(r.warnings.any { it.contains("already passed") })
    }

    @Test fun invalidCalendarDate_isIgnored() {
        assertTrue(run("Deadline: 31 February 2027").dates.isEmpty())
    }

    // ---- Bangla ----------------------------------------------------------------------------

    @Test fun bangla_fullDateWithBanglaDigits() {
        val r = run("আবেদনের শেষ তারিখ ১৫ জানুয়ারি ২০২৭")
        assertEquals(LocalDate.of(2027, 1, 15), r.deadline?.date)
        assertEquals(DateKind.APPLICATION_DEADLINE, r.deadline?.kind)
    }

    @Test fun bangla_withinPhrase_inferredYear() {
        val r = run("১৫ জানুয়ারির মধ্যে আবেদন করুন")
        assertEquals(LocalDate.of(2027, 1, 15), r.deadline?.date)
        assertTrue(r.deadline!!.yearInferred)
        assertTrue(r.deadlineNeedsConfirmation)
    }

    @Test fun bangla_agamiPrefix() {
        val r = run("আগামী ১৫ জানুয়ারি পর্যন্ত আবেদন গ্রহণ করা হবে।")
        assertEquals(LocalDate.of(2027, 1, 15), r.deadline?.date)
    }

    @Test fun bangla_shesTarikhWithoutYear() {
        val r = run("শেষ তারিখ ১৫ জানুয়ারি")
        assertEquals(LocalDate.of(2027, 1, 15), r.deadline?.date)
    }

    @Test fun bangla_allMonthNamesParse() {
        val months = listOf("জানুয়ারি", "ফেব্রুয়ারি", "মার্চ", "এপ্রিল", "মে", "জুন", "জুলাই", "আগস্ট", "সেপ্টেম্বর", "অক্টোবর", "নভেম্বর", "ডিসেম্বর")
        months.forEachIndexed { i, name ->
            val r = run("শেষ তারিখ: ১০ $name ২০২৭")
            assertEquals("month $name", LocalDate.of(2027, i + 1, 10), r.deadline?.date)
        }
    }

    @Test fun bangla_eventVsDeadline() {
        val r = run("কর্মশালা অনুষ্ঠিত হবে ১০ মার্চ ২০২৭। আবেদনের শেষ তারিখ ২০ ফেব্রুয়ারি ২০২৭।")
        assertEquals(LocalDate.of(2027, 2, 20), r.deadline?.date)
        assertEquals(LocalDate.of(2027, 3, 10), r.eventDate?.date)
    }

    @Test fun bangla_timeWithPeriodWord() {
        val r = run("আবেদনের শেষ তারিখ ১৫ জানুয়ারি ২০২৭ রাত ১১:৫৯")
        assertEquals(LocalTime.of(23, 59), r.deadline?.time)
    }

    // ---- mixed -----------------------------------------------------------------------------

    @Test fun mixed_banglaLabelEnglishDate() {
        val r = run("Scholarship 2027 এর আবেদন শুরু হয়েছে! শেষ তারিখ: January 15, 2027. Apply: https://example.com/scholar")
        assertEquals(LocalDate.of(2027, 1, 15), r.deadline?.date)
        assertEquals(TaskCategory.SCHOLARSHIPS, r.category)
        assertEquals("https://example.com/scholar", r.applicationUrl)
    }

    @Test fun mixed_englishLabelBanglaDate() {
        val r = run("Hackathon registration deadline: ২০ ফেব্রুয়ারি ২০২৭. Event on 5 March 2027.")
        assertEquals(LocalDate.of(2027, 2, 20), r.deadline?.date)
        assertEquals(LocalDate.of(2027, 3, 5), r.eventDate?.date)
    }

    // ---- URLs ------------------------------------------------------------------------------

    @Test fun applicationUrl_prefersLabelledLink_andIgnoresSocial() {
        val r = run(
            """
            Internship at Acme. Deadline: 1 March 2027.
            Follow us: https://www.facebook.com/acme
            Apply here: https://acme.com/careers/apply
            More: https://acme.com/about
            """.trimIndent(),
        )
        assertEquals("https://acme.com/careers/apply", r.applicationUrl)
        assertTrue(r.otherUrls.contains("https://acme.com/about"))
        assertEquals("https://www.facebook.com/acme", r.sourceUrl)
    }

    @Test fun applicationUrl_trailingPunctuationStripped() {
        assertEquals("https://example.com/apply", run("Apply at https://example.com/apply.").applicationUrl)
    }

    @Test fun applicationUrl_missing() {
        assertNull(run("Deadline: January 15, 2027. Contact the office.").applicationUrl)
    }

    @Test fun socialLinkAlone_isNotTreatedAsApplicationUrl() {
        val r = run("Deadline: January 15, 2027 https://www.facebook.com/groups/x/posts/1")
        assertNull(r.applicationUrl)
    }

    @Test fun sourceUrlParameterIsPreserved() {
        assertEquals("https://fb.com/post/1", run("Deadline: January 15, 2027", "https://fb.com/post/1").sourceUrl)
    }

    // ---- ranges, labels and real-world shapes ---------------------------------------------

    @Test fun dateRange_endOfApplicationWindowIsTheDeadline_andYearIsShared() {
        val r = run("Applications open Jan 1 – Jan 15, 2027. Hurry up!")
        assertEquals(LocalDate.of(2027, 1, 15), r.deadline?.date)
        val start = r.dates.first { it.date == LocalDate.of(2027, 1, 1) }
        assertFalse("start of a range must not be proposed as the deadline", start.kind.isDeadline)
        assertFalse(start.yearInferred)
    }

    @Test fun dayRange_usesStartDayAsEventDate() {
        val r = run("Hackathon 2027 | Registration deadline: 10 Jan 2027 | Event: 20-21 Jan 2027")
        assertEquals("Hackathon 2027", r.title)
        assertEquals(LocalDate.of(2027, 1, 10), r.deadline?.date)
        assertEquals(LocalDate.of(2027, 1, 20), r.eventDate?.date)
    }

    @Test fun paymentDateIsNotPreferredOverApplicationDeadline() {
        val r = run("Payment due by 3 February 2027, application due 1 February 2027")
        assertEquals(DateKind.PAYMENT_DEADLINE, r.dates.first { it.date == LocalDate.of(2027, 2, 3) }.kind)
        assertEquals(LocalDate.of(2027, 2, 1), r.deadline?.date)
    }

    @Test fun submissionLabelsAndNotificationDates() {
        val r = run("Abstract submission: 1st Feb 2027. Notification: 30 April 2027.")
        assertEquals(DateKind.SUBMISSION_DEADLINE, r.dates[0].kind)
        assertEquals(DateKind.ANNOUNCEMENT_DATE, r.dates[1].kind)
        assertEquals(LocalDate.of(2027, 2, 1), r.deadline?.date)
    }

    @Test fun deadlineExtended_picksTheNewDate_notTheOldOne() {
        val r = run("Deadline extended to January 20, 2027! Originally January 10.")
        assertEquals(LocalDate.of(2027, 1, 20), r.deadline?.date)
    }

    @Test fun banglaTitleKeepsItsOwnDigits() {
        val r = run("২০২৭ সালের স্কলারশিপ আবেদন চলছে\nআবেদনের শেষ তারিখ ১৫ জানুয়ারি ২০২৭")
        assertTrue(r.title.contains("২০২৭"))
        assertEquals(LocalDate.of(2027, 1, 15), r.deadline?.date)
    }

    @Test fun banglaDateFollowedByTarikhOforModdhe() {
        assertEquals(LocalDate.of(2027, 1, 15), run("১৫/০১/২০২৭ তারিখের মধ্যে আবেদন করতে হবে").deadline?.date)
    }

    // ---- heuristics ------------------------------------------------------------------------

    @Test fun titleFromQuotedAndLabelledForms() {
        assertEquals("Global Coding Cup", run("Join the \"Global Coding Cup\" now! Deadline: 5 May 2027").title)
        assertEquals("AI Fellowship 2027", run("Title: AI Fellowship 2027\nDeadline: 5 May 2027").title)
    }

    @Test fun categoryDetection() {
        assertEquals(TaskCategory.INTERNSHIPS, run("Summer internship program. Deadline: 5 May 2027").category)
        assertEquals(TaskCategory.JOBS, run("We are hiring a developer. Job circular. Deadline: 5 May 2027").category)
        assertEquals(TaskCategory.OTHERS, run("Deadline: 5 May 2027").category)
    }
}
