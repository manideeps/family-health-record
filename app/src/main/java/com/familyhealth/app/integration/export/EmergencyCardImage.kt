package com.familyhealth.app.integration.export

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.familyhealth.app.domain.logic.EmergencyCardSnapshot
import java.io.File
import java.io.FileOutputStream

/** Lock-screen-safe share image for emergency cards; intentionally shareable. */
object EmergencyCardImage {
    private const val WIDTH = 1080
    private const val PADDING = 48f

    fun render(snapshot: EmergencyCardSnapshot): Bitmap {
        val lines = buildList {
            add(snapshot.personName.uppercase())
            snapshot.bloodGroupLine?.let { add(it) }
            if (snapshot.allergyLines.isNotEmpty()) {
                add("")
                add("ALLERGIES")
                addAll(snapshot.allergyLines)
            }
            if (snapshot.conditionLines.isNotEmpty()) {
                add("")
                add("CONDITIONS")
                addAll(snapshot.conditionLines)
            }
            if (snapshot.medicineLines.isNotEmpty()) {
                add("")
                add("CURRENT MEDICINES")
                addAll(snapshot.medicineLines)
            }
            if (snapshot.doctorLines.isNotEmpty()) {
                add("")
                add("DOCTORS")
                addAll(snapshot.doctorLines)
            }
            snapshot.insuranceLine?.let {
                add("")
                add("INSURANCE")
                add(it)
            }
            if (snapshot.contactLines.isNotEmpty()) {
                add("")
                add("EMERGENCY CONTACTS")
                addAll(snapshot.contactLines)
            }
            snapshot.extraNotes?.let {
                add("")
                add("NOTES")
                add(it)
            }
            snapshot.demoLabel?.let { add(""); add(it) }
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 52f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 36f }
        val lineHeight = 52f
        val height = (PADDING * 2 + lines.size * lineHeight).toInt().coerceAtLeast(640)
        val bitmap = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xFFFFFFFF.toInt())
        var y = PADDING + 40f
        lines.forEach { line ->
            val paint = when {
                line == snapshot.personName.uppercase() -> titlePaint
                line.isBlank() -> return@forEach
                line == line.uppercase() && line.all { it.isUpperCase() || it == ' ' } -> headingPaint
                else -> bodyPaint
            }
            if (line.isNotBlank()) {
                canvas.drawText(line, PADDING, y, paint)
                y += lineHeight
            } else {
                y += lineHeight / 2
            }
        }
        return bitmap
    }

    fun write(context: Context, snapshot: EmergencyCardSnapshot): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "emergency-card-${snapshot.personName.filter(Char::isLetterOrDigit).ifBlank { "person" }}.png")
        FileOutputStream(file).use { out -> render(snapshot).compress(Bitmap.CompressFormat.PNG, 100, out) }
        return file
    }

    fun shareIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        return Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
            "Share emergency card",
        )
    }
}
