# Конфигурация и запуск бэкенда

[Бэкенд](../../apps/backend/README.md) · [Стенд](../local-development.md) · [Архитектура](architecture.md) · [Тесты](development.md)

## Выбор профиля

Профиль определяет главный класс JVM. Все три точки входа запускают HTTP API
на порту `8080` по пути `/api` и при старте применяют [миграции](database.md).
Перед запуском проверьте, на какую базу указывает конфигурация.

| Профиль | Как запускается | Внешние зависимости |
| --- | --- | --- |
| [local](../../apps/backend/src/main/scala/ru/tpu/project/app/run/local/Main.scala) | [Локальный Compose](../../infra/local/compose.yml) запускает `sbt ~reStart`. Порт хоста задаёт `BACKEND_PORT`, по умолчанию 8080. | PostgreSQL, Meilisearch и Infinity в сети Compose. Для входа используются [страница выбора аккаунта](../../infra/local/oauth-stub) и [MockAPIClient](../../apps/backend/src/main/scala/ru/tpu/project/infra/client/uniMock/MockApiClient.scala). |
| [dev](../../apps/backend/src/main/scala/ru/tpu/project/app/run/dev/Main.scala) | [Dockerfile.dev](../../apps/backend/Dockerfile.dev) собирает JAR с `ru.tpu.project.app.run.dev.Main`. [Этап выпуска CI](../../.github/workflows/dev-release.yml) публикует образ в GHCR. [Compose для dev](../../infra/dev/compose.yml) скачивает его по дайджесту и открывает `127.0.0.1:8080`. | Адреса API и OAuth ТПУ задаёт Compose. На обоих доменах [Nginx и шлюз](../new-deploy.md#путь-запроса) проверяют доступ и заменяют пути cookie с `/dev/api` и `/dev/api/auth` на `/api` и `/api/auth`. [Проверка dev](../deploy.md#проверка-нового-dev). |
| [prod](../../apps/backend/src/main/scala/ru/tpu/project/app/run/prod/Main.scala) | [Dockerfile](../../apps/backend/Dockerfile) выбирает `ru.tpu.project.app.run.prod.Main`. [Compose для prod](../../infra/prod/compose.yml) использует локальный образ по SHA и `127.0.0.1:8080`. | Origin витрины и админки определяет `PUBLIC_BASE_URL`. В Compose это `https://project.red.tpu.ru` и соответствующий хост `adm.`. Проверьте [каталоги PostgreSQL, Meilisearch и загрузок](../new-deploy.md#prod-хранит-данные-на-диске-вм). |

**Для локальной разработки** пройдите [быстрый старт](../local-development.md#быстрый-старт).
Выберите имя проекта и свободные порты до запуска. Для первого входа
понадобятся [тестовые данные](../local-development.md#тестовые-данные).
Файлы `apps/backend/src` подключены только для чтения, сборка идёт в томе
`backend-target`. После изменения исходников следите за повторным запуском
в логах контейнера.

```bash
make config status
python3 infra/local/local-stand.py logs --follow backend
```

Остановите просмотр логов через Ctrl+C. Из корня репозитория запросите
текущий спринт, затем проверьте весь стенд.

```bash
curl -q -fsS "http://127.0.0.1:${BACKEND_PORT:-8080}/api/sprints/current"
make smoke
```

## Переменные процесса

Списки обязательных имён задают методы `loadSecrets` в
[local](../../apps/backend/src/main/scala/ru/tpu/project/app/run/local/Server.scala), [dev](../../apps/backend/src/main/scala/ru/tpu/project/app/run/dev/Server.scala)
и [prod](../../apps/backend/src/main/scala/ru/tpu/project/app/run/prod/Server.scala). Отсутствие переменной останавливает запуск.
Пустую строку `envOrFail` пропускает, поэтому ошибка может проявиться позже,
например при подключении к БД или первом входе.

| Переменная для всех профилей | Назначение |
| --- | --- |
| `JDBC_DATABASE_URL` | Строка подключения PostgreSQL с параметрами аутентификации. Её используют Flyway и Hikari. |
| `TOKENS_SECRET_KEY` | Подпись и проверка access-токенов приложения в [TokensBuilder](../../apps/backend/src/main/scala/ru/tpu/project/infra/crypto/TokensBuilder.scala). |
| `TOKENS_ENCRYPTION_KEY` | Ключ в Base64 для [хранения OAuth-токенов](../../apps/backend/src/main/scala/ru/tpu/project/infra/crypto/AesGcmTokenEncryptor.scala). Меняйте его с учётом уже сохранённых сессий ТПУ. |
| `MEILISEARCH_HOST` | Базовый URI Meilisearch со схемой, без `/indexes`. В локальной сети Compose сервис слушает `meilisearch:7700`. |
| `MEILISEARCH_API_KEY` | Ключ клиента Meilisearch для настройки индекса, записи документов и поиска. |
| `INFINITY_HOST` | Базовый URI Infinity со схемой, без `/embeddings`. В Compose используется `sentence-transformer:7997`. |
| `UPLOAD_DIR` | Каталог с правом записи для [загрузок](integrations.md#изображения). Для хранения после пересоздания контейнера подключите постоянный том. |
| `PUBLIC_BASE_URL` | Внешний адрес до `/api`, без завершающего слеша. Бэкенд добавляет `/api/files/{filename}`. В локальном Compose адрес задаётся из `BACKEND_PORT`. |

| Дополнительно для dev и prod | Назначение |
| --- | --- |
| `TPU_OAUTH_DOMAIN` | Базовый URI обмена кода на сессию ТПУ. |
| `TPU_OAUTH_CLIENT_ID`, `TPU_OAUTH_CLIENT_SECRET` | Идентификатор и секрет серверного клиента OAuth. |
| `TPU_OAUTH_REDIRECT_URI` | Резервный адрес возврата для обмена кода при отсутствии заголовка `Origin`. |
| `TPU_API_DOMAIN`, `TPU_API_KEY` | Адрес API университета и ключ для [TPUAPIClient](../../apps/backend/src/main/scala/ru/tpu/project/infra/client/tpu/TPUAPIClient.scala). |

`make init` создаёт `infra/local/.env` из [локального шаблона](../../infra/local/.env.example)
и генерирует оба ключа для токенов. Существующий файл сохраняется.
[Шаблон dev](../../infra/dev/.env.example) содержит только входные переменные для Compose.
Он формирует `JDBC_DATABASE_URL` с ролью `project_app` и передаёт бэкенду
только нужные ему переменные. Подготовка описана в [руководстве по деплою](../deploy.md).
Не переносите секреты в `VITE_*`, примеры запросов и отчёты об ошибках.

## Сборка и запуск без полного стенда

Команды выполняются из корня репозитория. Тестам Scala достаточно JDK 25 и sbt.
Обе сборки Docker используют `apps/backend` как контекст. Стадия сборки
запускает `sbt assembly`, финальная стадия помещает `project-tpu-ru.jar`
в `/app/app.jar`. Команды создают только локальные образы.

```bash
docker build -f apps/backend/Dockerfile.dev -t tpu-backend:dev-check apps/backend
docker build -f apps/backend/Dockerfile -t tpu-backend:prod-check apps/backend
```

Для отладки процесса на хосте подготовьте отдельную БД с
[расширениями](../../infra/local/db.dockerfile), доступные с хоста Meilisearch
и Infinity и экспортируйте все восемь переменных локального профиля.
В штатном Compose три этих сервиса доступны только внутри сети Docker.
Простое копирование `infra/local/.env` на хост не откроет к ним доступ.
Серверу нужен свободный порт 8080. `BACKEND_PORT` управляет пробросом в Compose.

```bash
(cd apps/backend && sbt "runMain ru.tpu.project.app.run.local.Main")
```

## Диагностика запуска

| Наблюдение | Действие |
| --- | --- |
| `Environment variable '…' must be defined` | Сверьте имя с таблицей и проверьте, что процесс запущен с нужным окружением. Значения секретов выводить не нужно. |
| Flyway сообщает об ошибке миграции | Сопоставьте базу, версию и контрольную сумму с [миграциями](database.md). Для проверки на чистой базе выберите [отдельный проект](../local-development.md#выбор-проекта), сохраните существующие тома. |
| Компиляция завершилась, порт недоступен | Проверьте запуск `local.Main` и состояние `postgres` и `sentence-transformer`. В Compose оба должны пройти проверку готовности до запуска бэкенда. |
| Спринты доступны, но каталог пуст | Проверьте [индексацию и векторы](integrations.md#поиск-проектов). Настройка индекса может завершиться предупреждением при успешном старте HTTP-сервера. |
| Вход проходит, следующий запрос теряет сессию | Сравните [пути cookie](access.md#cookie-и-прокси), внешний префикс и хост в браузере. Вход и последующие запросы должны использовать одинаковый хост. |

[Logback](../../apps/backend/src/main/resources/logback.xml) пишет события уровня INFO и выше
в консоль. В [local](../../apps/backend/src/main/scala/ru/tpu/project/app/run/local/HttpAppBuilder.scala) HTTP-логгер
скрывает заголовки и тела запросов и ответов для `/api/auth/`, тела остальных
операций могут попасть в лог. В [dev](../../apps/backend/src/main/scala/ru/tpu/project/app/run/dev/HttpAppBuilder.scala)
включено журналирование заголовков и тел, в [prod](../../apps/backend/src/main/scala/ru/tpu/project/app/run/prod/HttpAppBuilder.scala)
обе опции отключены. Перед передачей фрагментов удалите персональные данные,
cookie, коды входа, секреты и параметры соединений.
