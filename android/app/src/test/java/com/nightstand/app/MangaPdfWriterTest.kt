package com.nightstand.app

import com.nightstand.app.data.MangaPdfWriter
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MangaPdfWriterTest {
    private fun jpeg(size: Int) = ByteArray(size) { (it % 251).toByte() }

    private fun assertPdfStructure(file: File, expectedPages: Int) {
        val bytes = file.readBytes()
        val text = String(bytes, Charsets.US_ASCII)
        assertTrue(text.startsWith("%PDF-1.4"))
        assertTrue(text.contains("/Count $expectedPages"))
        assertTrue(text.contains("/Type /Catalog"))
        // xref offset must point at the xref table
        val marker = "startxref\n"
        val start = text.lastIndexOf(marker) + marker.length
        val xrefOffset = text.substring(start).trim().split("\n").first().toInt()
        assertTrue(String(bytes, xrefOffset, 4, Charsets.US_ASCII) == "xref")
        // every "n 0 obj" line must be reachable from the xref entries
        val lines = text.substring(xrefOffset).lines()
        val objCount = lines[1].split(" ").mapNotNull { it.toIntOrNull() }.max()
        for (id in 1 until objCount) {
            val entry = lines[2 + id]
            val off = entry.split(" ").first().toInt()
            val head = String(bytes, off, 12.coerceAtMost(bytes.size - off), Charsets.US_ASCII)
            assertTrue("obj $id at wrong offset: $head", head.startsWith("$id 0 obj"))
        }
    }

    @Test
    fun snapshotThenFinishProducesValidPdfs() {
        val dir = Files.createTempDirectory("manga-pdf-test").toFile()
        val temp = File(dir, "chapter.tmp.pdf")
        val snapshot = File(dir, "chapter.snapshot.pdf")
        val final = File(dir, "chapter.pdf")

        val writer = MangaPdfWriter(temp)
        writer.addPage(jpeg(1000), 800, 1200)
        writer.addPage(jpeg(2000), 800, 1200)
        writer.snapshotTo(snapshot)
        assertPdfStructure(snapshot, 2)

        writer.addPage(jpeg(1500), 800, 1200)
        writer.finishTo(final)
        assertPdfStructure(final, 3)
    }
}
