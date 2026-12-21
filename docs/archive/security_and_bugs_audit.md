# Аудит безопасности и критических багов — Витрина проектов ТПУ (backend)

> **[Архив](README.md)**. Отчёт относится к указанной ниже ревизии. Статус исправлений не проверялся при переносе в архив. Значения учётных данных в примере скрыты.

> Дата: 2026-09-13 · Ревизия: `b10e8d5` (feat/project-score-basic-flow, dev синхронизирован до `b011263`)
> Метод: статический анализ `src/` (297 scala-файлов) + миграций `db/migration/` + инфраструктуры (compose, CI, Docker). Документация в корне использована как контекст, приоритет — код.
> Формат находок: **[тяжесть]** название — файл:строка, сценарий, последствие. Тяжесть: 🔴 Critical / 🟠 High / 🟡 Medium.

---

## TL;DR — мини-топ самых опасных проблем

| # | Проблема | Тяжесть | Зона |
|---|----------|---------|------|
| 1 | `DELETE /projects/{id}` — любой ментор удаляет **любой** проект (нет проверки owner'а); проекты с транзакциями неудаляемы вовсе (CHECK vs SET NULL) | 🔴 Critical | ACL |
| 2 | Механизм коррекции баллов отсутствует (AdminAdjustment не подключён, уменьшение часов запрещено) — ошибочное начисление неустранимо штатно; самоначисление часов владельцем проекта | 🔴 Critical | Деньги |
| 3 | `UpdateUserDataJob`: любой сбой uni-api (вкл. таймаут) необратимо отзывает long-term OAuth-токены и сессии всех затронутых юзеров; при изменении формата ответа — массовое снятие роли Student | 🔴 Critical | Auth |
| 4 | Секреты и расшифрованные refresh-токены uni-api логируются целиком (`req.uri`), в т.ч. `client_secret`, `apiKey`, персональный refresh_token | 🔴 Critical | Секреты |
| 5 | Публичные `/users/{id}`, `/users?query`, `/projects/{id}/team` отдают email + ФИО + capabilities + мессенджеры всех пользователей без авторизации, без rate-limit → полный скрап базы контактов ТПУ | 🔴 Critical | PII |
| 6 | CSRF: куки `SameSite=None` + credentials, CSRF-защиты нет ни на одном state-changing эндпоинте | 🟠 High | Auth |
| 7 | Заявки: approve не guard-ится статусом Pending в транзакции; студент может занять 2 роли в одном проекте; Invite-флоу обходит лимит заявок | 🟠 High | Флоу заявок |
| 8 | dbgate на dev-сервере: `admin/[скрыто]`, JWT-секрет захардкожен, порт опубликован наружу → полный SQL-доступ к продоподобной БД | 🔴 Critical | Инфраструктура |
| 9 | Джобы векторов: сдвиг парности эмбеддингов портит семантический поиск безвозвратно; гонка сброса `vectors_outdated` теряет актуальность индекса | 🟠 High | Джобы |
| 10 | Админ может опустошить чекпоинт-сет → у всех его проектов падает проставление часов (`NO_CHECKPOINTS`); `discipline_target=60` захардкожен вопреки спеке (55/100) | 🟠 High | Timesheet/Скоринг |

---

## 1. 🔴 Critical

### 1.1. [ACL] `deleteProject` не проверяет владельца — любой ментор удаляет любой проект

**Файл:** `src/main/scala/ru/tpu/project/core/service/project/ProjectService.scala:281-288`

```scala
override def deleteProject(userId: UserId, projectId: ProjectId): EitherT[F, AppError, Unit] =
  for {
    _ <- checkCapabilities.subsetOrError(userId, Set(UserCapability.CanManageOwnProjects))
    _ <- projectRepo.delete(projectId).leftWiden[AppError]   // <-- нет проверки ownerId
    _ <- EitherT.liftF(logIndex(...)(searchClient.delete(projectId).value))
  } yield ()
```

Сравни с `updateProject` (там проверка `existingProject.ownerId == userId`, строка 215-219) — при удалении она отсутствует. Требуется только capability `CanManageOwnProjects`, которая есть у **каждого Mentor** (`roles/mentor/Mentor.scala:20`) и у Admin.

**Сценарий:** любой ментор вызывает `DELETE /api/projects/{projectId}` на чужой проект — например, на проект конкурента или случайно. Идёт **hard delete** из `projects` (`ProjectDoobie.scala:428-432`), каскадом сносятся роли, места (`project_role_places`), заявки, черновики, часы (`sprint_student_hours` ON DELETE CASCADE), эмбеддинги.

**Побочный нюанс (в плюс к дыре):** если по проекту уже есть транзакции в `score_transactions`, удаление падает с CHECK-нарушением — `sprint_id/project_id` объявлены `ON DELETE SET NULL`, а CHECK для `EarnedFromSprint` требует NOT NULL (`V7__student_wallet.sql:36-53`). Итог: **проекты с начислениями неудаляемы штатно** (500 навсегда), а проекты без начислений удаляются любым ментором. Обе стороны — дыра.

**Последствие:** полная потеря данных проекта (часы, история заявок, команда), разлом финансового флоу. Это самый дешёвый путь к необратимой потере данных в системе.

---

### 1.2. [Деньги] Механизма коррекции баллов не существует; самоначисление владельцем проекта

**Файлы:** `src/main/scala/ru/tpu/project/infra/repository/SprintStudentHoursDoobie.scala:212-219` (DecreaseRejected), `core/algebra/repository/score/StudentWalletRepository.scala` + `StudentWalletDoobie.scala` (мёртвый код), `app/run/dev/ModulesBuilder.scala:64` (walletRepo создаётся и не передаётся в `Modules`), `src/main/scala/ru/tpu/project/core/service/timesheet/TimesheetService.scala:164-168`, `ApplicationService.scala:45-88`

Хорошая новость: атомарность и race-защита начисления сделаны корректно — часы+кошелёк+журнал в одной `ConnectionIO`-транзакции; `lockWallet (FOR UPDATE)` берётся **до** чтения часов, что сериализует конкурентные сабмиты одного студента; дельта-подход делает retry идемпотентным; PK `(sprint, project, student, week)` исключает дубли строк. Я проверил порядок операций — классический lost-update и двойное начисление через конкурентные submit не воспроизводятся.

Но вокруг ядра три дыры:

1. **`AdminAdjustment` — мёртвый код.** `StudentWalletRepository` (`findWallet/saveWallet/addTransaction`) не инжектится ни в один сервис; `TransactionType.AdminAdjustment` и CHECK-слот в `score_transactions` (`admin_id`, `reason`) никогда не заполняются. При этом сервис отвечает ментору: *«Уменьшение проставленных часов не поддерживается… Скорректируйте через администратора»* (`TimesheetService.scala:212-218`). Уменьшение часов отвергается, админского пути коррекции **не существует** — только ручная правка БД.
   **Сценарий:** ментор ошибочно внёс 40 вместо 4 часов → студент получил +36 лишних баллов → исправить штатно невозможно (ошибка неустранима, баллы у студента навсегда).

2. **Самоначисление:** проверка прав на `submitSprintHours` — только `project.ownerId == currentUser || Admin` (`TimesheetService.scala:164-168`). Фильтра «студент != owner» нет: владелец может одобрить заявку **самому себе** (`createApplication` не проверяет `student != owner`, `ApplicationService.scala:45-88`), появиться в `project_role_places` и проставлять себе 40+40 часов за спринт → сам себе начисляет баллы. Проверка «владелец не может занимать роль студента» отсутствует во всём флоу.

3. **`discipline_target = 60` захардкожен** (`SprintStudentHoursDoobie.scala:219-224`, `StudentWalletDoobie.scala:38`, DEFAULT в миграции V7), хотя доменный комментарий (`StudentWallet.scala:12`) и `score_system_doc.md` говорят: 55 для зачёта, 100 для дифф-зачёта. Конвертация «излишек → валюта магазина» искажена для всех студентов: у «зачётников» 5 баллов уходят в дисциплину вместо магазина, у дифф-зачётных — дисциплина «закрывается» на 60, остальные 40 идут в магазин до реального закрытия. API изменения цели нет.

Родственное (High, флоу удаления): `score_transactions.sprint_id/project_id` — `ON DELETE SET NULL` при CHECK, требующем NOT NULL для `EarnedFromSprint` (`V7__student_wallet.sql:36-53`). Удаление проекта с хоть одной транзакцией → SET NULL → CHECK violation → **`DELETE FROM projects` падает навсегда** (500). В связке с 1.1: либо любой ментор удаляет любой проект (если транзакций нет), либо проект с начислениями невозможно удалить штатно вообще.

Также: продление override (`unblockProject`) перезаписывает `allowed_until` и `admin_id` без аудита и без проверки долгов (`ProjectOverrideDoobie.scala:23-33`) — проект может жить вечно с незакрытыми долгами.

---

### 1.3. [Auth] `UpdateUserDataJob`: сбой uni-api = невосстановимый разлогин всех; смена формата = массовое снятие роли Student

**Файлы:** `src/main/scala/ru/tpu/project/core/job/UpdateUserDataJob.scala:92-99`, `80-86`; `OauthSessionsDoobie.scala:32-69`; `TPUAPIClient.scala:148-157`

Три связанные мины:

1. **Отзыв сессий по любой ошибке клиента, включая таймаут.** `findNewestOlderThanAndRevoke` помечает `is_revoked = true` **до** HTTP-вызова (та же транзакция, что и выборка). Затем `processUserSession` ходит в uni-api. При `ClientError` (в т.ч. `Timeout`, `UnexpectedStatus`) — `sessionRepo.revokeAll(userId)`. Short-term refresh уже истёк/одноразовый → long-term токен **потреблён** (revoked), все сессии отозваны. Пользователь разлогинен навсегда, токен восстановить нельзя — следующий прогон его уже не видит.

   **Сценарий:** часовой прогон джобы совпал с 5-минутным простоем uni-api → все пользователи с сессиями старше 5 дней потеряли сессии; у активных юзеров access-токен (1ч) ещё жив, потом logout. Массовый разлогин из-за сетевой ошибки.

2. **`InvalidJson` → «человек больше не студент».** `getStudentData` глотает `ClientError.InvalidJson` и возвращает `None` (`TPUAPIClient.scala:148-157`). В джобе `None` → `deleteRole(Student(userId, null, null, null))` (`UpdateUserDataJob.scala:80-86`), который сносит `user_student_details`, `user_roles_schools`, `user_roles_projects`. Любая правка схемы ответа uni-api (или временно битый ответ) → за час у всех текущих студентов удаляется роль Student → они теряют `CanApplyOnProjectRoles`, ломаются заявки и участие. Побочный бонус: `Student(userId, null, null, null)` — `null` в типизированных полях (course/school/meta) работает только потому, что `deleteRole` трогает только имя класса.

3. **Роль Student при логине удаляется только у «уже существующих» юзеров** (`AuthService.scala:57-81`), для новых логиков — нет; нет транзакции вокруг `createOrUpdate + createOrUpdateRole + deleteRole` — частичный отказ посреди цепочки оставляет юзера в промежуточном состоянии (данные обновлены, роль Student — нет).

---

### 1.4. [Секреты] uni-api клиент логирует `req.uri` с `client_secret`, `apiKey` и расшифрованными refresh-токенами

**Файл:** `src/main/scala/ru/tpu/project/infra/client/tpu/TPUAPIClient.scala:46-57, 78-86, 197-221`

```scala
"client_secret" -> config.oAuthClientSecret,        // в GET-параметрах
"refresh_token" -> decryptedToken.value,            // расшифрованный токен юзера в PUT-параметрах
...
logger.error(error)(s"Auth failed for request ${req.method} ${req.uri}, ...")
```

Все ветки обработки ошибок (`AuthFailed`, `BadRequest`, `UnexpectedStatus`, `Timeout`, `InvalidJson`, `executeRequest` catch) пишут **полный URI** в лог. `retryWithBackoff` (3 попытки) умножает объём: один сбой uni-api = в лог уходит 3×(секрет клиента + apiKey + персональный refresh-токен пользователя).

**Сценарий:** прокси/лог-агрегатор/доступ к контейнеру → захват `TPU_OAUTH_CLIENT_SECRET` и валидных refresh-токенов студентов → полная подделка сессий в uni-api. Дополнительно сами секреты постоянно ходят в query string (попадают в access-логи любого промежуточного прокси).

Родственное: dev-сборка логирует **тела и заголовки всех запросов** (`HttpAppBuilder.scala:70-74`, `logBody = true`), включая `Cookie: accessToken/refreshToken` и OAuth-коды; prod это выключил, dev — публично доступный сервер (см. 3.2).

---

### 1.5. [PII] Публичные эндпоинты отдают email и контакты всех пользователей; rate limit отсутствует во всём API

**Файлы:** `src/main/scala/ru/tpu/project/http/routes/user/UserRoutes.scala:46-58, 109-110`; `core/service/user/UserCardResponce.scala:14-20` (`email: Email`); `http/routes/project/ProjectRoutes.scala:172-179` (`getProjectTeamEndpoint` публичный → `List[UserCard]` с email'ами); `UserResponse.scala:14-21` (email, **capabilities**, мессенджеры, группа)

```scala
private val getUserByIdPublicEndpoint = endpoint.get
  .in("users").in(path[Int]("targetId"))      // в publicEndpoints
```

- `GET /api/users/{id}` — полный профиль (email, telegram/vk/element, портфолио, учебная группа, роли) **и полный список `capabilities`** — карта привилегий любого юзера (кто админ/модератор — выбор целей для целевых атак) без авторизации.
- `GET /api/users?query=&offset=&limit=50` — пагинированный поиск по email/имени (`pg_trgm`, порог 0.2) без авторизации. `user_id` — последовательные int из uni-api.
- `GET /api/projects/{id}/team` — email всех участников проекта без авторизации.

**Сценарий:** неавторизованный цикл `GET /api/users/1..N` → дамп email + ФИО + мессенджеры всей базы студентов ТПУ за минуты; плюс карта «у кого какие права». Идеальная база для фишинга/спама. Rate limiting отсутствует **везде** (grep по middleware: только CORS/EntityLimiter/Logger/ResponseTiming) — также открывает брутфорс `POST /api/auth/login` (OAuth-коды) и прочие abuse-векторы.

Смягчение: данные и так «публичные» в вузе? — вряд ли: `bio`, `interests`, группа, мессенджеры — это профиль, а не справочник.

---

### 1.6. [Инфраструктура] dbgate на dev-сервере: `admin/[скрыто]`, захардкоженный JWT-секрет, порт наружу

**Файл:** `infra/dev/compose.yml:16-35`

```yaml
ports:
  - 8081:3000
environment:
  DBGATE_JWT_SECRET: "[скрыто]"
  LOGIN: admin
  PASSWORD: "[скрыто]"
```

dev-сервер — реальная машина с публичным доступом (`https://tpu.community.design/dev/api` в `OpenApiHeader.scala`). dbgate — полноценный веб-SQL-клиент к той же БД, где `POSTGRES_USER=docker / POSTGRES_PASSWORD=docker`.

**Сценарий:** вход `admin/[скрыто]` (или самоподписанный JWT с известным секретом) → полный SQL: дамп email'ов, правка `users.excluded_capabilities` и `user_roles` (выдать себе Admin), чтение `oauth_sessions.encrypted_token` (AES-ключ неизвестен — ок) и `sessions.token_hash` (SHA-256 от refresh-токенов — оффлайн-брутфорс невозможен из-за 64 байт энтропии, но hash-подмена сессии требует коллизии). Главное — полный write-доступ к финансовым таблицам (`student_score_balances`, `score_transactions`) мимо всех проверок приложения.

Даже если это «только dev» — БД содержит реальные данные пользователей (OAuth-флоу работает с реальным uni-api).

---

## 2. 🟠 High

### 2.1. [Auth] CSRF: `SameSite=None` куки + `Allow-Credentials` + ноль CSRF-защиты

**Файлы:** `src/main/scala/ru/tpu/project/infra/http/SecurityCookiesProvider.scala:105` (`sameSite = Some(SameSite.None) // TODO to strict, temporary`); CORS: `prod/HttpAppBuilder.scala:33-36`, `dev/HttpAppBuilder.scala:41-44`

Все state-changing эндпоинты авторизуются httpOnly-кукой. `SameSite=None` отправляет куку в кросс-сайтовых запросах; CORS-allowlist блокирует preflight, но не «простые» запросы (form-POST, multipart).

**Сценарии:** logout-CSRF (`POST /api/auth/logout` — простой запрос), накрутка/снятие лайков, **смена статуса чужого проекта от имени модератора**, загрузка файлов от имени жертвы (`POST /api/files/upload` — multipart без preflight), login-CSRF (принудительный вход жертвы в аккаунт атакующего через подставной OAuth-`code`+`codeVerifier`).

Рефлексии Origin нет (allowlist фиксированный) — чит-майндед CORS не обходится, но `SameSite.None` делает куку приложимой всегда. TODO «to strict» в коде уже год.

---

### 2.2. [Заявки] `approve()` не атомарен по статусу: студент попадает в проект, который сам отменил; двойные роли; обход лимита

**Файлы:** `ApplicationService.scala:152-248`; `ApplicationDoobie.scala:74-87, 94-133`; `V3__projects.sql:141-146`, `V4__project_applications.sql:16-23`, `V10__project_invitations.sql`

Серия дыр в одном флоу:

1. **TOCTOU Pending:** проверка `application.status == Pending` живёт в сервисе (`ApplicationService.scala:161-165`) в **отдельной транзакции**; `updateStatus` (`ApplicationDoobie.scala:74-87`) — слепой `SET ... WHERE application_id`, без условия по статусу. Параллельные «студент cancel ↔ владелец approve»: approve после cancel → студент **попадает в проект, от которого сам отказался**; cancel после approve → статус Cancelled, а место в `project_role_places` остаётся занятым (`hasFreeSpots` его считает) — «фантомный участник».
2. **Две роли в одном проекте:** `project_role_places` имеет PK `(role_id, user_id)`; уникальности `(project_id, user_id)` нет и проекта в таблице нет вовсе. `createApplication` не проверяет, что студент уже участник/уже имеет Pending. Одобренные заявки на роль A и роль B → студент в двух ролях одного проекта → двойные часы за один спринт (каждая роль даёт часы отдельно — кошелёк наполняется вдвое быстрее).
3. **Лимит заявок обходится приглашениями:** `countPendingApplications` фильтрует `type = Application` (`ApplicationDoobie.scala:247-261`); ветка Invitation не проверяет лимит вовсе (`ApplicationService.scala:90-134`) — владелец может послать N приглашений, студент принять любое вне лимита 5. Тот же check `pendingCount < 5` вне транзакции → параллельные create дают 6+ Pending.
4. **Дубли заявок:** на `project_role_applications` нет UNIQUE `(role_id, user_id, pending)` — один студент шлёт 10 одинаковых заявок (спам владельцу), а дубль-approve падает PK-конфликтом с невнятной 409.

`closePendingForRole` корректен по скоупу (роль принадлежит одному проекту), но выполняется отдельной транзакцией после approve — крэш между ними оставляет открытые Pending по заполненной роли.

---

### 2.3. [Джобы] `UpdateVectorsJob`: перемешанные эмбеддинги + вечный цикл переиндексации + гонка флага

**Файл:** `src/main/scala/ru/tpu/project/core/job/UpdateVectorsJob.scala:37-58, 81-92`; `ProjectDoobie.scala:641-648`

1. **Нет проверки парности/размерности:** `entries.zip(vectors.grouped(2).toList)` — если embedding-сервис вернул не 2N векторов (частичный ответ, пустой текст, деградация), `zip` молча сдвигает разбиение: «tags-вектор» юзера B склеивается с «text-вектором» юзера A, и это записывается в Postgres и Meilisearch. Семантический поиск портится на уровне данных, никто не заметит (джоб логирует успех). Размерность (колонка `vector(312)`) не сверяется.
2. **Гонка с редактированием:** `updateVectors` пишет `SET ... vectors_outdated = FALSE` без `WHERE vectors_outdated = TRUE` — параллельное `updateProjectAggregated` успело пометить проект устаревшим после чтения джобом → джоб перезаписывает флаг со **старыми** векторами; проект выпадает из переиндексации надолго.
3. **Пустой ответ при непустых текстах** → `indexMany(projects, Map.empty)` (проекты без векторов в индексе) и `vectors_outdated` остаётся TRUE → вечный цикл «переиндексация каждые 5 минут».

`SyncProjectSearchJob` индексирует **все** проекты (`findAllIds` без фильтра по статусу — `ProjectDoobie.scala:513-519`): Pending/Rejected/NotImplemented проекты присутствуют в индексе поиска, а фильтрация публичных статусов происходит только на уровне выдачи (`ProjectService.searchProjects:296-307`). Это не утечка контента через сам API-флоу (DB-только по id), но `MeiliSearchRequest` уходит с фильтром `status IN [...]` — обойти можно любым прямым клиентом Meilisearch (dev: `MEILI_MASTER_KEY=localdevkey` в `infra/local/compose.yml:42`).

---

### 2.4. [Timesheet] Опустошение чекпоинт-сета ломает проставление часов у всех проектов набора

**Файлы:** `CheckpointService.scala:58-62` (update без валидации непустоты и «используется ли»), `CheckpointDoobie.scala:94-106`, `TimesheetService.scala:251-260`

`update` набор не проверяет: (а) что `checkpoints` непустой; (б) что набор ссылают активные проекты. FK-RESTRICT защищает только удаление родителя, а `update` перезаписывает `checkpoint_items` под тем же `checkpoints_id` — все проекты с этим набором мгновенно получают новые сроки/пустой список. При пустом списке `projectSprintRange` возвращает `NO_CHECKPOINTS` → `submitSprintHours` падает у всех этих проектов; у проектов с 0→2 чекпоинтами сроки прыгают, спринт-окна пересчитываются.

**Сценарий:** админ правит общий шаблон чекпоинтов с опечаткой (пустой массив) → таймшит-отчётность встала у 50 активных проектов до ручного фикса.

---

### 2.5. [Жалобы] Спам жалоб без ограничений, 500 на длинном reason, resolve-флоу дырявый

**Файлы:** `ComplaintService.scala:29-36, 51-63`; `ComplaintDoobie.scala:38-75`; `V8__moderator_complaints_and_mode.sql:14-23`

- Жаловаться можно на **себя** и на произвольных юзеров без ограничений частоты — очередь модерации захламляется программно.
- `reason: String` без SafeString/длины на стороне сервиса (колонка `VARCHAR(1000)`): переполнение → SQLState 22001 не смаплен в `RunDoobie` → голый 500.
- `resolveComplaint` не проверяет текущий статус: можно вернуть Pending, перерешать решённое, переписать `resolved_by`. Resolve несуществующей жалобы → 0 строк → **204 No Content** (клиент не отличит от успеха).
- Статус-модерации (`moderation_mode`) — мёртвый флаг: `getModerationMode` не читается нигде в бизнес-логике; `GET /admin/settings/moderation-mode` доступен любому аутентифицированному (без capability-проверки на чтение).

---

### 2.6. [API-гигиена] `NanoId.unsafe` / `ProjectStatus.valueOf(statusName)` — 500 вместо 4xx, замалчивание битых данных

**Файлы:** `NanoId.scala:17-19`; `CheckpointRoutes.scala:81, 118, 129`; circe-декодеры `Decoder.decodeString.map(unsafe)` во всех id-типах; `ProjectDoobie.scala:369, 565`, `ProjectDoobie.scala:245-251` (`IllegalStateException("Project ... has no partner!")`)

- Публичные роуты принимают ID строкой и вызывают `unsafe` (require → throw IllegalArgumentException) → необработанный 500 на любой мусор в path (`GET /api/projects/checkpoints/zzz`). Фаззинг id-параметров по всем NanoId-типам даёт 500-и.
- `ProjectStatus.valueOf(statusName)` при чтении БД — если в каталоге появятся имена в другом регистре (а такое уже было: коммит `99e6299` менял casing), любой listing падает с `NoSuchElementException` → 500 на всех проектах сразу.
- `findMany` бросает `IllegalStateException` на осиротевшем партнёре → один битый проект ломает любой листинг/поиск, куда он попал.

---

## 3. 🟡 Medium

### 3.1. [Auth] Access-токен не отзывается при logout; JWT без привязки к сессии
`TokensBuilder.scala:29-33` (HS256, 1ч, только sub/iat/exp), `AuthenticationMiddleware.scala:16-33` — `decodeAccessToken` не проверяет `sessions` в БД. После `logout`/`revokeAll` access-токен живёт до 1 часа. Сессия refresh-токенов хэшируется SHA-256 (не Argon2 — ок для 512-бит случайных токенов), `findAndRevoke` атомарен (UPDATE ... RETURNING) — ротация корректная, но параллельный refresh двух вкладок даёт `SESSION_NOT_FOUND` → принудительный релогин (UX).

### 3.2. [OAuth] `redirect_uri` берётся из заголовка Origin клиента
`AuthRoutes.scala:47, 99-103` → `TPUAPIClient.login(..., redirectUri = Origin)` — если uni-oauth провайдер мягко валидирует redirect_uri, ослабляется привязка authorization code. Плюс login-CSRF (см. 2.1): атакующий может инициировать логин жертвы под своим кодом.

### 3.3. [Файлы] Upload: нет квот, нет cleanup, тип по объявлению клиента
`UploadRoutes.scala:50-79`, `LocalFileStorage.scala:12-37`. Имя генерируется сервером (NanoId) + whitelist расширений — **path traversal исключён** (и на чтении regex `^[A-Za-z0-9_\-]{16}\.(jpg|png|gif|webp)$`), SVG нет — XSS через svg невозможен. Но: любой аутентифицированный (даже Default) без capability-проверки грузит файлы по 6 МБ без квоты; файлы не удаляются никогда (смена аватара оставляет сироты); магические байты не проверяются; `X-Content-Type-Options: nosniff` не выставляется нигде. EntityLimiter 6 МБ применён к **всем** роутам (JSON тоже), без rate-limit — дешёвый CPU/memory-DoS парсингом.

### 3.4. [Миграции] Отсутствующие индексы и констрейнты
- `sessions.token_hash` — нет индекса: каждый refresh — full scan (`SessionDoobie.scala:31-41`); нет индексов на `sessions.user_id`, `oauth_sessions.user_id`, `project_role_applications(role_id/user_id)`, `project_role_places(user_id)`, `projects.owner_id`.
- `user_roles_projects.project_id` — без FK на projects и без индекса (осиротевшие ссылки при удалении проекта).
- Нет `CHECK (min_places_count <= places_count)` на `project_roles`, нет `CHECK (min_age <= max_age)` на аудитории, `user_complaints.status` — свободный VARCHAR без CHECK.
- `user_complaints` без дедупа: один репортер спамит цель (см. 2.5).

### 3.5. [Ошибки наружу] Фрагменты инфраструктуры в ответах
`ClientError.Timeout("MEILI_TIMEOUT", e.getMessage)` и INFINITY-аналог отдают `e.getMessage` (внутренние хосты/порты) клиенту в 502 (`MeilisearchRawClient.scala:103-105`, `InfinityEmbeddingClient.scala:57-60`); `RunDoobie.scala:32-44` отдаёт имена колонок БД в 422; `TapirCommon.unwrapAppError` вытаскивает `APP_ERROR|...` из cause-цепочки. Мелкая разведка для атакующего.

### 3.6. [Видимость] `GET /api/projects/{id}` отдаёт проект в любом статусе любому анониму
`ProjectService.getProject:176-188` — нет проверки статуса; публичный роут (`ProjectRoutes.scala:196-204`, optional auth). Поиск фильтрует приватные статусы (`Pending/NeedsRework/Rejected/NotImplemented` — только с `CanSearchAnyProjects`, `searchProjects:296-307`), но прямой GET по id их отдаёт. Enumeration projectId (8-симв. NanoId — перебор сложнее, чем int, но id утекают через любые списки/приложения) → чтение отклонённых модерацией/скрытых проектов. Как минимум — несогласованность флоу.

### 3.7. [Dead code] Жалобы, настройки, uni-logout и excluded_capabilities недостижимы
- `ComplaintRoutes` и `SettingsRoutes` **не смонтированы** ни в одном `Routes.make` (dev/prod/local), в `Modules.scala:8-36` нет `complaintService`/`settingsService` — весь флоу жалоб и смены режима модерации реально не работает (404), хотя репо/сервисы/миграции V8 написаны и протестированы частично.
- `uniApiClient.logout` реализован (`TPUAPIClient.scala:98-105`), но не вызывается нигде — logout в витрине не ревокует сессию в uni-api, refresh-токен uni остаётся жив до истечения.
- `UserRepository.updateExcludedCapabilities` (`UserRepository.scala:23-26`) — не вызывается ни одним сервисом: механизм ограничений capabilities недостижим через API.
- `getModerationMode` не читается бизнес-логикой — режим модерации мёртвый флаг (см. 2.5).

### 3.8. [JWT] Пустой/слабый `TOKENS_SECRET_KEY` принимается молча
`Server.scala envOrFail` проверяет только наличие переменной: `TOKENS_SECRET_KEY=""` (плейсхолдеры в `.envrc.example` — буквально `["Случайная Base64 строка"]`, в infra/dev/.env.example пустые кавычки) → сервер стартует с HS256-ключом нулевой длины → офлайн-подделка access-токена любого userId. Проверки длины/энтропии нет. JWT без `iss`/`aud` — токен, подписанный тем же секретом другим сервисом, будет принят.

### 3.9. [Деньги] Таймзоны: оценивание по UTC, спринты по системной зоне
`TimesheetService.scala:59` (`clock: Clock.systemUTC()`), `:87,171` (`LocalDate.ofInstant(now, UTC)`) против `SprintService.scala:33,42,66` (`LocalDate.now()` — зона JVM) и `GenerateSprintsJob.scala:43` (`YearMonth.now()`). Окно «четверг 00:00» фактически по UTC: для Томска (UTC+7) окна открываются в 07:00 местного четверга, а «закрытие» спринта наступает на 7 часов позже календарной даты `end_date` — в этом окне рассинхрона можно доначислить часы формально закрытого спринта, а фронт (считающий локально) показывает не те состояния. AGENTS.md требует UTC везде — соблюдено только в Timesheet.

### 3.10. [Контент] SafeString-фильтр отключён, черновики — произвольный JSON
`SafeString.scala:15` — `"(?!x)x".r` (никогда не совпадает; коммит `92bdf89 fix: turn off safe string`). Контент-фильтрации нет: названия проектов, био, интересы, чекпоинты, причины жалоб — всё наружу как есть (XSS — на совести фронта; бэк не экранирует). `PUT /users/me/profilePicture` принимает произвольный URL (не только `/api/files/...`) — трекинг-пиксели в профилях. Черновики (`ProjectDraftService`) — raw JSON без схемы и лимита размера (права корректны: только владелец; маппинга draft→project нет — «пронести» данные в проект нельзя).

### 3.11. [Sprints] Публичный GET инициирует запись в БД; календарная логика расползается с документацией
`SprintService.getSprintsByProject:64-103` — неаутентифицированный GET генерирует и вставляет спринты (`saveMany ... ON CONFLICT DO NOTHING`) на каждый вызов (write amplification; спринт-таблица только растёт). Спринты — полумесячные (1-15 / 16-конец), а таймшит-логика «четверга» (`TimesheetService.scala:291-304`: `start+3`, `start+10`) рассчитана на 14-дневный спринт с понедельника (AGENTS.md и доки расходятся с кодом — это и есть «устаревшая» часть). Окно `nowDate <= sprint.endDate` разрешает проставление в день конца спринта включительно (граничная семантика).

### 3.12. [Роли] Управление ролями без аудита; `ADMIN_SUICIDE` защищает не полностью
`UserService.scala:104-133`: выдача/снятие Admin'а — только `CanManageRoles`; защита «не сними сам с себя» есть, но **второй админ может снять Admin с любого админа** (включая другого) без записи аудита — система может остаться без админов (последний админ-не-я может снять сам с себя… нет — `ADMIN_SUICIDE` блокирует только `adminId == targetId`, но два админа могут снять друг друга взаимно). Кто/когда выдал роль — нигде не фиксируется. Позитив: поднять роль себе через `PATCH /users/me` нельзя (только bio/skills/messengers; email/имя через API не меняются), самоповышения нет.

### 3.13. [Поиск] `limit` без Validator на публичных роутах
`SkillsRoutes.scala:26-27` (публичный, `limit` любой), `CheckpointRoutes.scala:40-41`, `ApplicationRoutes.scala:35-36`, `ComplaintRoutes.scala:36-37` — `GET /api/skills?limit=99999999` → тяжёлая выборка; отрицательный offset → SQLException → 500. ProjectRoutes и UserRoutes ограничены (`boundedPage`, `Validator.inRange`) — у остальных забыли.

---

## 4. Что проверено и чисто

- **SQL-инъекции:** отсутствуют. Doobie-интерполяции параметризованы везде, `Fragments.in` для списков, `unnest($arr)` — параметр, `ORDER BY/LIMIT` — типизированные Int. Инъекций не найдено (в т.ч. в `UserDoobie.find` с `pg_trgm` — параметр).
- **Meilisearch-фильтры:** собираются только из значений, прошедших NanoId/enum/Int декодеры (`buildFilter`, `MeilisearchProjectClient.scala:252-283`); свободный `q` уходит JSON-полем. Инъекции нет.
- **Path traversal в upload/download:** исключён (серверные NanoId-имена, regex на чтение).
- **JWT:** алгоритм зафиксирован (`Seq(HS256)`), exp проверяется (`claim.isValid`); refresh-токены: 64 байта SecureRandom, хэш SHA-256 в БД, атомарная ротация через `UPDATE ... RETURNING` — корректно.
- **Кошелёк:** CHECK-констрейнты (`hours 0..40`, `week IN (1,2)`, `amount >= 0`, `current <= target`) в БД — нижняя защита от мусора есть; wallet + транзакции в одной ConnectionIO-транзакции — атомарно. **Race двойного начисления опровергнут:** `lockWallet FOR UPDATE` берётся до чтения часов → конкурентные сабмиты одного студента сериализуются, дельта-подход делает retry идемпотентным. Замечание на будущее: `score_transactions` не имеет UNIQUE по `(sprint, project, student, week)` — вся защита держится на порядке lock→read в коде; при рефакторинге легко сломать.
- **Генерация спринтов:** детерминированные id `YYYYMM_S1/S2` + `ON CONFLICT DO NOTHING` — параллельные джобы не плодят дублей.
- **Скалярные паники `.head`/`maxBy`** на прод-путях: проверены — guarded везде, где нашёл (кроме уже отмеченных `ProjectStatus.valueOf` и «no partner»).
- **Каскады при удалении:** часы каскадируются по проекту — «осиротевших» часов нет; каскадное удаление пользователя стирает кошелёк и всю финансовую историю (`student_score_balances`/`score_transactions` ON DELETE CASCADE, V7) — при штатном удалении юзера админом это потеря баллов без переноса (отметить как будущий риск).
- **Скролл .env в репо:** `.envrc.example` — только placeholder'ы, реальных секретов в git нет (`infra/local/.env` в gitignore).
- **CI:** секреты только через `secrets.*`, без инлайн-токенов.

---

## 5. Рекомендованный порядок фиксов (по соотношению ущерб/усилие)

1. **`deleteProject`: добавить проверку `ownerId`** — 3 строки, закрывает самый дешёвый путь к потере данных (1.1); миграционно разрулить CHECK/SET NULL в `score_transactions`, иначе проекты с транзакциями неудаляемы.
2. **`TPUAPIClient`: перестать логировать `req.uri`** (логировать path без query) и убрать секреты из query string → headers (1.4). Same в dev: `logBody = false` (или маска Cookie/Authorization).
3. **`UpdateUserDataJob`:** отделить `Timeout/UnexpectedStatus` от `InvalidJson/AuthFailed` — по таймауту не revoke (пропустить, повторить в следующий прогон); `InvalidJson` от uni-api не трактовать как «не студент» (только осмысленный пустой список). (1.3)
4. **`UpdateUserDataJob`/`AuthService`:** сессия oauth_sessions — revoke только после успешного потребления нового refresh, а до — «аренда» (is_revoked=false + мягкий TTL).
5. **Механизм коррекции баллов:** подключить `StudentWalletRepository` и сделать admin-эндпоинт `AdminAdjustment` (списание/начисление с reason), либо разрешить уменьшение с корректным обращением дельты; запретить owner'у занимать роль студента в своём проекте (1.2).
6. **`SameSite=None` → `Lax`** (как TODO и говорит) + Origin-check на state-changing POST (2.1).
7. **`project_role_places`: UNIQUE (project_id, user_id)** миграцией + проверка существующего места в `createApplication`; guard `AND application_status_id = Pending` в `updateStatus`/`approve` (2.2).
8. **PII:** убрать email из публичных `UserCard`/`UserResponse` (или потребовать auth) + rate-limit на публичные роуты (1.5).
9. **dbgate:** убрать из `infra/dev/compose.yml` или добавить сеть/пароль (1.6).
10. **CheckpointService.update:** запрет пустого списка + предупреждение, если набор используется активными проектами (2.4).

---

## Приложение: карта зон аудита

- **Auth/OAuth/JWT/Cookies/Roles** — проверено: `AuthService`, `AuthenticationMiddleware`, `TokensBuilder`, `SecurityCookiesProvider`, `TPUAPIClient`, `UpdateUserDataJob`, `SessionDoobie`, `OauthSessionsDoobie`, `UserDoobie` (capabilities), все `*Routes` (publicEndpoints). Эскалации ролей через API не найдено; идентификация по `user_id` от uni-api (email не участвует) — takeover через подделку ответа невозможен без компрометации uni-api.
- **Деньги/Timesheet/Sprints** — `TimesheetService`, `SprintService`, `SprintStudentHoursDoobie`, `StudentWalletDoobie`, `ProjectOverrideDoobie`, `GenerateSprintsJob`, `Sprint.scala`, миграции V7/V11.
- **Проекты/Заявки/ACL** — `ProjectService`, `ApplicationService`, `ProjectDoobie`, `ApplicationDoobie`, `ProjectStatus` (переходы), `CheckpointService`, `ProjectDraftService`, `ComplaintService`, `SettingsService`, `UserService`, `MeilisearchProjectClient` (фильтры).
- **Инфраструктура** — compose (`infra/local`, `infra/dev`), Dockerfile(.dev), CI-воркфлоу, HttpAppBuilder (CORS/лог/лимиты), `LocalFileStorage`, `FileRoutes`/`UploadRoutes`, `RunDoobie`, `TapirCommon`, `error.scala`, `NanoId`, `SafeString`.

## Приложение: методология и ограничения

- Аудит статический: логика проанализирована по коду, SQL и миграциям; динамического воспроизведения (запуск сервера и curl-эксплуатация) не выполнялось.
- Номера строк соответствуют ревизии `b10e8d5`; файл может «уплыть» после рефакторинга.
- Тяжесть вычислена из сценария эксплуатации и последствий; для «инфраструктурных» пунктов (dbgate, dev-логи) тяжесть привязана к фактическому деплою dev-окружения на публичный хост.
- Тестовое покрытие: 15 тест-файлов; TimesheetService, ApplicationService и SprintService тестами не покрыты вовсе — ключевые финансовые флоу проверяются только руками.
