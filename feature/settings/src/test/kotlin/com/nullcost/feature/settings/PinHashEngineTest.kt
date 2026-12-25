package com.nullcost.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinHashEngineTest {
    private val fastEngine = PinHashEngine(iterations = PinHashEngine.MIN_ITERATIONS)

    @Test
    fun validatesSixDigitNumericPinFormat() {
        assertTrue(fastEngine.isValidPinFormat("000000"))
        assertTrue(fastEngine.isValidPinFormat("135790"))
        assertFalse(fastEngine.isValidPinFormat(""))
        assertFalse(fastEngine.isValidPinFormat("12345"))
        assertFalse(fastEngine.isValidPinFormat("1234567"))
        assertFalse(fastEngine.isValidPinFormat("12345a"))
        assertFalse(fastEngine.isValidPinFormat("12 456"))
    }

    @Test
    fun hashesWithUniqueRandomSaltAndNeverExposesPlaintext() {
        val defaultEngine = PinHashEngine()
        val pin = "246810"

        val first = defaultEngine.hashPin(pin)
        val second = defaultEngine.hashPin(pin)

        assertEquals(PinHashEngine.DEFAULT_ITERATIONS, first.iterations)
        assertNotEquals(first.saltBase64, second.saltBase64)
        assertNotEquals(first.hashBase64, second.hashBase64)
        assertFalse(first.hashBase64.contains(pin))
        assertFalse(first.saltBase64.contains(pin))
        assertTrue(defaultEngine.verifyPin(pin, first.hashBase64, first.saltBase64, first.iterations))
        assertTrue(defaultEngine.verifyPin(pin, second.hashBase64, second.saltBase64, second.iterations))
    }

    @Test
    fun rejectsWrongPinAndMalformedStoredMetadata() {
        val hashed = fastEngine.hashPin("135790")

        assertTrue(fastEngine.verifyPin("135790", hashed.hashBase64, hashed.saltBase64, hashed.iterations))
        assertFalse(fastEngine.verifyPin("135791", hashed.hashBase64, hashed.saltBase64, hashed.iterations))
        assertFalse(fastEngine.verifyPin("13579", hashed.hashBase64, hashed.saltBase64, hashed.iterations))
        assertFalse(fastEngine.verifyPin("135790", null, hashed.saltBase64, hashed.iterations))
        assertFalse(fastEngine.verifyPin("135790", hashed.hashBase64, null, hashed.iterations))
        assertFalse(fastEngine.verifyPin("135790", "!!!not-base64!!!", hashed.saltBase64, hashed.iterations))
        assertFalse(fastEngine.verifyPin("135790", hashed.hashBase64, "!!!not-base64!!!", hashed.iterations))
        assertFalse(fastEngine.verifyPin("135790", hashed.hashBase64, hashed.saltBase64, 100))
    }

    @Test
    fun validatesPinPairsForSetupAndChange() {
        assertNull(fastEngine.validatePinPair("112233", "112233"))
        assertNotNull(fastEngine.validatePinPair("11223", "11223"))
        assertNotNull(fastEngine.validatePinPair("112233", "112234"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsIterationsBelowMinimum() {
        PinHashEngine(iterations = PinHashEngine.MIN_ITERATIONS - 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsHashingInvalidPin() {
        fastEngine.hashPin("12ab56")
    }
}
