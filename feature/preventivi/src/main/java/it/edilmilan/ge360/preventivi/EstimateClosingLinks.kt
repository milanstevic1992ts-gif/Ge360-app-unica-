package it.edilmilan.ge360.preventivi

import java.io.File
import java.io.RandomAccessFile

/** Coordinate A4 condivise tra schede stampate e aree toccabili. */
internal object EstimateClosingLinks {
    const val TOP = 445
    const val BOTTOM = 578
    const val WIDTH = 159
    fun left(index: Int) = 48 + index * 170
    val urls = listOf(
        "https://wa.me/393478525176",
        "https://triesteincostruzione.com/lavori-realizzati-a-trieste-bagni-spc-cartongesso-massetti-edil-milan-stevic/",
        "https://share.google/1qJzfyxYgWuzSyh7k"
    )

    // PdfDocument non espone le annotazioni. Aggiungiamo una revisione solo al
    // PDF Skia appena creato, prima del calcolo dell'hash. Altri formati conservano i QR.
    fun attach(file: File): Boolean = RandomAccessFile(file, "rw").use { pdf ->
        val end = pdf.length()
        val patch = runCatching { revision(pdf, end) }.getOrNull() ?: return false
        pdf.seek(end)
        try {
            pdf.write(patch)
            true
        } catch (e: java.io.IOException) {
            pdf.setLength(end)
            false
        }
    }

    private fun revision(pdf: RandomAccessFile, end: Long): ByteArray {
        fun read(offset: Long, length: Int): String {
            pdf.seek(offset)
            return ByteArray(length).also { pdf.readFully(it) }.toString(Charsets.ISO_8859_1)
        }
        val tailSize = minOf(end, 2048L).toInt()
        val tail = read(end - tailSize, tailSize).substringAfterLast("trailer")
        fun String.ref(key: String) = Regex("/$key\\s+(\\d+) 0 R").find(this)!!.groupValues[1].toInt()
        val root = tail.ref("Root")
        val prev = tail.substringAfterLast("startxref").substringBefore("%%EOF").trim().toLong()
        pdf.seek(prev)
        require(pdf.readLine() == "xref")
        val count = pdf.readLine().trim().removePrefix("0 ").toInt()
        require(count in 2..50000 && "/Size $count" in tail && "/Prev" !in tail)
        val offsets = LongArray(count) { pdf.readLine().take(10).toLong() }
        fun obj(id: Int): String {
            val pos = offsets[id]
            val raw = read(pos, minOf(end - pos, 32768L).toInt())
            require(raw.startsWith("$id 0 obj") && "endobj" in raw)
            return raw.substringBefore("endobj").trimEnd()
        }
        var id = obj(root).ref("Pages")
        var page = obj(id)
        repeat(8) {
            if ("/Type /Pages" in page) {
                val kids = page.substringAfter("/Kids").substringAfter("[").substringBefore("]")
                id = Regex("(\\d+) 0 R").findAll(kids).last().groupValues[1].toInt()
                page = obj(id)
            }
        }
        require(Regex("/Type /Page\\b").containsMatchIn(page) && "/Annots" !in page &&
            page.endsWith(">>") && "/MediaBox [0 0 595 842]" in page && "/Rotate" !in page)
        val patch = StringBuilder("\n")
        fun position() = end + patch.length
        fun entry(offset: Long) = offset.toString().padStart(10, '0') + " 00000 n \n"
        val updated = position()
        patch.append(page.dropLast(2)).append("\n/Annots [")
        urls.indices.forEach { patch.append("${count + it} 0 R ") }
        patch.append("]>>\nendobj\n")
        val links = urls.mapIndexed { i, url ->
            val start = position()
            val rect = "${left(i)} ${842 - BOTTOM} ${left(i) + WIDTH} ${842 - TOP}"
            patch.append("${count + i} 0 obj\n<< /Type /Annot /Subtype /Link /Rect [$rect] /Border [0 0 0] ")
            patch.append("/A << /S /URI /URI ($url) >> >>\nendobj\n")
            start
        }
        val xref = position()
        patch.append("xref\n0 1\n0000000000 65535 f \n$id 1\n${entry(updated)}$count ${links.size}\n")
        links.forEach { patch.append(entry(it)) }
        patch.append("trailer\n<< /Size ${count + links.size} /Root $root 0 R /Prev $prev >>\nstartxref\n$xref\n%%EOF\n")
        return patch.toString().toByteArray(Charsets.ISO_8859_1)
    }
}
