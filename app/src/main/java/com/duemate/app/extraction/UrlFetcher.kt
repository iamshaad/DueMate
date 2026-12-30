package com.duemate.app.extraction

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

enum class FetchFailure { INVALID_URL, OFFLINE, TIMEOUT, LOGIN_REQUIRED, HTTP_ERROR, EMPTY }

sealed interface FetchResult {
    data class Success(val finalUrl: String, val title: String?, val description: String?, val bodyText: String) : FetchResult {
        /** Text handed to the extractor: title, description, then readable page text. */
        fun combinedText(): String = listOfNotNull(title, description, bodyText).joinToString("\n")
    }

    data class Failure(val reason: FetchFailure, val message: String) : FetchResult
}

/**
 * Plain, anonymous GET of a public page. It never logs in, never sends cookies and does not try to
 * get around login walls: if a platform wants a sign-in, the result is LOGIN_REQUIRED and the UI asks
 * the user to paste the caption instead.
 */
class UrlFetcher {

    suspend fun fetch(url: String): FetchResult = withContext(Dispatchers.IO) {
        if (!TextHeuristics.isHttpUrl(url)) {
            return@withContext FetchResult.Failure(FetchFailure.INVALID_URL, "That doesn't look like a valid web link.")
        }
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) DueMate/1.0 link-preview")
                setRequestProperty("Accept", "text/html,application/xhtml+xml")
                setRequestProperty("Accept-Language", "en,bn;q=0.8")
            }
            val code = conn.responseCode
            val finalUrl = conn.url.toString()
            if (code in 300..399) {
                return@withContext FetchResult.Failure(FetchFailure.HTTP_ERROR, "The link redirects somewhere DueMate can't follow automatically.")
            }
            if (code == 401 || code == 403 || code == 429) {
                return@withContext loginOrBlocked(finalUrl)
            }
            if (code !in 200..299) {
                return@withContext FetchResult.Failure(FetchFailure.HTTP_ERROR, "The page returned an error (HTTP $code).")
            }
            val charset = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE)
                .find(conn.contentType.orEmpty())?.groupValues?.get(1)
                ?.let { runCatching { charset(it) }.getOrNull() } ?: Charsets.UTF_8
            val html = conn.inputStream.use { it.readLimited(1_500_000) }.toString(charset)
            val page = parse(html)

            val title = page.title
            val looksLikeLoginWall = TextHeuristics.isSocial(finalUrl) && (
                finalUrl.contains("login", ignoreCase = true) ||
                    Regex("log\\s*in|sign\\s*in|log into", RegexOption.IGNORE_CASE).containsMatchIn(title.orEmpty()) ||
                    (page.description.isNullOrBlank() && page.body.length < 400)
                )
            if (looksLikeLoginWall) return@withContext loginOrBlocked(finalUrl)

            val combinedLength = (title?.length ?: 0) + (page.description?.length ?: 0) + page.body.length
            if (combinedLength < 80) {
                return@withContext FetchFailure.EMPTY.let {
                    FetchResult.Failure(it, "This page has almost no readable text (it may load its content with JavaScript). Paste the text from the page instead.")
                }
            }
            FetchResult.Success(finalUrl, title, page.description, page.body.take(20_000))
        } catch (e: UnknownHostException) {
            FetchResult.Failure(FetchFailure.OFFLINE, "Couldn't reach the website. Check your internet connection.")
        } catch (e: SocketTimeoutException) {
            FetchResult.Failure(FetchFailure.TIMEOUT, "The website took too long to respond.")
        } catch (e: java.io.IOException) {
            FetchResult.Failure(FetchFailure.OFFLINE, "Couldn't load the page (${e.javaClass.simpleName}). Check your connection or paste the text instead.")
        } catch (e: Exception) {
            FetchResult.Failure(FetchFailure.INVALID_URL, "That link couldn't be opened.")
        } finally {
            conn?.disconnect()
        }
    }

    private fun loginOrBlocked(url: String): FetchResult.Failure {
        val host = TextHeuristics.hostOf(url) ?: "this site"
        return FetchResult.Failure(
            FetchFailure.LOGIN_REQUIRED,
            "$host doesn't allow public access to this post without signing in, and DueMate won't try to get around that. " +
                "The link is saved — please paste the post's caption or text below.",
        )
    }

    private fun java.io.InputStream.readLimited(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < max) {
            val n = read(buf, 0, minOf(buf.size, max - total))
            if (n < 0) break
            out.write(buf, 0, n); total += n
        }
        return out.toByteArray()
    }

    data class Page(val title: String?, val description: String?, val body: String)

    companion object {
        fun parse(html: String): Page {
            fun meta(vararg names: String): String? {
                for (n in names) {
                    val re1 = Regex("""<meta[^>]+(?:property|name)\s*=\s*["']$n["'][^>]*content\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
                    val re2 = Regex("""<meta[^>]+content\s*=\s*["']([^"']*)["'][^>]*(?:property|name)\s*=\s*["']$n["']""", RegexOption.IGNORE_CASE)
                    (re1.find(html) ?: re2.find(html))?.groupValues?.get(1)?.let { v -> decode(v).trim().takeIf { it.isNotEmpty() }?.let { return it } }
                }
                return null
            }
            val title = meta("og:title", "twitter:title")
                ?: Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .find(html)?.groupValues?.get(1)?.let { decode(it).trim() }?.takeIf { it.isNotEmpty() }
            val description = meta("og:description", "description", "twitter:description")
            val body = html
                .replace(Regex("""<(script|style|noscript|svg|head)[^>]*>.*?</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
                .replace(Regex("""<(?:br|/p|/div|/li|/h[1-6]|/tr)[^>]*>""", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("""<[^>]+>"""), " ")
                .let { decode(it) }
                .lines().joinToString("\n") { it.replace(Regex("""[ \t\u00A0]+"""), " ").trim() }
                .replace(Regex("""\n{3,}"""), "\n\n")
                .trim()
            return Page(title, description, body)
        }

        fun decode(s: String): String = s
            .replace("&nbsp;", " ").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
            .replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">")
            .replace(Regex("""&#x([0-9a-fA-F]+);""")) { m -> m.groupValues[1].toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value }
            .replace(Regex("""&#(\d+);""")) { m -> m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value }
    }
}
