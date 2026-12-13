package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DocumentPage
import com.familyhealth.app.domain.model.HealthDocument
import java.io.File

/**
 * What a phone can do with a document whose files may be on another phone (SYNC-PLAN W6). Path strings are identical on
 * every phone, so presence is decided by `isFile`, never by a path being non-null.
 */
object DocumentFileAvailability {
    sealed interface PageEditing {
        data object Available : PageEditing

        /** Page images never reach Drive, so a document captured on another phone has page rows with no files here. */
        data object PageImagesOnOtherPhone : PageEditing
    }

    /**
     * Reorder, split and add rebuild the original from the page files. They are allowed only when every page file is here,
     * or, for a document with no page rows yet, when the original is (the pages are then rendered from it).
     */
    fun pageEditing(
        document: HealthDocument,
        pages: List<DocumentPage>,
        isFile: (String) -> Boolean = { File(it).isFile },
    ): PageEditing {
        val present = if (pages.isEmpty()) isFile(document.originalLocalPath) else pages.all { isFile(it.localPath) }
        return if (present) PageEditing.Available else PageEditing.PageImagesOnOtherPhone
    }
}
