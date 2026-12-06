package it.edilmilan.ge360.core.common.ui

import org.junit.Assert.*
import org.junit.Test

class ThumbnailBudgetTest {
    @Test fun ordinaryPhotoUsesPowerOfTwoSample() {
        assertEquals(8,ThumbnailBudget.sampleSize(4000,3000,300))
    }
    @Test fun smallPhotoIsNotUpscaled() {
        assertEquals(1,ThumbnailBudget.sampleSize(80,60,300))
    }
    @Test fun panoramaRespectsLongestSide() {
        val sample=ThumbnailBudget.sampleSize(100000,100,300)
        assertTrue((100000L+sample-1)/sample<=2048)
    }
    @Test fun hugeSquareRespectsPixelLimit() {
        val sample=ThumbnailBudget.sampleSize(Int.MAX_VALUE,Int.MAX_VALUE,1024)
        val side=(Int.MAX_VALUE.toLong()+sample-1)/sample
        assertTrue(side*side<=2_000_000L)
    }
    @Test fun invalidBoundsRejected() {
        assertTrue(runCatching { ThumbnailBudget.sampleSize(0,10,300) }.isFailure)
    }
}
