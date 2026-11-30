package com.rookjpg.roomsweep

import com.rookjpg.roomsweep.net.LanScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LanScannerTest {

    @Test
    fun subnetPrefixOfTypicalAddress() {
        assertEquals("192.168.1", LanScanner.subnetPrefix("192.168.1.42"))
        assertEquals("10.0.0", LanScanner.subnetPrefix("10.0.0.7"))
        assertEquals("172.16.4", LanScanner.subnetPrefix("172.16.4.1"))
    }

    @Test
    fun subnetPrefixRejectsMalformedInput() {
        assertNull(LanScanner.subnetPrefix("not-an-ip"))
        assertNull(LanScanner.subnetPrefix("1.2.3"))
        assertNull(LanScanner.subnetPrefix("1.2.3.4.5"))
        assertNull(LanScanner.subnetPrefix(""))
    }

    @Test
    fun subnetPrefixRejectsOutOfRangeOctets() {
        assertNull(LanScanner.subnetPrefix("192.168.999.5"))
        assertNull(LanScanner.subnetPrefix("192.168.-1.5"))
    }
}
