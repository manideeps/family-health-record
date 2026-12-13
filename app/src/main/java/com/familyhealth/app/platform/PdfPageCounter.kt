package com.familyhealth.app.platform

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File

/** Counts the pages of a staged PDF so the document records its real page count. */
object PdfPageCounter {
    /** The page count of [file], or 1 when it cannot be opened (damaged, password protected) or reports no pages. */
    fun count(file: File): Int = try {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer -> renderer.pageCount }
        }.coerceAtLeast(1)
    } catch (_: Exception) {
        1
    }
}
