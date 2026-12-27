# От HTTP-запроса до записи в базе

[Бэкенд](../../apps/backend/README.md) · [HTTP API](../api.md) · [Данные](database.md) · [Изменение кода](development.md)

Бэкенд обслуживает оба интерфейса в одном процессе. В нём же работают
[фоновые задачи](integrations.md). При диагностике сначала определите, где
операция читает данные. Например, каталог получает список ID из Meilisearch,
а карточка проекта читает данные напрямую из PostgreSQL.

## Инициализация

Порядок запуска показан для [local](../../apps/backend/src/main/scala/ru/tpu/project/app/run/local/Server.scala).
[Dev](../../apps/backend/src/main/scala/ru/tpu/project/app/run/dev/Server.scala) и [prod](../../apps/backend/src/main/scala/ru/tpu/project/app/run/prod/Server.scala)
собирают приложение аналогично. Различия перечислены в [описании профилей](configuration.md).

1. [Main](../../apps/backend/src/main/scala/ru/tpu/project/app/run/local/Main.scala) принимает пустой список аргументов
   и запускает `ShowcasebackendServer.run[IO]`. Cats Effect управляет
   ресурсами через `Resource` и удерживает приложение с помощью `useForever`.
2. `Server.loadSecrets` читает окружение. [Repository](../../apps/backend/src/main/scala/ru/tpu/project/app/run/local/Repository.scala)
   применяет миграции Flyway и создаёт `HikariTransactor`. Ошибка миграции
   прерывает запуск до того, как сервер начинает принимать запросы.
3. [ModulesBuilder](../../apps/backend/src/main/scala/ru/tpu/project/app/run/local/ModulesBuilder.scala) создаёт HTTP-клиенты,
   настраивает индекс `projects`, собирает реализации репозиториев и передаёт
   их сервисам. [Modules](../../apps/backend/src/main/scala/ru/tpu/project/app/domain/Modules.scala) хранит готовые зависимости
   для HTTP-обработчиков и фоновых задач.
4. [Routes](../../apps/backend/src/main/scala/ru/tpu/project/app/run/local/Routes.scala) объединяет маршруты через `<+>`.
   [HttpAppBuilder](../../apps/backend/src/main/scala/ru/tpu/project/app/run/local/HttpAppBuilder.scala) добавляет префикс
   `/api`, CORS, журналирование, измерение времени и ограничение тела запроса.
5. Сервер запускает фоновые потоки и HTTP-сервер Ember на `0.0.0.0:8080`.
   Успешный ответ о текущем спринте подтверждает доступ к API и БД.
   Готовность поиска и работу входа проверяют отдельно.

## Где проходит граница ответственности

| Слой | Контракт и пример |
| --- | --- |
| [http/routes](../../apps/backend/src/main/scala/ru/tpu/project/http/routes) | Tapir описывает путь, вход, выход и ошибки. Circe кодирует JSON. [TapirCommon](../../apps/backend/src/main/scala/ru/tpu/project/http/common/TapirCommon.scala) настраивает интерпретатор http4s и ошибки декодирования. |
| [http/middleware](../../apps/backend/src/main/scala/ru/tpu/project/http/middleware) | Преобразует cookie в идентификатор пользователя. Выбор доступных действий и объектов остаётся в сервисе. |
| [core/domain](../../apps/backend/src/main/scala/ru/tpu/project/core/domain) | Содержит типы и ограничения значений. Например, [WorkHours](../../apps/backend/src/main/scala/ru/tpu/project/core/domain/project/sprint/WorkHours.scala) представляет часы за неделю. |
| [core/service](../../apps/backend/src/main/scala/ru/tpu/project/core/service) | Выполняет сценарий, проверяет полномочия, строит DTO. [ProjectService](../../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProjectService.scala) использует интерфейсы [core/algebra](../../apps/backend/src/main/scala/ru/tpu/project/core/algebra). |
| [infra/repository](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository) | Реализует интерфейсы хранения с помощью Doobie. [ProjectDoobie](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/ProjectDoobie.scala) собирает проект из нескольких связанных записей. |
| [infra/client](../../apps/backend/src/main/scala/ru/tpu/project/infra/client), [infra/storage](../../apps/backend/src/main/scala/ru/tpu/project/infra/storage) | Преобразуют вызовы приложения в HTTP-запросы к ТПУ, Meilisearch и Infinity или операции с файлами. |

Сервисы обычно возвращают `EitherT[F, AppError, A]`, репозитории —
`EitherT[F, RepositoryError, A]`. В обработчике `.value` даёт
`F[Either[AppError, A]]`. Ветка `Left` проходит через
[преобразование ошибок](access.md#ошибки-http). Исключения за пределами
этой модели, например неизвестный SQLState, могут дойти до обработчика ошибок сервера.

## Чтение каталога

Для сравнения двух способов чтения на [локальном стенде](../local-development.md#тестовые-данные)
после загрузки демонстрационных данных выполните из корня репозитория следующее.

```bash
API="http://127.0.0.1:${BACKEND_PORT:-8080}/api"
curl -q -fsS "$API/projects?status=InProgress&sort=created_desc&limit=5"
curl -q -fsS "$API/projects/j-9xik6V"
```

1. [ProjectRoutes](../../apps/backend/src/main/scala/ru/tpu/project/http/routes/project/ProjectRoutes.scala) собирает
   [ProjectSearchQuery](../../apps/backend/src/main/scala/ru/tpu/project/core/algebra/client/search/ProjectSearchClient.scala).
   По умолчанию `offset=0`, `limit=20`, `sort=relevance`. Обработчик приводит
   смещение к неотрицательному значению и ограничивает размер страницы диапазоном 1–100.
2. `ProjectService.searchProjects` уточняет [доступ к статусам](../domain.md#жизненный-цикл-проекта).
   Для `onlyApplied=true` он запрашивает ID через
   [ApplicationDoobie.findAllAppliedProjectIds](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/ApplicationDoobie.scala).
   Этот SQL ищет записи по ID пользователя без фильтра по типу и статусу.
   Гостю или пользователю без подходящих ID сервис сразу возвращает пустую страницу.
3. [MeilisearchProjectClient](../../apps/backend/src/main/scala/ru/tpu/project/infra/client/meilisearch/MeilisearchProjectClient.scala)
   применяет фильтры, сортировку и пагинацию, запрашивая только ID. В ответе
   [ProjectSearchResponse](../../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProjectSearchResponse.scala)
   `total` берётся из `estimatedTotalHits`. Содержимое `hits` сервер собирает
   через `ProjectDoobie.findMany` в порядке ID из поиска. Для вошедшего
   пользователя добавляется признак «нравится».
4. `ProjectService.getProject` для одной карточки обращается к `projectRepo.find`,
   добавляет число ожидающих откликов по ролям и, если пользователь вошёл, данные о его
   заявках и отметке «нравится». Признак `hasPendingProposal` доступен владельцу
   и пользователям с `CanReviewProjects`. Фильтр статусов каталога здесь не применяется.

Оба метода используют [ProjectResponse.fromProject](../../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProjectResponse.scala).
В поиске `roles[].applicationsCount` получает значение по умолчанию `0`,
а `roles[].isAppliedByMe` и `roles[].hasPendingInvitation` не заполняются.
Для отображения откликов и приглашений загрузите карточку по ID. В ней
счётчик учитывает только записи типа `Application` в статусе `Pending`.

Проверьте [состояние индекса](integrations.md#поиск-проектов), если чтение по ID
даёт свежую карточку, а запрос с фильтром по статусу даёт неожиданный результат.

## Изменение проекта

Обработчик `PATCH /api/projects/{projectId}` вызывает `ProjectService.updateProject`.
Сервис проверяет право `CanManageOwnProjects`, ограничения на поля для наставника,
владение и статус проекта. [ProjectUpdateReconciler](../../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProjectUpdateReconciler.scala)
собирает обновление с учётом уже сохранённых данных.

- В `Pending` и `NeedsRework` вызов `updateProjectAggregated` меняет проект.
  Сервис повторно читает карточку и отправляет её на переиндексацию.
- В `Recruiting`, `RecruitmentCompleted` и `InProgress`
  [ProposalService](../../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProposalService.scala) сохраняет
  предложение. В ответе остаются прежние поля проекта и `hasPendingProposal=true`.
  При одобрении сервис проверяет актуальное состояние и заново строит обновление.
  [ProjectProposalDoobie.applyReview](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/ProjectProposalDoobie.scala)
  фиксирует решение вместе с изменениями проекта. Затем сервис обновляет индекс.
- В остальных состояниях сервис отклоняет изменение с `INVALID_PROJECT_STATUS`.

Воспроизвести отложенное изменение можно по [примеру с учётной записью наставника](../local-development.md#изменение-проекта-через-модерацию).

## Граница транзакции на примере часов

[TimesheetRoutes](../../apps/backend/src/main/scala/ru/tpu/project/http/routes/timesheet/TimesheetRoutes.scala) принимает
`POST /api/projects/{projectId}/sprints/{sprintId}/hours`.
[TimesheetService.submitSprintHours](../../apps/backend/src/main/scala/ru/tpu/project/core/service/timesheet/TimesheetService.scala)
проверяет связь спринта с проектом, права, сроки, задолженность и состав команды.
Затем [SprintStudentHoursDoobie.submitHoursBatch](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/SprintStudentHoursDoobie.scala)
обрабатывает записи в одной программе `ConnectionIO`.

1. Для повторов пары `(studentId, weekNumber)` внутри пакета берётся последняя запись.
2. Репозиторий создаёт недостающие строки кошельков, блокирует их через `FOR UPDATE`
   в порядке ID студентов и читает сохранённые часы.
3. Уменьшение любого значения приводит к `DecreaseRejected` до записи новых часов.
   При успехе сохраняются часы. Только положительная разница увеличивает баланс
   и добавляет запись в историю начислений.
4. [RunDoobie](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/RunDoobie.scala) выполняет программу через
   `.transact(xa)`. При успехе HTTP-обработчик возвращает `204`.
   Когда клиент повторяет уже принятую ведомость, разница равна нулю.

Вызовы разных методов репозиториев внутри одного `for` сервиса обычно используют
отдельные транзакции. Для связанных записей соберите одну программу и вызовите
`runDoobie` один раз. Внешний HTTP-вызов к поиску выполняется отдельно, поэтому
ошибки индексации требуют [сверки с БД](integrations.md#поиск-проектов).
