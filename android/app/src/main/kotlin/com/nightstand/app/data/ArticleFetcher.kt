package com.nightstand.app.data

import android.text.Html
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.URLSpan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

sealed interface ArticleBlock {
    data class Heading(val level: Int, val text: String) : ArticleBlock
    data class Paragraph(val runs: List<InlineRun>) : ArticleBlock
    data class CodeBlock(val code: String) : ArticleBlock
    data class Quote(val runs: List<InlineRun>) : ArticleBlock
    data class Image(val url: String, val alt: String) : ArticleBlock
    data class ListItem(val runs: List<InlineRun>, val ordered: Boolean) : ArticleBlock
}

data class InlineRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val linkUrl: String? = null,
)

object ArticleFetcher {
    private val cache = mutableMapOf<String, List<ArticleBlock>>()

    suspend fun fetchArticle(url: String): List<ArticleBlock> = withContext(Dispatchers.IO) {
        cache[url]?.let { return@withContext it }
        val html = fetchHtml(url)
        val blocks = extractBlocks(html, url)
        if (blocks.isNotEmpty()) cache[url] = blocks
        blocks
    }

    private fun fetchHtml(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140 Mobile Safari/537.36",
        )
        conn.setRequestProperty("Accept", "text/html,application/xhtml+xml")
        try {
            if (conn.responseCode !in 200..299) throw ApiException("article answered ${conn.responseCode}")
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size > 2_500_000) throw ApiException("article is too large")
            val encoding = conn.contentEncoding?.lowercase() ?: ""
            val charset = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE)
                .find(conn.contentType ?: "")?.groupValues?.get(1) ?: "UTF-8"
            if (encoding.contains("gzip")) {
                java.util.zip.GZIPInputStream(bytes.inputStream()).use { gz ->
                    gz.readBytes().toString(Charsets.UTF_8)
                }
            } else {
                bytes.toString(charset(charset))
            }
            @Suppress("UNREACHABLE_CODE")
            return ""
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(e.message ?: "could not load the article")
        } finally {
            conn.disconnect()
        }
    }

    private fun extractMainHtml(html: String): String {
        var work = html
        for (tag in listOf("script", "style", "noscript", "svg", "form", "nav", "header", "footer", "aside")) {
            work = work.replace(Regex("(?is)<$tag\\b[^>]*>.*?</$tag>"), " ")
        }
        work = work.replace(Regex("(?is)<head\\b[^>]*>.*?</head>"), " ")
        fun best(blocks: List<String>): String? =
            blocks.maxByOrNull { stripTags(it).trim().length }?.takeIf { stripTags(it).trim().length > 200 }
        val article = Regex("(?is)<article\\b[^>]*>(.*?)</article>").findAll(work).map { it.groupValues[1] }.toList()
        best(article)?.let { return it }
        val main = Regex("(?is)<main\\b[^>]*>(.*?)</main>").findAll(work).map { it.groupValues[1] }.toList()
        best(main)?.let { return it }
        val body = Regex("(?is)<body\\b[^>]*>(.*?)</body>").find(work)?.groupValues?.get(1)
        return body ?: work
    }

    private fun extractBlocks(html: String, baseUrl: String): List<ArticleBlock> {
        val main = extractMainHtml(html)
        val blocks = mutableListOf<ArticleBlock>()
        val pattern = Regex(
            "(?is)<figure\\b[^>]*>(.*?)</figure>" +
                "|<(h[1-6])\\b[^>]*>(.*?)</\\2>" +
                "|<pre\\b[^>]*>(.*?)</pre>" +
                "|<blockquote\\b[^>]*>(.*?)</blockquote>" +
                "|<li\\b[^>]*>(.*?)</li>" +
                "|<p\\b[^>]*>(.*?)</p>" +
                "|<img\\b[^>]*>",
        )
        var lastEnd = 0
        for (match in pattern.findAll(main)) {
            val (figure, headingTag, headingBody, preBody, quoteBody, liBody, pBody) = match.destructured
            fun addTextFromGap() {
                val gap = main.substring(lastEnd, match.range.first)
                // List items in the gap (e.g. inside ul/ol without p) are handled by <li> matches;
                // loose text between blocks becomes a paragraph only if substantial.
                val text = plainText(gap)
                if (text.length > 40) {
                    blocks.add(ArticleBlock.Paragraph(listOf(InlineRun(text))))
                }
            }
            addTextFromGap()
            when {
                figure.isNotBlank() -> {
                    val img = imgTag(figure)
                    val caption = Regex("(?is)<figcaption[^>]*>(.*?)</figcaption>").find(figure)?.groupValues?.get(1)
                    if (img != null) {
                        blocks.add(ArticleBlock.Image(img.first, img.second))
                        if (!caption.isNullOrBlank()) {
                            blocks.add(ArticleBlock.Paragraph(listOf(InlineRun(plainText(caption)))))
                        }
                    }
                }
                headingTag.isNotEmpty() -> {
                    val level = headingTag.removePrefix("h").toIntOrNull() ?: 2
                    val text = plainText(headingBody)
                    if (text.isNotBlank()) blocks.add(ArticleBlock.Heading(level, text))
                }
                preBody.isNotEmpty() || match.value.lowercase().startsWith("<pre") -> {
                    val code = decodeEntities(stripTags(preBody))
                    if (code.isNotBlank()) blocks.add(ArticleBlock.CodeBlock(code.trimEnd('\n')))
                }
                quoteBody.isNotEmpty() || match.value.lowercase().startsWith("<blockquote") -> {
                    val runs = inlineRuns(quoteBody, baseUrl)
                    if (runs.isNotEmpty()) blocks.add(ArticleBlock.Quote(runs))
                }
                liBody.isNotEmpty() || match.value.lowercase().startsWith("<li") -> {
                    val runs = inlineRuns(liBody, baseUrl)
                    if (runs.isNotEmpty()) blocks.add(ArticleBlock.ListItem(runs, ordered = false))
                }
                pBody.isNotEmpty() || match.value.lowercase().startsWith("<p") -> {
                    val runs = inlineRuns(pBody, baseUrl)
                    if (runs.any { it.text.isNotBlank() }) blocks.add(ArticleBlock.Paragraph(runs))
                }
                match.value.lowercase().startsWith("<img") -> {
                    imgTag(match.value)?.let { blocks.add(ArticleBlock.Image(it.first, it.second)) }
                }
            }
            lastEnd = match.range.last + 1
        }
        return blocks
    }

    private fun imgTag(tag: String): Pair<String, String>? {
        val src = Regex("(?i)\\bsrc=[\"']([^\"']+)[\"']").find(tag)?.groupValues?.get(1) ?: return null
        val alt = Regex("(?i)\\balt=[\"']([^\"']*)[\"']").find(tag)?.groupValues?.get(1) ?: ""
        return src to decodeEntities(alt)
    }

    private fun stripTags(fragment: String): String =
        fragment.replace(Regex("(?s)<[^>]+>"), " ")

    private fun decodeEntities(text: String): String =
        runCatching { Html.fromHtml(text, Html.FROM_HTML_MODE_COMPACT).toString() }
            .getOrDefault(text)

    private fun plainText(fragment: String): String =
        decodeEntities(stripTags(fragment)).replace(Regex("[ \\t]+"), " ").trim()

    private fun inlineRuns(fragment: String, baseUrl: String): List<InlineRun> {
        val withoutImages = Regex("(?is)<img\\b[^>]*>").replace(fragment, " ")
        val spaced = withoutImages
            .replace(Regex("(?i)<br[^>]*>"), " ")
            .replace(Regex("(?i)</(p|div|li)>"), " ")
        val spanned: Spanned = runCatching {
            Html.fromHtml(spaced, Html.FROM_HTML_MODE_COMPACT)
        }.getOrDefault(android.text.SpannableStringBuilder(spaced))
        val text = spanned.toString()
        if (text.isBlank()) return emptyList()
        val runs = mutableListOf<InlineRun>()
        fun append(text: String, bold: Boolean = false, italic: Boolean = false, code: Boolean = false, link: String? = null) {
            if (text.isEmpty()) return
            runs.add(InlineRun(text, bold, italic, code, link))
        }
        // Collect span boundaries and walk segments.
        data class Seg(val start: Int, val end: Int, val run: InlineRun)
        val segs = mutableListOf<Seg>()
        for (span in spanned.getSpans(0, text.length, Any::class.java)) {
            val start = spanned.getSpanStart(span)
            val end = spanned.getSpanEnd(span)
            if (end <= start) continue
            when (span) {
                is StyleSpan -> {
                    val style = span.style
                    val segText = text.substring(start, end)
                    segs.add(Seg(start, end, InlineRun(segText, bold = style == android.graphics.Typeface.BOLD || style == android.graphics.Typeface.BOLD_ITALIC, italic = style == android.graphics.Typeface.ITALIC || style == android.graphics.Typeface.BOLD_ITALIC)))
                }
                is TypefaceSpan -> {
                    if (span.typeface == android.graphics.Typeface.MONOSPACE) {
                        segs.add(Seg(start, end, InlineRun(text.substring(start, end), code = true)))
                    }
                }
                is URLSpan -> {
                    val href = runCatching { URL(URL(baseUrl), span.url).toString() }.getOrDefault(span.url)
                    segs.add(Seg(start, end, InlineRun(text.substring(start, end), linkUrl = href)))
                }
            }
        }
        if (segs.isEmpty()) return listOf(InlineRun(text))
        val points = (listOf(0, text.length) + segs.flatMap { listOf(it.start, it.end) }).distinct().sorted()
        for (i in 0 until points.lastIndex) {
            val s0 = points[i]
            val e0 = points[i + 1]
            if (e0 <= s0) continue
            val covering = segs.filter { it.start <= s0 && it.end >= e0 }
            append(
                text.substring(s0, e0),
                bold = covering.any { it.run.bold },
                italic = covering.any { it.run.italic },
                code = covering.any { it.run.code },
                link = covering.firstNotNullOfOrNull { it.run.linkUrl },
            )
        }
        // Collapse whitespace runs inside plain segments.
        return runs.map { it.copy(text = it.text.replace(Regex("[ \\t]+"), " ")) }
            .filter { it.text.isNotEmpty() }
    }
}
