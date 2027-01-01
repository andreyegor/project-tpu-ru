# PostgreSQL и миграции

[Бэкенд](../../apps/backend/README.md) · [Архитектура](architecture.md) · [Сценарии](../domain.md) · [Локальные данные](../local-development.md#тестовые-данные)

PostgreSQL хранит профили, проекты, состав команд и историю начислений.
Поисковый индекс Meilisearch и файлы изображений живут отдельно. Для сверки
данных определите нужный идентификатор. Например, у проектной роли есть
`role_id`, у её типа — `role_type_id`, у заявки — `application_id`.
Эти значения нельзя подставлять друг вместо друга.

## Основные связи

На схемах подпись линии указывает внешний ключ в дочерней таблице.
Две черты означают ровно одну запись, кружок с развилкой — от нуля до
нескольких записей, кружок с чертой — ноль или одну запись.
Ниже перечислены все 50 прикладных таблиц из [миграций](../../apps/backend/src/main/resources/db/migration).
Техническую таблицу `flyway_schema_history` создаёт Flyway.

### Владение проектом и календарь

```mermaid
erDiagram
    users ||--o{ user_roles : user_id
    users ||--o{ projects : owner_id
    checkpoints ||--o{ projects : checkpoint_id
    checkpoints ||--o{ checkpoint_items : checkpoints_id
    users |o--o{ project_status_history : actor_id
    projects ||--o{ project_update_proposals : project_id
    projects ||--o{ project_custom_checkpoints : project_id
```

### Заявка и место в команде

```mermaid
erDiagram
    projects ||--o{ project_roles : project_id
    project_role_types_catalog ||--o{ project_roles : role_type_id
    project_roles ||--o{ project_role_applications : role_id
    project_roles ||--o{ project_role_places : role_id
    project_role_applications }o--|| users : user_id
    project_role_places }o--|| users : user_id
    project_team_events |o--o{ project_team_periods : exit_event_id
```

### Учёт часов и начисление баллов

```mermaid
erDiagram
    projects ||--o{ sprint_student_hours : project_id
    sprints ||--o{ sprint_student_hours : sprint_id
    users ||--o{ sprint_student_hours : student_id
    users ||--o| student_score_balances : student_id
    student_score_balances ||--o{ score_transactions : student_id
```

## Пользователи и доступ

| Таблицы | Назначение и ограничения |
| --- | --- |
| `users` | Целочисленный `user_id`, данные профиля, ссылки, контакты, исключённые полномочия и векторы поиска. Идентификатор пользователя приходит извне. |
| `user_roles_catalog`, `user_roles` | Список системных ролей и уникальные пары пользователя с ролью. Набор полномочий определяется [в Scala](../../apps/backend/src/main/scala/ru/tpu/project/core/domain/user/roles). |
| `user_role_periods` | [История выдачи и снятия ролей](#история-системных-ролей). У одного назначения может быть несколько последовательных периодов. |
| `user_roles_schools`, `user_roles_projects` | Уточняющие связи для назначенной роли. Обе таблицы ссылаются на пару `user_id` и `role_id`. Внешнего ключа с `user_roles_projects.project_id` на `projects` в V2 нет. |
| `courses_catalog`, `schools_catalog`, `user_student_details` | Курс и учебная группа хранятся в записи студента. Школа связана с ролью через `user_roles_schools`. |
| `project_role_types_catalog`, `skills`, `user_skills` | Типы проектных ролей, их навыки и тройки пользователь–тип–навык. Для поиска по имени и ID навыка предусмотрен индекс GIN. |
| `sessions`, `oauth_sessions` | Локальные сессии с хешем и внешние сессии с зашифрованным токеном. UUID, срок и признак отзыва хранятся раздельно для двух видов сессий. |

[UserDoobie](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/UserDoobie.scala) собирает профиль и вычисляет доступ.
При неожиданном отказе проверьте одновременно роли и `excluded_capabilities`.
Для диагностики сессии достаточно срока, факта отзыва и агрегированных
счётчиков. Не выгружайте токены или их хеши в логи.

### История системных ролей

[Миграция V16](../../apps/backend/src/main/resources/db/migration/V16__user_role_periods.sql)
сохраняет историю каждой системной роли в `user_role_periods`. Права доступа
определяет `user_roles`. Интервал действия роли включает `granted_at` и
заканчивается перед `revoked_at`. У действующей роли конец пуст. У назначений,
которые уже существовали при переходе на V16, начало неизвестно
(`granted_at IS NULL`, источник `legacy`).

Триггер записывает источники выдачи и снятия в `grant_source` и `revoke_source`.
Для ручной операции (`manual`) в `granted_by` или `revoked_by` попадает ID
администратора, для входа (`login`) — ID вошедшего пользователя. У фоновой
синхронизации (`profile_sync`) и прямой записи в БД (`sql`) инициатор пуст.

Для подсчёта новых наставников представление `mentor_first_grants` выбирает
самый ранний сохранённый период `Mentor` каждого пользователя по `period_id`.
Проекты для этого не нужны. Снятие и повторная выдача роли не увеличивают
приток. Если первое назначение перенесено без даты, оно остаётся в представлении
с `NULL` и не входит в выборки за конкретный месяц. Например, запрос за сентябрь
2026 года по томскому времени выглядит так.

```sql
SELECT user_id, granted_at
FROM mentor_first_grants
WHERE granted_at >= TIMESTAMPTZ '2026-09-01 00:00:00+07'
  AND granted_at <  TIMESTAMPTZ '2026-10-01 00:00:00+07';
```

## Проекты и команды

| Таблицы | Назначение и ограничения |
| --- | --- |
| `projects`, `project_types_catalog`, `project_statuses_catalog` | Карточка с ID длиной до 8 символов, владельцем, типом, статусом, общим календарём и основным тегом. У проекта ровно один партнёр — организация либо пользователь. |
| `project_partners` | Организации, на которые ссылается `projects.real_partner_id`. Для пользователя-партнёра есть `user_partner_id`. |
| `study_project_details`, `case_project_details`, `real_project_details` | Поля соответствующего типа проекта. Каждая запись использует ID проекта как первичный ключ. Типовую ветку при чтении выбирает [ProjectDoobie](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/ProjectDoobie.scala). |
| `project_audiences` | Сегменты целевой аудитории с номером от 1 до 3. Пара проекта и номера уникальна. |
| `checkpoints`, `checkpoint_items` | Общий набор и его этапы. В `projects.checkpoint_id` хранится ссылка на `checkpoints.checkpoints_id`. Внутри набора заголовки уникальны. |
| `project_custom_checkpoints` | Дополнительные этапы отдельного проекта. Уникальная пара проекта и заголовка. При расчёте спринтов сервис берёт даты из общего набора. |
| `tags`, `tag_groups`, `project_tags` | Группы и теги для фильтров. Список тегов связан с проектом через пары идентификаторов. Основной тег также задан в `projects.primary_tag_id`. |
| `platforms`, `project_platform_links` | Справочник уникальных пар названия и категории. У проекта есть максимум одна ссылка на конкретную площадку. |
| `project_roles`, `project_role_skills` | План мест на конкретную роль, минимальный набор и необходимые навыки. Несколько проектов могут использовать один тип роли. |
| `project_role_history` | Тип роли, минимум и план мест за каждый период. Идентификаторы сохраняются и после удаления роли или проекта. |
| `project_role_places` | Занятые места по парам роли и пользователя. Для текущего состава соедините с `active_projects` через `project_roles`. Дата `joined_at` влияет на расчёт задолженности. |
| `project_team_periods` | Периоды участия от `joined_at` до `left_at`. Освобождение места или архивирование проекта закрывает период. При повторном вступлении начинается новый период. |
| `project_team_events` | Одно событие `Excluded` на исключение студента из проекта. Содержит время, ID инициатора и необязательную причину. Все закрытые этим действием периоды ссылаются на него через `exit_event_id`. |
| `project_role_applications`, `project_role_applications_statuses_catalog`, `project_role_application_types_catalog` | Все заявки и приглашения с типом и статусом. Для определения проекта соедините запись с `project_roles` по `role_id`. |
| `project_likes`, `project_drafts` | Один лайк пользователя на проект и один JSONB-черновик на пользователя. У черновика нет собственного ID проекта. |
| `project_status_history` | Начальный статус и все переходы в порядке `event_id`. Параметр транзакции `app.project_status_actor` задаёт ID пользователя для `manual` или значение `job` для фоновой задачи. Без параметра источник равен `sql`. |
| `project_update_proposals` | JSONB-правка, автор, решение, проверяющий и комментарий. Частичный уникальный индекс разрешает только одну запись `Pending` для проекта. |

[ProjectDoobie.findMany](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/ProjectDoobie.scala)
читает заказчика из `project_partners` или `users`. Для выборки по типу заказчика
проверяйте `projects.real_partner_id IS NOT NULL` для организаций и
`projects.user_partner_id IS NOT NULL` для внутренних заказчиков.

В `project_role_applications.decided_at` записывается первый выход из `Pending`.
Для старых решений с неизвестной датой и ожидающих записей поле пустое.
Удаление свободной роли заполняет `project_roles.deleted_at`, закрывает только
ожидающие записи и сохраняет решения по прежним откликам и приглашениям.
Исключение из команды оставляет прежнее одобрение в силе как факт зачисления.

Для выбора текущего календаря [CheckpointDoobie](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/CheckpointDoobie.scala)
сначала ищет набор, в интервал которого попадает сегодняшняя дата. Если таких
наборов несколько, побеждает более ранняя начальная дата. Если активных
наборов нет, выбирается ближайший набор с предстоящей контрольной точкой.

### История удалённого проекта

`DELETE /projects/{projectId}` однократно заполняет `projects.deleted_at`.
Для каталога, фоновых задач и набора используются представления
`active_projects`, `active_project_applications` и `active_project_proposals`.
Пока Meilisearch обрабатывает удаление, его счётчик может отставать от выдачи.
В момент удаления закрываются периоды участия и план ролей. Исключений
студентов или переходов статуса при этом не возникает. [Отчёт о выбытии](../analytics/README.md)
учитывает сохранённый статус и у удалённых проектов.

Для исторической выборки нужен доступ на чтение исходных таблиц PostgreSQL.
В примере для psql замените ID на нужный. Выборки разделены, чтобы несколько
заявок или начислений не умножали число строк с часами.

```sql
\set pid 'XnOVKCvP'
SELECT project_id, owner_id, deleted_at FROM projects WHERE project_id = :'pid';
SELECT * FROM project_status_history WHERE project_id = :'pid' ORDER BY event_id;
SELECT * FROM project_team_periods WHERE project_id = :'pid' ORDER BY period_id;
SELECT * FROM project_team_events WHERE project_id = :'pid' ORDER BY event_id;
SELECT a.* FROM project_role_applications a
JOIN project_roles r USING (role_id) WHERE r.project_id = :'pid';
SELECT * FROM sprint_student_hours WHERE project_id = :'pid';
SELECT * FROM score_transactions WHERE project_id = :'pid';
```

### Две операции, где важна транзакция

- **Зачисление.** [ApplicationDoobie.approve](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/ApplicationDoobie.scala)
  блокирует строку роли через `FOR UPDATE`, пересчитывает места и при наличии
  вакансии одновременно меняет статус заявки и добавляет участника.
  При заполнении последнего места та же транзакция закрывает остальные
  ожидающие записи этой роли и фиксирует время решения.
  Для состава команды читайте места, для истории решений — заявки.
- **Согласование правки.** [ProjectProposalDoobie](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/ProjectProposalDoobie.scala)
  заменяет содержимое текущего предложения при повторной отправке. При рассмотрении
  блокирует строку, заново сверяет `Pending` и фиксирует решение. При одобрении
  в эту же транзакцию входит обновление проекта. Комментарий к правке находится
  в предложении, комментарий к статусу самой карточки — в `projects.moderator_comment`.

## Спринты, начисления и модерация

| Таблицы | Назначение и ограничения |
| --- | --- |
| `sprints` | Общие интервалы с включёнными датами начала и конца. Прямой связи с проектом нет, [SprintService](../../apps/backend/src/main/scala/ru/tpu/project/core/service/sprint/SprintService.scala) отбирает интервалы по пересечению дат. |
| `sprint_student_hours` | Одна запись на сочетание спринта, проекта, студента и недели. Номер недели 1 или 2, часы от 0 до 40. Отсутствие строки отличается от нуля. |
| `project_overrides` | Временное разрешение для проекта. Хранятся его срок `allowed_until`, администратор и дата выдачи. |
| `student_score_balances` | По одной записи кошелька на студента. Цель по умолчанию 60, значение дисциплины ограничено целью, остаток хранится в `store_currency`. |
| `score_transactions` | Журнал операций со ссылкой на кошелёк. Для `EarnedFromSprint` нужны спринт, проект и неделя. Ограничения БД допускают и другие типы, текущий [API](../api.md#часы-и-баллы) возвращает суммарный балл. |
| `user_complaints` | Автор, пользователь, на которого подана жалоба, причина, статус и данные решения. Индексы по статусу и адресату помогают выбирать очередь. |
| `system_settings` | Пары ключ–значение. V8 создаёт `moderation_mode` со значением `KPP`. У этой настройки нет подключённого HTTP-маршрута. |

[Запись часов](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/SprintStudentHoursDoobie.scala) оставляет последнюю
запись для каждой пары студента и недели в пакете, блокирует кошельки
в порядке ID студента и проверяет уменьшение часов до начислений.
При положительной разнице обновляются часы, баланс и журнал. Повтор с
теми же часами не создаёт повторного начисления.

## Миграции Flyway

[Local](../../apps/backend/src/main/scala/ru/tpu/project/app/run/local/Repository.scala),
[dev](../../apps/backend/src/main/scala/ru/tpu/project/app/run/dev/Repository.scala) и
[prod](../../apps/backend/src/main/scala/ru/tpu/project/app/run/prod/Repository.scala) вызывают `flyway.migrate()`
при старте. В [локальном образе](../../infra/local/db.dockerfile) и
[образе dev](../../infra/dev/db.dockerfile) используется PostgreSQL 18.
Нужны `pg_trgm`, `pg_cron` и `vector`. Параметры загрузки `pg_cron` и базы
для его задач задаёт [Compose](../../infra/local/compose.yml).

| Версия | Что изменяет |
| --- | --- |
| [V1](../../apps/backend/src/main/resources/db/migration/V1__skills.sql) | Навыки, индексы поиска по триграммам и типу роли |
| [V2](../../apps/backend/src/main/resources/db/migration/V2__users_and_auth.sql) | Профили, системные роли, типы проектных ролей, сессии, pg_cron |
| [V3](../../apps/backend/src/main/resources/db/migration/V3__projects.sql) | Карточки проектов, команды, теги, контрольные точки и черновики |
| [V4](../../apps/backend/src/main/resources/db/migration/V4__project_applications.sql) | Заявки и статусы заявок |
| [V5](../../apps/backend/src/main/resources/db/migration/V5__project_likes.sql) | Избранное |
| [V6](../../apps/backend/src/main/resources/db/migration/V6__relevant_projects.sql) | Векторы проектов и пользователей, признак пересчёта |
| [V7](../../apps/backend/src/main/resources/db/migration/V7__student_wallet.sql) | Спринты, часы, кошелёк и журнал баллов |
| [V8](../../apps/backend/src/main/resources/db/migration/V8__moderator_complaints_and_mode.sql) | Комментарий к проекту, жалобы и настройки |
| [V9](../../apps/backend/src/main/resources/db/migration/V9__platforms.sql) | Площадки и ссылки проектов |
| [V10](../../apps/backend/src/main/resources/db/migration/V10__project_invitations.sql) | Разделение заявок и приглашений |
| [V11](../../apps/backend/src/main/resources/db/migration/V11__project_overrides.sql) | Временная разблокировка оценивания |
| [V12](../../apps/backend/src/main/resources/db/migration/V12__remove_checkpoint_name.sql) | Удаление поля `name` у набора контрольных точек |
| [V13](../../apps/backend/src/main/resources/db/migration/V13__project_custom_checkpoints.sql) | Индивидуальные этапы проекта |
| [V14](../../apps/backend/src/main/resources/db/migration/V14__project_update_proposals.sql) | Предложения правок и уникальность ожидающей правки |
| [V15](../../apps/backend/src/main/resources/db/migration/V15__project_team_periods.sql) | Участие в команде и события исключения |
| [V16](../../apps/backend/src/main/resources/db/migration/V16__user_role_periods.sql) | Системные роли и первое назначение наставника |
| [V17](../../apps/backend/src/main/resources/db/migration/V17__application_decision_time.sql) | Время решения по откликам и приглашениям |
| [V18](../../apps/backend/src/main/resources/db/migration/V18__archive_project_roles.sql) | Логическое удаление ролей проекта |
| [V19](../../apps/backend/src/main/resources/db/migration/V19__soft_delete_projects.sql) | Логическое удаление проекта и защита связанных данных |
| [V20](../../apps/backend/src/main/resources/db/migration/V20__project_role_history.sql) | История плана проектных ролей и выборка на заданный момент |
| [V21](../../apps/backend/src/main/resources/db/migration/V21__project_status_history.sql) | История статусов проекта без восстановления прошлых переходов |

V2 регистрирует в `pg_cron` две задачи с расписанием `0 3 * * *`. Для отозванных
и прочих сессий пороги после `expires_at` составляют соответственно 15 и 30 дней
у `sessions`, 7 и 14 дней у `oauth_sessions`. При проверке времени учитывайте
настройки планировщика БД.

### Как изменить схему

1. Сверьте последнюю версию в каталоге и в `flyway_schema_history`. Создайте
   новый файл `V<номер>__<описание>.sql`, не меняйте уже применённые миграции.
2. Продумайте заполнение существующих строк до добавления `NOT NULL`.
   Например, при обновлении старой базы с данными до V10 проверьте
   `project_role_applications` — миграция добавляет обязательный столбец типа
   без значения по умолчанию. На пустой базе этот риск не проявляется.
3. Обновите SQL чтения и записи, соответствующие модели и доменные проверки.
   При изменении HTTP-ответа обновите и [контракт](../development.md#изменение-api).
4. Проверьте запуск на чистой базе и обновление копии предыдущей схемы с
   тестовыми данными. Для этого поднимите [отдельный стенд](../local-development.md#выбор-проекта).
   Сверьте логи, историю миграций, повторный старт и изменённый сценарий.
   При ошибке сохраните данные и разберите первую ошибку Flyway.

## Запросы для диагностики

Ниже только чтение. В локальном PostgreSQL их можно выполнить через
[функцию `tpu_sql`](../local-development.md#повторная-загрузка) или клиент SQL.
Сначала проверьте имя базы, миграции и расширения.

```sql
SELECT current_database(), current_schema();
SELECT version, description, success
FROM flyway_schema_history
ORDER BY installed_rank DESC
LIMIT 5;

SELECT extname, extversion
FROM pg_extension
WHERE extname IN ('pg_trgm', 'pg_cron', 'vector')
ORDER BY extname;
```

Если карточка показывает неожиданное число мест, сравните план с реальными
участниками. В примере указан проект из [набора данных](../local-development.md#тестовые-данные).

```sql
SELECT r.role_id, t.name, r.places_count,
       count(p.user_id) AS occupied,
       r.places_count - count(p.user_id) AS available
FROM project_roles r
JOIN project_role_types_catalog t USING (role_type_id)
LEFT JOIN project_role_places p USING (role_id)
WHERE r.project_id = 'XnOVKCvP'
GROUP BY r.role_id, t.name, r.places_count
ORDER BY r.role_id;
```

Чтобы получить план на определённый момент, передайте идентификатор проекта
и время с часовым поясом. Например, для проверки текущего плана выполните

```sql
SELECT * FROM project_role_plan_at('XnOVKCvP', clock_timestamp()) ORDER BY role_id;
```

История начинается с миграции V20. Для более ранних дат результат пуст,
поэтому спрос за эти даты неизвестен. Первая версия охватывает только
действовавшие на момент миграции роли неудалённых проектов. Каждая версия
действует с `valid_from` включительно до `valid_to` исключительно.
Прямая правка и применение одобренного предложения изменяют план в транзакции
записи. Ожидание, отказ, повторное сохранение тех же значений и завершение
проекта без удаления сохраняют прежнюю версию. Логическое удаление роли
закрывает её последнюю версию. Удаление проекта закрывает все оставшиеся
версии его ролей. Для расчёта укомплектованности посчитайте участников
на ту же дату по `project_team_periods`.

[Регрессионный тест](../../apps/backend/src/test/sql/project_role_history.sql)
можно запустить из корня через `psql -X -f apps/backend/src/test/sql/project_role_history.sql`
с подключением к локальной PostgreSQL. Тест создаёт собственную схему,
применяет V20 и откатывает транзакцию. Данные приложения не требуются.

Чтобы восстановить состав на заданный момент, включайте начало периода
и исключайте его конец. V15 переносит исходное время вступления с занятых мест.
Периоды, завершившиеся до миграции, восстановить по этой таблице нельзя.

```sql
SELECT user_id, role_id
FROM project_team_periods
WHERE project_id = 'XnOVKCvP'
  AND joined_at <= TIMESTAMPTZ '2026-09-05 12:00:00+07'
  AND (left_at IS NULL OR left_at > TIMESTAMPTZ '2026-09-05 12:00:00+07');
```

Если часы сохранились, а итоговый балл вызывает вопросы, сверьте по отдельности
недельные значения и кошелёк. Пример использует ID локального студента.
У нового аккаунта обе выборки могут быть пустыми.

```sql
SELECT project_id, sprint_id, week_number, hours_worked
FROM sprint_student_hours
WHERE student_id = 2
ORDER BY sprint_id, project_id, week_number;

SELECT current_discipline_score, store_currency,
       current_discipline_score + store_currency AS total_score
FROM student_score_balances
WHERE student_id = 2;
```

В [RunDoobie](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/RunDoobie.scala) код SQLSTATE `23505` преобразуется
в конфликт, `23503` и `23502` — в ошибку `RepositoryError.NotFound`.
Поэтому при HTTP 422 после записи проверьте также внешние ключи и
обязательные столбцы.
