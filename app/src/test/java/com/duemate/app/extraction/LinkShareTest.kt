package com.duemate.app.extraction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class LinkShareTest {
    private val today = LocalDate.of(2026, 12, 31)
    private fun link(text: String) = TextHeuristics.linkToFetch(text, today)

    @Test fun bareLinkIsFetched() = assertEquals("https://example.com/apply", link("https://example.com/apply"))

    @Test fun browserShareWithPageTitleIsFetched() =
        assertEquals("https://example.com/apply", link("National Youth Summit - Apply\nhttps://example.com/apply"))

    @Test fun captionWithItsOwnDateIsNotFetched() =
        assertNull(link("Apply by January 15. https://example.com/apply"))

    @Test fun longAnnouncementIsNotFetched() =
        assertNull(link("Join our community programme. ".repeat(12) + "https://example.com"))

    @Test fun plainTextHasNoLink() = assertNull(link("Apply soon"))

    @Test fun removingLinksKeepsTheTitle() =
        assertEquals("Summit", TextHeuristics.textWithoutUrls("Summit https://example.com/a"))
}
