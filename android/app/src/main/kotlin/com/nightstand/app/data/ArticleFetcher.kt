package com.nightstand.app.data

import android.text.Html
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.URLSpan
import kotlinx.coroutines.CancellationException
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
        return try {
            if (conn.responseCode !in 200..299) throw ApiException("article answered ${conn.responseCode}")
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size > 2_500_000) throw ApiException("article is too large")
            val encoding = conn.contentEncoding?.lowercase() ?: ""
            val charset = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE)
                .find(conn.contentType ?: "")?.groupValues?.get(1) ?: "UTF-8"
            val text = if (encoding.contains("gzip")) {
                java.util.zip.GZIPInputStream(bytes.inputStream()).use { gz ->
                    gz.readBytes().toString(Charsets.UTF_8)
                }
            } else {
                bytes.toString(charset(charset))
            }
            text
        } catch (e: CancellationException) {
            throw e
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
        val byClass = Regex(
            "(?is)<(?:div|section)\\b[^>]*(?:class|id)\\s*=\\s*\"[^\"]*(?:post-content|entry-content|article-body|article__body|post__content|content-body)[^\"]*\"[^>]*>(.*?)</(?:div|section)>",
        ).findAll(work).map { it.groupValues[1] }.toList()
        best(byClass)?.let { return it }
        val body = Regex("(?is)<body\\b[^>]*>(.*?)</body>").find(work)?.groupValues?.get(1)
        return body ?: work
    }

    private class Frame(val tag: String, val ordered: Boolean = false) {
        val sb = StringBuilder()
    }

    private fun extractBlocks(html: String, baseUrl: String): List<ArticleBlock> {
        val main = extractMainHtml(html)
        val blocks = mutableListOf<ArticleBlock>()
        val blockTags = setOf("h1", "h2", "h3", "h4", "h5", "h6", "p", "pre", "blockquote", "li")
        val stack = ArrayDeque<Frame>()
        val listStack = ArrayDeque<Boolean>()
        val loose = StringBuilder()

        fun flushLoose() {
            val text = plainText(loose.toString())
            loose.setLength(0)
            if (text.length > 40) {
                blocks.add(ArticleBlock.Paragraph(listOf(InlineRun(text))))
            }
        }

        fun emitRunsWithImages(fragment: String, make: (List<InlineRun>) -> ArticleBlock) {
            val imgRegex = Regex("(?is)<img\\b[^>]*>")
            var last = 0
            for (match in imgRegex.findAll(fragment)) {
                val before = fragment.substring(last, match.range.first)
                val runs = inlineRuns(before, baseUrl)
                if (runs.any { it.text.isNotBlank() }) blocks.add(make(runs))
                imgTag(match.value)?.let { (url, alt) ->
                    blocks.add(ArticleBlock.Image(resolveUrl(baseUrl, url), alt))
                }
                last = match.range.last + 1
            }
            val tail = fragment.substring(last)
            val runs = inlineRuns(tail, baseUrl)
            if (runs.any { it.text.isNotBlank() }) blocks.add(make(runs))
        }

        fun emit(frame: Frame) {
            val fragment = frame.sb.toString()
            when (frame.tag) {
                "pre" -> {
                    val code = decodeEntitiesKeepWhitespace(stripTagsKeepWhitespace(fragment))
                    if (code.isNotBlank()) blocks.add(ArticleBlock.CodeBlock(code.trimEnd('\n')))
                }
                "blockquote" -> emitRunsWithImages(fragment) { ArticleBlock.Quote(it) }
                "li" -> emitRunsWithImages(fragment) { ArticleBlock.ListItem(it, frame.ordered) }
                else -> {
                    if (frame.tag.startsWith("h")) {
                        val level = frame.tag.removePrefix("h").toIntOrNull() ?: 2
                        val text = plainText(fragment)
                        if (text.isNotBlank()) blocks.add(ArticleBlock.Heading(level, text))
                    } else {
                        emitRunsWithImages(fragment) { ArticleBlock.Paragraph(it) }
                    }
                }
            }
        }

        val tokenRegex = Regex("<[^>]+>|[^<]+")
        for (match in tokenRegex.findAll(main)) {
            val token = match.value
            if (!token.startsWith("<")) {
                if (stack.isNotEmpty()) stack.last().sb.append(token) else loose.append(token)
                continue
            }
            val closing = Regex("^</\\s*([a-zA-Z0-9]+)").find(token)?.groupValues?.get(1)?.lowercase()
            val opening = if (closing == null) {
                Regex("^<\\s*([a-zA-Z0-9]+)").find(token)?.groupValues?.get(1)?.lowercase()
            } else {
                null
            }
            val tag = closing ?: opening ?: continue
            val selfClosing = token.endsWith("/>") || tag in setOf("br", "img", "hr", "input", "meta", "link")
            if (closing != null) {
                if (tag == "ul" || tag == "ol") {
                    listStack.removeLastOrNull()
                }
                // Pop frames up to the matching opener, emitting innermost first.
                val index = stack.indexOfLast { it.tag == tag }
                if (index >= 0) {
                    while (stack.size > index) {
                        emit(stack.removeLast())
                    }
                }
            } else {
                when {
                    tag == "ul" || tag == "ol" -> {
                        flushLoose()
                        if (!selfClosing) listStack.addLast(tag == "ol")
                    }
                    tag in blockTags -> {
                        flushLoose()
                        if (selfClosing) {
                            val frame = Frame(tag, listStack.lastOrNull() ?: false)
                            emit(frame)
                        } else {
                            stack.addLast(Frame(tag, ordered = listStack.lastOrNull() ?: false))
                        }
                    }
                    tag == "img" -> {
                        if (stack.isNotEmpty()) {
                            stack.last().sb.append(token)
                        } else {
                            flushLoose()
                            imgTag(token)?.let { (url, alt) ->
                                blocks.add(ArticleBlock.Image(resolveUrl(baseUrl, url), alt))
                            }
                        }
                    }
                    tag == "figure" -> {
                        if (stack.isEmpty()) flushLoose()
                        if (stack.isNotEmpty()) stack.last().sb.append(token)
                    }
                    else -> {
                        if (stack.isNotEmpty()) stack.last().sb.append(token) else loose.append(token)
                    }
                }
            }
        }
        while (stack.isNotEmpty()) {
            emit(stack.removeLast())
        }
        flushLoose()
        return blocks
    }

    private fun resolveUrl(baseUrl: String, src: String): String =
        runCatching { URL(URL(baseUrl), src).toString() }.getOrDefault(src)

    private fun imgTag(tag: String): Pair<String, String>? {
        val src = Regex("(?i)\\bsrc=[\"']([^\"']+)[\"']").find(tag)?.groupValues?.get(1) ?: return null
        val alt = Regex("(?i)\\balt=[\"']([^\"']*)[\"']").find(tag)?.groupValues?.get(1) ?: ""
        return src to decodeEntities(alt)
    }

    private fun stripTags(fragment: String): String =
        fragment.replace(Regex("(?s)<[^>]+>"), " ")

    private fun stripTagsKeepWhitespace(fragment: String): String =
        fragment.replace(Regex("(?s)<[^>]+>"), "")

    // Html.fromHtml collapses whitespace once the <pre> tag is gone; decode
    // entities directly so indentation and line breaks survive.
    private fun decodeEntitiesKeepWhitespace(text: String): String {
        var out = text
        out = out.replace("&nbsp;", " ")
        out = out.replace("&lt;", "<").replace("&gt;", ">")
        out = out.replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")
        out = out.replace("&amp;", "&")
        out = Regex("&#x([0-9a-fA-F]+);").replace(out) {
            it.groupValues[1].toIntOrNull(16)?.let { c -> c.toChar().toString() } ?: it.value
        }
        out = Regex("&#(\\d+);").replace(out) {
            it.groupValues[1].toIntOrNull()?.let { c -> c.toChar().toString() } ?: it.value
        }
        return out
    }

    private fun decodeEntities(text: String): String =
        runCatching { Html.fromHtml(text, Html.FROM_HTML_MODE_COMPACT).toString() }
            .getOrDefault(text)

    private fun plainText(fragment: String): String =
        decodeEntities(stripTags(fragment)).replace(Regex("[ \\t\\r\\n]+"), " ").trim()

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
        data class Seg(val start: Int, val end: Int, val run: InlineRun)
        val segs = mutableListOf<Seg>()
        for (span in spanned.getSpans(0, text.length, Any::class.java)) {
            val start = spanned.getSpanStart(span)
            val end = spanned.getSpanEnd(span)
            if (end <= start) continue
            when (span) {
                is StyleSpan -> {
                    val style = span.style
                    segs.add(
                        Seg(
                            start, end,
                            InlineRun(
                                text.substring(start, end),
                                bold = style == android.graphics.Typeface.BOLD || style == android.graphics.Typeface.BOLD_ITALIC,
                                italic = style == android.graphics.Typeface.ITALIC || style == android.graphics.Typeface.BOLD_ITALIC,
                            ),
                        ),
                    )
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
        val runs = mutableListOf<InlineRun>()
        val points = (listOf(0, text.length) + segs.flatMap { listOf(it.start, it.end) }).distinct().sorted()
        for (i in 0 until points.lastIndex) {
            val s0 = points[i]
            val e0 = points[i + 1]
            if (e0 <= s0) continue
            val covering = segs.filter { it.start <= s0 && it.end >= e0 }
            runs.add(
                InlineRun(
                    text.substring(s0, e0),
                    bold = covering.any { it.run.bold },
                    italic = covering.any { it.run.italic },
                    code = covering.any { it.run.code },
                    linkUrl = covering.firstNotNullOfOrNull { it.run.linkUrl },
                ),
            )
        }
        return runs.map { it.copy(text = it.text.replace(Regex("[ \\t\\r\\n]+"), " ")) }
            .filter { it.text.isNotEmpty() }
    }
}
