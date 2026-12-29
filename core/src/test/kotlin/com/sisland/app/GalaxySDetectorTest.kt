package com.sisland.app

import com.sisland.app.device.*
import org.junit.Assert.*
import org.junit.Test

class GalaxySDetectorTest {
    private fun accepts(model: String) = GalaxySDetector.check("Samsung",model) == Verdict.SUPPORTED
    @Test fun koreanFlagships() {
        for (model in listOf("SM-S926N","SM-S928N","SM-S938N","SM-S948N")) assertTrue(model,accepts(model))
        assertFalse(accepts("SM-S948N-test"))
    }
    @Test fun regionalVariantsAndFEAndEdge() {
        for (family in "921 926 928 721 931 936 937 938 731 942 947 948 741".split(' '))
            for (suffix in listOf("","N","B/DS","U","U1","W","0","Q","Z","E"))
                assertTrue("$family$suffix",accepts("SM-S$family$suffix"))
        assertTrue(accepts(" sm-s928n "))
    }
    @Test fun japaneseCarrierModels() {
        for (id in "SC-51E SCG25 SC-52E SCG26 SCG30 SC-51F SCG31 SC-52F SCG32 SC-51G SCG36 SC-52G SCG38 SC-53G SCG37".split(' ')) assertTrue(accepts(id))
        assertFalse(accepts("SCG27")); assertFalse(accepts("SC-51D"))
    }
    @Test fun olderAndUnrelatedBlocked() {
        for (id in "SM-S911N SM-S916N SM-S918B SM-S711N SM-S908N SM-G991N SM-G998U SM-A556N SM-F731B SM-F741N SM-F956N SM-S949N SM-S749U".split(' ')) assertFalse(id,accepts(id))
    }
    @Test fun futureSeriesIsSamsungOnly() {
        for (id in listOf("SM-S950N","SM-S999U1","SM-S750B","SM-S799W")) {
            assertTrue(accepts(id)); assertEquals(Verdict.NOT_SAMSUNG,GalaxySDetector.check("Other",id))
        }
        assertFalse(accepts("SM-S921NZOEKOO")); assertFalse(accepts("abcSM-S948N"))
    }
}
