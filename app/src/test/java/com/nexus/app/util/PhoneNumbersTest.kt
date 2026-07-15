package com.nexus.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNumbersTest {

    @Test
    fun normalized_stripsEverythingButDigits() {
        assertEquals("919876543210", PhoneNumbers.normalized("+91 98765-43210"))
        assertEquals("", PhoneNumbers.normalized("tel:*#"))
    }

    @Test
    fun sameNumber_matchesIgnoringCountryCode() {
        assertTrue(PhoneNumbers.sameNumber("+919876543210", "9876543210"))
        assertTrue(PhoneNumbers.sameNumber("9876543210", "+91 98765 43210"))
        assertTrue(PhoneNumbers.sameNumber("09876543210", "9876543210"))
    }

    @Test
    fun sameNumber_rejectsDifferentNumbers() {
        assertFalse(PhoneNumbers.sameNumber("+919876543210", "9876543211"))
        assertFalse(PhoneNumbers.sameNumber("1234567", "7654321"))
    }

    @Test
    fun sameNumber_rejectsShortNumbers() {
        assertFalse(PhoneNumbers.sameNumber("123456", "123456"))   // < 7 digits
        assertFalse(PhoneNumbers.sameNumber("", "9876543210"))
        assertFalse(PhoneNumbers.sameNumber("112", "112"))
    }

    @Test
    fun sameNumber_matchesExactSevenDigitLocalNumbers() {
        assertTrue(PhoneNumbers.sameNumber("5551234", "5551234"))
    }
}
