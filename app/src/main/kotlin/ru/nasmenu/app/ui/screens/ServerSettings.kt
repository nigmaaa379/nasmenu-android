package ru.nasmenu.app.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import ru.nasmenu.app.BuildConfig
import ru.nasmenu.app.env.AppEnvironment
import ru.nasmenu.app.feature.AppModel
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.FormField
import ru.nasmenu.app.ui.design.SText
import ru.nasmenu.app.ui.design.SmenaSheet
import ru.nasmenu.app.ui.design.SmenaTextField
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.Checked
import ru.nasmenu.core.domain.ServerAddress

/** Адрес сервера бота: свой сервер или локальный для разработки. */
@Composable
fun ServerSettingsSheet(app: AppModel, env: AppEnvironment, onDismiss: () -> Unit) {
    var draft by remember { mutableStateOf(env.serverUrl) }
    var issue by remember { mutableStateOf<String?>(null) }
    SmenaSheet("Сервер", onDismiss) { handle ->
        FormField("Адрес API", hint = "Сервер бота НаСмену, например https://api.nasmenu.ru", error = issue) {
            SmenaTextField(
                draft,
                onValueChange = {
                    draft = it
                    issue = null
                },
                placeholder = "https://",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false, imeAction = ImeAction.Done),
            )
        }
        SText("Нужен HTTPS. HTTP разрешён только в локальной сети — для разработки, когда бот запущен на компьютере рядом.",
            TextRole.CAPTION, color = Theme.colors.inkSoft)
        AsyncButton("Подключиться", action = {
            when (val checked = ServerAddress.parse(draft, allowPrivateNetwork = BuildConfig.DEBUG)) {
                is Checked.Bad -> issue = checked.issue.message
                is Checked.Ok -> {
                    env.serverUrl = checked.value
                    handle.dismiss()
                    app.switchServer(env.makeClient(checked.value))
                }
            }
        }, kind = ButtonKind.INK, modifier = Modifier.fillMaxWidth())
        if (env.hasCustomServer) {
            AsyncButton("Вернуть адрес по умолчанию", action = {
                env.resetServer()
                handle.dismiss()
                app.switchServer(env.makeClient(AppEnvironment.defaultServer))
            }, kind = ButtonKind.OUTLINE, modifier = Modifier.fillMaxWidth())
        }
    }
}
