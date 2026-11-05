# Пуш-уведомления (FCM и RuStore Push)

Сервер дублирует пушем всё, что бот присылает в Telegram: запись на смену, отмену, напоминания, оплату,
документы, ответы поддержки. Аккаунт без Telegram получает только пуши.

## Firebase

1. В [консоли Firebase](https://console.firebase.google.com) создайте проект и добавьте Android-приложение
   `ru.nasmenu.app` (для отладочной сборки — ещё одно, `ru.nasmenu.app.debug`).
2. Плагин google-services не нужен: четыре значения из `google-services.json` уже прописаны в
   `app/build.gradle.kts` (проект `nasmenu-bf8e6`, приложение `ru.nasmenu.app`) — это публичные параметры
   клиента, не секреты. Переопределить можно секретами GitHub Actions или `-P` в Gradle:

| Секрет / переменная            | Gradle-свойство             | Откуда в `google-services.json`           |
|--------------------------------|-----------------------------|-------------------------------------------|
| `NASMENU_FIREBASE_APP_ID`      | `nasmenu.firebaseAppId`     | `client[].client_info.mobilesdk_app_id`   |
| `NASMENU_FIREBASE_API_KEY`     | `nasmenu.firebaseApiKey`    | `client[].api_key[].current_key`          |
| `NASMENU_FIREBASE_PROJECT_ID`  | `nasmenu.firebaseProjectId` | `project_info.project_id`                 |
| `NASMENU_FIREBASE_SENDER_ID`   | `nasmenu.firebaseSenderId`  | `project_info.project_number`             |
| `NASMENU_FIREBASE_DEBUG_APP_ID`| `nasmenu.firebaseDebugAppId`| `mobilesdk_app_id` приложения `ru.nasmenu.app.debug` |

   Отладочная сборка (`ru.nasmenu.app.debug`) получает пуши, только когда задан её `mobilesdk_app_id`.

3. На сервере: Project settings → Service accounts → Generate new private key, файл JSON положите в
   `./data/keys/` и укажите `FCM_SERVICE_ACCOUNT_PATH=/data/keys/<файл>.json`.

Без этих значений приложение собирается и работает как раньше, только без пушей.

## RuStore Push (телефоны без сервисов Google)

На Huawei/Honor и части телефонов для РФ нет сервисов Google — FCM там не работает. Для них приложение
умеет получать пуши через RuStore (нужно установленное приложение RuStore).

1. В [консоли RuStore](https://console.rustore.ru) откройте приложение → «Push-уведомления» → «Проекты»,
   создайте проект для `ru.nasmenu.app` и скопируйте **ID проекта** и **сервисный токен**.
2. Сборка с SDK RuStore — флаг и ID проекта (SDK скачивается из репозитория VK
   `artifactory-external.vkpartner.ru`, он доступен из РФ; без флага сборка от него не зависит):

| Секрет / переменная           | Gradle-свойство             | Что это                        |
|-------------------------------|-----------------------------|--------------------------------|
| `NASMENU_RUSTORE_PUSH=true`   | `nasmenu.rustorePush=true`  | подключить SDK RuStore Push     |
| `NASMENU_RUSTORE_PROJECT_ID`  | `nasmenu.rustoreProjectId`  | ID проекта push из консоли     |

```sh
gradle :app:bundleRelease -Pnasmenu.rustorePush=true -Pnasmenu.rustoreProjectId=<ID проекта>
```

3. На сервере: `RUSTORE_PROJECT_ID=<ID проекта>` и `RUSTORE_SERVICE_TOKEN=<сервисный токен>` в `.env`.

Без флага в сборке остаётся заглушка (`app/src/rustoreStub`), сервис RuStore в манифесте выключен.

## Как работает приложение

* Провайдер выбирается сам: если есть сервисы Google — FCM, иначе RuStore (в сборке с SDK). Токен уходит на сервер
  с `provider: "fcm"` или `"rustore"`; токен второго провайдера на том же телефоне не регистрируется, чтобы пуши не дублировались.

* После входа и при каждом запуске приложение получает токен и отправляет его `POST /api/v1/devices`;
  новый токен от FCM или RuStore уходит сразу. При выходе — `DELETE /api/v1/devices/{token}`.
* Android 13+: разрешение на уведомления спрашивается один раз после входа; включить позже — «Профиль» → «Уведомления».
* Канал «События» (важность высокая). В фоне уведомление показывает система (или SDK RuStore), в открытом
  приложении — сервисы `SmenaMessagingService` / `RuStorePushService`, заодно обновляются счётчики
  (ответы поддержки, акты на подпись).
