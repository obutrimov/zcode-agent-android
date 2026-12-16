# ZCode agent

**English**

Unofficial Android app that opens the ZCode Remote web client on a phone. ZCode Remote is remote control for ZCode: the computer running ZCode issues a connection link, and the chat with the agent, tasks, and projects become available from the phone. The app keeps the page alive while it is in the background and shows native notifications about chat events: a task is completed, an error occurred, or the agent is waiting for a reply or permission.

The app does not implement its own chat or protocol: the page remains the standard ZCode web client. The app adds what a browser tab cannot provide: background operation, notifications, and settings. It is not affiliated with Z.ai; the ZCode name and logo belong to their owner. The web client officially supports only a browser, so this client is unofficial. The app is not published in stores and is distributed as an APK file.

## Features

### Connection

- Connection link from the computer — scanned as a QR code or entered manually. The link is validated and saved between launches.
- If the page cannot be opened, the app explains why: no network, the computer is unreachable, or the link has expired. An expired link can be replaced by scanning a new QR code.
- Account sign-in happens inside the app. Links from the chat open in the phone browser.
- Screen rotation and theme changes do not reload the page. The system Back button returns through the chat history first, then to the chat list, and minimizes the app on the list.
- Optionally, the saved link is updated when the page changes its address, for example after a ZCode update on the computer or a device change.

### Background operation

- The session stays alive while the app is minimized and the screen is off. If the phone kills the process, the app restores the session by itself.
- The CPU is kept awake during a session (can be disabled). Optionally, the wake lock is retaken after every screen-off for phones that release it when sleeping.
- The "Background activity" section shows the last process exit reason and the number of restarts per day, and opens the system screens where background operation is allowed. The app does not change phone settings.

### Notifications

- Reply, permission, or plan approval requests produce a notification from any chat: any project and the "Tasks" area outside projects, not only the chat on screen.
- Task completion and error notifications are built from the page task tree, including chats of other workspaces. The completion and error text is the chat name; when background work is still running, the title is "New message in chat".
- A question notification names the chat on the first line and shows the request below it. The expanded notification shows the whole request.
- The session notification (quiet by default) shows the number of active tasks and tasks needing attention, grouped by project, and the connection state. In the expanded view it lists chat states: error, waiting for approval, waiting for a reply, snoozed, in progress, in background, completed.
- Connection state is reported by the same session notification: no connection, checking, or restored. A loss longer than 30 seconds in the background and the following restoration can sound; there is no separate connection notification.
- Tapping a notification opens the chat it belongs to.
- Optionally, notifications of a chat are removed from the shade when that chat is open in the foreground.
- Optionally, unread events of the same chat and type are merged into one notification with an event count.
- The dedup window, foreground suppression, notification sound, session notification style, and restoration of a dismissed session notification are configurable.

### Chats

- "Active chats" lists chats of all projects that are in progress or need attention, with state icons: error, waiting for approval, waiting for a reply, snoozed, in progress, in background, completed and unread.
- Favorites (up to 50 chats) and "Previous chat" switch between chats without returning to the list, including chats of another project.
- Chat lists can be shown as a tree grouped by project in page order. Pinned chats are either first inside their project or collected in a common "Pinned" section.
- Rows carry the project name, the active chat is marked with a phone icon, and names follow chat renames. Lists use the page colors and text sizes.
- The background work icon has five styles: static, slow, medium, fast, and hourglass. The active chat can show a small status miniature in the corner of the phone icon.
- References to other chats in the message text — names and session identifiers — become tappable when the option is enabled. One match opens the chat; several matches open a picker.
- Auto-approval can allow full access, full-access confirmation, workflow runs, and subagent requests in selected projects. It works in the open chat, in background chats through the page data layer, and with a splash screen when switching is required.
- Long chat names can auto-scroll, both in the page list and in the app lists. Six speed settings range from 0.5× to 4× of the page speed.
- Optionally, the last chat is reopened on startup.

### Artifacts and attachments

- The attachment button lets the page receive files and photos chosen on the phone.
- With "Open artifacts" enabled, artifact tabs get an open button: images open in the system viewer, and HTML opens in a separate window above the chat. Transfers are limited to 50 MB.

### Performance and battery

- Status indicator and status text animations are disabled by default, which greatly reduces CPU load while the agent works. Background blur can be disabled too.
- Optionally, the page stays active in the background so the chat does not reconnect on return, at the cost of battery life.
- Pinch zoom of the page can be enabled; the system zoom controls are never shown.

### Settings and interface

- Interface language: English, Russian, or System default. The choice applies to app screens, notifications, and notification channel names. The chat page language is not changed.
- The splash screen shows the logo and the unofficial wrapper notice for 5 seconds on launch; it can be disabled.
- The app theme follows the system. The page theme is a separate ZCode setting.
- The "More" menu contains settings, original link reload, and disconnect.
- The "About" section shows the version and build number.
- Header buttons for active chats, previous chat, and favorites can be hidden individually.
- "Hide the window in screenshots" prevents screenshots and hides the window contents in the recents list.
- The battery optimization button is in "Background activity", not in the menu.

## Privacy

- The connection link is entered only on the phone; it is not stored in the app package.
- App data backup is disabled, so the link does not leave in a cloud backup.
- App logs contain no tokens, link identifier, or chat message text.
- "Block page telemetry" intercepts ZCode telemetry frames and does not send them. The setting is not supported by ZCode and may affect remote control; it does not affect computer telemetry.

## Planned

- Downloading files from a chat to the Downloads folder.
- Voice messages, after research.
- Public release 1.1.0.

## Known limitations

- Completion and error notifications depend on the chats known to the page task tree. A chat outside it may be visible only in the active chats list and session counts.
- The app is built for ZCode web client 4.0.0 and 4.2.0. After a major ZCode update, notifications and chat lists may work differently.
- Google sign-in inside the app is not guaranteed: Google may reject the embedded browser. Z.AI account sign-in is more reliable.
- The app has been tested on one Android 14 phone. Android 8–13 and 15–16 have not been verified.
- With a WebView older than 120, notifications may be lost until the page fully loads.
- Some phones stop the app with the screen off despite permissions. The "Background activity" section shows whether this happened.
- The app interface is available in English and Russian. The chat page keeps its own language, which follows the system language by default.

## What had to be solved

**Background connection.** A hidden page is frozen by the system after about a minute: the connection to the computer drops, and the chat reconnects and redraws on return. The app keeps the session in a foreground service and tracks the connection: its state is shown in the session notification, and a long loss and restoration are announced by it. Short reconnects, for example when switching from Wi-Fi to mobile data, do not count as a loss. Optionally, the page can stay active while the app is in the background, at the cost of battery life.

**CPU load.** While the agent works, the page continuously animates the status indicator and text. The app does not rewrite the page; it enables the page's own reduced-motion mode and turns off the remaining decorative animations. CPU load drops several times.

**Process death.** Phones close background apps to save battery and sometimes kill the whole process. The app restores the session itself with a rate limit, keeps the CPU awake with the screen off during a session, and shows the last exit reason. It does not change phone settings: the "Background activity" section only opens the screens where the user changes them.

**Notifications.** The page only builds completion and error notifications for some chats, builds question notifications only for the chat on screen, and only while the browser window is focused. The app intercepts page notifications at the page-to-app boundary, turns them into Android notifications, and builds notifications for other chats from page state. Duplicates are suppressed, sound and foreground behavior are configurable, and tapping opens the right chat. Texts and icons come from the page rather than from stored copies.

**Account sign-in.** Sign-in expects the browser that started it to finish it. The app gives sign-in a separate window with the same session data as the main page, so the OAuth transaction stays in one browser context.

**ZCode updates.** The page loads from the server and changes without a new app release. The app is therefore tied to specific web client versions — currently 4.0.0 and 4.2.0. A major ZCode update needs verification and possibly a new app version.

## Installation

### What you need

- Android 8.0 or later.
- Android System WebView version 120 or newer, updated through the app store.
- A computer with ZCode and your account.
- The APK file from the repository or from the person who built the app. You can build your own from source as described below.

### Installing the APK

1. Download the APK file to the phone.
2. Open it with the app it arrived in: a browser, file manager, or messenger.
3. Android will ask to allow that app to install unknown apps. Allow it and return to the installation.
4. Confirm the installation. Some phones additionally ask for a password or fingerprint.

### First launch

1. Open the app menu → Settings → Background activity. Tap "Disable battery optimization" and grant the exemption; allow background operation as the section suggests. Without this, the phone may close the app and notifications will not arrive.
2. In ZCode on the computer, enable remote control and get the connection link shown as text and a QR code.
3. In the app, tap "Scan QR code", allow camera access, and point the camera at the QR code on the computer screen. Alternatively, paste the link text and tap "Open".
4. Allow notifications: Android 13 and later asks on the first connection. If the prompt does not appear, enable notifications in the phone settings.
5. The ZCode page opens. Sign in with your account: the link alone does not grant access.
6. Optionally, choose Settings → Language: English, Russian, or System default.

The connection link opens your computer — do not share it. It is not in the app package; it is entered only on the phone.

### Updating

A new APK with the same signature and a higher version number installs over the existing app: sign-in, settings, and favorites are preserved. Get the file from the same source as the first one: a file with another signature will not install over it. Do not uninstall the app before updating, because uninstalling erases all app data.

Swiping the app away from the recents list ends the session.

### If something does not work

- "The link has expired": enable remote control on the computer and tap "Scan a new QR code".
- The page does not open: check the phone internet connection and remote control on the computer, then use More → Reload original link.
- Notifications do not arrive in the background: open Settings → Background activity. It shows whether the phone closed the app and opens the relevant system screens.
- The connection dropped: when switching from Wi-Fi to mobile data, the page reconnects by itself. If the loss lasts, the session notification shows it and later reports restoration.
- The session disconnected by itself: another device or browser tab connected to the computer. One connection is meant for one device.
- "App not installed" during an update: the file has another signature or its version number is not higher than the installed one. Do not uninstall the app; ask the source for the right file.

## Building from source

### What you need

- JDK 17.
- Android SDK platform 37.1 and Build-Tools 36.0.0. Set the SDK path with the `ANDROID_HOME` environment variable or `sdk.dir=/path/to/sdk` in `local.properties` at the project root.
- Node.js, only for the page shim checks; it is not needed for the build.

Gradle is downloaded on the first run, so internet access is needed. On Windows, use `gradlew.bat` instead of `./gradlew`.

```bash
git clone https://github.com/obutrimov/zcode-agent-android.git
cd zcode-agent-android
```

The repository is a single `app` module: Kotlin, Jetpack Compose, WebView, and a foreground service.

### Debug build

```bash
./gradlew :app:assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:installDebug      # install on a connected device
```

The debug build is debuggable and has WebView debugging enabled. It is intended for development; for everyday use, build a release.

### Release build with your own key

1. Create a signing key. Use only Latin letters and digits in passwords.

   ```bash
   keytool -genkeypair -v -keystore release-key.jks -alias release -keyalg RSA -keysize 2048 -validity 10000
   ```

2. Create `keystore.properties` at the project root:

   ```properties
   storeFile=release-key.jks
   storePassword=<store password>
   keyAlias=release
   keyPassword=<key password>
   ```

3. Build the app and verify the signature:

   ```bash
   ./gradlew :app:assembleRelease
   $ANDROID_HOME/build-tools/36.0.0/apksigner verify --verbose app/build/outputs/apk/release/app-release.apk
   ```

The result is `app/build/outputs/apk/release/app-release.apk`. Without `keystore.properties`, the release build is unsigned (`app-release-unsigned.apk`) and Android will not install it.

The key and password file are excluded from git. Keep them: an update installs only over a build signed with the same key. A build signed with your own key has a different signature from the distributed file and will not install over it; uninstall the app first, which erases its data.

### Checks

```bash
node scripts/shim-harness.mjs --parallel            # page shim behavior; without --parallel, in one process
./gradlew :app:testDebugUnitTest :app:lintDebug     # unit tests and lint
```

## Signing and versions

- `versionName` is `x.y.z`: `z` increments with every step build, `y` increments and resets `z` for a new public version, and `x` increments with a major change. A public version is always `x.y.0`; `z` is the build number inside the line, not a public fix.
- `versionCode` increments once per public build in the same commit as `y`. Step builds share it.
- Current values are in `app/build.gradle.kts`.
- An update installs only over a build with the same signature and a higher version number.

**Русский**

Неофициальное приложение для Android, которое открывает веб-клиент ZCode Remote на телефоне. ZCode Remote — удалённое управление ZCode: компьютер с запущенным ZCode выдаёт ссылку подключения, и чат с агентом, задачи и проекты становятся доступны с телефона. Приложение держит страницу живой в фоне и показывает системные уведомления о событиях чата: задача завершена, произошла ошибка или агент ждёт ответа либо разрешения.

Свой чат и свой протокол приложение не реализует: страницей остаётся штатный веб-клиент ZCode. Приложение добавляет то, чего не может дать вкладка браузера: работу в фоне, уведомления и настройки. Оно не связано с Z.ai; название и логотип ZCode принадлежат их владельцу. Веб-клиент официально поддерживает только браузер, поэтому этот клиент неофициальный. В магазинах приложение не публикуется и распространяется файлом APK.

## Возможности

### Подключение

- Ссылка подключения с компьютера — сканером QR-кода или вручную. Ссылка проверяется и сохраняется между запусками.
- Если страница не открывается, приложение объясняет причину: нет сети, компьютер недоступен или ссылка устарела. Для устаревшей ссылки можно отсканировать новый QR-код.
- Вход в аккаунт проходит внутри приложения. Ссылки из чата открываются в браузере телефона.
- Поворот экрана и смена темы не перезагружают страницу. Системная кнопка «Назад» сначала идёт по истории чата, затем к списку чатов, а на списке сворачивает приложение.
- По настройке сохранённая ссылка обновляется, когда страница меняет адрес, — после обновления ZCode на компьютере или смены устройства.

### Работа в фоне

- Сессия живёт, пока приложение свёрнуто и экран выключен. После завершения процесса телефоном приложение восстанавливает сессию само.
- Процессор не засыпает во время сессии (отключается в настройках). По настройке удержание берётся заново после каждого гашения экрана — для телефонов, которые снимают его при засыпании.
- Раздел «Фоновая работа» показывает причину последнего завершения процесса и число перезапусков за день, открывает системные экраны, где разрешают работу в фоне. Настройки телефона приложение не меняет.

### Уведомления

- Запросы ответа, разрешения или одобрения плана приходят из любого чата: любого проекта и «Задач» вне проектов, а не только открытого на экране.
- Уведомления о завершении и ошибке строятся по дереву задач страницы, включая чаты других рабочих пространств. Текст завершения и ошибки — название чата; при идущей фоновой работе заголовок — «Новое сообщение в чате».
- Уведомление о вопросе называет чат первой строкой, под ней показывает запрос. Развёрнутое уведомление показывает запрос целиком.
- Уведомление сессии (по умолчанию тихое) показывает число активных задач и задач, требующих внимания, по проектам, и состояние соединения. В развёрнутом виде — состояния чатов: ошибка, ждёт подтверждения, ждёт ответа, отложено, в работе, в фоне, завершено.
- О состоянии соединения сообщает то же уведомление сессии: нет соединения, проверка или восстановлено. Потеря дольше 30 секунд в фоне и последующее восстановление могут звучать; отдельного уведомления о соединении нет.
- Нажатие на уведомление открывает чат, к которому оно относится.
- По настройке уведомления чата снимаются из шторки, когда этот чат открыт в приложении на переднем плане.
- По настройке непрочитанные события одного чата и типа объединяются в одно уведомление с числом событий.
- Настраиваются окно дедупликации, подавление при открытом приложении, звук уведомлений, вид уведомления сессии и возврат смахнутого уведомления сессии.

### Чаты

- «Активные чаты» показывают чаты всех проектов в работе и требующие внимания, со значками состояний: ошибка, ждёт подтверждения, ждёт ответа, отложено, в работе, в фоне, завершено без просмотра.
- Избранное (до 50 чатов) и «Предыдущий чат» переключают чаты без возврата к списку, в том числе чаты другого проекта.
- Списки чатов показываются деревом по проектам в порядке страницы. Закреплённые чаты стоят первыми внутри своего проекта либо собираются в общий раздел «Закреплённые».
- В строках есть имя проекта, активный чат помечен значком телефона, названия следуют переименованию чата. Оформление списков повторяет цвета и размеры текста страницы.
- У значка фоновой работы пять видов: без анимации, медленно, средне, быстро, песочные часы. Активный чат может показывать миниатюру состояния в углу значка телефона.
- Отсылки к другим чатам в тексте сообщений — названия и идентификаторы сессий — становятся нажимаемыми при включённой настройке. Одно совпадение открывает чат, несколько открывают выбор.
- Автоодобрение разрешает полный доступ, подтверждение полного доступа, рабочие процессы и запросы субагентов в выбранных проектах. Оно работает в открытом чате, в неоткрытых чатах через слой данных страницы, а при необходимости переключения — с заставкой.
- Длинные названия чатов могут прокручиваться автоматически — в списке страницы и в списках приложения. Шесть положений скорости от 0,5× до 4× скорости страницы.
- По настройке при запуске открывается последний чат.

### Артефакты и прикрепление файлов

- Кнопка вложения передаёт странице файлы и фотографии, выбранные на телефоне.
- При включённом «Открывать артефакты» на вкладках артефактов появляется кнопка открытия: изображения открываются системным просмотрщиком, HTML — отдельным окном поверх чата. Перенос ограничен 50 МБ.

### Производительность и расход батареи

- Анимации индикатора и текста статуса по умолчанию отключены — это заметно снижает нагрузку на процессор во время работы агента. Размытие фона тоже можно отключить.
- По настройке страница остаётся активной в фоне, чтобы чат не переподключался при возврате, — ценой расхода батареи.
- Масштабирование страницы щипком включается настройкой; системные кнопки масштаба не показываются никогда.

### Настройки и интерфейс

- Язык интерфейса: «Как в системе», «Русский» или «English». Выбор действует на экраны приложения, уведомления и имена каналов уведомлений. Язык страницы чата не меняется.
- Заставка показывает логотип и уведомление о неофициальной обёртке 5 секунд при запуске; отключается настройкой.
- Тема приложения следует системе. Тема страницы — отдельная настройка ZCode.
- Меню «Ещё» содержит настройки, перезагрузку исходной ссылки и отключение.
- Раздел «О приложении» показывает версию и номер сборки.
- Кнопки шапки «Активные чаты», «Предыдущий чат» и избранное можно скрыть по отдельности.
- «Скрывать окно на снимках экрана» запрещает снимок экрана и скрывает содержимое окна в списке недавних.
- Кнопка экономии батареи находится в разделе «Фоновая работа», а не в меню.

## Приватность

- Ссылка подключения вводится только на телефоне; в файле приложения её нет.
- Резервное копирование данных приложения выключено, поэтому ссылка не уезжает в облачный бэкап.
- В журнале приложения нет токенов, идентификатора ссылки и текста сообщений чата.
- «Блокировать телеметрию страницы» перехватывает кадры телеметрии ZCode и не передаёт их. Настройка не поддерживается ZCode и может повлиять на работоспособность удалённого управления; на телеметрию компьютера не действует.

## Запланированные доработки

- Скачивание файлов из чата в «Загрузки».
- Голосовые сообщения — после исследования.
- Публичный релиз 1.1.0.

## Известные ограничения

- Уведомления о завершении и ошибке зависят от чатов, известных дереву задач страницы. Чат вне его может быть виден только в списке активных чатов и числах уведомления сессии.
- Приложение рассчитано на веб-клиент ZCode 4.0.0 и 4.2.0. После крупного обновления ZCode уведомления и списки чатов могут работать иначе.
- Вход через Google внутри приложения не гарантирован: Google может не пустить во встроенный браузер. Надёжнее вход аккаунтом Z.AI.
- Приложение проверено на одном телефоне с Android 14. Android 8–13 и 15–16 не проверялись.
- Если системный WebView старше 120, уведомления могут теряться до полной загрузки страницы.
- Некоторые телефоны останавливают приложение при выключенном экране, несмотря на разрешения. Раздел «Фоновая работа» показывает, было ли это.
- Интерфейс приложения доступен на русском и английском. Страница чата сохраняет свой язык, который по умолчанию следует языку системы.

## Что пришлось решить

**Соединение в фоне.** Скрытая страница через минуту замораживается системой: соединение с компьютером обрывается, а при возврате чат переподключается и перерисовывается. Приложение держит сессию фоновой службой и следит за соединением: его состояние видно в уведомлении сессии, долгая потеря и восстановление объявляются им же. Короткие переподключения, например при переходе с Wi-Fi на мобильный интернет, потерей не считаются. По настройке страница может не замораживаться в фоне — ценой расхода батареи.

**Нагрузка на процессор.** Пока агент работает, страница непрерывно анимирует индикатор и текст статуса. Приложение не переписывает страницу, а включает её собственный режим уменьшения движения и выключает оставшиеся декоративные анимации. Нагрузка падает в несколько раз.

**Завершение процесса.** Телефоны закрывают фоновые приложения ради батареи и иногда завершают процесс целиком. Приложение само восстанавливает сессию с ограничением частоты, удерживает процессор от засыпания при выключенном экране во время сессии и показывает причину последнего завершения. Настройки телефона оно не меняет: раздел «Фоновая работа» только открывает экраны, где их меняет пользователь.

**Уведомления.** Страница строит уведомления о завершении и ошибке не по всем чатам, уведомления о вопросах — только по чату на экране и лишь при фокусе окна браузера. Приложение перехватывает уведомления страницы на границе «страница — приложение», превращает их в уведомления Android, а по остальным чатам строит уведомления из состояния страницы. Повторные не дублируются, звук и поведение при открытом приложении настраиваются, нажатие открывает нужный чат. Тексты и значки берутся у страницы, а не из хранимых копий.

**Вход в аккаунт.** Вход ожидает, что завершивший его браузер — тот же, что начал. Приложение выделяет входу отдельное окно с теми же данными сессии, что у основной страницы, поэтому транзакция OAuth остаётся в одном браузерном контексте.

**Обновления ZCode.** Страница загружается с сервера и меняется без выхода новой версии приложения. Поэтому приложение привязано к конкретным версиям веб-клиента — сейчас 4.0.0 и 4.2.0. Крупное обновление ZCode требует проверки и, возможно, новой версии приложения.

## Установка

### Что нужно

- Телефон на Android 8.0 или новее.
- Системный WebView версии 120 или новее; обновляется через магазин приложений.
- Компьютер с ZCode и вашим аккаунтом.
- Файл APK из репозитория или от того, кто собрал приложение. Свою сборку можно сделать из исходников, как описано ниже.

### Установка APK

1. Скачайте файл APK на телефон.
2. Откройте его приложением, через которое он пришёл: браузером, файловым менеджером или мессенджером.
3. Android попросит разрешить этому приложению установку из неизвестных источников. Разрешите и вернитесь к установке.
4. Подтвердите установку. Некоторые телефоны дополнительно спрашивают пароль или отпечаток.

### Первый запуск

1. Откройте меню приложения → «Настройки» → «Фоновая работа». Нажмите «Отключить экономию батареи» и выдайте исключение; разрешите работу в фоне, как предлагает раздел. Без этого телефон может закрыть приложение, и уведомления не придут.
2. На компьютере в ZCode включите удалённое управление и возьмите ссылку подключения: она показывается текстом и QR-кодом.
3. В приложении нажмите «Сканировать QR-код», разрешите доступ к камере и наведите камеру на QR-код на экране компьютера. Либо вставьте текст ссылки и нажмите «Открыть».
4. Разрешите уведомления: Android 13 и новее спросит о них при первом подключении. Если запрос не появился, включите уведомления в настройках телефона.
5. Откроется страница ZCode. Войдите своим аккаунтом: без входа ссылка доступа не даёт.
6. При желании выберите «Настройки» → «Язык»: «Как в системе», «Русский» или «English».

Ссылка подключения открывает ваш компьютер — не пересылайте её. В файле приложения ссылки нет, её вводят только на телефоне.

### Обновление

Новый APK с той же подписью и большим номером версии ставится поверх установленного приложения: вход, настройки и избранное сохраняются. Берите файл у того же источника, что и первый: файл другой подписи поверх не встанет. Не удаляйте приложение перед обновлением — удаление стирает все данные приложения.

Смахивание приложения из списка недавних завершает сессию.

### Если что-то не работает

- «Ссылка устарела»: включите удалённое управление на компьютере и нажмите «Сканировать новый QR-код».
- Страница не открывается: проверьте интернет на телефоне и удалённое управление на компьютере, затем в меню «Ещё» нажмите «Перезагрузить исходную ссылку».
- Уведомления не приходят в фоне: откройте «Настройки» → «Фоновая работа». Раздел показывает, закрывал ли телефон приложение, и открывает нужные системные экраны.
- Соединение пропало: при переходе с Wi-Fi на мобильный интернет страница переподключается сама. При долгой потере уведомление сессии показывает её, а затем сообщает о восстановлении.
- Сессия отключилась сама: к компьютеру подключились с другого устройства или из другой вкладки. Одно подключение рассчитано на одно устройство.
- При обновлении телефон пишет «Приложение не установлено»: файл подписан другим ключом или его номер версии не больше установленного. Не удаляйте приложение, уточните файл у источника.

## Сборка из исходников

### Что нужно

- JDK 17.
- Android SDK: платформа 37.1 и Build-Tools 36.0.0. Путь к SDK задайте переменной окружения `ANDROID_HOME` или строкой `sdk.dir=/путь/к/sdk` в файле `local.properties` в корне проекта.
- Node.js — только для проверок прослойки страницы; для сборки не нужен.

Gradle скачивается при первом запуске, нужен интернет. На Windows вместо `./gradlew` вызывайте `gradlew.bat`.

```bash
git clone https://github.com/obutrimov/zcode-agent-android.git
cd zcode-agent-android
```

Репозиторий — один модуль `app`: Kotlin, Jetpack Compose, WebView и фоновая служба.

### Отладочная сборка

```bash
./gradlew :app:assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:installDebug      # установка на подключённое устройство
```

Отладочная сборка помечена как отлаживаемая, в ней включена отладка WebView. Она для разработки; для постоянного использования собирайте release.

### Release-сборка со своим ключом

1. Создайте ключ подписи. Пароли — только латиница и цифры.

   ```bash
   keytool -genkeypair -v -keystore release-key.jks -alias release -keyalg RSA -keysize 2048 -validity 10000
   ```

2. В корне проекта создайте файл `keystore.properties`:

   ```properties
   storeFile=release-key.jks
   storePassword=<пароль хранилища>
   keyAlias=release
   keyPassword=<пароль ключа>
   ```

3. Соберите приложение и проверьте подпись:

   ```bash
   ./gradlew :app:assembleRelease
   $ANDROID_HOME/build-tools/36.0.0/apksigner verify --verbose app/build/outputs/apk/release/app-release.apk
   ```

Готовый файл — `app/build/outputs/apk/release/app-release.apk`. Без `keystore.properties` release собирается неподписанным (`app-release-unsigned.apk`), система его не установит.

Ключ и файл паролей исключены из git. Сохраните их: обновление ставится поверх только сборкой того же ключа. Сборка собственным ключом подписана иначе, чем файл из раздачи, и поверх него не встанет — перед установкой удалите приложение, его данные будут стёрты.

### Проверки

```bash
node scripts/shim-harness.mjs --parallel            # поведение прослойки страницы; без --parallel — в одном процессе
./gradlew :app:testDebugUnitTest :app:lintDebug     # юнит-тесты и линт
```

## Подпись и версии

- `versionName` имеет вид `x.y.z`: `z` растёт с каждой сборкой шага, `y` растёт и обнуляет `z` при новой публичной версии, `x` растёт при крупном изменении. Публичная версия — всегда `x.y.0`; `z` — номер сборки внутри линии, а не публичное исправление.
- `versionCode` растёт на единицу при публичной сборке в том же коммите, что и `y`. Сборки шагов его делят.
- Текущие значения лежат в `app/build.gradle.kts`.
- Обновление ставится только поверх сборки с той же подписью и большим номером версии.