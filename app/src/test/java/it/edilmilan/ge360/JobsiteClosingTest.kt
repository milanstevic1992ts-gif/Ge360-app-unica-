package it.edilmilan.ge360

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class JobsiteClosingTest {
    private fun checks(balance: Long? = 0, pending: Int? = 0, photos: Int = 1) =
        JobsiteClosingCheck.rows(8, emptyList(), photos, true, 1, 0, balance, pending, 0)
    @Test fun ready() = assertTrue(checks().all { it.ok })
    @Test fun balance() = assertEquals(JobsiteClosingCheck.Target.SAL, checks(385000).single { !it.ok }.target)
    @Test fun extras() = assertFalse(checks(pending = 1)[4].ok)
    @Test fun photos() = assertFalse(checks(photos = 0)[1].ok)
    @Test fun unknown() {
        assertEquals(2, checks(null, null).count { !it.ok })
        assertNull(JobsiteFinalReport(JobsiteMoneyBoard(null,0,0,0),null,null,null,null).percent)
    }
    @Test fun dates() {
        assertEquals(LocalDate.of(2026,1,9),JobsiteFinalReport.date("09/01/2026"))
        assertNull(JobsiteFinalReport.date("31/02/2026"))
    }
    @Test fun report() {
        val date = LocalDate.of(2026,1,9)
        val r = JobsiteFinalReport(JobsiteMoneyBoard(845000,47000,507000,580000),date,date.plusDays(7),null,null)
        assertEquals(8L, r.actual)
        assertEquals("35.0", r.percent.toString())
        assertEquals(312000L, r.money.margin)
    }
    @Test fun privateDataNeverShared() {
        val refs = ClientDossierPlan.Folder.entries.map { ClientDossierPlan.FileRef(it,it.name,"Costo 5800") }
        val plan = ClientDossierPlan.select(false,listOf("Lavori"),listOf("Margine 3120","Spese 5800"),refs)
        assertEquals(listOf("Lavori"),plan.lines)
        assertEquals(3,plan.files.size)
        assertTrue(plan.files.all { it.folder.photo && it.label == "Foto" })
        assertFalse(plan.toString().contains("5800"))
        assertEquals(7,ClientDossierPlan.select(true,emptyList(),emptyList(),refs).files.size)
    }
}
