package com.familyhealth.app

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.platform.PendingCaptureStore
import com.familyhealth.app.domain.model.CaptureMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class CaptureDurabilityTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun stagedCaptureIsRecoverableAfterStoreRecreation() = runBlocking {
        val source = File(context.cacheDir, "durability-fixture.pdf").apply { writeBytes("%PDF-1.4\noriginal bytes".toByteArray()) }
        val store = PendingCaptureStore(context)
        val capture = store.stage(Uri.fromFile(source), "FILE_PICKER", captureMode = CaptureMode("mother", true, "delivery"))
        source.delete()
        val recovered = PendingCaptureStore(context).pending().first { it.id == capture.id }
        assertEquals("%PDF-1.4\noriginal bytes", File(recovered.path).readText())
        assertEquals("application/pdf", recovered.mime)
        assertEquals(CaptureMode("mother", true, "delivery"), recovered.captureMode)
        store.complete(recovered)
        assertFalse(PendingCaptureStore(context).pending().any { it.id == capture.id })
    }

    @Test fun emptyCaptureIsRejectedWithoutCreatingPendingRecord() = runBlocking {
        val source = File(context.cacheDir, "empty.pdf").apply { writeBytes(byteArrayOf()) }
        val before = PendingCaptureStore(context).pending().map { it.id }
        val failure = runCatching { PendingCaptureStore(context).stage(Uri.fromFile(source), "FILE_PICKER") }
        assertTrue(failure.isFailure)
        assertEquals(before, PendingCaptureStore(context).pending().map { it.id })
        source.delete()
        Unit
    }
}
