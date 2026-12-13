package com.familyhealth.app.domain.logic

/** Validates explicit delete-everything confirmation (spec §6.19 R3). */
object DeleteEverythingRules {
    /** Typed phrase matches the Drive root folder name used throughout the app. */
    const val FAMILY_CONFIRMATION_PHRASE = "Family Health"

    const val warningCopy =
        "This permanently removes all household records from this phone. Optional Drive wipe trashes the Family Health folder when Drive is already connected. This cannot be undone."

    data class Request(
        val typedPhrase: String,
        val acknowledged: Boolean,
        val wipeDrive: Boolean,
    )

    fun validate(request: Request, driveConnected: Boolean) {
        require(request.acknowledged) { "Confirm that you understand this action is permanent." }
        require(normalize(request.typedPhrase) == normalize(FAMILY_CONFIRMATION_PHRASE)) {
            "Type $FAMILY_CONFIRMATION_PHRASE exactly to continue."
        }
        if (request.wipeDrive) {
            require(driveConnected) { "Connect Drive first or turn off Drive wipe." }
        }
    }

    fun isValidInput(request: Request, driveConnected: Boolean): Boolean =
        runCatching { validate(request, driveConnected) }.isSuccess

    private fun normalize(value: String): String = value.trim().replace(Regex("\\s+"), " ")
}
