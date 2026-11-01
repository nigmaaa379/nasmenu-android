package ru.nasmenu.core

import kotlinx.coroutines.test.runTest
import ru.nasmenu.core.demo.DemoApi
import ru.nasmenu.core.domain.BookingActions
import ru.nasmenu.core.domain.CheckInWindow
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.CheckInProof
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.WorkerRegistration
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.BookingScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DemoApiTest {
    @Test fun metaHasRegions() = runTest {
        val meta = DemoApi().meta()
        assertEquals(listOf("Крым", "ДНР", "ЛНР"), meta.regions.map { it.name })
        assertEquals("nasmenu_bot", meta.botUsername)
    }

    @Test fun registrationFlow() = runTest {
        val api = DemoApi()
        assertFailsWith<ApiError> { api.me() }
        api.pollLogin("demo", "demo")
        val me = api.me()
        assertEquals(false, me.registered)
        val error = assertFailsWith<ApiError> {
            api.registerWorker(WorkerRegistration(consent = false, fullName = "А", birthDate = "2000-01-01",
                phone = "1", city = "Нигде", inn = "1"))
        }
        assertTrue(error.fieldErrors.keys.containsAll(listOf("consent", "full_name", "phone", "inn", "city")))
        val done = api.registerWorker(WorkerRegistration(consent = true, fullName = "Анна Смирнова",
            birthDate = "2000-04-12", phone = "+79781234567", city = "Ялта", inn = "500100732259"))
        assertTrue(done.registered)
        assertEquals("Ялта", done.profile?.city)
    }

    @Test fun workerCanCheckInWithCodeAndBook() = runTest {
        val api = DemoApi(registeredAs = Role.WORKER)
        val active = api.myBookings(BookingScope.ACTIVE, 50)
        assertEquals(2, active.size)
        val soon = active.first()
        assertTrue(BookingActions.of(soon, java.time.Instant.now()).checkIn is CheckInWindow.Open)
        assertFailsWith<ApiError> { api.checkIn(soon.id, CheckInProof.Code("0000")) }
        val feed = api.shifts("Симферополь", null, 20, 0)
        assertTrue(feed.items.isNotEmpty())
        val target = feed.items.first { it.freeSlots > 0 && it.startsAt > soon.shift.endsAt }
        val booked = api.book(target.id)
        assertEquals(BookingStatus.BOOKED, booked.status)
    }

    @Test fun employerRosterAndAdmin() = runTest {
        val api = DemoApi(registeredAs = Role.EMPLOYER)
        val shifts = api.myShifts(includePast = true)
        assertEquals(3, shifts.size)
        val running = shifts.first { it.startsAt < java.time.Instant.now() && it.endsAt > java.time.Instant.now() }
        val roster = api.roster(running.id)
        val present = roster.first { it.status == BookingStatus.CHECKED_IN }
        assertEquals(BookingStatus.COMPLETED, api.confirm(present.id).status)
        val stats = api.adminStats()
        assertTrue(stats.workers >= 5)
        assertTrue(api.pendingEmployers().isNotEmpty())
        assertTrue(api.pendingPayouts().count >= 1)
    }
}
