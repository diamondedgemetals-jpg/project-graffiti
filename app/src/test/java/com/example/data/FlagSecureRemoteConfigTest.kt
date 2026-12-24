package com.example.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlagSecureRemoteConfigTest {

    @After
    fun tearDown() {
        FlagSecureRemoteConfig.resetForTest()
    }

    @Test
    fun parsesAllSupportedWireValuesAndFallsBackSafelyToFreeOnly() {
        assertEquals(FlagSecureMode.FREE_ONLY, FlagSecureMode.fromWireValue(null))
        assertEquals(FlagSecureMode.FREE_ONLY, FlagSecureMode.fromWireValue(""))
        assertEquals(FlagSecureMode.FREE_ONLY, FlagSecureMode.fromWireValue("free_only"))
        assertEquals(FlagSecureMode.FREE_ONLY, FlagSecureMode.fromWireValue("  FREE_ONLY "))
        assertEquals(FlagSecureMode.FREE_ONLY, FlagSecureMode.fromWireValue("unknown_value"))

        assertEquals(FlagSecureMode.ALWAYS_ON, FlagSecureMode.fromWireValue("always_on"))
        assertEquals(FlagSecureMode.ALWAYS_ON, FlagSecureMode.fromWireValue("ON"))
        assertEquals(FlagSecureMode.ALWAYS_ON, FlagSecureMode.fromWireValue("true"))

        assertEquals(FlagSecureMode.ALWAYS_OFF, FlagSecureMode.fromWireValue("always_off"))
        assertEquals(FlagSecureMode.ALWAYS_OFF, FlagSecureMode.fromWireValue("OFF"))
        assertEquals(FlagSecureMode.ALWAYS_OFF, FlagSecureMode.fromWireValue("false"))
    }

    @Test
    fun resolvesWindowSecureCorrectlyForFreeAndPaidUsers() {
        // Default FREE_ONLY: ON for free, OFF for paid
        assertTrue(FlagSecureRemoteConfig.resolveWindowSecure(FlagSecureMode.FREE_ONLY, hasPaidAccess = false))
        assertFalse(FlagSecureRemoteConfig.resolveWindowSecure(FlagSecureMode.FREE_ONLY, hasPaidAccess = true))

        // ALWAYS_ON: forced ON for both free and paid
        assertTrue(FlagSecureRemoteConfig.resolveWindowSecure(FlagSecureMode.ALWAYS_ON, hasPaidAccess = false))
        assertTrue(FlagSecureRemoteConfig.resolveWindowSecure(FlagSecureMode.ALWAYS_ON, hasPaidAccess = true))

        // ALWAYS_OFF: OFF for both free and paid
        assertFalse(FlagSecureRemoteConfig.resolveWindowSecure(FlagSecureMode.ALWAYS_OFF, hasPaidAccess = false))
        assertFalse(FlagSecureRemoteConfig.resolveWindowSecure(FlagSecureMode.ALWAYS_OFF, hasPaidAccess = true))
    }
}
