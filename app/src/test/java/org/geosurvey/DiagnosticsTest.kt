package org.geosurvey

import org.junit.Assert.*
import org.junit.Test

class DiagnosticsTest {
    @Test fun permissionsDistinguishApproximate() {
        assertEquals(Access.Denied, permissionLevel(false,false))
        assertEquals(Access.Approximate, permissionLevel(false,true))
        assertEquals(Access.Precise, permissionLevel(true,true))
    }
    @Test fun disabledOrMissingProviderBlocksProbe() {
        val ready = Inventory("", "", Access.Precise, true, true, listOf("gps"), true, emptyList())
        assertTrue(ready.canProbe)
        assertFalse(ready.copy(access = Access.Approximate).canProbe)
        assertFalse(ready.copy(locationOn = false).canProbe)
        assertFalse(ready.copy(providers = emptyList()).canProbe)
        assertFalse(ready.copy(gpsEnabled = false).canProbe)
    }
    @Test fun sameSatelliteAndEpochRequired() {
        val l1 = Signal(1,3,1575420000f)
        val l5 = Signal(1,3,1176450000f)
        assertTrue(hasMultipleBands(listOf(l1,l5)))
        assertFalse(hasMultipleBands(listOf(l1,l5.copy(svid = 4))))
        assertFalse(hasMultipleBands(listOf(l1,l5.copy(constellation = 6))))
        assertFalse(hasMultipleBands(listOf(l1,l1.copy(hz = Float.NaN))))
        assertFalse(hasMultipleBands(emptyList()))
    }
    @Test fun glonassChannelsDoNotImplyTwoBands() {
        assertFalse(hasMultipleBands(listOf(Signal(3,1,1602000000f), Signal(3,1,1602562500f))))
    }
}
