package ru.nasmenu.core

import app.cash.sqldelight.db.SqlDriver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.nasmenu.core.db.NaSmenuDb
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Доступ к базе. Все изменения идут через [write]: общий замок процесса + транзакция SQLite.
 * Так проверка («есть ли свободное место») и запись выполняются атомарно, даже если
 * интерфейс и фоновая задача обращаются к базе одновременно. Ошибка внутри блока
 * откатывает транзакцию целиком.
 */
class Store(driver: SqlDriver) {
    val db = NaSmenuDb(driver)
    private val lock = ReentrantLock()
    private val _version = MutableStateFlow(0L)

    /** Растёт после каждой завершённой записи — экраны подписываются и перечитывают данные. */
    val version: StateFlow<Long> = _version.asStateFlow()

    fun <T> write(block: () -> T): T = lock.withLock {
        val outermost = lock.holdCount == 1
        val result = db.transactionWithResult { block() }
        if (outermost) _version.value += 1
        result
    }

    fun <T> read(block: () -> T): T = lock.withLock { block() }

    /** Число строк, изменённых последним запросом. Только внутри [write]. */
    internal fun changes(): Long = db.utilQueries.changes().executeAsOne()

    /** id последней вставленной строки. Только внутри [write]. */
    internal fun lastId(): Long = db.utilQueries.lastInsertRowId().executeAsOne()

    companion object {
        fun create(driver: SqlDriver): Store {
            NaSmenuDb.Schema.create(driver)
            return Store(driver)
        }
    }
}
