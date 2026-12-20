package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class FiscalAdvisorTest {
    private val profile = FiscalProfile()
    private val jan = LocalDate.of(2027, 1, 15)

    @Test fun flatRateBeforeJanuary2027() {
        val d = FiscalAdvisor.vat(profile, FiscalContext(LocalDate.of(2026, 12, 20), ClientKind.PRIVATE,
            building = BuildingUse.RESIDENTIAL, work = WorkKind.MAINTENANCE))
        assertNull(d.ratePercent)
        assertEquals(FiscalAdvisor.NATURE_FLAT_RATE, d.nature)
    }

    @Test fun privateHomeMaintenanceIsTenPercent() {
        val d = FiscalAdvisor.vat(profile, FiscalContext(jan, ClientKind.PRIVATE,
            building = BuildingUse.RESIDENTIAL, work = WorkKind.MAINTENANCE))
        assertEquals(10, d.ratePercent)
        assertFalse(d.needsCheck)
    }

    @Test fun shopIsTwentyTwoPercent() {
        val d = FiscalAdvisor.vat(profile, FiscalContext(jan, ClientKind.PRIVATE,
            building = BuildingUse.NON_RESIDENTIAL, work = WorkKind.MAINTENANCE))
        assertEquals(22, d.ratePercent)
    }

    @Test fun subcontractForBuilderIsReverseCharge() {
        val d = FiscalAdvisor.vat(profile, FiscalContext(jan, ClientKind.VAT_NUMBER, clientIsConstructionCompany = true,
            subcontract = true, building = BuildingUse.RESIDENTIAL, work = WorkKind.MAINTENANCE))
        assertEquals(FiscalAdvisor.NATURE_RC_SUBCONTRACT, d.nature)
    }

    @Test fun demolitionForCompanyIsReverseChargeATer() {
        val d = FiscalAdvisor.vat(profile, FiscalContext(jan, ClientKind.VAT_NUMBER,
            building = BuildingUse.NON_RESIDENTIAL, work = WorkKind.DEMOLITION))
        assertEquals(FiscalAdvisor.NATURE_RC_BUILDING, d.nature)
    }

    @Test fun unknownBuildingAsksInsteadOfGuessing() {
        val d = FiscalAdvisor.vat(profile, FiscalContext(jan, ClientKind.PRIVATE,
            building = BuildingUse.UNKNOWN, work = WorkKind.MAINTENANCE))
        assertTrue(d.needsCheck)
        assertNull(d.ratePercent)
    }

    @Test fun quarterlySettlementCarriesCreditAndAddsInterest() {
        val entries = listOf(
            VatEntry(LocalDate.of(2027, 2, 1), 1_000_00, sale = false),
            VatEntry(LocalDate.of(2027, 2, 10), 400_00, sale = true),
            VatEntry(LocalDate.of(2027, 5, 10), 1_000_00, sale = true)
        )
        val s = VatSettlementEngine.settle(profile, entries, 2027)
        assertEquals(0L, s[0].toPayCents)
        assertEquals(600_00L, s[0].creditCarriedCents)
        assertEquals(400_00L + 4_00L, s[1].toPayCents)
        assertEquals(4_00L, s[1].interestCents)
    }
}
