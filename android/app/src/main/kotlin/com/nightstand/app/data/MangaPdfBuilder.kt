package com.nightstand.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Minimal streaming PDF writer for JPEG image pages. Objects are appended as
// pages arrive; a snapshot copy can be finalized (xref/trailer appended to the
// copy) while the temp file keeps growing, so the reader can open the chapter
// after the first pages instead of waiting for the full download.
class MangaPdfWriter(private val sourceFile: File) {
    private val file: File = sourceFile
    // Object 1 = Pages, 2 = Catalog; page triples follow.
    private val offsets = mutableListOf<Long>()
    private var nextObj = 3
    private val pageIds = mutableListOf<Int>()
    private val raf: RandomAccessFile = run {
        file.parentFile?.mkdirs()
        if (file.exists()) file.delete()
        RandomAccessFile(file, "rw")
    }

    init {
        raf.write("%PDF-1.4\n%".toByteArray(Charsets.US_ASCII))
        raf.write(byteArrayOf(0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte()))
        raf.write("\n".toByteArray(Charsets.US_ASCII))
        offsets.add(0L) // obj 1 placeholder
        offsets.add(0L) // obj 2 placeholder
    }

    private fun writeObj(body: String, stream: ByteArray? = null): Int {
        val id = nextObj++
        offsets.add(raf.filePointer)
        val header = "$id 0 obj\n$body\n"
        raf.write(header.toByteArray(Charsets.US_ASCII))
        if (stream != null) {
            raf.write("stream\n".toByteArray(Charsets.US_ASCII))
            raf.write(stream)
            raf.write("\nendstream\n".toByteArray(Charsets.US_ASCII))
        }
        raf.write("endobj\n".toByteArray(Charsets.US_ASCII))
        return id
    }

    fun addPage(jpeg: ByteArray, width: Int, height: Int) {
        val imageId = writeObj(
            "<< /Type /XObject /Subtype /Image /Width $width /Height $height " +
                "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>",
            jpeg,
        )
        val content = "q $width 0 0 $height 0 0 cm /Im0 Do Q\n"
        val contentId = writeObj(
            "<< /Length ${content.length} >>",
            content.toByteArray(Charsets.US_ASCII),
        )
        val pageId = writeObj(
            "<< /Type /Page /Parent 1 0 R /MediaBox [0 0 $width $height] " +
                "/Contents $contentId 0 R /Resources << /XObject << /Im0 $imageId 0 R >> >> >>",
        )
        pageIds.add(pageId)
    }

    // A full-size black page used as a placeholder while the real image loads.
    fun addBlackPage(width: Int, height: Int) {
        val content = "0 g 0 0 $width $height re f\n"
        val contentId = writeObj(
            "<< /Length ${content.length} >>",
            content.toByteArray(Charsets.US_ASCII),
        )
        val pageId = writeObj(
            "<< /Type /Page /Parent 1 0 R /MediaBox [0 0 $width $height] /Contents $contentId 0 R >>",
        )
        pageIds.add(pageId)
    }

    val pageCount: Int get() = pageIds.size

    private fun appendTrailer(target: RandomAccessFile) {
        val allOffsets = offsets.toMutableList()
        val kids = pageIds.joinToString(" ") { "$it 0 R" }
        allOffsets[0] = target.filePointer
        target.write("1 0 obj\n<< /Type /Pages /Kids [$kids] /Count ${pageIds.size} >>\nendobj\n".toByteArray(Charsets.US_ASCII))
        allOffsets[1] = target.filePointer
        target.write("2 0 obj\n<< /Type /Catalog /Pages 1 0 R >>\nendobj\n".toByteArray(Charsets.US_ASCII))
        val xrefOffset = target.filePointer
        val count = allOffsets.size + 1
        target.write("xref\n0 $count\n".toByteArray(Charsets.US_ASCII))
        target.write("0000000000 65535 f \n".toByteArray(Charsets.US_ASCII))
        allOffsets.forEach { off ->
            target.write(("%010d 00000 n \n").format(off).toByteArray(Charsets.US_ASCII))
        }
        target.write(
            (
                "trailer\n<< /Size $count /Root 2 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n"
                ).toByteArray(Charsets.US_ASCII),
        )
    }

    fun snapshotTo(dest: File): File {
        raf.channel.force(false)
        val length = raf.length()
        dest.parentFile?.mkdirs()
        // Write to a sibling temp file and rename over dest so a reader opening
        // dest always sees a complete snapshot, never a half-copied one.
        val tmp = File(dest.parentFile, dest.name + ".tmp")
        if (tmp.exists()) tmp.delete()
        tmp.outputStream().use { out ->
            val ch = out.channel
            var pos = 0L
            while (pos < length) {
                val n = raf.channel.transferTo(pos, length - pos, ch)
                if (n <= 0L) break
                pos += n
            }
        }
        raf.seek(raf.length())
        RandomAccessFile(tmp, "rw").use { target ->
            target.seek(target.length())
            appendTrailer(target)
        }
        if (!tmp.renameTo(dest)) {
            dest.delete()
            tmp.renameTo(dest)
        }
        return dest
    }

    fun finishTo(finalFile: File) {
        raf.channel.force(false)
        val tempLength = raf.length()
        // Write Pages/Catalog/trailer onto a copy so the temp stays prefix-clean,
        // then swap it into place.
        finalFile.parentFile?.mkdirs()
        if (finalFile.exists()) finalFile.delete()
        finalFile.outputStream().use { out ->
            var pos = 0L
            while (pos < tempLength) {
                val n = raf.channel.transferTo(pos, tempLength - pos, out.channel)
                if (n <= 0L) break
                pos += n
            }
        }
        RandomAccessFile(finalFile, "rw").use { target ->
            target.seek(target.length())
            appendTrailer(target)
        }
        close()
    }

    fun close() {
        runCatching { raf.close() }
    }
}

object MangaPdfBuilder {
    const val PLACEHOLDER_WIDTH = 1200
    const val PLACEHOLDER_HEIGHT = 1700

    // Keep long-strip pages legible: scale by width (not longest side), so a
    // 800x12000 webtoon page keeps its 800px width instead of shrinking to
    // ~100px. The pixel cap only stops pathological images from exhausting
    // memory.
    private const val MAX_PAGE_WIDTH = 1400
    private const val MAX_PAGE_HEIGHT = 14_000
    private const val MAX_PAGE_PIXELS = 24_000_000L

    fun scalePage(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return bitmap
        val widthScale = if (w > MAX_PAGE_WIDTH) MAX_PAGE_WIDTH.toFloat() / w else 1f
        val heightScale = if (h > MAX_PAGE_HEIGHT) MAX_PAGE_HEIGHT.toFloat() / h else 1f
        val pixels = w.toLong() * h.toLong()
        val pixelScale = if (pixels > MAX_PAGE_PIXELS) {
            sqrt(MAX_PAGE_PIXELS.toDouble() / pixels.toDouble()).toFloat()
        } else {
            1f
        }
        val scale = minOf(widthScale, heightScale, pixelScale, 1f)
        if (scale >= 0.999f) return bitmap
        val newW = (w * scale).roundToInt().coerceAtLeast(1)
        val newH = (h * scale).roundToInt().coerceAtLeast(1)
        if (newW == w && newH == h) return bitmap
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }

    fun chapterDir(context: Context): File = File(context.filesDir, "manga-pdf").apply { mkdirs() }
    fun chapterPdf(context: Context, chapterId: String): File = File(chapterDir(context), "$chapterId.pdf")
    fun chapterSnapshot(context: Context, chapterId: String): File = File(chapterDir(context), "$chapterId.snapshot.pdf")
    fun chapterTemp(context: Context, chapterId: String): File = File(chapterDir(context), "$chapterId.tmp.pdf")
    fun chapterPlaceholder(context: Context, chapterId: String): File =
        File(chapterDir(context), "$chapterId.placeholder.pdf")
    fun pagesDir(context: Context, chapterId: String): File =
        File(File(context.cacheDir, "manga-pages"), chapterId)

    // A PDF with every page present as a black placeholder of a standard
    // portrait size, so the viewer can open immediately with the full chapter
    // length and pages are overlaid individually as their images arrive.
    fun createPlaceholderPdf(
        context: Context,
        chapterId: String,
        pageCount: Int,
        pageWidth: Int = PLACEHOLDER_WIDTH,
        pageHeight: Int = PLACEHOLDER_HEIGHT,
    ): File {
        val target = chapterPlaceholder(context, chapterId)
        if (target.exists()) target.delete()
        val tmp = File(chapterDir(context), "$chapterId.placeholder.tmp.pdf")
        val writer = MangaPdfWriter(tmp)
        repeat(pageCount) { writer.addBlackPage(pageWidth, pageHeight) }
        writer.finishTo(target)
        tmp.delete()
        return target
    }

    // Assemble the cached final PDF from the per-page JPEG files downloaded
    // during the session. Returns null if any page file is missing or unreadable.
    suspend fun assembleFromPageFiles(
        context: Context,
        chapterId: String,
        pageDir: File,
        pageCount: Int,
    ): File? = withContext(Dispatchers.IO) {
        val files = (0 until pageCount).map { File(pageDir, "$it.jpg") }
        if (files.any { !it.exists() || it.length() == 0L }) return@withContext null
        val finalFile = chapterPdf(context, chapterId)
        val tmp = File(chapterDir(context), "$chapterId.assemble.tmp.pdf")
        val writer = MangaPdfWriter(tmp)
        try {
            for (file in files) {
                val bytes = file.readBytes()
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                if (opts.outWidth <= 0 || opts.outHeight <= 0) return@withContext null
                writer.addPage(bytes, opts.outWidth, opts.outHeight)
            }
            writer.finishTo(finalFile)
            tmp.delete()
            MangaPdfCache.pruneChapterCache(context)
            finalFile
        } catch (e: Exception) {
            writer.close()
            tmp.delete()
            throw e
        }
    }

    suspend fun build(
        context: Context,
        chapterId: String,
        urls: List<String>,
        onProgress: (done: Int, total: Int) -> Unit,
        onSnapshot: (File) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val finalFile = chapterPdf(context, chapterId)
        if (finalFile.exists() && finalFile.length() > 0) return@withContext finalFile
        val tempFile = chapterTemp(context, chapterId)
        val writer = MangaPdfWriter(tempFile)
        try {
            val loader = SingletonImageLoader.get(context.applicationContext)
            urls.forEachIndexed { index, url ->
                coroutineContext.ensureActive()
                val result = loader.execute(ImageRequest.Builder(context).data(url).build())
                var bitmap = (result.image as? BitmapImage)?.bitmap
                    ?: throw IllegalStateException("page ${index + 1} could not be loaded")
                bitmap = scalePage(bitmap)
                val bytes = ByteArrayOutputStream().also { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                }.toByteArray()
                writer.addPage(bytes, bitmap.width, bitmap.height)
                onProgress(index + 1, urls.size)
                if (index >= 2 && index % 2 == 0 && urls.size > 3) {
                    onSnapshot(writer.snapshotTo(chapterSnapshot(context, chapterId)))
                }
            }
            writer.finishTo(finalFile)
            tempFile.delete()
            chapterSnapshot(context, chapterId).delete()
            MangaPdfCache.pruneChapterCache(context)
            onProgress(urls.size, urls.size)
            finalFile
        } catch (e: Exception) {
            writer.close()
            tempFile.delete()
            throw e
        }
    }
}

object MangaPdfCache {
    private const val CAP_BYTES = 150L * 1024 * 1024

    // One-time cleanup of leftovers from builds before temp/snapshot files
    // were deleted after finishing, then enforce the LRU cap.
    fun purgeStaleCopies(context: Context) {
        val dir = MangaPdfBuilder.chapterDir(context)
        dir.listFiles()?.forEach { file ->
            when {
                file.name.endsWith(".tmp.pdf") -> file.delete()
                file.name.endsWith(".placeholder.pdf") -> file.delete()
                file.name.endsWith(".snapshot.pdf") -> {
                    val finalFile = File(dir, file.name.removeSuffix(".snapshot.pdf") + ".pdf")
                    if (finalFile.exists()) file.delete()
                }
            }
        }
        // Leftover per-page download files from interrupted sessions.
        File(context.cacheDir, "manga-pages").listFiles()?.forEach { it.deleteRecursively() }
        // Older builds downscaled long-strip pages by their longest side, which
        // baked pixelated pages into the cached PDFs. Drop the cached (not
        // user-downloaded) copies once so they rebuild at the new resolution.
        val prefs = context.getSharedPreferences("nightstand_manga_cache", Context.MODE_PRIVATE)
        if (prefs.getInt("page_scale_version", 1) < 2) {
            dir.listFiles()?.forEach { file ->
                if (file.name.endsWith(".pdf") &&
                    !file.name.endsWith(".placeholder.pdf") &&
                    !file.name.endsWith(".snapshot.pdf") &&
                    !file.name.endsWith(".tmp.pdf")
                ) {
                    val chapterId = file.name.removeSuffix(".pdf")
                    val keep = runCatching { MangaDownloadStore.isDownloaded(chapterId) }.getOrDefault(false)
                    if (!keep) file.delete()
                }
            }
            prefs.edit().putInt("page_scale_version", 2).apply()
        }
        pruneChapterCache(context)
    }

    fun pruneChapterCache(context: Context) {
        val dir = MangaPdfBuilder.chapterDir(context)
        val finals = dir.listFiles()
            ?.filter {
                it.name.endsWith(".pdf") && !it.name.endsWith(".placeholder.pdf") &&
                    !it.name.endsWith(".snapshot.pdf") && !it.name.endsWith(".tmp.pdf")
            }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        var total = 0L
        for (file in finals) {
            val chapterId = file.name.removeSuffix(".pdf")
            val keep = runCatching { MangaDownloadStore.isDownloaded(chapterId) }.getOrDefault(false)
            if (keep) continue
            total += file.length()
            if (total > CAP_BYTES) {
                file.delete()
                val snapshot = File(dir, file.name.removeSuffix(".pdf") + ".snapshot.pdf")
                if (snapshot.exists()) snapshot.delete()
            }
        }
    }
}
