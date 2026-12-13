package com.familyhealth.app

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.room.Room
import androidx.room.RoomDatabase
import com.familyhealth.app.data.local.HealthDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.rules.ExternalResource
import java.io.ByteArrayOutputStream

/**
 * Test databases open the way production does: SQLCipher (platform SQLite lacks the FTS5 module that
 * documents_fts needs) plus the callback that ensures documents_fts on open.
 */
internal object TestDatabases {
    private val key = "instrumented-test".toByteArray()

    private fun factory(): SupportOpenHelperFactory {
        System.loadLibrary("sqlcipher")
        return SupportOpenHelperFactory(key, null, false)
    }

    fun inMemory(context: Context): RoomDatabase.Builder<HealthDatabase> =
        Room.inMemoryDatabaseBuilder(context, HealthDatabase::class.java)
            .openHelperFactory(factory())
            .addCallback(HealthDatabase.SEARCH_INDEX_CALLBACK)

    fun onDisk(context: Context, name: String): RoomDatabase.Builder<HealthDatabase> =
        Room.databaseBuilder(context, HealthDatabase::class.java, name)
            .openHelperFactory(factory())
            .addCallback(HealthDatabase.SEARCH_INDEX_CALLBACK)
}

/**
 * Closes a compose test's database only after the compose rule has disposed the screen. Order this rule
 * outside the compose rule (`order = 0` vs `1`): closing in `@After` raced with repository transactions
 * still running for the composed screen ("no current transaction").
 */
internal fun closeAfterComposition(database: () -> HealthDatabase): ExternalResource = object : ExternalResource() {
    override fun after() {
        runCatching(database).getOrNull()?.close()
    }
}

/** A real one-page PDF that PdfRenderer can open; the label keeps content hashes distinct. */
internal fun testPdf(label: String): ByteArray {
    val pdf = PdfDocument()
    try {
        val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        page.canvas.drawText(label, 36f, 60f, Paint().apply { textSize = 16f; color = Color.BLACK })
        pdf.finishPage(page)
        return ByteArrayOutputStream().use { output -> pdf.writeTo(output); output.toByteArray() }
    } finally {
        pdf.close()
    }
}
