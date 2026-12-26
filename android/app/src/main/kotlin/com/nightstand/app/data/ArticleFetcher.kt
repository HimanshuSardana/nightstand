package com.nightstand.app.data

import android.content.Context
import com.vladsch.flexmark.ast.AutoLink
import com.vladsch.flexmark.ast.BlockQuote
import com.vladsch.flexmark.ast.Code
import com.vladsch.flexmark.ast.Emphasis
import com.vladsch.flexmark.ast.FencedCodeBlock
import com.vladsch.flexmark.ast.HardLineBreak
import com.vladsch.flexmark.ast.Heading
import com.vladsch.flexmark.ast.HtmlEntity
import com.vladsch.flexmark.ast.Image
import com.vladsch.flexmark.ast.IndentedCodeBlock
import com.vladsch.flexmark.ast.Link
import com.vladsch.flexmark.ast.LinkRef
import com.vladsch.flexmark.ast.ListBlock
import com.vladsch.flexmark.ast.ListItem
import com.vladsch.flexmark.ast.MailLink
import com.vladsch.flexmark.ast.OrderedList
import com.vladsch.flexmark.ast.Paragraph
import com.vladsch.flexmark.ast.Reference
import com.vladsch.flexmark.ast.SoftLineBreak
import com.vladsch.flexmark.ast.StrongEmphasis
import com.vladsch.flexmark.ast.Text
import com.vladsch.flexmark.html2md.converter.ExtensionConversion
import com.vladsch.flexmark.html2md.converter.FlexmarkHtmlConverter
import com.vladsch.flexmark.parser.Parser
import com.vladsch.flexmark.util.ast.Node as MdNode
import com.vladsch.flexmark.util.sequence.Escaping
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import java.io.File
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Collections

sealed interface ArticleBlock : java.io.Serializable {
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
) : java.io.Serializable

object ArticleFetcher {
    private const val DISK_CACHE_MAX = 200
    private val cache = Collections.synchronizedMap(mutableMapOf<String, List<ArticleBlock>>())

    private const val NOISE_SELECTOR =
        "script, style, noscript, svg, form, nav, header, footer, aside, iframe, object, embed, canvas, button, input, select, textarea, template"
    private const val MATH_SELECTOR =
        "mjx-container, .katex-display, .katex, math, .MathJax, script[type^=math/tex]"

    private val contentSelectors = listOf(
        "article",
        "main",
        "[role=main]",
        ".post-content, .entry-content, .article-body, .article__body, .post__content, .content-body, .article-content, .post-body",
    )

    // Flexmark's HTML -> Markdown converter takes care of parsing malformed
    // HTML and deciding how blocks and inline markup map to Markdown.
    private val htmlConverter: FlexmarkHtmlConverter = FlexmarkHtmlConverter.builder().let { builder ->
        builder.set(FlexmarkHtmlConverter.TYPOGRAPHIC_QUOTES, false)
        builder.set(FlexmarkHtmlConverter.TYPOGRAPHIC_SMARTS, false)
        builder.set(FlexmarkHtmlConverter.SKIP_ATTRIBUTES, true)
        builder.set(FlexmarkHtmlConverter.BR_AS_PARA_BREAKS, false)
        builder.set(FlexmarkHtmlConverter.BR_AS_EXTRA_BLANK_LINES, false)
        builder.set(FlexmarkHtmlConverter.EXT_INLINE_DEL, ExtensionConversion.TEXT)
        builder.set(FlexmarkHtmlConverter.EXT_INLINE_INS, ExtensionConversion.TEXT)
        builder.set(FlexmarkHtmlConverter.EXT_INLINE_SUB, ExtensionConversion.TEXT)
        builder.set(FlexmarkHtmlConverter.EXT_INLINE_SUP, ExtensionConversion.TEXT)
        builder.build()
    }

    private val markdownParser: Parser = Parser.builder().build()
    private val whitespaceRegex = Regex("[ \\t\\r\\n]+")
    private val mathTokenRegex = Regex("NIGHTSTANDMATH(\\d+)TOKEN")

    suspend fun fetchArticle(context: Context, url: String): List<ArticleBlock> = withContext(Dispatchers.IO) {
        cache[url]?.let { return@withContext it }
        readDiskCache(context, url)?.let {
            cache[url] = it
            return@withContext it
        }
        val html = fetchHtml(url)
        val blocks = extractBlocks(html, url)
        if (blocks.isNotEmpty()) {
            cache[url] = blocks
            writeDiskCache(context, url, blocks)
        }
        blocks
    }

    private fun articleCacheDir(context: Context): File =
        File(context.cacheDir, "articles").apply { mkdirs() }

    private fun articleCacheKey(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }

    private fun readDiskCache(context: Context, url: String): List<ArticleBlock>? {
        val file = File(articleCacheDir(context), articleCacheKey(url))
        if (!file.isFile) return null
        return runCatching {
            ObjectInputStream(file.inputStream()).use { input ->
                @Suppress("UNCHECKED_CAST")
                (input.readObject() as? List<ArticleBlock>)?.takeIf { it.isNotEmpty() }
            }
        }.getOrNull()
    }

    private fun writeDiskCache(context: Context, url: String, blocks: List<ArticleBlock>) {
        runCatching {
            val dir = articleCacheDir(context)
            val target = File(dir, articleCacheKey(url))
            val tmp = File.createTempFile("article-", ".tmp", dir)
            try {
                ObjectOutputStream(tmp.outputStream()).use { output ->
                    output.writeObject(ArrayList(blocks))
                }
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
            } finally {
                if (tmp.exists()) tmp.delete()
            }
            pruneDiskCache(dir)
        }
    }

    private fun pruneDiskCache(dir: File) {
        val files = dir.listFiles { f -> f.isFile && !f.name.endsWith(".tmp") } ?: return
        if (files.size <= DISK_CACHE_MAX) return
        files.sortBy { it.lastModified() }
        files.take(files.size - DISK_CACHE_MAX).forEach { it.delete() }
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
            if (encoding.contains("gzip")) {
                java.util.zip.GZIPInputStream(bytes.inputStream()).use { gz ->
                    gz.readBytes().toString(Charsets.UTF_8)
                }
            } else {
                bytes.toString(charset(charset))
            }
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

    private fun extractBlocks(html: String, baseUrl: String): List<ArticleBlock> {
        val document = Jsoup.parse(html, baseUrl)
        document.select(NOISE_SELECTOR).forEach { element ->
            // Keep TeX <script> math tags around until math has been extracted.
            if (!(element.tagName() == "script" && element.attr("type").startsWith("math/tex"))) {
                element.remove()
            }
        }
        val main = extractMainElement(document)
        prepareImages(main)
        val placeholders = replaceMath(main)
        val markdown = htmlConverter.convert(main)
        val parsed = markdownParser.parse(markdown)
        val blocks = mutableListOf<ArticleBlock>()
        convertBlockChildren(parsed, baseUrl, placeholders, blocks)
        return blocks
    }

    private fun extractMainElement(document: Document): Element {
        for (selector in contentSelectors) {
            val best = document.select(selector).maxByOrNull { it.text().trim().length }
            if (best != null && best.text().trim().length > 200) return best
        }
        return document.body() ?: document
    }

    private fun prepareImages(root: Element) {
        root.select("img").forEach { img ->
            if (img.attr("src").isBlank()) {
                val lazySrc = listOf(
                    "data-src",
                    "data-lazy-src",
                    "data-original",
                    "data-url",
                    "data-actualsrc",
                ).firstNotNullOfOrNull { attr ->
                    img.attr(attr).trim().takeIf { it.isNotEmpty() }
                }
                if (lazySrc != null) img.attr("src", lazySrc)
            }
        }
    }

    private data class MathPlaceholder(val tex: String, val display: Boolean)

    private fun isMathElement(element: Element): Boolean {
        val tag = element.tagName()
        if (tag == "mjx-container" || tag == "math") return true
        if (element.hasClass("katex") || element.hasClass("katex-display") || element.hasClass("MathJax")) return true
        return tag == "script" && element.attr("type").startsWith("math/tex")
    }

    private fun replaceMath(root: Element): List<MathPlaceholder> {
        val placeholders = mutableListOf<MathPlaceholder>()
        val candidates = root.select(MATH_SELECTOR).filter { element ->
            var ancestor = element.parent()
            var nested = false
            while (ancestor != null) {
                if (isMathElement(ancestor)) {
                    nested = true
                    break
                }
                ancestor = ancestor.parent()
            }
            !nested
        }
        for (element in candidates) {
            val tex = extractTex(element)
            if (tex.isNullOrBlank()) {
                // Drop the duplicated MathML panel and keep readable text.
                element.select("mjx-assistive-mml, annotation").remove()
                val fallback = element.text().trim()
                element.replaceWith(TextNode(if (fallback.isBlank()) " " else fallback))
                continue
            }
            val display = element.attr("display") == "true" ||
                element.attr("display") == "block" ||
                element.hasClass("katex-display") ||
                element.parent()?.hasClass("katex-display") == true ||
                element.attr("type").contains("mode=display")
            val index = placeholders.size
            placeholders.add(MathPlaceholder(tex, display))
            element.replaceWith(TextNode("NIGHTSTANDMATH${index}TOKEN"))
        }
        return placeholders
    }

    private fun extractTex(element: Element): String? {
        val annotation = element.selectFirst("annotation[encoding*=tex]")
        annotation?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val altText = element.attr("alttext").trim().ifEmpty {
            element.selectFirst("[alttext]")?.attr("alttext")?.trim().orEmpty()
        }
        if (altText.isNotEmpty()) return altText
        val mathScript = element.selectFirst("script[type^=math/tex]")
        if (mathScript != null) {
            val scriptTex = mathScript.data().trim()
            if (scriptTex.isNotEmpty()) return scriptTex
        }
        if (element.tagName() == "script") {
            return element.data().trim().takeIf { it.isNotEmpty() }
        }
        val mathText = element.selectFirst("math")?.text()?.trim()
        if (!mathText.isNullOrEmpty()) return mathText
        return null
    }

    private data class InlineStyle(
        val bold: Boolean = false,
        val italic: Boolean = false,
        val linkUrl: String? = null,
    )

    private sealed interface InlinePiece {
        data class Run(val run: InlineRun) : InlinePiece
        data class Image(val url: String, val alt: String) : InlinePiece
        data class Math(val tex: String, val display: Boolean) : InlinePiece
    }

    private fun collectPieces(
        node: MdNode,
        baseUrl: String,
        style: InlineStyle,
        placeholders: List<MathPlaceholder>,
        out: MutableList<InlinePiece>,
    ) {
        var child = node.firstChild
        while (child != null) {
            when (child) {
                is Text -> addTextPieces(child.chars.toString(), style, placeholders, out)
                is HtmlEntity -> addTextPieces(child.chars.toString(), style, placeholders, out)
                is Code -> out.add(
                    InlinePiece.Run(
                        InlineRun(
                            text = child.text.toString(),
                            bold = style.bold,
                            italic = style.italic,
                            code = true,
                            linkUrl = style.linkUrl,
                        ),
                    ),
                )
                is Emphasis -> collectPieces(child, baseUrl, style.copy(italic = true), placeholders, out)
                is StrongEmphasis -> collectPieces(child, baseUrl, style.copy(bold = true), placeholders, out)
                is Link -> {
                    val url = Escaping.unescapeString(child.url.toString())
                    val resolved = if (url.isBlank()) {
                        style.linkUrl
                    } else {
                        resolveUrl(baseUrl, url).takeIf { it.isNotBlank() } ?: style.linkUrl
                    }
                    collectPieces(child, baseUrl, style.copy(linkUrl = resolved), placeholders, out)
                }
                is AutoLink -> {
                    val rawUrl = Escaping.unescapeString(child.url.toString()).ifBlank {
                        Escaping.unescapeString(child.text.toString())
                    }
                    out.add(
                        InlinePiece.Run(
                            InlineRun(
                                text = Escaping.unescapeString(child.text.toString().ifBlank { rawUrl }),
                                bold = style.bold,
                                italic = style.italic,
                                linkUrl = resolveUrl(baseUrl, rawUrl).takeIf { it.isNotBlank() },
                            ),
                        ),
                    )
                }
                is MailLink -> {
                    val address = Escaping.unescapeString(child.text.toString())
                    val rawUrl = Escaping.unescapeString(child.url.toString()).ifBlank { address }
                    val href = if (rawUrl.contains('@') && !rawUrl.startsWith("mailto:", ignoreCase = true)) {
                        "mailto:$rawUrl"
                    } else {
                        rawUrl
                    }
                    out.add(
                        InlinePiece.Run(
                            InlineRun(
                                text = address.ifBlank { rawUrl },
                                bold = style.bold,
                                italic = style.italic,
                                linkUrl = href.takeIf { it.isNotBlank() },
                            ),
                        ),
                    )
                }
                is Image -> out.add(
                    InlinePiece.Image(
                        url = resolveUrl(baseUrl, Escaping.unescapeString(child.url.toString())),
                        alt = Escaping.unescapeString(child.text.toString()),
                    ),
                )
                is LinkRef -> {
                    if (child.firstChild != null) {
                        collectPieces(child, baseUrl, style, placeholders, out)
                    } else {
                        addTextPieces(child.text.toString(), style, placeholders, out)
                    }
                }
                is SoftLineBreak, is HardLineBreak -> addTextPieces(" ", style, placeholders, out)
                else -> if (child.firstChild != null) {
                    collectPieces(child, baseUrl, style, placeholders, out)
                }
            }
            child = child.next
        }
    }

    private fun addTextPieces(
        raw: String,
        style: InlineStyle,
        placeholders: List<MathPlaceholder>,
        out: MutableList<InlinePiece>,
    ) {
        if (raw.isEmpty()) return
        val text = Escaping.unescapeString(raw)
        var last = 0
        for (match in mathTokenRegex.findAll(text)) {
            if (match.range.first > last) {
                addRunText(text.substring(last, match.range.first), style, out)
            }
            val index = match.groupValues[1].toIntOrNull()
            val placeholder = index?.let { placeholders.getOrNull(it) }
            if (placeholder != null) {
                out.add(InlinePiece.Math(placeholder.tex, placeholder.display))
            }
            last = match.range.last + 1
        }
        if (last < text.length) addRunText(text.substring(last), style, out)
    }

    private fun addRunText(text: String, style: InlineStyle, out: MutableList<InlinePiece>) {
        if (text.isEmpty()) return
        out.add(
            InlinePiece.Run(
                InlineRun(
                    text = text,
                    bold = style.bold,
                    italic = style.italic,
                    linkUrl = style.linkUrl,
                ),
            ),
        )
    }

    private fun convertBlockChildren(
        node: MdNode,
        baseUrl: String,
        placeholders: List<MathPlaceholder>,
        out: MutableList<ArticleBlock>,
    ) {
        var child = node.firstChild
        while (child != null) {
            when (child) {
                is Heading -> {
                    val text = headingText(child, baseUrl, placeholders)
                    if (text.isNotBlank()) {
                        out.add(ArticleBlock.Heading(child.level.coerceIn(1, 6), text))
                    }
                }
                is Paragraph -> {
                    val pieces = mutableListOf<InlinePiece>()
                    collectPieces(child, baseUrl, InlineStyle(), placeholders, pieces)
                    out.addAll(blocksFromPieces(pieces))
                }
                is FencedCodeBlock -> addCodeBlock(child.contentChars.toString(), out)
                is IndentedCodeBlock -> addCodeBlock(child.contentChars.toString(), out)
                is BlockQuote -> convertQuote(child, baseUrl, placeholders, out)
                is ListBlock -> convertList(child, baseUrl, placeholders, out)
                is Reference -> Unit
                else -> if (child.firstChild != null) {
                    convertBlockChildren(child, baseUrl, placeholders, out)
                }
            }
            child = child.next
        }
    }

    private fun headingText(
        node: Heading,
        baseUrl: String,
        placeholders: List<MathPlaceholder>,
    ): String {
        val pieces = mutableListOf<InlinePiece>()
        collectPieces(node, baseUrl, InlineStyle(), placeholders, pieces)
        return pieces.joinToString("") { piece ->
            when (piece) {
                is InlinePiece.Run -> piece.run.text
                is InlinePiece.Math -> piece.tex
                is InlinePiece.Image -> piece.alt
            }
        }.replace(whitespaceRegex, " ").trim()
    }

    private fun convertQuote(
        quote: BlockQuote,
        baseUrl: String,
        placeholders: List<MathPlaceholder>,
        out: MutableList<ArticleBlock>,
    ) {
        val inner = mutableListOf<ArticleBlock>()
        convertBlockChildren(quote, baseUrl, placeholders, inner)
        for (block in inner) {
            when (block) {
                is ArticleBlock.Paragraph -> out.add(ArticleBlock.Quote(block.runs))
                else -> out.add(block)
            }
        }
    }

    private fun convertList(
        list: ListBlock,
        baseUrl: String,
        placeholders: List<MathPlaceholder>,
        out: MutableList<ArticleBlock>,
    ) {
        val ordered = list is OrderedList
        var item = list.firstChild
        while (item != null) {
            if (item is ListItem) {
                val nestedLists = mutableListOf<ListBlock>()
                val itemBlocks = mutableListOf<ArticleBlock>()
                var child = item.firstChild
                while (child != null) {
                    when (child) {
                        is Paragraph -> {
                            val pieces = mutableListOf<InlinePiece>()
                            collectPieces(child, baseUrl, InlineStyle(), placeholders, pieces)
                            itemBlocks.addAll(blocksFromPieces(pieces))
                        }
                        is ListBlock -> nestedLists.add(child)
                        is BlockQuote -> convertQuote(child, baseUrl, placeholders, itemBlocks)
                        is Heading -> {
                            val text = headingText(child, baseUrl, placeholders)
                            if (text.isNotBlank()) {
                                itemBlocks.add(ArticleBlock.Heading(child.level.coerceIn(1, 6), text))
                            }
                        }
                        is FencedCodeBlock -> addCodeBlock(child.contentChars.toString(), itemBlocks)
                        is IndentedCodeBlock -> addCodeBlock(child.contentChars.toString(), itemBlocks)
                        else -> if (child.firstChild != null) {
                            val pieces = mutableListOf<InlinePiece>()
                            collectPieces(child, baseUrl, InlineStyle(), placeholders, pieces)
                            if (pieces.isNotEmpty()) itemBlocks.addAll(blocksFromPieces(pieces))
                        }
                    }
                    child = child.next
                }
                for (block in itemBlocks) {
                    when (block) {
                        is ArticleBlock.Paragraph -> out.add(ArticleBlock.ListItem(block.runs, ordered))
                        else -> out.add(block)
                    }
                }
                for (nested in nestedLists) {
                    convertList(nested, baseUrl, placeholders, out)
                }
            }
            item = item.next
        }
    }

    private fun addCodeBlock(raw: String, out: MutableList<ArticleBlock>) {
        val code = raw.trimEnd('\n', '\r')
        if (code.isNotBlank()) out.add(ArticleBlock.CodeBlock(code))
    }

    private fun blocksFromPieces(pieces: List<InlinePiece>): List<ArticleBlock> {
        val blocks = mutableListOf<ArticleBlock>()
        var runs = mutableListOf<InlineRun>()

        fun flush() {
            val cleaned = cleanRuns(runs)
            runs = mutableListOf()
            if (cleaned.isEmpty()) return
            val singleText = if (cleaned.size == 1 && !cleaned[0].math && !cleaned[0].code) {
                cleaned[0].text
            } else {
                null
            }
            val displayTex = singleText?.let { displayMathText(it) }
            if (displayTex != null) {
                blocks.add(ArticleBlock.Math(displayTex, display = true))
                return
            }
            blocks.add(ArticleBlock.Paragraph(splitDelimiters(cleaned)))
        }

        for (piece in pieces) {
            when (piece) {
                is InlinePiece.Run -> runs.add(piece.run)
                is InlinePiece.Image -> {
                    flush()
                    if (piece.url.isNotBlank()) blocks.add(ArticleBlock.Image(piece.url, piece.alt))
                }
                is InlinePiece.Math -> {
                    if (piece.display) {
                        flush()
                        blocks.add(ArticleBlock.Math(piece.tex, display = true))
                    } else {
                        runs.add(InlineRun(text = piece.tex, math = true))
                    }
                }
            }
        }
        flush()
        return blocks
    }

    private fun displayMathText(text: String): String? {
        val trimmed = text.trim()
        val tex = when {
            trimmed.startsWith("\\[") && trimmed.endsWith("\\]") ->
                trimmed.removePrefix("\\[").removeSuffix("\\]")
            trimmed.startsWith("$$") && trimmed.endsWith("$$") ->
                trimmed.removePrefix("$$").removeSuffix("$$")
            else -> return null
        }.trim()
        return tex.takeIf { it.isNotEmpty() }
    }

    private fun cleanRuns(runs: List<InlineRun>): List<InlineRun> {
        val out = mutableListOf<InlineRun>()
        for (run in runs) {
            var text = run.text
            if (!run.code && !run.math) {
                text = text.replace(whitespaceRegex, " ")
            }
            if (text.isEmpty()) continue
            val last = out.lastOrNull()
            if (last != null && !run.math && sameStyle(last, run)) {
                var combined = last.text + text
                if (!run.code) combined = combined.replace(Regex(" {2,}"), " ")
                out[out.lastIndex] = last.copy(text = combined)
            } else if (
                last != null && !run.math && !last.math && !run.code && !last.code &&
                last.text.endsWith(" ") && text.startsWith(" ")
            ) {
                val trimmed = text.trimStart(' ')
                if (trimmed.isNotEmpty()) out.add(run.copy(text = trimmed))
            } else {
                out.add(run.copy(text = text))
            }
        }
        if (out.isNotEmpty()) {
            val first = out.first()
            if (!first.math && !first.code) {
                val trimmed = first.text.trimStart()
                if (trimmed.isEmpty()) out.removeAt(0) else out[0] = first.copy(text = trimmed)
            }
        }
        if (out.isNotEmpty()) {
            val last = out.last()
            if (!last.math && !last.code) {
                val trimmed = last.text.trimEnd()
                if (trimmed.isEmpty()) out.removeAt(out.lastIndex) else out[out.lastIndex] = last.copy(text = trimmed)
            }
        }
        return out
    }

    private fun sameStyle(a: InlineRun, b: InlineRun): Boolean =
        a.bold == b.bold && a.italic == b.italic && a.code == b.code &&
            a.linkUrl == b.linkUrl && a.math == b.math

    fun fallbackBlocks(description: String): List<ArticleBlock> {
        val paragraphs = description
            .split(Regex("\n\n+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { ArticleBlock.Paragraph(splitDelimiters(listOf(InlineRun(it)))) }
        return promoteDisplayMath(paragraphs)
    }

    private fun resolveUrl(baseUrl: String, src: String): String {
        val trimmed = src.trim()
        if (trimmed.isEmpty()) return ""
        return runCatching { URL(URL(baseUrl), trimmed).toString() }.getOrDefault(trimmed)
    }

private val mathDelimiterRegex = Regex(
        """\\\[(.*?)\\\]|\\\((.*?)\\\)|\$\$(.*?)\$\$|\$([^$\n]+?)\$""",
        RegexOption.DOT_MATCHES_ALL,
    )

    // Splits raw TeX delimiters left as plain text by the source site into math runs.
    private fun splitDelimiters(runs: List<InlineRun>): List<InlineRun> {
        val out = mutableListOf<InlineRun>()
        for (run in runs) {
            if (run.math || run.code) {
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
            if (!matched) {
                out.add(run)
            } else if (last < run.text.length) {
                out.add(run.copy(text = run.text.substring(last)))
            }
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
}
