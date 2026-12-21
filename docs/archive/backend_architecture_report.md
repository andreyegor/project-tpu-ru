# Архитектурный отчёт: Бэкенд «Витрина проектов ТПУ»

## Анализ текущего состояния, каталог сущностей и стратегия перехода к модульной/сервисной архитектуре

> **Дата составления:** Сентябрь 2026 г.  
> **Основа анализа:** Исходный код `src/` (Scala 3, Cats Effect, Tapir, Doobie), Flyway-миграции `V1`..`V11`, конфигурация `compose.yml` и эксплуатационная документация.  
> **Цель отчёта:** Служить техническим фундаментом для рефакторинга монолита, разбиения на независимые модули и проектирования целевой распределённой архитектуры с новыми сервисами на **Java**, **Node.js** и **Python**.

---

## Содержание

- [Архитектурный отчёт: Бэкенд «Витрина проектов ТПУ»](#архитектурный-отчёт-бэкенд-витрина-проектов-тпу)
  - [Анализ текущего состояния, каталог сущностей и стратегия перехода к модульной/сервисной архитектуре](#анализ-текущего-состояния-каталог-сущностей-и-стратегия-перехода-к-модульнойсервисной-архитектуре)
  - [Содержание](#содержание)
  - [1. Текущий стек и архитектурный обзор](#1-текущий-стек-и-архитектурный-обзор)
    - [1.1. Технологический стек](#11-технологический-стек)
    - [1.2. Архитектурная топология (Onion / Hexagonal)](#12-архитектурная-топология-onion--hexagonal)
  - [2. Каталог сущностей и структура данных](#2-каталог-сущностей-и-структура-данных)
    - [2.1. Классификация сущностей и таблиц БД](#21-классификация-сущностей-и-таблиц-бд)
    - [2.2. Bounded Contexts (Ограниченные контексты DDD)](#22-bounded-contexts-ограниченные-контексты-ddd)
  - [3. Транзакционное ядро: что ОБЯЗАНО остаться в основном сервисе и БД](#3-транзакционное-ядро-что-обязано-остаться-в-основном-сервисе-и-бд)
    - [3.1. Таймшиты, Спринты и Начисление баллов (Критический ACID-контур)](#31-таймшиты-спринты-и-начисление-баллов-критический-acid-контур)
    - [3.2. Комплектование команд и квоты ролей](#32-комплектование-команд-и-квоты-ролей)
    - [3.3. Блокировки проектов и контроль переопределений (Fail-Fast)](#33-блокировки-проектов-и-контроль-переопределений-fail-fast)
    - [3.4. Идентификация, сессии и RBAC-авторизация](#34-идентификация-сессии-и-rbac-авторизация)
  - [4. Модули для выноса в отдельные сервисы (Java / Node.js / Python)](#4-модули-для-выноса-в-отдельные-сервисы-java--nodejs--python)
    - [4.1. Сервисы на Python (AI, Semantic Search, Рекомендации)](#41-сервисы-на-python-ai-semantic-search-рекомендации)
      - [Сервис: **`ai-matching-service` (FastAPI / Celery / PyTorch)**](#сервис-ai-matching-service-fastapi--celery--pytorch)
    - [4.2. Сервисы на Java (Отчёты, Ведомости, TPU Integration Gateway)](#42-сервисы-на-java-отчёты-ведомости-tpu-integration-gateway)
      - [Сервис А: **`reporting-document-service` (Spring Boot 3 / Apache POI / JasperReports)**](#сервис-а-reporting-document-service-spring-boot-3--apache-poi--jasperreports)
      - [Сервис Б: **`tpu-integration-gateway` (Java / Quarkus или Spring Cloud Gateway)**](#сервис-б-tpu-integration-gateway-java--quarkus-или-spring-cloud-gateway)
    - [4.3. Сервисы на Node.js (Уведомления, Мессенджеры, Real-time, Магазин)](#43-сервисы-на-nodejs-уведомления-мессенджеры-real-time-магазин)
      - [Сервис А: **`notification-dispatcher-service` (NestJS / TypeScript)**](#сервис-а-notification-dispatcher-service-nestjs--typescript)
      - [Сервис Б: **`merch-store-service` (NestJS / Fastify) — Модуль магазина мерча**](#сервис-б-merch-store-service-nestjs--fastify--модуль-магазина-мерча)
  - [5. Целевая архитектура и схемы взаимодействия](#5-целевая-архитектура-и-схемы-взаимодействия)
    - [5.1. Паттерн «Transactional Outbox \& Event-Driven Architecture»](#51-паттерн-transactional-outbox--event-driven-architecture)
      - [Как это работает](#как-это-работает)
    - [5.2. Сравнение подходов: Модульный монолит vs Микросервисы](#52-сравнение-подходов-модульный-монолит-vs-микросервисы)
  - [6. Дорожная карта перехода (Roadmap) и матрица рисков](#6-дорожная-карта-перехода-roadmap-и-матрица-рисков)
    - [Матрица рисков декомпозиции](#матрица-рисков-декомпозиции)
  - [Заключение и итоговые рекомендации](#заключение-и-итоговые-рекомендации)

---

## 1. Текущий стек и архитектурный обзор

### 1.1. Технологический стек

- **Язык разработки:** Scala 3.7.1 с синтаксисом на отступах (`-rewrite`, `-indent`, `-Xmax-inlines 128`).
- **Среда эффектов:** Cats Effect 3.5.x (`cats.effect.IO`, `Async`, `ResourceApp`).
- **HTTP / REST Слой:** Tapir 1.11.x, серверная обвязка на базе Http4s (Ember Server/Client).
- **Слой доступа к данным:** Doobie 1.0.x (PostgreSQL, HikariCP, `ConnectionIO`, фрагменты `sql"..."`).
- **СУБД:** PostgreSQL 16 с расширениями `pgvector`, `pg_trgm`, `pg_cron`.
- **Миграции схемы:** Flyway (11 миграций `V1__skills.sql` — `V11__project_overrides.sql`).
- **Поиск и AI:** Meilisearch (полнотекстовый поиск проектов) + Infinity Sentence Transformer (`sentence-transformers/all-mpnet-base-v2`, эмбеддинги 312/768 dim).
- **Аутентификация:** Внешний OAuth2/SSO ТПУ (`TPUAPIClient`), сессионные HttpOnly Cookies (`accessToken`).

### 1.2. Архитектурная топология (Onion / Hexagonal)

Текущая организация проекта разбита на четыре основных слоя:

1. `core/domain`: Неизменяемые доменные модели (ADTs, Opaque Types, Value Objects, Enums). Не зависят от фреймворков хранения.
2. `core/service` и `core/algebra`: Интерфейсы репозиториев/клиентов и реализация бизнес-логики. Возвращают стек `EitherT[F, AppError, A]`.
3. `infra/repository` и `infra/client`: Реализация репозиториев на Doobie SQL (`EitherT[F, RepositoryError, A]`), клиенты к внешним API (Meilisearch, Infinity, UniAPI ТПУ).
4. `http/routes`: Декларации Tapir-эндпоинтов, DTO-валидация, сопоставление `AppError` $\to$ `ErrorPayload` (включая конвенцию: `AppError.NotFound` $\to$ HTTP 422).

---

## 2. Каталог сущностей и структура данных

### 2.1. Классификация сущностей и таблиц БД

Все таблицы распределены по функциональным доменам:

| Домен / Подсистема | Таблицы БД | Тип / Роль в архитектуре | Описание и связи |
| --- | --- | --- | --- |
| **Справочники (Catalogs)** | `courses_catalog`, `schools_catalog`, `user_roles_catalog`, `project_types_catalog`, `project_statuses_catalog`, `project_role_types_catalog`, `project_role_applications_statuses_catalog`, `project_role_application_types_catalog`, `platforms`, `tag_groups`, `tags`, `skills` | Reference Data / Read-mostly | Фиксированные словари системы. Связаны внешними ключами `ON DELETE RESTRICT`. Изменяются редко (администратором). |
| **IAM & Профили пользователей** | `users`, `user_student_details`, `user_roles`, `user_roles_schools`, `user_roles_projects`, `user_skills` | Master Data / Root Aggregate | Профили пользователей ТПУ, роли (8 ролей: Admin, Curator, Default, Mentor, Moderator, Roop, Student, Teacher), школа, учебная группа, курс, скиллы. |
| **Сессии и безопасность** | `sessions`, `oauth_sessions` | Operational Data | Локальные сессии JWT (хэш токена) и зашифрованные OAuth-токены ТПУ (AES-GCM). Очищаются по расписанию через `pg_cron`. |
| **Проекты и спецификации (PRD)** | `projects`, `study_project_details`, `case_project_details`, `real_project_details`, `project_audiences`, `project_drafts`, `project_tags`, `project_likes`, `project_partners`, `project_platform_links` | Core Aggregate Root | Паспорт проекта с тремя типами детализации (Study, Case, Real), целевые аудитории, черновики (JSONB), привязка партнеров (`real_partner_id` или `user_partner_id`), внешние платформы (GitHub, Jira, Figma). |
| **Чекпоинты и Этапы** | `checkpoints`, `checkpoint_items` | Scheduling / Config | Наборы контрольных точек с дедлайнами. Проект привязан к чекпоинту; дедлайны чекпоинтов определяют границы спринтов и автоматическую смену статусов. |
| **Команды и Заявки** | `project_roles`, `project_role_places`, `project_role_skills`, `project_role_applications` | Transactional Operational | Вакансии в проекте (`places_count`, `min_places_count`), привязанные участники (`project_role_places`), заявки студентов и приглашения от ментора со статусами (Pending, Approved, Rejected, etc.). |
| **Спринты и Таймшиты** | `sprints`, `sprint_student_hours`, `project_overrides` | High-Value Transactional | 14-дневные глобальные спринты, еженедельная сетка часов студентов (0..40 часов в неделю 1 и 2), окно разблокировки проектов админом (14 дней). |
| **Кошелёк и Геймификация** | `student_score_balances`, `score_transactions` | Financial / Ledger | Баланс баллов студента (`current_discipline_score`, `discipline_target`, `store_currency`) и журнал транзакций (начисления за спринты `EarnedFromSprint`, админские правки `AdminAdjustment`, покупки в магазине `StorePurchase`). |
| **Модерация и Жалобы** | `user_complaints`, `system_settings` | Governance | Жалобы пользователей на проекты/людей, режим модерации (`moderation_mode = 'KPP'`), замечания модератора. |

```mermaid
erDiagram
    USERS ||--o{ USER_ROLES : has
    USERS ||--o{ USER_SKILLS : possesses
    USERS ||--o{ SESSIONS : authenticates
    USERS ||--o{ PROJECT_ROLE_PLACES : member_of
    USERS ||--o{ SPRINT_STUDENT_HOURS : logs_hours
    USERS ||--|| STUDENT_SCORE_BALANCES : owns

    PROJECTS ||--o{ PROJECT_ROLES : defines
    PROJECTS ||--o{ PROJECT_TAGS : labeled_by
    PROJECTS ||--o{ PROJECT_PLATFORM_LINKS : integrates
    PROJECTS ||--o{ SPRINT_STUDENT_HOURS : tracks

    CHECKPOINTS ||--o{ CHECKPOINT_ITEMS : contains
    PROJECTS }o--|| CHECKPOINTS : guided_by

    PROJECT_ROLES ||--o{ PROJECT_ROLE_PLACES : fills
    PROJECT_ROLES ||--o{ PROJECT_ROLE_APPLICATIONS : receives

    SPRINTS ||--o{ SPRINT_STUDENT_HOURS : records

    STUDENT_SCORE_BALANCES ||--o{ SCORE_TRANSACTIONS : ledger
```

---

### 2.2. Bounded Contexts (Ограниченные контексты DDD)

Анализ предметной области выявил 8 чётких контекстов:

```mermaid
flowchart TD
    subgraph CoreDomain ["Транзакционное Ядро (Основной сервис + Основная БД)"]
        IAM["1. Identity & Access (IAM)"]
        ProjectsCore["2. Project Lifecycle & Showcase"]
        Staffing["3. Team Staffing & Applications"]
        TimesheetEngine["4. Sprints & Timesheet Engine"]
        ScoringCore["5. Wallet Ledger & Core Scoring"]
    end

    subgraph PeripheryServices ["Периферия: Кандидаты на вынос"]
        AIService["6. AI & Semantic Search (Python)"]
        ReportingService["7. Analytics & Document Engine (Java)"]
        UniGateway["8. University Sync & LMS Gateway (Java)"]
        NotificationService["9. Notifications & Messengers (Node.js)"]
        MarketplaceService["10. Student Store & Merch (Node.js)"]
    end

    TimesheetEngine -->|ACID DB Transaction| ScoringCore
    Staffing -->|FK & Place Locks| ProjectsCore
    TimesheetEngine -->|Check Overdue| Staffing
    
    CoreDomain -.->|Domain Events / Outbox| NotificationService
    CoreDomain -.->|Domain Events / Outbox| AIService
    CoreDomain -.->|Read Replica / Events| ReportingService
    UniGateway -.->|Sync Users / Statuses| IAM
    MarketplaceService -.->|Reserve / Debit API| ScoringCore
```

---

## 3. Транзакционное ядро: что ОБЯЗАНО остаться в основном сервисе и БД

Попытка безоглядно разделить монолит на микросервисы «по таблицам» приведёт к катастрофическим последствиям: распределённым дедлокам, потере атомарности начислений и феномену «грязного чтения». Ниже представлены модули, которые **должны остаться в едином транзакционном контуре (одна СУБД, единый сервис)**.

### 3.1. Таймшиты, Спринты и Начисление баллов (Критический ACID-контур)

В файле [`SprintStudentHoursDoobie.scala`](file:///c:/Users/Pavel/IdeaProjects/tpu-vitrina-test/src/main/scala/ru/tpu/project/infra/repository/SprintStudentHoursDoobie.scala#L98-L180) реализован метод `submitHoursBatch`. Он выполняет в рамках **одной неделимой `ConnectionIO`-транзакции** следующие операции:

1. `ensureWalletRow(studentId)` — гарантия наличия кошелька.
2. `lockWallet(studentId)` — пессимистическая блокировка кошелька (`SELECT ... FOR UPDATE`), сериализующая параллельные попытки начисления.
3. `upsertHoursRow(...)` — обновление часов в `sprint_student_hours`.
4. `creditWallet(...)` — пересчёт баланса в `student_score_balances` с автоматическим распределением: закрытие дисциплины $\to$ излишек в валюту магазина.
5. `insertEarnedTransaction(...)` — аудит-запись в финансовый журнал `score_transactions`.

> [!IMPORTANT]
> **Почему нельзя разделять на разные БД:**  
> Если вынести `StudentWallet` в отдельный микросервис со своей БД:
>
> - Сбой сети между записью часов и вызовом кошелька оставит часы выставленными, но баллы не начисленными.
> - Потребуется распределённая двухфазная фиксация (2PC) либо сложная компенсационная сага. Любая несогласованность приведет к прямому искажению академической успеваемости студентов и баллов ТПУ.
> - **Вердикт:** `sprints`, `sprint_student_hours`, `student_score_balances`, `score_transactions` обязаны оставаться в единой транзакционной БД.

### 3.2. Комплектование команд и квоты ролей

Флоу одобрения заявок [`ApplicationService.scala`](file:///c:/Users/Pavel/IdeaProjects/tpu-vitrina-test/src/main/scala/ru/tpu/project/core/service/application/ApplicationService.scala#L140-L200) тесно завязан на таблицы:

- `project_roles` (ограничение `places_count`)
- `project_role_places` (фактический состав команды)
- `project_role_applications` (заявки студентов)

Одобрение заявки (`Approved`) проверяет `count(places) < places_count` и мгновенно вставляет запись в `project_role_places`. Разделение этих таблиц приведет к состоянию гонки (Race Condition) и овербукингу ролей (когда два ментора или ментор и скрипт одновременно одобрят заявки, превысив лимит мест).

### 3.3. Блокировки проектов и контроль переопределений (Fail-Fast)

Бизнес-правило ТПУ: если у проекта есть хотя бы один активный студент, которому вовремя не выставили оценку за прошедший спринт, **проект блокируется целиком** ([`TimesheetService.scala:184-194`](file:///c:/Users/Pavel/IdeaProjects/tpu-vitrina-test/src/main/scala/ru/tpu/project/core/service/timesheet/TimesheetService.scala#L184-L194)).  
Запрос `hasUngradedPastSprints` выполняет тяжелый `CROSS JOIN` по студентам проекта (`project_role_places`), календарю спринтов (`sprints`), окну дат чекпоинтов (`checkpoint_items`) и наличию оценок (`sprint_student_hours`).

- Проверка выполняется на каждый сабмит часов и на каждый запрос статуса оценивания.
- Если эти данные будут в разных сервисах, каждый HTTP-запрос ментора потребует каскада из 4 межсервисных REST-вызовов с агрегацией сотен строк в памяти сервиса, что обрушит производительность.

### 3.4. Идентификация, сессии и RBAC-авторизация

Таблицы `users`, `user_roles`, `user_roles_schools`, `user_roles_projects` и `sessions` составляют базу авторизации. На их основе вычисляются динамические права (`UserCapability`).

- До тех пор, пока авторизация опирается на прямые проверки ролей в БД для каждого эндпоинта, ядро пользователей должно быть доступно монолиту с минимальной задержкой (in-database lookup).

---

## 4. Модули для выноса в отдельные сервисы (Java / Node.js / Python)

Для снижения нагрузки на Scala-монолит, ускорения разработки и привлечения разработчиков со знанием других языков, архитектурно обоснован вынос следующих компонентов:

```mermaid
classDiagram
    class Python_AIService {
        +generateEmbeddings()
        +semanticSearchProjects()
        +matchCandidateRoles()
        +extractSkillsFromDescription()
    }
    class Java_ReportingService {
        +generateProjectPassportDocx()
        +generateDisciplineAttestationXlsx()
        +exportSemesterTimesheetCsv()
        +buildAccreditationSummaryPdf()
    }
    class Java_UniApiGateway {
        +syncStudentProfiles()
        +verifyTpuOAuthTokens()
        +cacheAcademicCurriculum()
        +circuitBreakerAndRateLimiter()
    }
    class Node_NotificationService {
        +sendTelegramAlert()
        +sendEmailDigest()
        +pushVkNotification()
        +handleMidweekDeadlines()
    }
    class Node_MerchStoreService {
        +listStoreItems()
        +createOrder()
        +reserveWalletCurrency()
        +confirmDelivery()
    }
```

---

### 4.1. Сервисы на Python (AI, Semantic Search, Рекомендации)

#### Сервис: **`ai-matching-service` (FastAPI / Celery / PyTorch)**

- **Почему Python:**  
  Абсолютный отраслевой стандарт для ML/NLP. Текущее решение опирается на внешний контейнер `infinity` (`sentence-transformers/all-mpnet-base-v2`) и тяжелый фоновый джоб на Scala [`UpdateVectorsJob.scala`](file:///c:/Users/Pavel/IdeaProjects/tpu-vitrina-test/src/main/scala/ru/tpu/project/core/job/UpdateVectorsJob.scala), который периодически опрашивает БД, пакует строки и обновляет вектора в PostgreSQL (`vector(312)`).
- **Зона ответственности нового сервиса:**
  1. **Семантический поиск:** векторизация запросов пользователей и гибридный поиск (Keyword BM25 + Dense Vectors) без нагрузки на основную БД.
  2. **Умный подбор команд (AI Recommender):** анализ резюме/скиллов студента и ранжирование проектов, где эти навыки наиболее востребованы.
  3. **Автогенерация тегов и скиллов:** извлечение ключевых технологий из текстового описания проекта с помощью легковесных LLM.
- **Хранилище данных сервиса:** Векторная СУБД (Qdrant / Milvus) или собственная схема PostgreSQL с `pgvector`.
- **Протокол интеграции:**
  - *Запись:* Подписка на события `ProjectCreated`, `ProjectUpdated`, `UserUpdated` из брокера сообщений (Kafka/RabbitMQ). Сервис асинхронно обновляет эмбеддинги.
  - *Чтение:* gRPC / REST эндпоинт `GET /api/v1/recommendations/projects?userId=...` для фронтенда или основного бэкенда.

---

### 4.2. Сервисы на Java (Отчёты, Ведомости, TPU Integration Gateway)

#### Сервис А: **`reporting-document-service` (Spring Boot 3 / Apache POI / JasperReports)**

- **Почему Java:**  
  В корне репозитория накопились артефакты отчетов: `отчет.docx`, `assemble_report.py`, `document_paras.json`, `plan_hours.csv`. Обработка офисных документов Word (DOCX) и Excel (XLSX) на Scala/Cats Effect сложна из-за отсутствия зрелых нативных библиотек. На Java библиотека **Apache POI** и **Docx4j** являются де-факто мировым стандартом надежности.
- **Зона ответственности нового сервиса:**
  1. Генерация официальных **паспортов проектов** в формате `.docx` по утвержденным университетским шаблонам.
  2. Формирование **экзаменационных ведомостей и протоколов закрытия дисциплин** (УИРС/НИРС) со сводками часов и баллов студентов.
  3. Экспорт больших объемов данных в Excel/CSV для деканатов, кураторов и руководителей образовательных программ (РООП).
- **Протокол интеграции:** Асинхронный запуск задач генерации отчетов. Сервис читает данные из аналитической реплики БД (Read-Only Replica), загружает сгенерированный файл в S3 (MinIO) и возвращает подписанную ссылку (Presigned URL).

#### Сервис Б: **`tpu-integration-gateway` (Java / Quarkus или Spring Cloud Gateway)**

- **Почему Java:**  
  Аудит безопасности ([`security_and_bugs_audit.md:72-86`](file:///c:/Users/Pavel/IdeaProjects/tpu-vitrina-test/security_and_bugs_audit.md#L72-L86)) показал, что текущий `UpdateUserDataJob` на Scala нестабилен: сбой внешнего TPU API приводит к массовому отзыву сессий и потере роли `Student`. Java-стек предоставляет проверенные инструменты обеспечения отказоустойчивости: **Resilience4j** (Circuit Breaker, Rate Limiter, Retry), кэширование Caffeine/Redis.
- **Зона ответственности нового сервиса:**
  1. Изоляция нестабильного внешнего REST/SOAP API университета ТПУ.
  2. Буферизация и кэширование справочников кафедр, групп и контингента студентов.
  3. Санитизация логов: предотвращение утечки клиентских секретов (`client_secret`, `apiKey`) и персональных токенов.

---

### 4.3. Сервисы на Node.js (Уведомления, Мессенджеры, Real-time, Магазин)

#### Сервис А: **`notification-dispatcher-service` (NestJS / TypeScript)**

- **Почему Node.js:**  
  Легковесный I/O, богатейшая экосистема для работы с мессенджерами (Telegram Bot API, VK Teams, Element/Matrix), отправки Email и WebPush.
- **Зона ответственности нового сервиса:**
  1. Оповещение менторов об экваторе недели (четверг 00:00) и дедлайнах оценивания (`WarningNeedsGrading`, `DangerNeedsGrading`).
  2. Уведомление студентов о смене статуса заявки (`Approved`, `Rejected`) или приглашении в команду.
  3. Интерактивный Telegram-бот для студентов и менторов (просмотр баланса часов, напоминания, быстрые подтверждения).
- **Протокол интеграции:** Полностью Event-Driven. Сервис слушает события из брокера очередей: `TimesheetDeadlineApproaching`, `ApplicationSubmitted`, `ProjectBlocked`.

#### Сервис Б: **`merch-store-service` (NestJS / Fastify) — Модуль магазина мерча**

- **Контекст:** В миграции `V7__student_wallet.sql` уже зарезервированы поля `store_currency` и тип транзакции `StorePurchase`, но в кодовой базе Scala функционал магазина сознательно заблокирован (`// todo в будущем трата баллов`).
- **Зона ответственности нового сервиса:**
  1. Каталог брендированной продукции и мерча ТПУ, вариации товаров (размеры, цвета), учет остатков на складе.
  2. Оформление заказов, история покупок, выдача в пунктах выдачи университета.
- **Протокол списания баллов:** Паттерн двухфазного списания через API транзакционного ядра:

  ```mermaid
  sequenceDiagram
      autonumber
      participant Student as Студент (Фронтенд)
      participant Store as Merch Store Service (Node.js)
      participant Core as Core Backend (Scala/Postgres)

      Student->>Store: Оформить заказ (Товар, 150 баллов)
      Store->>Core: POST /api/internal/wallet/hold (studentId, 150)
      Core-->>Store: HoldId (Баллы временно заморожены)
      Store->>Store: Резервирование товара на складе
      alt Товар подтвержден
          Store->>Core: POST /api/internal/wallet/capture (HoldId, txType=StorePurchase)
          Core-->>Store: OK (Баланс списан, транзакция зафиксирована)
          Store-->>Student: Заказ успешно создан!
      else Сбой / Нет товара
          Store->>Core: POST /api/internal/wallet/release (HoldId)
          Core-->>Store: OK (Заморозка снята)
          Store-->>Student: Ошибка оформления, баллы возвращены
      end
  ```

---

## 5. Целевая архитектура и схемы взаимодействия

### 5.1. Паттерн «Transactional Outbox & Event-Driven Architecture»

Главная опасность перехода к микросервисам — попытка связать сервисы цепочками синхронных HTTP/REST вызовов (антипаттерн «Распределённый монолит»).  
Для надежного выноса функционала на Node.js, Python и Java без потери транзакционной целостности внедряется паттерн **Transactional Outbox**:

```mermaid
flowchart LR
    subgraph CoreService ["Основной сервис (Scala 3 / Cats Effect)"]
        BizLogic["Бизнес-логика (submitSprintHours, etc.)"]
        MainDB[(Основная БД PostgreSQL)]
        OutboxRelay["Outbox Relay / Debezium CDC"]
    end

    subgraph MessageBroker ["Шина сообщений (RabbitMQ / Apache Kafka)"]
        TopicProjects["topic: projects.events"]
        TopicTimesheet["topic: timesheet.events"]
        TopicWallets["topic: wallet.events"]
    end

    subgraph ExternalConsumers ["Внешние сервисы"]
        AIService["AI & Recommendations (Python)"]
        NotifService["Notifications & Telegram (Node.js)"]
        DocService["DOCX/XLSX Reporting (Java)"]
    end

    BizLogic -->|1. Единая ACID транзакция| MainDB
    MainDB ---|Таблицы бизнес-данных + таблица outbox_events| MainDB
    MainDB -->|2. Чтение событий| OutboxRelay
    OutboxRelay -->|3. At-Least-Once Delivery| MessageBroker

    TopicProjects --> AIService
    TopicTimesheet --> NotifService
    TopicWallets --> DocService
```

#### Как это работает

1. Когда ментор выставляет часы в `TimesheetService`, в рамках **той же самой транзакции PostgreSQL** в таблицу `outbox_events` записывается событие:

   ```json
   {
     "event_id": "uuid-1",
     "event_type": "SprintHoursSubmitted",
     "aggregate_id": "project-42",
     "payload": { "sprintId": "2026_10_S1", "studentsGraded": 5 },
     "created_at": "2026-09-18T12:00:00Z"
   }
   ```

2. Отдельный процесс (Debezium CDC или фоновый воркер на базе `pg_notify`/polling) вычитывает события и передает их в RabbitMQ/Kafka.
3. Сервис уведомлений (Node.js) мгновенно подхватывает событие и шлет ментору: *«Вы закрыли оценивание 5 студентов»*.
4. Если сеть упадет или сервис уведомлений временно недоступен — основная операция выставления часов **никогда не откатится**, а события будут доставлены сразу после восстановления потребителей.

---

### 5.2. Сравнение подходов: Модульный монолит vs Микросервисы

| Критерий | Чистый Модульный Монолит (Scala 3) | Распределенный Монолит (Антипаттерн) | Прагматичные Микросервисы (Target State) |
| --- | --- | --- | --- |
| **Разделение БД** | Единая БД, логическое разделение по схемам/пакетам | Несколько сервисов ходят в **одну и ту же** БД | Database-per-Service для независимых подсистем |
| **Связность (Coupling)** | Сильная внутри процесса, слабая по интерфейсам | Максимальная (сетевой ад, блокировки в БД) | Слабая через асинхронные события |
| **Транзакции** | Локальные ACID (быстро, 100% надежно) | Локальные, но непредсказуемые из-за конкуренции | ACID внутри Ядра + Eventual Consistency на периферии |
| **Сложность CI/CD** | Минимальная (один пайплайн, один артефакт) | Экстремальная (релизы «поездом», все ломается) | Средняя (автономный деплой независимых сервисов) |
| **Порог входа команд** | Требуются знания Scala 3 / FP | Высокий (сложно отлаживать распределенные ошибки) | **Оптимальный** (Python для ML, Java для отчетов, TS для UI/ботов) |

---

## 6. Дорожная карта перехода (Roadmap) и матрица рисков

```mermaid
gantt
    title Дорожная карта архитектурной эволюции
    dateFormat  YYYY-MM
    section Фаза 1: Укрепление Монолита
    Исправление Critical багов ACL и токенов      :active, 2026-10, 2026-11
    Логическая модульность в кодовой базе Scala   :2026-10, 2026-11
    section Фаза 2: Событийная инфраструктура
    Внедрение таблицы outbox_events и брокера очередей :2026-11, 2026-12
    API Gateway (JWT / Cookie verification)       :2026-11, 2026-12
    section Фаза 3: Вынос независимой периферии
    Сервис уведомлений и Telegram (Node.js)       :2026-12, 2027-01
    Сервис отчетов и DOCX/XLSX экспорта (Java)    :2027-01, 2027-02
    AI & Semantic Search сервис (Python)          :2027-01, 2027-02
    section Фаза 4: Новые бизнес-модули
    Сервис студенческого магазина мерча (Node.js) :2027-02, 2027-03
    TPU Integration Gateway (Java)                :2027-03, 2027-04
```

### Матрица рисков декомпозиции

| # | Риск декомпозиции | Вероятность | Влияние | Стратегия предотвращения |
| --- | --- | --- | --- | --- |
| 1 | **Разрушение финансовой атомарности** при попытке выноса `StudentWallet` в отдельную БД. | Высокая | Критическое | **Оставить кошелек и часы в транзакционном ядре**. Внешние сервисы общаются с кошельком только по протоколу двухфазного резервирования (Hold / Capture). |
| 2 | **Каскадные задержки (Latency Spikes)** при вызове проверок блокировок проектов по REST. | Высокая | Высокое | Все проверки `BlockedOverdue` и расчет `GradingState` вычисляются локально внутри ядра SQL-запросом. |
| 3 | **Рассинхронизация профилей пользователей** при сетевых сбоях с ТПУ API. | Средняя | Высокое | Перенос интеграции в Java Gateway с поддержкой Circuit Breaker, кэшированием и механизмом Dead Letter Queue (DLQ). |
| 4 | **Двойные начисления и дубли событий** при асинхронной доставке. | Средняя | Среднее | Обеспечение **идемпотентности** всех обработчиков на стороне потребителей (хранение `processed_event_ids`). |

---

## Заключение и итоговые рекомендации

1. **Не распиливать транзакционное ядро**: Связка `Sprints + Timesheets + Project Staffing + Student Wallet` должна оставаться в Scala 3 / PostgreSQL как монолитное ядро (Core Domain).
2. **Развивать периферию на подходящих стеках**:
   - **Python:** Идеален для AI-рекомендаций, векторного поиска и извлечения сущностей.
   - **Java:** Идеальна для сложных регламентированных документов (DOCX/XLSX), отчетности деканатам и шлюза интеграции с TPU API.
   - **Node.js (TypeScript):** Идеален для сервиса уведомлений (Telegram/VK/Email) и нового магазина мерча.
3. **Ключевой клей интеграции — Асинхронные события**: Не связывать микросервисы синхронными HTTP-запросами к ядру; использовать **Transactional Outbox** в PostgreSQL и шину сообщений.
