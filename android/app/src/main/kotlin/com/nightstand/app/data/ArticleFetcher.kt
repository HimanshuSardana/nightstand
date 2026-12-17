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
    data class Math(val tex: String, val display: Boolean) : ArticleBlock
}

data class InlineRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val linkUrl: String? = null,
    val math: Boolean = false,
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
        val blockTags = setOf("h1", "h2", "h3", "h4", "h5", "h6", "p", "pre", "blockquote", "li", "mjx-container")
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
                "mjx-container" -> {
                    val tex = extractTex(fragment)
                    if (!tex.isNullOrBlank()) blocks.add(ArticleBlock.Math(tex, display = true))
                }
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
                    tag == "span" && token.contains("katex-display") && stack.isEmpty() -> {
                        flushLoose()
                        stack.addLast(Frame("mjx-container"))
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
        return promoteDisplayMath(blocks)

    }

    private fun extractTex(fragment: String): String? {
        // MathML annotation with the TeX source (MathJax and KaTeX both emit it).
        Regex("(?is)<annotation[^>]*encoding=[\"']application/x-tex[\"'][^>]*>(.*?)</annotation>")
            .find(fragment)?.let { return decodeEntities(stripTags(it.groupValues[1])).trim() }
        // Legacy MathJax preview spans carry the TeX in alttext.
        Regex("(?i)alttext=[\"']([^\"']+)[\"']").find(fragment)?.let {
            return decodeEntities(it.groupValues[1]).replace("&quot;", "\"")
        }
        val text = plainText(fragment)
        return text.ifBlank { null }
    }

    // Replaces MathJax/KaTeX containers with \u0001<idx>\u0002 tokens in the
    // fragment; returns the tokenized fragment and the TeX sources in order.
    private fun replaceMathContainers(fragment: String): Pair<String, List<String>> {
        val texList = mutableListOf<String>()
        var work = fragment
        fun tokenFor(tex: String): String {
            texList.add(tex)
            return "\u0001${texList.size - 1}\u0002"
        }
        // MathJax mjx-container elements (no nesting of the same tag inside).
        work = Regex("(?is)<mjx-container\b[^>]*>.*?</mjx-container>").replace(work) { m ->
            extractTex(m.value)?.let { tokenFor(it) } ?: " "
        }
        // KaTeX spans nest <span>s, so walk with a depth counter.
        val katexStart = Regex("(?i)<span\b[^>]*class=[\"'][^\"']*katex(?![-\\w])[^\"']*[\"'][^>]*>")
        while (true) {
            val start = katexStart.find(work) ?: break
            var depth = 0
            var end = -1
            val tagRegex = Regex("(?i)</?span\b[^>]*>")
            for (tagMatch in tagRegex.findAll(work.substring(start.range.first))) {
                val tagText = tagMatch.value
                if (tagText.startsWith("</")) {
                    depth--
                    if (depth == 0) {
                        end = start.range.first + tagMatch.range.last
                        break
                    }
                } else if (!tagText.endsWith("/>")) {
                    depth++
                }
            }
            if (end < 0) break
            val container = work.substring(start.range.first, end + 1)
            val replacement = extractTex(container)?.let { tokenFor(it) } ?: " "
            work = work.substring(0, start.range.first) + replacement + work.substring(end + 1)
        }
        return work to texList
    }

private val mathDelimiterRegex = Regex(
        """\\\[(.*?)\\\]|\\\((.*?)\\\)|\$\$(.*?)\$\$|\$([^$\n]+?)\$""",
        RegexOption.DOT_MATCHES_ALL,
    )

    // Splits raw TeX delimiters left as plain text by the source site into math runs.
    private fun splitDelimiters(runs: List<InlineRun>): List<InlineRun> {
        val out = mutableListOf<InlineRun>()
        for (run in runs) {
            if (run.math) {
                out.add(run)
                continue
            }
            var last = 0
            var matched = false
            for (m in mathDelimiterRegex.findAll(run.text)) {
                val tex = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.trim().orEmpty()
                if (tex.isEmpty()) continue
                val isSingleDollar = m.value.startsWith("$") && !m.value.startsWith("$$")
                if (isSingleDollar && (tex.first().isWhitespace() || tex.last().isWhitespace())) continue
                if (m.range.first > last) {
                    out.add(run.copy(text = run.text.substring(last, m.range.first)))
                }
                out.add(InlineRun(text = tex, math = true, linkUrl = run.linkUrl))
                last = m.range.last + 1
                matched = true
            }
            if (last < run.text.length) {
                out.add(run.copy(text = run.text.substring(last)))
            }
            if (!matched) out.add(run)
        }
        return out.filter { it.text.isNotEmpty() }
    }

private fun promoteDisplayMath(blocks: List<ArticleBlock>): List<ArticleBlock> = blocks.map { block ->
        if (block is ArticleBlock.Paragraph) {
            val plain = block.runs.joinToString("") { it.text }.trim()
            val displayTex = when {
                plain.startsWith("\\[") && plain.endsWith("\\]") -> plain.removePrefix("\\[").removeSuffix("\\]")
                plain.startsWith("$$") && plain.endsWith("$$") -> plain.removePrefix("$$").removeSuffix("$$")
                else -> null
            }?.trim()
            if (!displayTex.isNullOrBlank()) {
                ArticleBlock.Math(displayTex, display = true)
            } else {
                block
            }
        } else {
            block
        }
    }

    fun fallbackBlocks(description: String): List<ArticleBlock> {
        val paragraphs = description
            .split(Regex("\n\n+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { ArticleBlock.Paragraph(splitDelimiters(listOf(InlineRun(it)))) }
        return promoteDisplayMath(paragraphs)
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
        val (tokenized, mathTexList) = replaceMathContainers(fragment)
        @Suppress("UNUSED_VARIABLE") val tokenizedFragment = tokenized
        val withoutImages = Regex("(?is)<img\\b[^>]*>").replace(tokenized, " ")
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
        if (segs.isEmpty()) {
            val plain = listOf(InlineRun(text))
            if (mathTexList.isEmpty()) return splitDelimiters(plain)
            // fall through token splitting below by treating plain as runs
            val collapsed0 = plain
            val out0 = mutableListOf<InlineRun>()
            val tokenRegex0 = Regex("\\u0001(\\d+)\\u0002")
            for (run in collapsed0) {
                var last0 = 0
                for (m in tokenRegex0.findAll(run.text)) {
                    if (m.range.first > last0) out0.add(run.copy(text = run.text.substring(last0, m.range.first)))
                    val tex0 = mathTexList.getOrNull(m.groupValues[1].toIntOrNull() ?: -1).orEmpty()
                    if (tex0.isNotBlank()) out0.add(InlineRun(text = tex0, math = true, linkUrl = run.linkUrl))
                    last0 = m.range.last + 1
                }
                if (last0 < run.text.length) out0.add(run.copy(text = run.text.substring(last0)))
            }
            return splitDelimiters(out0.filter { it.text.isNotEmpty() })
        }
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
        return splitDelimiters(runs.map { it.copy(text = it.text.replace(Regex("[ \\t\\r\\n]+"), " ")) }
            .filter { it.text.isNotEmpty() })
    }
}
