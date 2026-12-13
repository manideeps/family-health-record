package com.familyhealth.app.integration.drive

import com.familyhealth.app.domain.logic.DeleteEverythingRules

/** Trashes the connected Drive Family Health tree when the user opts in during delete-everything. */
class DriveWipeService(
    private val drive: DriveRestClient,
    private val rootFolderId: String,
) {
    suspend fun wipeFamilyHealthFolder(): Int {
        val folderId = drive.findFolder(DeleteEverythingRules.FAMILY_CONFIRMATION_PHRASE, rootFolderId) ?: return 0
        return trashTree(folderId)
    }

    private suspend fun trashTree(folderId: String): Int {
        var count = 0
        drive.listChildren(folderId).forEach { child ->
            count += if (child.mimeType == FOLDER_MIME) {
                trashTree(child.id)
            } else {
                drive.trashFile(child.id)
                1
            }
        }
        drive.trashFile(folderId)
        return count + 1
    }

    private companion object {
        const val FOLDER_MIME = "application/vnd.google-apps.folder"
    }
}
