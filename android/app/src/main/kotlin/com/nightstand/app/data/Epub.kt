package com.nightstand.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Xml
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.URLDecoder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

data class EpubBlock(
    val text: String = "",
    val heading: Int = 0,
    val image: Bitmap? = null,
    val domPath: String = "",
)

data class EpubChapter(
    val title: String,
    val blocks: List<EpubBlock>,
    val spineIndex: Int = 0,
)

data class EpubDocument(
    val chapters: List<EpubChapter>,
)

object EpubParser {
    private val voidTags = setOf(
        "br", "img", "hr", "meta", "link", "input", "area", "base", "col", "embed", "param", "source", "track", "wbr",
    )

    fun parse(file: File): EpubDocument {
        ZipFile(file).use { zip ->
            val container = zip.getEntry("META-INF/container.xml")
                ?: throw ApiException("not an EPUB: missing container.xml")
            val opfPath = parseRootfile(zip.getInputStream(container))
            val opfDir = opfPath.substringBeforeLast('/', "")
            val manifest = mutableMapOf<String, String>()
            val spine = mutableListOf<String>()

            val opfEntry = zip.getEntry(opfPath)
                ?: throw ApiException("missing package document")
            val parser = newParser(zip.getInputStream(opfEntry))
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name.substringAfter(':').lowercase()) {
                        "item" -> {
                            val id = parser.getAttributeValue(null, "id")
                            val href = parser.getAttributeValue(null, "href")
                            if (id != null && href != null) manifest[id] = href
                        }
                        "itemref" -> parser.getAttributeValue(null, "idref")?.let { spine.add(it) }
                    }
                }
                event = parser.next()
            }

            val chapters = mutableListOf<EpubChapter>()
            for ((spineIndex, idref) in spine.withIndex()) {
                val href = manifest[idref] ?: continue
                val entryPath = resolve(opfDir, href)
                val entry = findEntry(zip, entryPath) ?: continue
                val chapterBytes = zip.getInputStream(entry).use { it.readBytes() }
                val blocks = parseChapter(zip, entryPath, chapterBytes)
                if (blocks.isEmpty()) continue
                val title = blocks.firstOrNull { it.heading > 0 && it.text.isNotBlank() }?.text?.trim()
                    ?: blocks.firstOrNull { it.text.isNotBlank() }?.text?.take(60)?.trim()
                    ?: "Chapter ${chapters.size + 1}"
                chapters.add(EpubChapter(title, blocks, spineIndex))
            }
            if (chapters.isEmpty()) throw ApiException("this EPUB has no readable chapters")
            return EpubDocument(chapters)
        }
    }

    private fun parseRootfile(stream: InputStream): String {
        stream.use { input ->
            val parser = newParser(input)
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name.substringAfter(':').lowercase() == "rootfile") {
                    val fullPath = parser.getAttributeValue(null, "full-path")
                    if (!fullPath.isNullOrBlank()) return fullPath
                }
                event = parser.next()
            }
        }
        throw ApiException("EPUB package path not found")
    }

    private fun newParser(stream: InputStream): XmlPullParser =
        Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(stream, null)
        }

    private fun parseChapter(zip: ZipFile, entryPath: String, bytes: ByteArray): List<EpubBlock> {
        return try {
            parseChapterXml(zip, entryPath, ByteArrayInputStream(bytes))
        } catch (_: Exception) {
            parseChapterHtml(zip, entryPath, bytes)
        }
    }

    private fun parseChapterHtml(zip: ZipFile, entryPath: String, bytes: ByteArray): List<EpubBlock> {
        val chapterDir = entryPath.substringBeforeLast('/', "")
        val document = Jsoup.parse(String(bytes, Charsets.UTF_8), "", Parser.htmlParser())
        val blocks = mutableListOf<EpubBlock>()
        fun appendText(element: Element, heading: Int = 0) {
            val text = element.text().replace(Regex("\\s+"), " ").trim()
            if (text.isNotEmpty()) blocks.add(EpubBlock(text = text, heading = heading))
        }
        fun appendImage(element: Element) {
            val src = element.attr("src").ifBlank { element.attr("xlink:href") }
            if (src.isBlank()) return
            val data = readEntry(zip, resolve(chapterDir, src)) ?: return
            BitmapFactory.decodeByteArray(data, 0, data.size)?.let { bitmap ->
                blocks.add(EpubBlock(image = bitmap))
            }
        }
        fun walk(element: Element) {
            for (node in element.childNodes()) {
                when (node) {
                    is TextNode -> {
                        val text = node.text().replace(Regex("\\s+"), " ").trim()
                        if (text.isNotEmpty()) blocks.add(EpubBlock(text = text))
                    }
                    is Element -> {
                        val tag = node.tagName().lowercase()
                        when {
                            tag == "head" || tag == "script" || tag == "style" -> Unit
                            tag == "img" -> appendImage(node)
                            tag.matches(Regex("h[1-6]")) -> appendText(node, tag.substring(1).toInt())
                            tag == "p" || tag == "li" || tag == "blockquote" -> appendText(node)
                            else -> walk(node)
                        }
                    }
                }
            }
        }
        document.body()?.let { walk(it) }
        return blocks
    }

    private fun parseChapterXml(zip: ZipFile, entryPath: String, stream: InputStream): List<EpubBlock> {
        val chapterDir = entryPath.substringBeforeLast('/', "")
        val blocks = mutableListOf<EpubBlock>()
        var buffer = StringBuilder()
        var blockHeading = 0
        var blockPath = "/4"
        var inBlock = false
        var implicit = false
        var skipDepth = 0
        var inBody = false
        val elementSteps = ArrayDeque<Int>()
        val childCounts = ArrayDeque<Int>()

        fun currentPath(): String =
            if (elementSteps.isEmpty()) "/4" else "/4" + elementSteps.joinToString("") { "/$it" }

        fun flush() {
            val text = buffer.toString().replace(Regex("[ \\t\\r\\n]+"), " ").trim()
            if (text.isNotEmpty()) {
                blocks.add(EpubBlock(text = text, heading = blockHeading, domPath = blockPath))
            }
            buffer = StringBuilder()
            blockHeading = 0
            blockPath = currentPath()
            inBlock = false
            implicit = false
        }

        stream.use { input ->
            val parser = newParser(input)
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val name = parser.name.substringAfter(':').lowercase()
                        if (name == "head" || name == "style" || name == "script") {
                            skipDepth++
                        } else if (skipDepth == 0) {
                            if (name == "body") {
                                inBody = true
                                elementSteps.clear()
                                childCounts.clear()
                                childCounts.addLast(0)
                                blockPath = "/4"
                            } else if (inBody) {
                                if (name !in voidTags) {
                                    val next = (childCounts.removeLastOrNull() ?: 0) + 1
                                    childCounts.addLast(next)
                                    elementSteps.addLast(next * 2)
                                    childCounts.addLast(0)
                                }
                                when {
                                    name == "img" -> {
                                        flush()
                                        val src = parser.getAttributeValue(null, "src")
                                            ?: parser.getAttributeValue(null, "xlink:href")
                                        if (!src.isNullOrBlank()) {
                                            val bytes = readEntry(zip, resolve(chapterDir, src))
                                            if (bytes != null) {
                                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { bitmap ->
                                                    blocks.add(EpubBlock(image = bitmap))
                                                }
                                            }
                                        }
                                    }
                                    name.matches(Regex("h[1-6]")) -> {
                                        flush()
                                        blockHeading = name.substring(1).toInt()
                                        blockPath = currentPath()
                                        inBlock = true
                                    }
                                    name == "p" || name == "li" || name == "blockquote" -> {
                                        flush()
                                        blockPath = currentPath()
                                        inBlock = true
                                    }
                                    name == "br" && inBlock -> buffer.append('\n')
                                    name == "hr" -> flush()
                                }
                            }
                        }
                    }
                    XmlPullParser.TEXT -> if (skipDepth == 0 && inBody) {
                        val text = parser.text
                        if (text.isNotBlank()) {
                            if (!inBlock) {
                                inBlock = true
                                implicit = true
                                blockPath = currentPath()
                            }
                            buffer.append(text)
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val name = parser.name.substringAfter(':').lowercase()
                        if (name == "head" || name == "style" || name == "script") {
                            if (skipDepth > 0) skipDepth--
                        } else if (skipDepth == 0 && inBody) {
                            if (name.matches(Regex("h[1-6]")) || name == "p" || name == "li" || name == "blockquote") {
                                flush()
                            } else if (implicit && (name == "div" || name == "section" || name == "article" || name == "body")) {
                                flush()
                            }
                            if (name == "body") {
                                inBody = false
                                elementSteps.clear()
                                childCounts.clear()
                            } else if (name !in voidTags) {
                                elementSteps.removeLastOrNull()
                                childCounts.removeLastOrNull()
                            }
                        }
                    }
                }
                event = parser.next()
            }
        }
        flush()
        return blocks
    }

    private fun resolve(baseDir: String, href: String): String {
        val clean = href.substringBefore('#').substringBefore('?')
        val decoded = runCatching { URLDecoder.decode(clean, "UTF-8") }.getOrDefault(clean)
        val combined = if (baseDir.isEmpty()) decoded else "$baseDir/$decoded"
        val parts = ArrayDeque<String>()
        for (part in combined.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.add(part)
            }
        }
        return parts.joinToString("/")
    }

    private fun findEntry(zip: ZipFile, path: String): ZipEntry? =
        zip.getEntry(path) ?: zip.getEntry(path.replace(" ", "%20"))

    private fun readEntry(zip: ZipFile, path: String): ByteArray? {
        val entry = findEntry(zip, path) ?: return null
        return runCatching { zip.getInputStream(entry).use { it.readBytes() } }.getOrNull()
    }
}
