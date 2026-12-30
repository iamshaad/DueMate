package com.duemate.app.extraction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlFetcherParseTest {
    @Test fun parsesOpenGraphTitleAndDescription() {
        val html = """
            <html><head><title>Ignored</title>
            <meta property="og:title" content="Summit &amp; Expo 2027">
            <meta property="og:description" content="Apply by January 15, 2027.">
            <script>var x = "Deadline: 1 Jan 2020";</script></head>
            <body><h1>Hello</h1><p>Body text here</p></body></html>
        """.trimIndent()
        val p = UrlFetcher.parse(html)
        assertEquals("Summit & Expo 2027", p.title)
        assertEquals("Apply by January 15, 2027.", p.description)
        assertTrue(p.body.contains("Body text here"))
        assertFalse("scripts must not leak into text", p.body.contains("Deadline: 1 Jan 2020"))
    }

    @Test fun fallsBackToTitleTag() {
        assertEquals("Plain Page", UrlFetcher.parse("<html><head><title> Plain Page </title></head><body>x</body></html>").title)
    }

    @Test fun isHttpUrl() {
        assertTrue(com.duemate.app.extraction.TextHeuristics.isHttpUrl("https://example.com/a"))
        assertFalse(com.duemate.app.extraction.TextHeuristics.isHttpUrl("example"))
        assertFalse(com.duemate.app.extraction.TextHeuristics.isHttpUrl("javascript:alert(1)"))
        assertFalse(com.duemate.app.extraction.TextHeuristics.isHttpUrl("ftp://example.com"))
    }
}
