package com.nexus.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusCallDebriefTest {

    @Test
    fun body_showsReplyWhenPresent() {
        val body = FocusCallDebrief.notificationBody(
            smsReply = "Need the project files by tonight.",
            callCount = 1
        )
        assertEquals("They replied: \"Need the project files by tonight.\"", body)
    }

    @Test
    fun body_noReplyYet() {
        val body = FocusCallDebrief.notificationBody(smsReply = null, callCount = 1)
        assertEquals("I texted them that you were busy — no reply yet.", body)
    }

    @Test
    fun body_blankReplyTreatedAsNoReply() {
        val body = FocusCallDebrief.notificationBody(smsReply = "   ", callCount = 1)
        assertEquals("I texted them that you were busy — no reply yet.", body)
    }

    @Test
    fun body_truncatesLongReplies() {
        val longReply = "a".repeat(500)
        val body = FocusCallDebrief.notificationBody(smsReply = longReply, callCount = 1)
        assertEquals("They replied: \"" + "a".repeat(240) + "…\"", body)
    }

    @Test
    fun body_appendsRepeatCallCount() {
        val body = FocusCallDebrief.notificationBody(
            smsReply = "Call me back.",
            callCount = 3
        )
        assertEquals("They replied: \"Call me back.\" (called 3×)", body)
    }

    @Test
    fun body_noReplyWithRepeatCount() {
        val body = FocusCallDebrief.notificationBody(smsReply = null, callCount = 2)
        assertEquals("I texted them that you were busy — no reply yet. (called 2×)", body)
    }

    @Test
    fun title_containsCallerName() {
        assertEquals(
            "Call during FlowState — Rahul",
            FocusCallDebrief.notificationTitle("Rahul")
        )
    }
}
