package ru.nasmenu.core.domain

import ru.nasmenu.core.model.CrashKind
import ru.nasmenu.core.model.CrashReport
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.SmenaJson
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/** Сборка отчёта о падении: короткий заголовок, стек с причинами, обрезка до лимитов сервера. */
object CrashReports {
    const val TITLE_MAX = 200
    const val MESSAGE_MAX = 2_000
    /** Сервер принимает до 48 КБ стека; оставляем запас на кириллицу в сообщениях. */
    const val STACK_MAX = 32_000

    fun fromThrowable(
        error: Throwable,
        appVersion: String,
        osVersion: String,
        device: String,
        occurredAt: Long,
        thread: String? = null,
    ): CrashReport {
        val root = generateSequence(error) { it.cause?.takeIf { cause -> cause !== it } }.last()
        val message = error.message.orEmpty().ifBlank { root.message.orEmpty() }
        val title = buildString {
            append(error.javaClass.name)
            if (message.isNotBlank()) append(": ").append(message.lineSequence().first())
        }
        val stack = buildString {
            if (!thread.isNullOrBlank()) append("Thread: ").append(thread).append('\n')
            append(error.stackTraceToString())
        }
        return CrashReport(
            kind = CrashKind.CRASH, title = title.take(TITLE_MAX), message = message.take(MESSAGE_MAX), stack = trimStack(stack),
            appVersion = appVersion.take(40), osVersion = osVersion.take(40), device = device.take(80), occurredAt = occurredAt,
        )
    }

    /** Сбой, о котором Android сообщил после перезапуска (ANR, нативное падение): описание системы и трасса потоков. */
    fun fromExit(
        kind: String,
        description: String,
        trace: String,
        appVersion: String,
        osVersion: String,
        device: String,
        occurredAt: Long,
    ): CrashReport {
        val title = when (kind) {
            CrashKind.ANR -> "ANR: " + description.ifBlank { "приложение не отвечало" }
            CrashKind.NATIVE -> "Нативное падение: " + description.ifBlank { "signal" }
            else -> description.ifBlank { "Падение" }
        }
        return CrashReport(
            kind = kind, title = title.lineSequence().first().take(TITLE_MAX), message = description.take(MESSAGE_MAX),
            stack = trimStack(trace), appVersion = appVersion.take(40), osVersion = osVersion.take(40), device = device.take(80),
            occurredAt = occurredAt,
        )
    }

    /** Начало стека важнее (место падения), конец — причины; середину выбрасываем. */
    fun trimStack(stack: String, max: Int = STACK_MAX): String {
        if (stack.length <= max) return stack
        val marker = "\n…\n"
        val head = (max * 3) / 4
        val tail = max - head - marker.length
        return stack.take(head) + marker + stack.takeLast(tail)
    }
}

/**
 * Очередь отчётов в папке приложения: файл на отчёт, запись синхронная (процесс сейчас упадёт).
 * Хранится не больше [maxFiles] отчётов и не дольше [maxAgeMs].
 */
class CrashQueue(
    private val dir: File,
    private val maxFiles: Int = 20,
    private val maxAgeMs: Long = 14L * 24 * 3600 * 1000,
) {
    fun save(report: CrashReport): File? = try {
        dir.mkdirs()
        val name = "crash-${report.occurredAt}-${(report.title.hashCode().toLong() and 0xffffffffL)}.json"
        val file = File(dir, name)
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(SmenaJson.json.encodeToString(CrashReport.serializer(), report))
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText())
            tmp.delete()
        }
        trim()
        file
    } catch (e: Exception) {
        null
    }

    /** Отчёты по порядку; битые и слишком старые удаляются. */
    fun pending(now: Long): List<Pair<File, CrashReport>> {
        val files = dir.listFiles { f -> f.isFile && f.name.startsWith("crash-") && f.name.endsWith(".json") }.orEmpty()
            .sortedBy { it.name }
        return files.mapNotNull { file ->
            val report = try {
                SmenaJson.json.decodeFromString(CrashReport.serializer(), file.readText())
            } catch (e: Exception) {
                null
            }
            if (report == null || (report.occurredAt > 0 && now - report.occurredAt > maxAgeMs)) {
                file.delete()
                null
            } else {
                file to report
            }
        }
    }

    val size: Int get() = dir.listFiles { f -> f.name.startsWith("crash-") && f.name.endsWith(".json") }?.size ?: 0

    /**
     * Отправить накопленное. Отчёт удаляется, когда сервер его принял или отверг (4xx — повторять бессмысленно);
     * при отсутствии связи, 429 и 5xx отправка прерывается до следующего запуска. Возвращает число отправленных.
     */
    suspend fun flush(now: Long, send: suspend (CrashReport) -> Unit): Int {
        var sent = 0
        for ((file, report) in pending(now)) {
            try {
                send(report)
                sent++
                file.delete()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiError.Server) {
                if (e.httpStatus == 429 || e.httpStatus >= 500) break
                file.delete()
            } catch (e: Exception) {
                break
            }
        }
        return sent
    }

    private fun trim() {
        val files = dir.listFiles { f -> f.name.startsWith("crash-") && f.name.endsWith(".json") }.orEmpty().sortedBy { it.name }
        files.dropLast(maxFiles).forEach { it.delete() }
    }
}
