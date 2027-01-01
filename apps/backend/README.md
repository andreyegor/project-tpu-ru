# Бэкенд витрины проектов ТПУ

Сервис на Scala 3 принимает HTTP-запросы от [витрины](../frontend-main/README.md)
и [админки](../frontend-admin/README.md). Он проверяет права, хранит данные
в PostgreSQL и обновляет поисковый индекс. При текстовом поиске проектов сервис исключает персональные рекомендации.
[Правила предметной области](../../docs/domain.md)
описывают путь от заявки в команду до начисления баллов.

При создании проекта и смене статуса сервер сохраняет [историю переходов](../../docs/backend/database.md)
вместе с проектом. Для ручных действий в истории указан ID пользователя из сессии.
При исключении студента сервер сохраняет инициатора, время и причину,
если она указана. [История исключений](../../docs/backend/database.md)
связывает все освобождённые места с одним событием.

При автоматическом старте проекта сервер проверяет занятые места в команде.
Если участников нет, проект получает статус `NotImplemented`, а ожидающие
заявки и приглашения закрываются в той же транзакции.
Время решения записывается вместе со статусом заявки в `decided_at`.

Быстрый поиск и список пользователей в админке вызывают `GET /api/users`.
Если `query` совпадает с ID пользователя, его карточка идёт первой.
Остальные результаты по почте, имени и фамилии сохраняют порядок по сходству.
Для проверки на [локальном стенде](../../docs/local-development.md) после
`make seed` запросите `/api/users?query=2&limit=5` и `/api/users?query=2&limit=20`.
В обоих ответах первым должен быть студент с `userId=2`, даже если у другого
пользователя в почте есть цифра 2.
Сервер хранит [историю системных ролей](../../docs/backend/database.md)
отдельно от действующих назначений. Для проверки миграции и полномочий
задайте `ROLE_TEST_JDBC_URL` с адресом подключения к локальной PostgreSQL
и запустите `make test-backend`. Тест `UserRolePeriodsSpec` использует
временную схему одного соединения. Без переменной он пропускается.
При удалении свободной роли сервер заполняет `project_roles.deleted_at`
и закрывает ожидающие заявки и приглашения. История остаётся доступной.
Чтобы проверить оба пути удаления, после `make seed` задайте `TPU_TEST_JDBC_URL`
для тестовой базы PostgreSQL и запустите `make test-backend`. Без этой переменной
тесты `RoleHistorySpec` пропускаются. Каждый сценарий откатывает свои изменения.

При исключении участника сервер удаляет его места из `project_role_places`
и сохраняет решения по откликам и приглашениям в `project_role_applications`.

## Документация бэкенда

| Если нужно | Где искать |
| --- | --- |
| Запустить приложение или собрать образ | [Профили, переменные и диагностика запуска](../../docs/backend/configuration.md) |
| Проследить запрос от браузера до SQL | [Архитектура и границы транзакций](../../docs/backend/architecture.md) |
| Найти метод, параметры и формат ответа | [Справочник HTTP API](../../docs/api.md) и [OpenAPI](../../contracts/openapi.yaml) |
| Разобраться в сессиях, правах и ошибках | [Вход и доступ](../../docs/backend/access.md) |
| Найти таблицы или подготовить миграцию | [База данных](../../docs/backend/database.md) |
| Проверить выдачу, загрузку файлов или расписание | [Интеграции и фоновые задачи](../../docs/backend/integrations.md) |
| Добавить метод и проверить изменение | [Разработка и тесты бэкенда](../../docs/backend/development.md) |

## Запуск и проверка

Для разработки с обоими интерфейсами поднимите [локальный стенд](../../docs/local-development.md).
Сервис `backend` в [Compose](../../infra/local/compose.yml) подключает
исходники из `apps/backend/src` и запускает `sbt ~reStart`. После изменения
Scala-кода дождитесь повторной компиляции и перезапуска сервера.

Из корня репозитория проверьте готовность API тем же запросом, что и Compose.
При нестандартном порте задайте `BACKEND_PORT` в той же оболочке.

```bash
curl -fsS "http://127.0.0.1:${BACKEND_PORT:-8080}/api/sprints/current"
```

Для запуска тестов на хосте используйте JDK 25, как в [CI](../../.github/workflows/ci-backend.yml),
и sbt. Версия sbt задана в [build.properties](project/build.properties),
версии Scala и библиотек — в [build.sbt](build.sbt).

| Задача | Команда из корня репозитория |
| --- | --- |
| Все тесты Scala | `make test-backend` |
| Только [ProjectServiceSpec](src/test/scala/ru/tpu/project/core/service/project/ProjectServiceSpec.scala) | `(cd apps/backend && sbt "testOnly *ProjectServiceSpec")` |
| После правок HTTP-контракта | `make generate-api` и [проверка обоих клиентов](../../docs/development.md#изменение-api) |

Для проверки автоматического старта на PostgreSQL передайте в `make test-backend`
переменную окружения `TEST_POSTGRES_URL` с JDBC-адресом локальной тестовой базы.
[AdvanceProjectStatusJobSpec](src/test/scala/ru/tpu/project/core/job/AdvanceProjectStatusJobSpec.scala)
создаёт временные таблицы в одном соединении. Без адреса пропускается только
этот интеграционный тест.

Генерация требует установленных зависимостей pnpm (`make install`). Она обновляет
[OpenAPI](../../contracts/openapi.yaml) и [типы TypeScript](../../packages/api-client/src/schema.ts).

## Как проходит запрос

На примере `GET /api/projects` удобно проследить, почему проект виден в карточке,
но ещё не попал в выдачу.

1. [ProjectRoutes](src/main/scala/ru/tpu/project/http/routes/project/ProjectRoutes.scala)
   описывает параметры Tapir и передаёт фильтры и идентификатор пользователя в сервис.
2. [ProjectService.searchProjects](src/main/scala/ru/tpu/project/core/service/project/ProjectService.scala)
   проверяет доступ к статусам, получает идентификаторы из
   [Meilisearch](src/main/scala/ru/tpu/project/infra/client/meilisearch) и загружает
   сами проекты через [ProjectDoobie](src/main/scala/ru/tpu/project/infra/repository/ProjectDoobie.scala).
3. [Фоновые задачи](src/main/scala/ru/tpu/project/core/job) синхронизируют индекс
   и рассчитывают векторы через Infinity. При расхождениях проверьте фильтр
   по статусу и журналы `SyncProjectSearchJob` и `UpdateVectorsJob`.

После удаления проекта API исключает его из выдачи при загрузке из PostgreSQL.
[Исторические выборки](../../docs/backend/database.md#история-удалённого-проекта)
сохраняют связь начислений с проектом и спринтом.

## Окружения

| Профиль | Точка входа и интеграции |
| --- | --- |
| [local](src/main/scala/ru/tpu/project/app/run/local) | Локальный OAuth и `MockAPIClient` вместо обращения в ТПУ |
| [dev](src/main/scala/ru/tpu/project/app/run/dev) | Клиент API ТПУ, сборка через [Dockerfile.dev](Dockerfile.dev), [конфигурация Compose](../../infra/dev/compose.yml) |
| [prod](src/main/scala/ru/tpu/project/app/run/prod) | Отдельная точка входа для [Dockerfile](Dockerfile) |

В каждом профиле `Server.scala` читает переменные окружения и запускает
[миграции Flyway](src/main/resources/db/migration). `ModulesBuilder.scala`
связывает сервисы с репозиториями и клиентами. `Routes.scala` собирает маршруты,
а `HttpAppBuilder.scala` добавляет префикс `/api`. При подключении нового
маршрута проверьте все три профиля и список эндпоинтов в
[GenerateOpenApi](src/main/scala/ru/tpu/project/app/run/GenerateOpenApi.scala).
