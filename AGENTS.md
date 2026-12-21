# AGENTS.md — Инструкция для AI-агентов разработчиков

> **Добро пожаловать в репозиторий бэкенда «Витрина проектов ТПУ»!**
> Этот файл — стартовая точка контекста для любых AI-агентов (Antigravity, Claude Code, Cursor, Copilot, Aider). Прочти его перед выполнением любых задач.
> Полное архитектурное и доменное описание содержится в файле [vitrina_initial.md](docs/vitrina_initial.md).

---

## Загрузка внешних файлов

ВАЖНО: Если ты встречаешь ссылку на файл (например, [vitrina_initial.md](docs/vitrina_initial.md)), используй инструмент Read, чтобы загрузить его по мере необходимости.

Инструкции:

- НЕ загружай заранее все ссылки — используй отложенную (ленивую) загрузку по мере фактической необходимости
- После загрузки считай содержимое обязательными инструкциями, которые переопределяют настройки по умолчанию
- При необходимости следуй ссылкам рекурсивно

## Стек и ключевые инварианты

- **Язык**: Scala 3.7.1 (Синтаксис на отступах, **без фигурных скобок** `{}`: флаги `-rewrite`, `-indent`, `-Xmax-inlines 128`).
- **Стек**: Cats Effect 3.5.x (`IO`), Tapir 1.11.x, Doobie 1.0.x, Circe, PureConfig, PostgreSQL (`pgvector`), Flyway. [Локальный стенд](dev-local/db.dockerfile) использует PostgreSQL 18 и pg_cron.
- **Архитектура**: Луковая / Гексагональная (Onion):
  - `http/routes/` $\to$ декларация Tapir API, DTO, проверка ролей/прав, маппинг `AppError` $\to$ `ErrorPayload`.
  - `core/service/` $\to$ бизнес-логика, транзакции, возвращает `EitherT[F, AppError, A]`.
  - `core/domain/` $\to$ чистые ADT, Enums, case classes.
  - `infra/repository/` $\to$ Doobie SQL (`sql"..."`), возвращает `EitherT[F, RepositoryError, A]`.

---

## Золотые правила для агента (Crucial Constraints)

1. **Синтаксис Scala 3 (Indentation-based)**:
   - Пиши код **без фигурных скобок**: классы, методы, паттерн-матчинг и условия форматируются отступами в 2 пробела и двоеточием (`:`).
2. **Контракт HTTP-статуса `NotFound`**:
   - В Tapir-маршрутах (`OpenApiCommon.scala`) ошибка `AppError.NotFound` транслируется в **HTTP `422 Unprocessable Entity`** (НЕ 404). Не ломай этот контракт.
3. **Спринты: 2 спринта в месяц**:
   - Каждый календарный месяц делится ровно на 2 глобальных спринта: с 1 по 15 число и с 16 по последнее число месяца (длительность ~14–16 дней). Спринты создаются через `SprintService` / `GenerateSprintsJob`.
   - Старт спринтов проекта = дедлайн 2-го чекпоинта; Конец = дедлайн последнего чекпоинта.
4. **Таймшиты и оценивание (Fail-Fast)**:
   - Оценивание ментором открывается в четверг в 00:00 текущей недели (`LockedBeforeMidweek` $\to$ `Open`).
   - Если прошлые недели не оценены вовремя (`BlockedOverdue`), весь проект блокируется. Разблокировка делается админом через `project_overrides` на 14 дней.
5. **Все транзакции Doobie — атомарны**:
   - Если операция затрагивает несколько таблиц (например, начисление баллов в `student_score_balances` и добавление записи в `score_transactions`), объединяй `ConnectionIO` в единую транзакцию.

---

## Верификация изменений

При функциональных изменениях бэкенда, API, авторизации, миграций, seed, фронтендов или локальной инфраструктуры открой [local-fullstack-testing](.agents/skills/local-fullstack-testing/SKILL.md) и проверь изменённый сценарий на стенде. Если меняется только документация, проверь её без запуска стенда.

Не меняй данные и не останавливай сервисы чужого стенда. Для изолированной проверки выбери отдельное имя проекта и свободные порты. Не удаляй тома Docker.

---

## Карта репозитория

src/main/
├── resources/
│   ├── application.conf               # Конфигурация бэкенда (порт, БД, JWT, Infinity)
│   └── db/migration/                  # Миграции Flyway (V1..V11)
└── scala/ru/tpu/project/
    ├── core/
    │   ├── domain/                    # Доменные модели (User, Project, Sprint, Wallet)
    │   ├── service/                   # Сервисы (ProjectService, SprintService, etc.)
    │   └── job/                       # Периодические задачи (GenerateSprintsJob)
    ├── infra/
    │   ├── repository/                # Репозитории Doobie (DoobieProjectRepository, etc.)
    │   ├── database/                  # RunDoobie, маппинг SQLState (23505, 23503)
    │   └── client/                    # HTTP-клиенты (Infinity Client для эмбеддингов)
    ├── http/
    │   ├── routes/                    # Эндпоинты Tapir
    │   ├── middleware/                # AuthMiddleware (Cookie: accessToken)
    │   └── responses/                 # ErrorPayload, ApiResponse
    └── Main.scala                     # Точка входа приложения
dev-local/
└── compose.yml                        # Docker Compose: postgres (pgvector), backend, infinity

---

## Паттерны написания кода

### Пример сервиса (Scala 3 Indentation & EitherT)

```scala
package ru.tpu.project.core.service

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*
import ru.tpu.project.core.domain.project.*
import ru.tpu.project.core.domain.common.AppError
import ru.tpu.project.infra.repository.ProjectRepository

final class ProjectService[F[_]: Async](
  projectRepo: ProjectRepository[F]
):
  def getProject(id: ProjectId): EitherT[F, AppError, Project] =
    projectRepo.findById(id).leftMap(AppError.fromRepoError)
```

### Пример репозитория Doobie

```scala
package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.effect.Async
import doobie.*
import doobie.implicits.*
import ru.tpu.project.core.domain.common.RepositoryError
import ru.tpu.project.infra.database.RunDoobie

final class DoobieProjectRepository[F[_]: Async](
  xa: Transactor[F],
  runDoobie: RunDoobie[F]
) extends ProjectRepository[F]:
  override def findById(id: ProjectId): EitherT[F, RepositoryError, Project] =
    val query = sql"SELECT id, name, status FROM projects WHERE id = $id"
      .query[Project]
      .option

    runDoobie.runOption(query, "Project", id.value.toString)(xa)
```

---

## Дополнительная документация

- [vitrina_initial.md](docs/vitrina_initial.md) — главное системное руководство.
- [backend_architecture_report.md](docs/backend_architecture_report.md) — подробный архитектурный отчет, каталог сущностей и план сервисов.
- [project_timesheet_core.md](docs/project_timesheet_core.md) — детализация таймшитов, автоматов состояний и сетки часов.
- [score_system.md](docs/score_system.md) — спецификация начисления баллов, закрытия дисциплин и магазина.
- [security_and_bugs_audit.md](docs/security_and_bugs_audit.md) — реестр уязвимостей безопасности и критических багов.
- [sprint_code_drift.md](docs/sprint_code_drift.md) — реестр расхождений между спецификацией и реализацией.
- [project_update_api_research.md](docs/project_update_api_research.md) — архитектурное исследование семантики обновления проектов и ролей.
- [Руководство по локальному стенду](.agents/skills/local-fullstack-testing/references/local_testing_guide.md) — запуск стенда, локальный вход и проверка API.
