package com.nexus.app.util

/**
 * Digit-suffix phone number matching. Numbers are compared by their last
 * 10 digits so "+91 98765 43210", "09876543210" and "9876543210" all match.
 * Numbers with fewer than 7 digits (short codes, malformed) never match.
 */
object PhoneNumbers {

    private val NON_DIGITS = Regex("[^0-9]")

    fun normalized(number: String): String = number.replace(NON_DIGITS, "")

    fun sameNumber(a: String, b: String): Boolean {
        val na = normalized(a)
        val nb = normalized(b)
        if (na.length < 7 || nb.length < 7) return false
        return na.endsWith(nb.takeLast(10)) || nb.endsWith(na.takeLast(10))
    }
}
