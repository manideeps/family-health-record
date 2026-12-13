package com.familyhealth.app.integration.documents

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.familyhealth.app.domain.model.DocumentPage
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** A page edit needs page images that are not on this phone. The message is shown as it is. */
class MissingPageFilesException : IllegalStateException("Page images are on the other phone. Open the original to view it.")

/** Rebuilds document originals from page files. Page bytes live under documents/{id}/pages/. */
class DocumentPageCompositor(private val filesRoot: File) {

    fun pagesDirectory(documentId: String): File {
        require(documentId.matches(ID_PATTERN))
        return File(filesRoot, "documents/$documentId/pages")
    }

    fun initializeFromOriginal(
        documentId: String,
        originalFile: File,
        mimeType: String,
        idGenerator: () -> String,
        auditFactory: () -> com.familyhealth.app.domain.model.AuditStamp,
    ): List<DocumentPage> {
        require(originalFile.isFile)
        val directory = pagesDirectory(documentId).apply { mkdirs() }
        return when (mimeType.lowercase()) {
            PDF_MIME -> extractPdfPages(documentId, originalFile, directory, idGenerator, auditFactory)
            else -> listOf(storeImagePage(documentId, originalFile, directory, idGenerator, auditFactory, pageIndex = 0))
        }
    }

    fun rebuildOriginal(
        documentId: String,
        pages: List<DocumentPage>,
        targetOriginal: File,
    ): RebuiltOriginal {
        val ordered = pages.sortedBy { it.pageIndex }
        require(ordered.isNotEmpty())
        requirePageFiles(ordered)
        val directory = pagesDirectory(documentId)
        directory.mkdirs()
        return if (ordered.size == 1 && !ordered.single().localPath.endsWith(".jpg", ignoreCase = true)) {
            val source = File(ordered.single().localPath)
            copyAtomically(source, targetOriginal)
            val mime = when (source.extension.lowercase()) {
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                else -> "application/octet-stream"
            }
            RebuiltOriginal(pageCount = 1, mimeType = mime, bytes = targetOriginal.readBytes())
        } else {
            PDDocument().use { output ->
                ordered.forEach { page ->
                    val file = File(page.localPath)
                    when (file.extension.lowercase()) {
                        "jpg", "jpeg", "png" -> addImagePage(output, file)
                        "pdf" -> appendPdfPages(output, file)
                        else -> error("Unsupported page file ${file.name}")
                    }
                }
                targetOriginal.parentFile?.mkdirs()
                output.save(targetOriginal)
            }
            RebuiltOriginal(pageCount = ordered.size, mimeType = PDF_MIME, bytes = targetOriginal.readBytes())
        }
    }

    fun storeIncomingPage(
        documentId: String,
        pageIndex: Int,
        bytes: ByteArray,
        mimeType: String,
        idGenerator: () -> String,
        auditFactory: () -> com.familyhealth.app.domain.model.AuditStamp,
    ): DocumentPage {
        require(bytes.isNotEmpty())
        val directory = pagesDirectory(documentId).apply { mkdirs() }
        val extension = when (mimeType.lowercase()) {
            "image/png" -> "png"
            "image/jpeg", "image/jpg" -> "jpg"
            PDF_MIME -> "pdf"
            else -> error("Unsupported page mime type $mimeType")
        }
        val pageId = idGenerator()
        val target = File(directory, "$pageId.$extension")
        writeAtomically(target, bytes)
        val bounds = decodeBounds(target)
        return DocumentPage(
            id = pageId,
            documentId = documentId,
            pageIndex = pageIndex,
            localPath = target.absolutePath,
            width = bounds.first,
            height = bounds.second,
            rotation = 0,
            audit = auditFactory(),
        )
    }

    fun copyPageToDocument(
        sourcePage: DocumentPage,
        targetDocumentId: String,
        pageIndex: Int,
        idGenerator: () -> String,
        auditFactory: () -> com.familyhealth.app.domain.model.AuditStamp,
    ): DocumentPage {
        requirePageFiles(listOf(sourcePage))
        val source = File(sourcePage.localPath)
        val pageId = idGenerator()
        val target = File(pagesDirectory(targetDocumentId).apply { mkdirs() }, "$pageId.${source.extension}")
        copyAtomically(source, target)
        val bounds = decodeBounds(target)
        return sourcePage.copy(
            id = pageId,
            documentId = targetDocumentId,
            pageIndex = pageIndex,
            localPath = target.absolutePath,
            width = bounds.first,
            height = bounds.second,
            audit = auditFactory(),
        )
    }

    private fun extractPdfPages(
        documentId: String,
        source: File,
        directory: File,
        idGenerator: () -> String,
        auditFactory: () -> com.familyhealth.app.domain.model.AuditStamp,
    ): List<DocumentPage> {
        val descriptor = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY)
        return PdfRenderer(descriptor).use { renderer ->
            buildList {
                for (index in 0 until renderer.pageCount) {
                    val pageId = idGenerator()
                    val target = File(directory, "$pageId.jpg")
                    renderer.openPage(index).use { page ->
                        val scale = TARGET_LONG_EDGE.toFloat() / max(page.width, page.height).coerceAtLeast(1)
                        val width = (page.width * scale).roundToInt().coerceAtLeast(1)
                        val height = (page.height * scale).roundToInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        try {
                            bitmap.eraseColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            FileOutputStream(target).use { stream ->
                                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)
                                stream.fd.sync()
                            }
                        } finally {
                            bitmap.recycle()
                        }
                        add(
                            DocumentPage(
                                id = pageId,
                                documentId = documentId,
                                pageIndex = index,
                                localPath = target.absolutePath,
                                width = width,
                                height = height,
                                rotation = 0,
                                audit = auditFactory(),
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun storeImagePage(
        documentId: String,
        source: File,
        directory: File,
        idGenerator: () -> String,
        auditFactory: () -> com.familyhealth.app.domain.model.AuditStamp,
        pageIndex: Int,
    ): DocumentPage {
        val pageId = idGenerator()
        val extension = when (source.extension.lowercase()) {
            "png" -> "png"
            else -> "jpg"
        }
        val target = File(directory, "$pageId.$extension")
        copyAtomically(source, target)
        val bounds = decodeBounds(target)
        return DocumentPage(
            id = pageId,
            documentId = documentId,
            pageIndex = pageIndex,
            localPath = target.absolutePath,
            width = bounds.first,
            height = bounds.second,
            rotation = 0,
            audit = auditFactory(),
        )
    }

    private fun addImagePage(output: PDDocument, source: File) {
        val bitmap = decodeDisplayBitmap(source)
        try {
            val pageSize = fitPage(bitmap.width, bitmap.height)
            val page = PDPage(pageSize)
            output.addPage(page)
            PDPageContentStream(output, page).use { stream ->
                val image = when (source.extension.lowercase()) {
                    "png" -> LosslessFactory.createFromImage(output, bitmap)
                    else -> JPEGFactory.createFromImage(output, bitmap, JPEG_QUALITY / 100f)
                }
                stream.drawImage(image, 0f, 0f, pageSize.width, pageSize.height)
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun appendPdfPages(output: PDDocument, source: File) {
        PDDocument.load(source).use { input ->
            for (index in 0 until input.numberOfPages) {
                output.importPage(input.getPage(index))
            }
        }
    }

    private fun decodeBounds(source: File): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, options)
        if (options.outWidth > 0 && options.outHeight > 0) return options.outWidth to options.outHeight
        PDDocument.load(source).use { pdf ->
            val first = pdf.getPage(0)
            val box = first.mediaBox
            return box.width.toInt() to box.height.toInt()
        }
    }

    private fun decodeDisplayBitmap(source: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        var sampleSize = 1
        while (max(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > TARGET_LONG_EDGE * 2) {
            sampleSize *= 2
        }
        return BitmapFactory.decodeFile(
            source.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sampleSize },
        ) ?: error("Page image could not be decoded")
    }

    private fun fitPage(width: Int, height: Int): PDRectangle {
        val maxDimension = 1_440f
        val scale = (maxDimension / max(width, height)).coerceAtMost(1f)
        return PDRectangle(width * scale, height * scale)
    }

    private fun copyAtomically(source: File, target: File) {
        target.parentFile?.mkdirs()
        val temporary = File(target.parentFile, ".${target.name}.${System.nanoTime()}.tmp")
        source.inputStream().use { input -> temporary.outputStream().use { output -> input.copyTo(output); output.fd.sync() } }
        if (!temporary.renameTo(target)) {
            temporary.copyTo(target, overwrite = true)
            temporary.delete()
        }
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val temporary = File(target.parentFile, ".${target.name}.${System.nanoTime()}.tmp")
        FileOutputStream(temporary).use { stream ->
            stream.write(bytes)
            stream.fd.sync()
        }
        if (!temporary.renameTo(target)) {
            temporary.copyTo(target, overwrite = true)
            temporary.delete()
        }
    }

    /**
     * Page files are device-local (they never reach Drive), so a document that came from another phone has page rows without
     * files here. Page edits stop with [MissingPageFilesException] instead of failing halfway through a rebuild.
     */
    private fun requirePageFiles(pages: List<DocumentPage>) {
        if (pages.any { !File(it.localPath).isFile }) throw MissingPageFilesException()
    }

    data class RebuiltOriginal(val pageCount: Int, val mimeType: String, val bytes: ByteArray)

    private companion object {
        const val PDF_MIME = "application/pdf"
        const val TARGET_LONG_EDGE = 2_000
        const val JPEG_QUALITY = 85
        val ID_PATTERN = Regex("[A-Za-z0-9_-]{1,100}")
    }
}
