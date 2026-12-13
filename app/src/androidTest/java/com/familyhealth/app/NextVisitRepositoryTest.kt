package com.familyhealth.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class NextVisitRepositoryTest {
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var personId: String
    private lateinit var otherPersonId: String
    private val instant = Instant.parse("2026-09-16T09:00:00Z")
    private val stamp = AuditStamp(instant.toEpochMilli(), instant.toEpochMilli(), "test", "Test device")

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "test", "Test device", clock = Clock.fixed(instant, ZoneOffset.UTC))
        repository.initialize()
        val people = repository.healthState.first().people
        personId = people[0].id
        otherPersonId = people[1].id
    }

    @After fun close() = database.close()

    @Test fun rescheduleReplacesActiveRemindersAndPersistsQuestions() = runBlocking {
        repository.upsertAppointment(Appointment("target", personId, date = "2026-10-14", audit = stamp))
        repository.upsertOrder(MedicalOrder("order", "target", personId, OrderKind.LAB_TEST, "LFT", "LFT", audit = stamp))
        repository.saveAppointmentQuestions("target", listOf("  Can I travel? ", "can i travel?", ""))
        repository.rescheduleAppointment("target", "2026-10-21", true)
        repository.rescheduleAppointment("target", "2026-10-21", true)

        val state = repository.healthState.first()
        val appointment = state.appointments.single { it.id == "target" }
        assertEquals("2026-10-21", appointment.date)
        assertTrue(appointment.dateApproximate)
        assertEquals(listOf("Can I travel?"), appointment.questions)
        val active = state.reminders.filter { it.refId == "target" && it.state == ReminderState.SCHEDULED }
        assertEquals(active.map { it.kind }.distinct().size, active.size)
        assertTrue(state.reminders.any { it.refId == "target" && it.state == ReminderState.DISMISSED })
    }

    @Test fun rejectsCrossPatientOrderAndCopiesPreviousOrdersOnceWithResetState() = runBlocking {
        repository.upsertAppointment(Appointment("previous", personId, date = "2026-09-10", audit = stamp))
        repository.upsertOrder(
            MedicalOrder(
                "old", "previous", personId, OrderKind.LAB_TEST, "LIPID", "Lipid profile", status = OrderStatus.SKIPPED,
                bookedFor = "2026-09-08", fulfilledByDocumentId = null, fulfilledAt = instant.toEpochMilli(), audit = stamp, skipReason = "Already done",
            ),
        )
        repository.upsertAppointment(Appointment("empty-previous", personId, date = "2026-10-01", audit = stamp))
        repository.upsertAppointment(Appointment("target", personId, date = "2026-10-14", audit = stamp))
        assertTrue(runCatching {
            repository.upsertOrder(MedicalOrder("wrong-owner", "target", otherPersonId, OrderKind.NOTE, freeText = "Bring notes", audit = stamp))
        }.isFailure)

        assertEquals(1, repository.copyPreviousAppointmentOrders("target"))
        assertEquals(0, repository.copyPreviousAppointmentOrders("target"))
        val copied = repository.healthState.first().pendingOrders.single { it.appointmentId == "target" }
        assertEquals(OrderStatus.PENDING, copied.status)
        assertNull(copied.bookedFor)
        assertNull(copied.fulfilledAt)
        assertNull(copied.fulfilledByDocumentId)
        assertNull(copied.skipReason)
        assertTrue(copied.fasting)
    }

    @Test fun skipReasonAndBookedDateAreDurableAndStatusRulesAreValidated() = runBlocking {
        repository.upsertAppointment(Appointment("target", personId, date = "2026-10-14", audit = stamp))
        repository.upsertOrder(MedicalOrder("order", "target", personId, OrderKind.LAB_TEST, "CBC", "CBC", audit = stamp))
        assertTrue(runCatching { repository.setOrderStatus("order", OrderStatus.BOOKED) }.isFailure)
        assertTrue(runCatching { repository.setOrderStatus("order", OrderStatus.SKIPPED) }.isFailure)

        repository.setOrderStatus("order", OrderStatus.BOOKED, bookedFor = "2026-10-06")
        assertEquals("2026-10-06", repository.healthState.first().pendingOrders.single { it.id == "order" }.bookedFor)
        repository.setOrderStatus("order", OrderStatus.SKIPPED, skipReason = "Doctor advised")
        val skipped = repository.healthState.first().pendingOrders.single { it.id == "order" }
        assertEquals(OrderStatus.SKIPPED, skipped.status)
        assertEquals("Doctor advised", skipped.skipReason)
    }

    @Test fun questionsAndSkipReasonSurviveDiskReopen() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val name = "next-visit-${UUID.randomUUID()}.db"
        context.deleteDatabase(name)
        var diskDatabase: HealthDatabase? = null
        try {
            val opened = TestDatabases.onDisk(context, name).build()
            diskDatabase = opened
            var diskRepository = RoomHealthRepository(context, opened, "test", "Test device", clock = Clock.fixed(instant, ZoneOffset.UTC))
            diskRepository.initialize()
            val diskPersonId = diskRepository.healthState.first().people.first().id
            diskRepository.upsertAppointment(Appointment("disk-appointment", diskPersonId, date = "2026-11-20", notes = "Keep this note", audit = stamp))
            diskRepository.upsertOrder(MedicalOrder("disk-order", "disk-appointment", diskPersonId, OrderKind.LAB_TEST, "CBC", "CBC as ordered", audit = stamp))
            diskRepository.saveAppointmentQuestions("disk-appointment", listOf("What should I bring?"))
            diskRepository.setOrderStatus("disk-order", OrderStatus.SKIPPED, skipReason = "Doctor advised waiting")
            opened.close()

            val reopened = TestDatabases.onDisk(context, name).build()
            diskDatabase = reopened
            diskRepository = RoomHealthRepository(context, reopened, "test", "Test device", clock = Clock.fixed(instant, ZoneOffset.UTC))
            val state = diskRepository.healthState.first()
            val appointment = state.appointments.single { it.id == "disk-appointment" }
            val order = state.pendingOrders.single { it.id == "disk-order" }
            assertEquals("2026-11-20", appointment.date)
            assertEquals("Keep this note", appointment.notes)
            assertEquals(listOf("What should I bring?"), appointment.questions)
            assertEquals("CBC", order.labTestCode)
            assertEquals("CBC as ordered", order.freeText)
            assertEquals(OrderStatus.SKIPPED, order.status)
            assertEquals("Doctor advised waiting", order.skipReason)
        } finally {
            diskDatabase?.close()
            context.deleteDatabase(name)
        }
    }
}
