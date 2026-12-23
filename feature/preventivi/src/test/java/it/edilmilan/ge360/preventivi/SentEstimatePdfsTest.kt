package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SentEstimatePdfsTest {
    @get:Rule val temporary = TemporaryFolder()
    private val id = "00000000-0000-4000-8000-000000000001"

    @Test fun onlyTheLastPdfOfEachEstimateIsKept() {
        val root = File(temporary.root, "inviati")
        val first = temporary.newFile("a.pdf").apply { writeText("%PDF-uno") }
        val second = temporary.newFile("b.pdf").apply { writeText("%PDF-due") }
        assertTrue(SentEstimatePdfs.keep(root, id, first))
        assertTrue(SentEstimatePdfs.keep(root, id, second))
        assertEquals(listOf("%PDF-due"), SentEstimatePdfs.all(root).values.map { it.readText() })
        assertEquals(1, root.listFiles()!!.size)
        assertTrue(first.isFile && second.isFile)
    }

    @Test fun strangeNamesAndEmptyFilesAreRefused() {
        val root = File(temporary.root, "inviati")
        val pdf = temporary.newFile("a.pdf").apply { writeText("%PDF-uno") }
        assertFalse(SentEstimatePdfs.keep(root, "../fuori", pdf))
        assertFalse(SentEstimatePdfs.keep(root, id, temporary.newFile("vuoto.pdf")))
        assertFalse(SentEstimatePdfs.keep(root, id, File(root, "manca.pdf")))
        assertTrue(SentEstimatePdfs.all(root).isEmpty())
    }
}
