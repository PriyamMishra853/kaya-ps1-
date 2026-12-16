package com.kaya.scamshield

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardianAlertManagerTest {

    @Test
    fun `validates and normalizes Indian 10-digit mobile numbers`() {
        assertTrue(GuardianPhoneValidator.isValidIndianNumber("9876543210"))
        assertTrue(GuardianPhoneValidator.isValidIndianNumber("+91 98765-43210"))
        assertEquals("+919876543210", GuardianPhoneValidator.normalize("98765 43210"))

        assertFalse(GuardianPhoneValidator.isValidIndianNumber("1234567890"))
        assertFalse(GuardianPhoneValidator.isValidIndianNumber("98765"))
    }
}
