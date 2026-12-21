# Архитектурное и доменное руководство: Витрина проектов ТПУ (Backend)

> **Назначение документа**: Этот документ является актуальным, выверенным по исходному коду (`src/`) контекстным руководством для AI-агентов и разработчиков. В нём зафиксированы стек, архитектурные инварианты, доменные модели, логика подсистем, конвенции обработки ошибок и особенности среды разработки.

---

## 1. Стек технологий и окружение разработки

### Стек

- **Язык**: Scala 3.7.1 (активный синтаксис с отступами: `-rewrite`, `-indent`, `-Xmax-inlines 128`).
- **Эффекты**: Cats Effect 3.5.x (`cats.effect.IO`).
- **Слой HTTP / API**: Tapir 1.11.x (с Http4s-server на базе Ember / Blaze).
- **Слой доступа к данным**: Doobie 1.0.x (PostgreSQL драйвер, HikariCP, фрагменты `sql"..."`, маппинг `Read`/`Write`).
- **База данных**: PostgreSQL 16+ с расширением `pgvector`.
- **Миграции**: Flyway (каталог `src/main/resources/db/migration`, версии `V1`..`V11`).
- **Конфигурация**: PureConfig (`application.conf`).
- **JWT / Auth**: JWT (HMAC256) через HttpOnly Cookie (`accessToken`).
- **Векторный поиск**: Интеграция с Infinity Sentence Transformer (`sentence-transformers/all-mpnet-base-v2`).

### ⚠️ Важные ограничения среды разработки для агента

1. **Не запускать `sbt` напрямую в терминале хоста**: В среде выполнения на хост-машине `sbt` не установлен в `PATH` или не предназначен для прямого вызова из скриптов агента.
2. **Docker-окружение**: Сборка, миграции и запуск локальных сервисов производятся через Docker Compose в каталоге `dev-local/`:

   ```bash
   # Сервисы: postgres (с pgvector), backend, infinity (эмбеддинги)
   docker compose -f dev-local/compose.yml up -d
   ```

3. **Любые предположения проверять по исходному коду**: Если документация или старые заметки расходятся с кодом в каталоге `src/`, истиной является код в `src/` и миграции в `src/main/resources/db/migration/`.

---

## 2. Архитектура проекта и слои (Onion / Hexagonal)

Кодовая база структурирована в пакете `ru.tpu.project`:

src/main/scala/ru/tpu/project/
├── core/
│   ├── domain/        # Чистые модели данных (ADTs, Opaque/Value types, Enums)
│   │   ├── auth/      # User, Role, Capability, Session
│   │   ├── project/   # Project, Checkpoint, Platform, ProjectDraft, Moderation
│   │   ├── sprint/    # Sprint, Timesheet, Grading, ProjectOverride
│   │   ├── wallet/    # StudentWallet, Transaction, TransactionType
│   │   └── common/    # Общие структуры (Tag, Paging, etc.)
│   ├── service/       # Бизнес-логика (IO, EitherT, оркестрация репозиториев)
│   └── job/           # Фоновые периодические задачи (GenerateSprintsJob)
├── infra/
│   ├── repository/    # Doobie SQL-репозитории, интерфейсы в core, реализации в Doobie*
│   ├── database/      # RunDoobie, транзакции, сопоставление SQLState
│   ├── client/        # Внешние HTTP-клиенты (Infinity Client для эмбеддингов)
│   └── config/        # Модели конфигурации PureConfig
├── http/
│   ├── routes/        # Эндпоинты Tapir, валидация DTO, сопоставление ответов
│   ├── middleware/    # AuthMiddleware, логирование, CORS
│   └── responses/     # Стандартизированные структуры ответов и ошибок
└── Main.scala         # Точка входа, инициализация ресурсов (ResourceApp.Forever)

### Принципы слоев

1. **Core Domain**: Не зависит от фреймворков и БД (только Cats / Circe / Tapir аннотации, если необходимы для кодеков).
2. **Core Service**: Реализует бизнес-сценарии, работает через абстрактные интерфейсы репозиториев (`ProjectRepository[F]`, `SprintRepository[F]`). Возвращает `EitherT[F, AppError, A]`.
3. **Infra Repository**: Реализует интерфейсы через Doobie. Возвращает `EitherT[F, RepositoryError, A]`.
4. **Http Layer**: Декларирует эндпоинты через Tapir, проверяет авторизацию/роли, транслирует `AppError` в HTTP-ответы `ErrorPayload`.

---

## 3. Обработка ошибок и контракты

### Стек монад

В проекте принят явный монадический стек на `EitherT`:

- В репозиториях: `EitherT[F, RepositoryError, A]`.
- В сервисах: `EitherT[F, AppError, A]`.
- Репозиторные ошибки оборачиваются или транслируются в доменные `AppError`:

  ```scala
  repo.findById(id).leftMap(AppError.fromRepoError)
  ```

### Иерархия `RepositoryError` и `RunDoobie`

Все операции с БД выполняются через хелпер `RunDoobie` (или напрямую в репозитории) с сопоставлением кодов PostgreSQL (`SQLState`):

- `23505` (unique_violation) $\to$ `RepositoryError.Conflict(entity, field, value)`
- `23503` (foreign_key_violation) $\to$ `RepositoryError.NotFound(entity, id)`
- `23502` (not_null_violation) $\to$ `RepositoryError.NotFound(...)`
- Прочие исключения $\to$ `RepositoryError.Internal(cause)`

### Иерархия `AppError` и сопоставление в Tapir (`OpenApiCommon.appErrorToTapir`)

Все ошибки API сериализуются в формат:

```json
{
  "code": "ENTITY_NOT_FOUND",
  "msg": "Project with id 42 not found"
}
```

> ⚠️ **КРИТИЧЕСКИЙ НЮАНС HTTP СТАТУСОВ (Tapir)**:
> В `OpenApiCommon.scala` принято следующее сопоставление статусов:
>
> - `AppError.NotFound` $\to$ **`422 Unprocessable Entity`** (НЕ 404! Не менять без согласования с фронтенд-командой).
> - `AppError.Conflict` $\to$ **`409 Conflict`**.
> - `AppError.Forbidden` $\to$ **`403 Forbidden`**.
> - `AppError.Unauthorized` $\to$ **`401 Unauthorized`**.
> - `AppError.BadRequest` / `Validation` $\to$ **`400 Bad Request`**.
> - `AppError.Internal` $\to$ **`500 Internal Server Error`**.

---

## 4. Конвенции кода Scala 3

1. **Синтаксис без фигурных скобок (Indentation-based)**:
   Используется отступ в 2 пробела вместо `{ ... }` для классов, методов, условий и паттерн-матчинга:

   ```scala
   final class ProjectService[F[_]: Async](
     repo: ProjectRepository[F],
     runDoobie: RunDoobie[F]
   ):
     def getById(id: ProjectId): EitherT[F, AppError, Project] =
       repo.findById(id).leftMap:
         case RepositoryError.NotFound(e, id) => AppError.NotFound(e, id)
         case err => AppError.Internal(err.toString)
   ```

2. **Companion Objects**:
   Фабричные методы, экземпляры кодеков Circe (`deriveCodec`), схемы Tapir (`deriveSchema`) и типы Doobie (`Read`/`Write`) размещаются в companion object соответствующих классов.
3. **Неизменяемость**:
   Все доменные сущности — `case class` с `val` полями. Модификации производятся через `.copy(...)`.

---

## 5. Доменные подсистемы (Domain Deep-Dive)

### 5.1. Пользователи, роли и безопасность

#### Ролевая модель (8 ролей)

В миграциях (`V1__users_and_projects.sql`) и домене (`Role.scala`):

1. `Admin` — полный доступ к администрированию, разблокировке проектов, ручной корректировке балансов.
2. `Curator` — куратор направления/витрины.
3. `Default` — базовый зарегистрированный пользователь без спецправ.
4. `Mentor` — ментор проектных команд, ставит оценки за спринты в таймшите.
5. `Moderator` — проверяет заявки и проекты, публикует или отклоняет.
6. `Roop` — руководитель образовательной программы.
7. `Student` — участник проекта, зарабатывает баллы в кошелек за закрытые спринты.
8. `Teacher` — преподаватель.

#### Авторизация

- Маршруты защищены `AuthenticationMiddleware`.
- Токен передается в `Cookie: accessToken=...` или в заголовке `Authorization: Bearer ...`.
- На уровне роутов используются требования прав `UserCapability` или списки разрешенных ролей:

  ```scala
  securedEndpoint(Role.Admin, Role.Moderator)
  ```

---

### 5.2. Проекты, партнеры, платформы и модерация

#### Жизненный цикл проекта (`ProjectStatus`)

- `Pending` — создан, ожидает первичной модерации.
- `Approved` — одобрен модератором, доступен для выбора студентами/командами.
- `Active` — идет работа над проектом (сформирована команда, запущены спринты).
- `Completed` — проект успешно завершен.
- `Rejected` — отклонен модератором.
- `NeedsRework` — возвращен автору на доработку с замечанием модератора (`moderator_comment`).
- `Archived` — отправлен в архив.

#### Партнеры проекта

Проект может иметь одного из двух видов партнеров (в БД поля `real_partner_id` и `user_partner_id`):

1. `RealPartner` — официальная внешняя организация/компания из справочника (`partners`).
2. `UserPartner` — внутренний заказчик/пользователь системы (`users`).

#### Внешние платформы (`project_platforms`)

Связанные ресурсы проекта с типом `PlatformType`:

- `Repository` (GitHub, GitLab и др.)
- `TaskTracker` (Jira, YouTrack, Kaiten)
- `DesignEnvironment` (Figma и др.)

#### Черновики (`project_drafts`)

Позволяют сохранять незавершенный проект в формате JSONB без строгой валидации обязательных полей до момента финальной отправки на модерацию.

#### Режимы модерации

Хранятся в таблице `system_settings` (`moderation_mode = 'KPP' | ...`). Позволяют гибко переключать пайплайны одобрения проектов. Система также фиксирует жалобы на проекты (`user_complaints`).

---

### 5.3. Спринты (Sprints Engine)

> ⚠️ **ВАЖНОЕ ИСПРАВЛЕНИЕ УСТАРЕВШЕЙ ДОКУМЕНТАЦИИ**:
> Спринты **НЕ** предзаполняются в миграциях Flyway.
> Спринты генерируются динамически по строгому алгоритму.

#### Генерация спринтов

1. **Фоновый джоб `GenerateSprintsJob`**: Запускается при старте приложения и каждые 24 часа. Генерирует 2-недельные спринты на 3 месяца вперед в глобальную таблицу `sprints`.
2. **On-demand в `SprintService.getSprintsByProject`**:
   При запросе спринтов проекта вызывается `ensureSprintsForDateRange(startDate, endDate)`. Если в требуемом диапазоне дат отсутствуют спринты, сервис вычисляет их границы и сохраняет через `sprintRepo.saveMany`.

#### Вычисление дат проекта (Start / End Date)

Даты жизненного цикла проекта привязаны к **контрольным точкам (Checkpoints)**:

- У проекта гарантированно должно быть не менее 3 контрольных точек.
- **Дата старта спринтов проекта** = дедлайн **второго** чекпоинта (`sortedCheckpoints(1).deadline`).
- **Дата окончания проекта** = дедлайн **последнего** чекпоинта (`sortedCheckpoints.last.deadline`).

#### Характеристики спринта

- В каждом календарном месяце ровно **2 глобальных спринта**:
  - Спринт 1: с 1 по 15 число месяца.
  - Спринт 2: с 16 по последнее число месяца (длительность варьируется от 13 до 16 дней в зависимости от месяца).
- Внутри спринта работа и оценивание разделены на две недели (Неделя 1 и Неделя 2).

---

### 5.4. Таймшиты и оценивание (Timesheets & Grading)

Подсистема оценивания фиксирует работу студентов по спринтам и неделям:

#### Структура оценивания

- Оценивание производит **ментор** (`Role.Mentor`) для каждого студента команды проекта.
- Каждый 2-недельный спринт состоит из **Недели 1** (`first_week_hours`) и **Недели 2** (`second_week_hours`).
- Часы/баллы вводятся в диапазоне **0..40** часов на каждую неделю.

#### Временной триггер («Четверг экватора»)

- Оценивание недели становится доступным в **четверг в 00:00** текущей недели (`midweek`).
- До четверга ячейка находится в состоянии `LockedBeforeMidweek`.

#### Конечный автомат состояний оценивания (`GradingState`)

Вычисляется на бэкенде динамически для каждого студента/спринта:

1. `LockedBeforeMidweek` — редактирование закрыто (до четверга 00:00).
2. `Open` — открыто для выставления оценки ментором.
3. `WarningNeedsGrading` — приближается дедлайн оценивания, требуется внимание ментора.
4. `DangerNeedsGrading` — дедлайн близко (меньше суток до закрытия окна).
5. `Closed` — спринт успешно оценен и закрыт.
6. `BlockedOverdue` — спринт просрочен и не был оценен вовремя.

```mermaid
stateDiagram-v2
    [*] --> LockedBeforeMidweek: Начало спринта/недели
    LockedBeforeMidweek --> Open: Четверг 00:00 (Midweek)
    Open --> WarningNeedsGrading: Приближение дедлайна
    WarningNeedsGrading --> DangerNeedsGrading: Критический срок
    DangerNeedsGrading --> Closed: Оценка выставлена ментором
    DangerNeedsGrading --> BlockedOverdue: Дедлайн истек без оценки
    Open --> Closed: Оценка выставлена вовремя
    BlockedOverdue --> Open: Разблокировка админом (Override 14 дней)
```

#### Механизм блокировки проекта (Fail-Fast Overdue Lock)

- Если в прошлых спринтах проекта есть студенты без выставленных оценок в состоянии `BlockedOverdue`, **весь проект блокируется** от дальнейшего оценивания текущих спринтов.
- **Разблокировка**: Администратор выполняет `POST /api/admin/projects/{projectId}/unblock`.
- В таблицу `project_overrides` вносится запись с окном разблокировки:
  `allowed_until = CURRENT_TIMESTAMP + INTERVAL '14 days'`.
- В течение этого окна ментор обязан погасить задолженность по оценкам.

---

### 5.5. Студенческий кошелек и баллы (Student Wallet & Scoring)

#### Начисление баллов

- За каждый закрытый спринт студенту начисляются баллы в таблицу баланса (`student_score_balances`).
- **Номинал**: **`1 отработанный час = 1 балл`** (часы за неделю в диапазоне 0..40).
- Тип транзакции: `TransactionType.EarnedFromSprint` в таблице `score_transactions`.
- Ручные начисления/списания администратором: `TransactionType.AdminAdjustment`.
- Приоритет: баллы сначала закрывают учебную дисциплину (`discipline_target`), а излишек конвертируется в валюту магазина (`store_currency`).

#### Статус покупок в магазине (`StorePurchase`)

- В таблице `score_transactions` в CHECK constraint предусмотрен тип `StorePurchase`.
- В текущей реализации Scala 3 домена списания магазина заблокированы (`// todo в будущем трата баллов`). Не пытаться генерировать транзакции покупок без согласования отдельной задачи на магазин.

---

### 5.6. Векторный и семантический поиск проектов

Проект использует семантический поиск похожих проектов:

- Хранилище: PostgreSQL + расширение `pgvector` (`embedding vector(768)`).
- Эмбеддинги: сервис `infinity` (локально в Docker на порту `7997`), модель `sentence-transformers/all-mpnet-base-v2`.
- Поиск: `POST /api/projects/search/semantic`. Запрос пользователя векторизуется через `InfinityClient`, после чего Doobie выполняет поиск по косинусному расстоянию (`<=>`).

---

## 6. База данных и миграции Flyway

Миграции расположены в `src/main/resources/db/migration/`:

- `V1__users_and_projects.sql` — базовые таблицы: `users`, `partners`, `projects`, `checkpoints`, `tags`, `project_tags`.
- `V2__project_platforms.sql` — ссылки на репозитории, таск-трекеры, дизайн-системы.
- `V3__project_drafts.sql` — черновики проектов в JSONB.
- `V4__user_roles_capabilities.sql` — расширенная ролевая модель и гранулярные права.
- `V5__sprints_and_timesheets.sql` — спринты, таймшиты, оценки, переопределения (`project_overrides`).
- `V6__project_moderation_system.sql` — замечания модераторов, жалобы пользователей, настройки модерации.
- `V7__student_wallet.sql` — кошельки студентов, балансы, журнал транзакций.
- `V8__system_settings.sql` — глобальные конфигурации системы в БД.
- `V9__project_indexes.sql` — оптимизация индексов для выборок и фильтров.
- `V10__pgvector_extension.sql` — подключение `vector` в PostgreSQL.
- `V11__project_embeddings.sql` — таблица эмбеддингов проектов и HNSW/IVFFlat индексы.

---

## 7. Памятка и правила для AI-агентов (Agent Rules & Gotchas)

1. **Строго соблюдать синтаксис Scala 3**: Никаких фигурных скобок для объявлений классов и методов. Использовать двоеточие `:` и отступы в 2 пробела.
2. **Не ломать контракт ошибок Tapir**: Помнить, что `AppError.NotFound` транслируется в HTTP `422 Unprocessable Entity`.
3. **Не делать хардкод спринтов**: Спринты делят месяц пополам (1–15 и 16–конец месяца) и генерируются динамически через `SprintService` / `GenerateSprintsJob`.
4. **Не вызывать `sbt` в терминале**: Проверку кода выполнять через анализ синтаксиса, типов и существующих тестов, либо через запуск команд внутри контейнера, если это явно запрошено пользователем.
5. **Все даты со временем — UTC**: Везде использовать `Instant` или `OffsetDateTime` / `ZonedDateTime` с явным часовым поясом.
6. **Все транзакции Doobie — атомарны**: Обновление нескольких таблиц (например, начисление баллов в кошелек + запись в журнал транзакций) обязано выполняться внутри единого Doobie `ConnectionIO`.
