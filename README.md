# Mengram

Mengram — это модифицированная версия официального клиента Telegram для Android, построенная на актуальной базе исходного кода ([DrKLO/Telegram](https://github.com/DrKLO/Telegram)). Основная цель проекта — обеспечить стабильную связь в регионах с нестабильным доступом к сети без необходимости ручного поиска прокси-серверов.

## Основные особенности

- **MengramProxyEngine**: встроенный движок для автоматического поиска и проверки MTProto-прокси.
- **Автоматическая ротация**: система мониторинга состояния сети, которая автоматически переключает прокси-сервер, если текущее соединение прервано или замедлено.
- **Поддержка современных протоколов**: парсинг и поддержка FakeTLS (секреты с префиксом `ee`) для обхода глубокой фильтрации трафика (DPI).
- **Многопоточная проверка**: быстрый перебор сотен доступных узлов для выбора наиболее качественного соединения с минимальным пингом.
- **Интеграция в процесс авторизации**: движок начинает поиск прокси уже на экране ввода номера телефона, позволяя войти в аккаунт без использования сторонних VPN-сервисов.

## Встроенный туннель (libtgwsproxy)

Mengram включает собственный движок обхода блокировок на базе `libtgwsproxy`:

- **Локальный прокси-движок**: внутри приложения поднимается MTProto-прокси на `127.0.0.1:1443`, через который идёт весь трафик Telegram.
- **Маршруты по приоритету**: сначала Cloudflare Proxy по WebSocket, затем прямое WebSocket-соединение с дата-центром, в конце обычный TCP. Порядок задаётся политикой маршрутов движка.
- **Раздельные TLS SNI и HTTP Host**: TLS-рукопожатие идёт с базовым доменом, а Host сохраняет адрес `kwsN.<домен>` для нужного дата-центра — так соединение не рвётся на сетях, фильтрующих имена вида `kwsN.*`.
- **HTTP/80 без TLS**: отдельный режим на случай, когда режется сам TLS-хендшейк.
- **Обновляемый список доменов**: домены Cloudflare подтягиваются из публичного списка и кэшируются; вшитый набор используется, если сети до источника нет.
- **Свой домен**: в «Настройках Mengram» можно указать собственный домен Cloudflare, если автоматические не работают в вашей сети.
- **Самовосстановление**: после перезагрузки устройства, смены сети (Wi-Fi ↔ LTE) или падения локального порта сервис поднимает движок заново.
- **Экран входа**: туннель поднимается принудительно до отправки запросов авторизации, иначе коды не доходят.

## Кастомизация

Вкладка «Кастомизация» в «Настройках Mengram» добавляет клиентские функции, работающие локально:

- **Призрак: скрыть «в сети»** — клиент не отправляет на сервер статус присутствия.
- **Призрак: скрыть «печатает»** — собеседник не видит, что вы печатаете или записываете голосовое.
- **Не показывать чужое «печатает»** — скрывает индикатор набора у собеседников.
- **Точные числа вместо 12.3K** — отключает округление счётчиков подписчиков, просмотров и участников.
- **Динамические цвета (Material You)** — акцент интерфейса из системных обоев.
- **Акцентный цвет** — выбор из восьми пресетов, если динамические цвета выключены.

## Разработка и использование

Код данного проекта предоставляется «как есть». Вы можете свободно использовать, копировать, модифицировать и распространять любые части кода Mengram для своих собственных нужд или форков без каких-либо ограничений.

## Установка и сборка

Проект собирается стандартными средствами Android Studio и Gradle. Для сборки используйте:

```bash
./gradlew assembleAfatDebug
```

You will require Android Studio 2025.1.4, Android NDK 27.2.12479018 and Android SDK 36.

1. Clone the Telegram source code with its submodules:
   ```bash
   git clone --recursive --shallow-submodules https://github.com/DrKLO/Telegram.git Telegram
   ```
   In case you forgot the `--recursive` flag, change to the `Telegram` directory and run:
   ```bash
   git submodule init && git submodule update --init --recursive --depth=1
   ```
2. Copy your release.keystore into TMessagesProj/config
3. Fill out RELEASE_KEY_PASSWORD, RELEASE_KEY_ALIAS, RELEASE_STORE_PASSWORD in gradle.properties to access your release.keystore
4. Go to https://console.firebase.google.com/, create two android apps with application IDs org.telegram.messenger and org.telegram.messenger.beta, turn on firebase messaging and download google-services.json, which should be copied to the same folder as TMessagesProj.
5. Open the project in the Studio (note that it should be opened, NOT imported).
6. Fill out values in TMessagesProj/src/main/java/org/telegram/messenger/BuildVars.java – there's a link for each of the variables showing where and which data to obtain.
7. You are ready to compile Telegram.

**Важно при сборке на Windows:** не допускайте конвертации переводов строк в CRLF (`git config core.autocrlf` должен быть `false` либо используйте `.gitattributes`). Файлы тем `*.attheme` в ассетах должны оставаться с LF-переносами, иначе парсер тем сломается и тёмные темы станут полностью чёрными.

Проект основан на официальном исходном коде Telegram для Android.
