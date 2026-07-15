package com.nexus.app

import org.junit.Assert.*
import org.junit.Test

class FocusSmsResponderTest {

    @Test
    fun buildAutoReply_isNotBlank() {
        assertTrue(FocusSmsResponder.buildAutoReply().isNotBlank())
    }

    @Test
    fun buildAutoReply_mentionsFocusSession() {
        assertTrue(FocusSmsResponder.buildAutoReply().contains("focus session"))
    }

    @Test
    fun buildAutoReply_invitesReply() {
        assertTrue(FocusSmsResponder.buildAutoReply().contains("reply"))
    }

    @Test
    fun buildAutoReply_identifiesAsAssistant() {
        assertTrue(FocusSmsResponder.buildAutoReply().contains("assistant"))
    }
}
