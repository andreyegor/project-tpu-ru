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
- **Стек**: Cats Effect 3.5.x (`IO`), Tapir 1.11.x, Doobie 1.0.x, Circe, PureConfig, PostgreSQL 16 (`pgvector`), Flyway.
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

Для функциональных изменений бэкенда, API, авторизации, миграций, seed или локальной инфраструктуры недостаточно одних unit-тестов: изменения необходимо проверить на локальном стенде. Изменения только документации проверяются без запуска стенда.

1. Запусти профильные тесты и линтеры для затронутых модулей.
2. Подготовь и подними локальный стенд, затем обязательно примени seed и выполни HTTP smoke:

```bash
python3 dev-local/local-stand.py init   # создаёт .env только при отсутствии файла
python3 dev-local/local-stand.py config
python3 dev-local/local-stand.py start
python3 dev-local/local-stand.py seed
python3 dev-local/local-stand.py smoke
```

3. Проверь сценарий, затронутый изменением, через реальные HTTP-запросы или frontend, включая негативные случаи и права ролей, если они затронуты. Зелёные unit-тесты не заменяют эту проверку.
4. При ошибке смотри `python3 dev-local/local-stand.py status` и `python3 dev-local/local-stand.py logs <service>`. Исправь причину и повтори проверку; не объявляй изменение проверенным при неработающем стенде.
5. Если стенд запускал ты, останови его через `python3 dev-local/local-stand.py stop` с теми же настройками проекта и портов. Не удаляй volumes и не останавливай чужие проекты. Если стенд уже был запущен пользователем, оставь его работать.

Если стандартные порты или Compose-проект заняты, используй отдельные `--project` и `--*-port`. Полная процедура, ролевые проверки и правила очистки: [local_testing_guide.md](docs/local_testing_guide.md) и `.agents/skills/local-fullstack-testing/SKILL.md`.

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
- [local_testing_guide.md](docs/local_testing_guide.md) — руководство по локальному тестированию API, генерации токенов и частым ошибкам.
