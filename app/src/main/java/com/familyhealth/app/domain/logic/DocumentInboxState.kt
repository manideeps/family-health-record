package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.HealthDocument

/** The one next step a document row offers (DESIGN-V3 R-5: the item's next required action). */
enum class DocumentAction { None, Read, Review, Retry, SetUp }

/** Why a read failed in a way the user can act on without a retry helping. */
enum class DocumentFailure { NoAiKey, AiKeyRejected, Offline }

/**
 * How a document reads in the Records inbox and the Documents list (R-9). Pure: derived only from the document's
 * [HealthDocument.status] and the failure code `ExtractionWorker` stored with it.
 *
 * | status | stored code | state | action |
 * |---|---|---|---|
 * | CAPTURED | | NotReadYet | Read |
 * | EXTRACTING | | Reading | none |
 * | NEEDS_REVIEW | | NeedsReview | Review |
 * | CONFIRMED | | Saved | none |
 * | FAILED | `configuration` | Failed(NoAiKey) | Set up |
 * | FAILED | `authentication_*` | Failed(AiKeyRejected) | Set up |
 * | FAILED | `transient_network` | Failed(Offline) | Retry |
 * | FAILED | `transient_<http status>`, `invalid_request_*`, `prepare_or_response`, unknown or none | CouldntRead | Retry |
 */
sealed interface DocumentInboxState {
    val action: DocumentAction

    data object NotReadYet : DocumentInboxState { override val action = DocumentAction.Read }
    data object Reading : DocumentInboxState { override val action = DocumentAction.None }
    data object NeedsReview : DocumentInboxState { override val action = DocumentAction.Review }
    data object Saved : DocumentInboxState { override val action = DocumentAction.None }
    data object CouldntRead : DocumentInboxState { override val action = DocumentAction.Retry }

    data class Failed(val reason: DocumentFailure) : DocumentInboxState {
        override val action: DocumentAction
            get() = when (reason) {
                DocumentFailure.Offline -> DocumentAction.Retry
                DocumentFailure.NoAiKey, DocumentFailure.AiKeyRejected -> DocumentAction.SetUp
            }
    }

    /** True for the states that belong in the Records inbox beside the Review queue row (Needs review has its own row). */
    val needsAttention: Boolean
        get() = this == Reading || this == CouldntRead || this is Failed

    companion object {
        fun of(document: HealthDocument): DocumentInboxState = of(document.status, document.lastErrorCode)

        fun of(status: DocumentStatus, errorCode: String?): DocumentInboxState = when (status) {
            DocumentStatus.CAPTURED -> NotReadYet
            DocumentStatus.EXTRACTING -> Reading
            DocumentStatus.NEEDS_REVIEW -> NeedsReview
            DocumentStatus.CONFIRMED -> Saved
            DocumentStatus.FAILED -> when {
                errorCode == "configuration" -> Failed(DocumentFailure.NoAiKey)
                errorCode?.startsWith("authentication_") == true -> Failed(DocumentFailure.AiKeyRejected)
                errorCode == "transient_network" -> Failed(DocumentFailure.Offline)
                else -> CouldntRead
            }
        }
    }
}
