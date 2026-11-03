package ru.nasmenu.core

import kotlinx.coroutines.test.runTest
import ru.nasmenu.core.demo.DemoApi
import ru.nasmenu.core.domain.CrashQueue
import ru.nasmenu.core.domain.CrashReports
import ru.nasmenu.core.model.CrashKind
import ru.nasmenu.core.model.CrashReport
import ru.nasmenu.core.model.SessionToken
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.HttpRequest
import ru.nasmenu.core.net.HttpResponse
import ru.nasmenu.core.net.HttpTransport
import ru.nasmenu.core.net.MemoryTokenStore
import ru.nasmenu.core.net.SmenaClient
import java.nio.file.Files
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CrashTest {
    private val at = 1_780_000_000_000L

    private fun report(title: String = "IllegalStateException: boom", occurredAt: Long = at) =
        CrashReport(title = title, stack = "java.lang.IllegalStateException: boom\n\tat A.b(A.kt:1)", appVersion = "1.0.0 (2)",
            occurredAt = occurredAt)

    @Test fun reportFromThrowableKeepsTypeMessageAndCause() {
        val error = RuntimeException("Не удалось открыть смену", IllegalArgumentException("id=42"))
        val report = CrashReports.fromThrowable(error, "1.0.0 (2)", "Android 14 (API 34)", "Xiaomi 23053RN02Y", at, thread = "main")
        assertEquals(CrashKind.CRASH, report.kind)
        assertEquals("java.lang.RuntimeException: Не удалось открыть смену", report.title)
        assertTrue(report.stack.startsWith("Thread: main\njava.lang.RuntimeException"))
        assertTrue(report.stack.contains("Caused by: java.lang.IllegalArgumentException: id=42"))
        assertEquals("android", report.platform)
        assertEquals(at, report.occurredAt)
    }

    @Test fun longStackIsTrimmedInTheMiddle() {
        val stack = "HEAD" + "x".repeat(100_000) + "TAIL"
        val trimmed = CrashReports.trimStack(stack)
        assertEquals(CrashReports.STACK_MAX, trimmed.length)
        assertTrue(trimmed.startsWith("HEAD"))
        assertTrue(trimmed.endsWith("TAIL"))
        assertTrue(trimmed.contains("\n…\n"))
        assertEquals("short", CrashReports.trimStack("short"))
    }

    @Test fun exitReportsHaveReadableTitles() {
        val anr = CrashReports.fromExit(CrashKind.ANR, "Input dispatching timed out", "\"main\" prio=5\n  at A.b", "1.0", "Android 12", "Pixel", at)
        assertEquals("ANR: Input dispatching timed out", anr.title)
        assertEquals(CrashKind.ANR, anr.kind)
        val native = CrashReports.fromExit(CrashKind.NATIVE, "", "", "1.0", "Android 12", "Pixel", at)
        assertEquals("Нативное падение: signal", native.title)
    }

    @Test fun queueStoresSendsAndDropsRejected() = runTest {
        val dir = Files.createTempDirectory("crashes").toFile()
        val queue = CrashQueue(dir, maxFiles = 3)
        repeat(5) { queue.save(report("crash $it", at + it)) }
        assertEquals(3, queue.size) // хранятся последние
        java.io.File(dir, "crash-broken.json").writeText("{не json")
        val titles = queue.pending(at + 10).map { it.second.title }
        assertEquals(listOf("crash 2", "crash 3", "crash 4"), titles)
        assertEquals(3, queue.size) // битый файл удалён

        // Нет связи — всё остаётся до следующего запуска.
        assertEquals(0, queue.flush(at + 10) { throw ApiError.Transport("offline") })
        assertEquals(3, queue.size)
        // 5xx — тоже ждём; 422 — сервер отверг, повторять бессмысленно.
        assertEquals(0, queue.flush(at + 10) { throw ApiError.Server(503, "unavailable", "") })
        assertEquals(3, queue.size)
        var calls = 0
        val sent = queue.flush(at + 10) { r ->
            calls++
            if (r.title == "crash 2") throw ApiError.Server(422, "validation_failed", "")
        }
        assertEquals(3, calls)
        assertEquals(2, sent)
        assertEquals(0, queue.size)
        dir.deleteRecursively()
    }

    @Test fun oldReportsAreDiscarded() = runTest {
        val dir = Files.createTempDirectory("crashes").toFile()
        val queue = CrashQueue(dir, maxAgeMs = 1_000)
        queue.save(report(occurredAt = at))
        assertTrue(queue.pending(at + 5_000).isEmpty())
        assertEquals(0, queue.size)
        dir.deleteRecursively()
    }

    @Test fun clientSendsCrashWithSessionOrAnonymously() = runTest {
        val seen = mutableListOf<HttpRequest>()
        val transport = HttpTransport { request ->
            seen += request
            HttpResponse(201, """{"data":{"id":12,"new":true}}""".toByteArray())
        }
        val token = SessionToken("t", expiresAt = Instant.now().plus(1, ChronoUnit.DAYS), userId = 1)
        val signedIn = SmenaClient("https://api.example.ru", MemoryTokenStore(token), transport = transport)
        val ack = signedIn.reportCrash(report())
        assertEquals(12, ack.id)
        assertTrue(ack.new)
        assertEquals("POST", seen[0].method)
        assertTrue(seen[0].url.endsWith("/api/v1/crashes"))
        assertEquals("Bearer t", seen[0].headers["Authorization"])
        val body = seen[0].body!!.toString(Charsets.UTF_8)
        assertTrue(body.contains("\"platform\":\"android\""))
        assertTrue(body.contains("\"kind\":\"crash\""))
        assertTrue(body.contains("\"app_version\":\"1.0.0 (2)\""))
        assertFalse(body.contains("occurred_at"))

        val anonymous = SmenaClient("https://api.example.ru", MemoryTokenStore(null), transport = transport)
        anonymous.reportCrash(report())
        assertNull(seen[1].headers["Authorization"])
    }

    @Test fun demoIgnoresCrashes() = runTest {
        assertEquals(0, DemoApi().reportCrash(report()).id)
    }
}
