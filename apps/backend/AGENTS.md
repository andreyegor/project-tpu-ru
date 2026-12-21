# Бэкенд витрины проектов ТПУ

Эти правила дополняют [общие инструкции](../../AGENTS.md) для `apps/backend`.
Команды `make` запускай из корня репозитория, `sbt` — из `apps/backend`.

## Архитектура и код

Используй Scala 3 с отступами в два пробела, без фигурных скобок для блоков.
Версии Scala, Cats Effect, Tapir, http4s, Circe, Doobie и Flyway заданы в
[build.sbt](build.sbt). Следуй [.scalafmt.conf](.scalafmt.conf) и [.scalafix.conf](.scalafix.conf).

Пути в таблице отсчитываются от [src/main/scala/ru/tpu/project](src/main/scala/ru/tpu/project).

| Каталог | Что в нём менять |
| --- | --- |
| `core/domain` | Доменные типы, инварианты, ошибки и валидация значений |
| `core/algebra` | Интерфейсы репозиториев и внешних клиентов |
| `core/service`, `core/job` | Бизнес-операции, права доступа и фоновые задачи |
| `infra/repository`, `infra/client` | SQL на Doobie и реализации клиентов внешних сервисов |
| `http/routes`, `http/middleware`, `http/openapi` | Маршруты Tapir, аутентификация и HTTP-контракты |
| `app/run` | Подключение зависимостей, маршрутов и конфигурации для `local`, `dev` и `prod` |

### Сервисы и доступ

- Сервисы зависят от интерфейсов из `core/algebra`. Используй
  `EitherT[F, AppError, A]` для бизнес-операций и `EitherT[F, RepositoryError, A]`
  в репозиториях. Поднимай ошибку через `.leftWiden[AppError]`. Если отсутствие
  записи означает ошибку, обрабатывай `Option` через `EitherT.fromOption`.
  Сверяйся с [ProjectService](src/main/scala/ru/tpu/project/core/service/project/ProjectService.scala),
  [ProjectRepository](src/main/scala/ru/tpu/project/core/algebra/repository/project/ProjectRepository.scala)
  и [ProjectDoobie](src/main/scala/ru/tpu/project/infra/repository/ProjectDoobie.scala).
- [AuthenticationMiddleware](src/main/scala/ru/tpu/project/http/middleware/AuthenticationMiddleware.scala)
  устанавливает личность пользователя. Проверь в сервисе полномочия и доступ
  к конкретному объекту. Для проверки полномочий см. [CheckCapabilities](src/main/scala/ru/tpu/project/core/service/common/CheckCapabilities.scala).

### Данные и транзакции

- Объединяй связанные записи в одну программу `ConnectionIO` и выполняй её
  одним вызовом `runDoobie(program)`. Например, `submitHoursBatch` сохраняет
  часы, баланс студента и историю начислений в [одной транзакции](src/main/scala/ru/tpu/project/infra/repository/SprintStudentHoursDoobie.scala).
  Преобразование SQLState в ошибки репозитория находится в [RunDoobie](src/main/scala/ru/tpu/project/infra/repository/RunDoobie.scala).
- Изменения схемы добавляй новой версионной [миграцией Flyway](src/main/resources/db/migration).
  Сохраняй уже применённые миграции. Проверяй миграцию и затронутые запросы
  на [локальном PostgreSQL](../../infra/local/db.dockerfile).

### HTTP и OpenAPI

- Сохраняй HTTP **422** для `RepositoryError.NotFound` и тело `ErrorPayload(code, msg)`.
  Проверяй фактический обработчик ошибки в [OpenApiCommon](src/main/scala/ru/tpu/project/http/openapi/OpenApiCommon.scala)
  и [AppError](src/main/scala/ru/tpu/project/core/domain/error/error.scala).
- При добавлении маршрута проверь `Routes.scala` и подключение зависимостей
  в [local](src/main/scala/ru/tpu/project/app/run/local),
  [dev](src/main/scala/ru/tpu/project/app/run/dev) и [prod](src/main/scala/ru/tpu/project/app/run/prod).
  Проверь, что эндпоинт попадает в нужный список `publicEndpoints` или
  `authedEndpoints` в [GenerateOpenApi](src/main/scala/ru/tpu/project/app/run/GenerateOpenApi.scala).
  Выполни `make generate-api` и проверь оба фронтенда по [общим правилам](../../AGENTS.md#изменение-api).

## Спринты и оценивание

- В месяце два глобальных спринта. [Sprint.calculateDefaultSprints](src/main/scala/ru/tpu/project/core/domain/project/sprint/Sprint.scala)
  делит число дней месяца пополам с округлением вниз для первого спринта.
  Обычно второй спринт начинается 16-го, в феврале — 15-го.
  Проверь также [GenerateSprintsJob](src/main/scala/ru/tpu/project/core/job/GenerateSprintsJob.scala).
- [SprintService](src/main/scala/ru/tpu/project/core/service/sprint/SprintService.scala)
  определяет период проекта от дедлайна второго чекпоинта до дедлайна
  последнего. Если чекпоинтов меньше двух, началом служит дата создания
  проекта в UTC. Если их нет, концом служит дата через четыре месяца после начала.
- В [TimesheetService](src/main/scala/ru/tpu/project/core/service/timesheet/TimesheetService.scala)
  оценивание открывается через 3 и 10 дней от начала спринта по часам сервиса
  (по умолчанию UTC). Указанный в сообщениях четверг совпадает с этими датами
  только при старте в понедельник. Проверяй границы `LockedBeforeMidweek` и
  `Open` для чтения и записи.
- Долг за прошлые спринты блокирует выставление часов по проекту
  (`BlockedOverdue`, `PROJECT_BLOCKED`). Администратор может снять блокировку
  на 14 дней через `project_overrides`. При изменении этих правил добавь
  тесты на границы дат, просрочку и истечение разрешения.

## Проверки и материалы

Добавляй тесты MUnit рядом с [тестами соответствующего слоя](src/test/scala/ru/tpu/project).
Для отдельного набора используй, например, `sbt "testOnly *ProjectServiceSpec"`.
Тесты без БД запускает `make test-backend`, [тесты с PostgreSQL](../../docs/backend/development.md#тесты-с-postgresql)
запускает `make test-backend-integration`. Для запуска обоих наборов с проверкой
порогов scoverage есть `make coverage-backend`. При функциональных изменениях
проверь сценарий по [инструкции локального стенда](../../.agents/skills/local-fullstack-testing/SKILL.md).

Открывай материалы по задаче. В [README бэкенда](README.md) описаны профили
запуска и обработка запросов, в [предметной области](../../docs/domain.md) —
роли, заявки, спринты и баллы. Сверяй выводы [архивных отчётов](../../docs/archive/README.md)
с текущей реализацией.
