package ru.nasmenu.app.ui

import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.nasmenu.app.AppContainer
import ru.nasmenu.core.DomainError
import ru.nasmenu.core.Field

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer не передан") }
val LocalSnackbar = compositionLocalOf { SnackbarHostState() }

/** Загружаемое значение экрана. */
sealed interface Ui<out T> {
    data object Loading : Ui<Nothing>
    data class Ready<T>(val value: T) : Ui<T>
    data class Failed(val message: String) : Ui<Nothing>
}

/**
 * Общая основа экранов: данные перечитываются при каждом изменении базы, действия
 * выполняются в фоне, ошибки бизнес-правил показываются текстом из ядра.
 */
abstract class BaseVm(protected val c: AppContainer) : ViewModel() {
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _fieldErrors = MutableStateFlow<Map<Field, String>>(emptyMap())

    /** Ошибки, привязанные к полям формы (из [DomainError.field]). */
    val fieldErrors: StateFlow<Map<Field, String>> = _fieldErrors.asStateFlow()

    protected val app get() = c.app

    protected fun <T> observe(load: () -> T): StateFlow<Ui<T>> =
        c.refresh
            .map {
                try {
                    Ui.Ready(load())
                } catch (e: DomainError) {
                    Ui.Failed(e.message ?: "Ошибка")
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.e("NaSmenu", "Load failed", e)
                    Ui.Failed("Не удалось загрузить данные. Попробуйте ещё раз.")
                }
            }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Ui.Loading)

    /** То же, что [observe], но данные зависят ещё и от параметра экрана (фильтр, поиск). */
    protected fun <K, T> observe(key: Flow<K>, load: (K) -> T): StateFlow<Ui<T>> =
        combine(c.refresh, key) { _, k -> k }
            .map {
                try {
                    Ui.Ready(load(it))
                } catch (e: DomainError) {
                    Ui.Failed(e.message ?: "Ошибка")
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.e("NaSmenu", "Load failed", e)
                    Ui.Failed("Не удалось загрузить данные. Попробуйте ещё раз.")
                }
            }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Ui.Loading)

    fun clearFieldError(field: Field) {
        if (field in _fieldErrors.value) _fieldErrors.value -= field
    }

    fun say(message: String) {
        _messages.tryEmit(message)
    }

    /** Действие пользователя: выполняется в фоне, при ошибке правило показывается сообщением или у поля. */
    protected fun <T> act(success: String? = null, onSuccess: (T) -> Unit = {}, block: () -> T) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                val result = withContext(Dispatchers.IO) { block() }
                _fieldErrors.value = emptyMap()
                success?.let { _messages.emit(it) }
                onSuccess(result)
            } catch (e: DomainError) {
                val field = e.field
                if (field != null) _fieldErrors.value = mapOf(field to (e.message ?: "Ошибка"))
                _messages.emit(e.message ?: "Ошибка")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Непредвиденный сбой не должен ронять приложение: пишем в лог и говорим по-человечески.
                android.util.Log.e("NaSmenu", "Action failed", e)
                _messages.emit("Не получилось выполнить действие. Попробуйте ещё раз.")
            } finally {
                _busy.value = false
            }
        }
    }
}

/** Показывает сообщения экрана во всплывающей плашке. */
@Composable
fun Messages(vm: BaseVm, snackbar: SnackbarHostState) {
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }
}

/** ViewModel экрана с доступом к контейнеру. [key] различает экземпляры (например, по id смены). */
@Composable
inline fun <reified VM : ViewModel> rememberVm(key: String? = null, crossinline create: (AppContainer) -> VM): VM {
    val c = LocalContainer.current
    return androidx.lifecycle.viewmodel.compose.viewModel(key = key) { create(c) }
}

/** Отрисовка загружаемого состояния: индикатор, ошибка или содержимое. */
@Composable
fun <T> UiContent(state: Ui<T>, content: @Composable (T) -> Unit) {
    when (state) {
        Ui.Loading -> ru.nasmenu.app.ui.components.Loading()
        is Ui.Failed -> ru.nasmenu.app.ui.components.EmptyState(
            androidx.compose.material.icons.Icons.Outlined.ErrorOutline, "Не удалось открыть", state.message,
        )
        is Ui.Ready -> content(state.value)
    }
}
