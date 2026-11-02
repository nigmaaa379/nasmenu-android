# Пуш-уведомления (FCM)

Сервер дублирует пушем всё, что бот присылает в Telegram: запись на смену, отмену, напоминания, оплату,
документы, ответы поддержки. Аккаунт без Telegram получает только пуши.

## Firebase

1. В [консоли Firebase](https://console.firebase.google.com) создайте проект и добавьте Android-приложение
   `ru.nasmenu.app` (для отладочной сборки — ещё одно, `ru.nasmenu.app.debug`).
2. Плагин google-services не нужен: из `google-services.json` возьмите четыре значения и передайте их сборке
   (секреты GitHub Actions или `-P` в Gradle):

| Секрет / переменная            | Gradle-свойство             | Откуда в `google-services.json`           |
|--------------------------------|-----------------------------|-------------------------------------------|
| `NASMENU_FIREBASE_APP_ID`      | `nasmenu.firebaseAppId`     | `client[].client_info.mobilesdk_app_id`   |
| `NASMENU_FIREBASE_API_KEY`     | `nasmenu.firebaseApiKey`    | `client[].api_key[].current_key`          |
| `NASMENU_FIREBASE_PROJECT_ID`  | `nasmenu.firebaseProjectId` | `project_info.project_id`                 |
| `NASMENU_FIREBASE_SENDER_ID`   | `nasmenu.firebaseSenderId`  | `project_info.project_number`             |

3. На сервере: Project settings → Service accounts → Generate new private key, файл JSON положите в
   `./data/keys/` и укажите `FCM_SERVICE_ACCOUNT_PATH=/data/keys/<файл>.json`.

Без этих значений приложение собирается и работает как раньше, только без пушей.

## Как работает приложение

* После входа и при каждом запуске приложение получает токен FCM и отправляет его `POST /api/v1/devices`;
  новый токен от FCM уходит сразу. При выходе — `DELETE /api/v1/devices/{token}`.
* Android 13+: разрешение на уведомления спрашивается один раз после входа; включить позже — «Профиль» → «Уведомления».
* Канал «События» (важность высокая). В фоне уведомление показывает система, в открытом приложении — сервис
  `SmenaMessagingService`, заодно обновляются счётчики (ответы поддержки, акты на подпись).
