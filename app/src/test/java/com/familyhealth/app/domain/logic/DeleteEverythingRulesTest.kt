package com.familyhealth.app.domain.logic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeleteEverythingRulesTest {
    private val valid = DeleteEverythingRules.Request(
        typedPhrase = DeleteEverythingRules.FAMILY_CONFIRMATION_PHRASE,
        acknowledged = true,
        wipeDrive = false,
    )

    @Test
    fun acceptsExactFamilyPhrase() {
        assertTrue(DeleteEverythingRules.isValidInput(valid, driveConnected = false))
    }

    @Test
    fun rejectsWrongPhrase() {
        assertFalse(
            DeleteEverythingRules.isValidInput(valid.copy(typedPhrase = "Wrong name"), driveConnected = false),
        )
    }

    @Test
    fun requiresAcknowledgement() {
        assertFalse(DeleteEverythingRules.isValidInput(valid.copy(acknowledged = false), driveConnected = false))
    }

    @Test
    fun driveWipeRequiresConnection() {
        assertFalse(DeleteEverythingRules.isValidInput(valid.copy(wipeDrive = true), driveConnected = false))
        assertTrue(DeleteEverythingRules.isValidInput(valid.copy(wipeDrive = true), driveConnected = true))
    }
}
