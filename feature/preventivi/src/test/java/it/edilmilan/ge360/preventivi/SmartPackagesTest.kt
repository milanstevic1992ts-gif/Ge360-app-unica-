package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class SmartPackagesTest {
    private val work = PackageWork(EstimateItem(priceListCode = "PAV-SPC-001", name = "Posa SPC", unit = "m²"), 21.0)
    @Test fun packageBuildCopiesFreshIdentityAndDoesNotMutateSource() {
        val result = SmartPackages.build(listOf(PackageSelection(work,"25,5","21")), emptyList()).single()
        assertEquals(25.5, result.quantity, 0.0)
        assertEquals(21.0, result.unitPrice, 0.0)
        assertTrue(result.ge360Id.isNotBlank())
        assertNotEquals(work.item.ge360Id, result.ge360Id)
        assertEquals(1.0, work.item.quantity, 0.0)
        assertEquals(0.0, work.item.unitPrice, 0.0)
        assertNotEquals(result.ge360Id, SmartPackages.build(listOf(PackageSelection(work,"25,5","21")), emptyList()).single().ge360Id)
    }
    @Test fun missingQuantityOrPriceRejectsEntirePackage() {
        listOf("" to "21", "1" to "", "0" to "21", "1" to "-1", "NaN" to "21").forEach { (q,p) ->
            assertTrue(runCatching { SmartPackages.build(listOf(PackageSelection(work,q,p)), emptyList()) }.isFailure)
        }
        assertTrue(runCatching { SmartPackages.build(emptyList(), emptyList()) }.isFailure)
        val other = PackageWork(EstimateItem(priceListCode = "CAP-03", unit = "corpo"), null)
        assertTrue(runCatching { SmartPackages.build(listOf(PackageSelection(work,"1","21"),
            PackageSelection(other,"","")), emptyList()) }.isFailure)
    }
    @Test fun duplicatesAndKnownAliasesAreRejectedAcrossTheCart() {
        assertTrue(runCatching { SmartPackages.build(listOf(PackageSelection(work,"1","21")), listOf(work.item)) }.isFailure)
        assertTrue(runCatching { SmartPackages.build(listOf(PackageSelection(work,"1","21")),
            listOf(EstimateItem(priceListCode = "CAP-13"))) }.isFailure)
        assertTrue(runCatching { SmartPackages.build(listOf(PackageSelection(work,"1","21"),
            PackageSelection(work,"2","22")), emptyList()) }.isFailure)
    }
    @Test fun bodyUsesOneAndBundledPricesTriggerWarning() {
        val body = PackageWork(EstimateItem(priceListCode = "CAP-03", unit = "corpo"), null)
        val row = SmartPackages.build(listOf(PackageSelection(body,"","290")), emptyList()).single()
        assertEquals(1.0, row.quantity, 0.0)
        assertEquals(290.0, row.unitPrice, 0.0)
        assertTrue(SmartPackages.hasBundledWork(listOf(EstimateItem(priceListCode = "BAG-STD-001"))))
        assertFalse(SmartPackages.hasBundledWork(listOf(work.item)))
    }
    @Test fun builtInCodesExistInCurrentDefaultCatalog() {
        val codes = StandardWorkCatalog.entries.map { it.code }.toSet() + setOf("RAS-RETE-001","PIT-BIA-001",
            "PAV-AUT-001","PAV-SPC-001","PAV-PIA-001","BAT-001","CAR-CON-001")
        SmartPackages.builtIn.forEach { model ->
            assertTrue(model.codes.all { it in codes })
            assertEquals(model.codes.size, model.codes.distinct().size)
        }
    }
}
