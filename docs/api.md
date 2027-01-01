# HTTP API витрины проектов

[Карта документации](README.md) · [Бэкенд](../apps/backend/README.md) · [Права доступа](backend/access.md) · [Изменение контракта](development.md#изменение-api)

В справочнике собраны 85 операций на 56 путях из [OpenAPI](../contracts/openapi.yaml).
Для каждого метода указаны назначение, минимальное условие доступа, тело
запроса и успешный ответ. Чтобы посмотреть поля модели, откройте
[Scalar на локальном стенде](http://localhost:8082) или найдите её имя в
[схемах TypeScript](../packages/api-client/src/schema.ts). Для чтения изображений
есть ещё один [маршрут http4s](#файлы) вне контракта.

| Задача | Раздел |
| --- | --- |
| Войти, проверить сессию, изменить профиль или роли | [Сессия](#сессия) · [Пользователи](#пользователи) |
| Найти проект, создать черновик, изменить статус или принять правку | [Проекты](#проекты) · [Личные списки и черновик](#личные-списки-и-черновик) · [Модерация проектов](#модерация-проектов) |
| Вступить в команду, учесть работу, получить баллы | [Заявки и приглашения](#заявки-и-приглашения) · [Календарь](#календарь) · [Часы и баллы](#часы-и-баллы) |
| Разобрать обращение или загрузить изображение | [Жалобы](#жалобы) · [Файлы](#файлы) |
| Найти партнёра, роль, навык, тег или площадку | [Справочники](#справочники) |
| Разобрать отказ сервера | [Ошибки](#ошибки) |

## Первый запрос

Пути в таблицах отсчитываются от базы API. На [локальном стенде](local-development.md)
это `http://localhost:8080/api`. Через прокси обоих приложений используется
`/api` на их собственных портах. Если порты менялись, проверьте `make config`.

```bash
API="http://localhost:${BACKEND_PORT:-8080}/api"
curl -q -fsS "$API/sprints/current"
curl -q -fsSG "$API/projects" \
  --data-urlencode 'status=Recruiting' \
  --data-urlencode 'status=InProgress' \
  --data-urlencode 'offset=0' --data-urlencode 'limit=5'
```

Первый запрос возвращает массив спринтов. Во втором ответе ищите `hits`,
`total`, `offset` и `limit`. Передавайте списки повторяющимися ключами
(`status=A&status=B`). Значения фильтров чувствительны к регистру.
В [примерах с авторизацией](local-development.md#вход-обновление-сессии-и-выход)
показано, как сохранить и обновить cookie для следующих запросов.

В таблицах «Открыт» разрешает гостевой запрос. «Сессия» означает, что требуется
действительный `accessToken` в cookie. Указанное полномочие или владение ресурсом
также предполагает вход. В колонке «Тело» приведена модель JSON, кроме явно
отмеченных случаев. Прочерк означает отсутствие тела запроса. Знак `?` обозначает необязательное тело.
Для ответа без тела указан только статус. Параметры адреса подставляйте вместо `{имени}`.
Проверки предметной области вынесены в [правила работы системы](domain.md).

## Сессия

[AuthRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/auth/AuthRoutes.scala)

| Метод и путь | Назначение | Доступ | Тело | Ответ |
| --- | --- | --- | --- | --- |
| `POST /auth/login` | Обменять код и PKCE verifier на cookie | Код OAuth | `CodeReq` | `200` |
| `GET /auth/status` | Проверить сессию и получить `userID` | Сессия | — | `200 UserIDResp` |
| `POST /auth/refresh` | Обновить пару cookie | `refreshToken` | — | `200` |
| `POST /auth/logout` | Завершить сессию и очистить cookie | `refreshToken` | — | `200` |

У `POST /auth/login` обязательны `code` и `codeVerifier`. Браузер передаёт
`Origin`. При успехе сервер выставляет `accessToken` и `refreshToken` через
`Set-Cookie`. Передавайте cookie через `withCredentials`. Отсутствие
`refreshToken` при обновлении или выходе даёт `403 INVALID_COOKIE`.

## Пользователи

[UserRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/user/UserRoutes.scala)

| Метод и путь | Назначение | Доступ | Тело | Ответ |
| --- | --- | --- | --- | --- |
| `GET /users` | Найти карточки | Открыт | — | `200 FindUserCardResponse` |
| `GET /users/{targetId}` | Открыть профиль по числовому ID | Открыт | — | `200 UserResponse` |
| `GET /users/me` | Открыть свой профиль | Сессия | — | `200 UserResponse` |
| `PATCH /users/me` | Изменить поля профиля | `CanUpdateProfileDescription` | `UpdateProfileMetaRequest` | `200` |
| `PUT /users/me/profilePicture` | Заменить или сбросить аватар | `CanUpdateProfileDescription` | `UpdateProfilePictureRequest` | `200` |
| `PUT /users/{targetId}/roles/{roleName}` | Назначить системную роль | `CanManageRoles` | `JSON` | `204` |
| `DELETE /users/{targetId}/roles/{roleName}` | Отозвать системную роль | `CanManageRoles` | — | `204` |

У списка пользователей параметры `query`, `offset` (от 0) и `limit` (1–50,
по умолчанию 20). Для ручной роли, например `Mentor`, клиент может передать
`{}` в PUT. Роли `Default` и `Student` управляются автоматически. Нельзя
снять у себя `Admin`. См. [UserService](../apps/backend/src/main/scala/ru/tpu/project/core/service/user/UserService.scala).

## Проекты

[ProjectRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/project/ProjectRoutes.scala)

| Метод и путь | Назначение | Доступ | Тело | Ответ |
| --- | --- | --- | --- | --- |
| `GET /projects` | Поиск и фильтрация | Открыт с ограничением статусов | — | `200 ProjectSearchResponse` |
| `GET /projects/{projectId}` | Получить карточку | Открыт | — | `200 ProjectResponse` |
| `POST /projects` | Отправить новый проект на проверку | `CanCreateProjects` | `CreateProjectRequest` | `200 CreateProjectResponse` |
| `PATCH /projects/{projectId}` | Обновить карточку или создать предложение | Владелец с `CanManageOwnProjects` | `UpdateProjectRequest` | `200 ProjectResponse` |
| `DELETE /projects/{projectId}` | [Удалить проект](domain.md#удаление-проекта) | Владелец с `CanManageOwnProjects` | — | `204` |
| `GET /projects/{projectId}/team` | Получить участников | Открыт | — | `200 UserCard[]` |
| `DELETE /projects/{projectId}/team/{userId}` | Исключить участника во время набора, необязательный query-параметр `reason` задаёт причину | `CanManageAnyProjectTeams` | — | `204` |
| `POST /projects/{projectId}/like` | Добавить в избранное | Сессия | — | `204` |
| `DELETE /projects/{projectId}/like` | Убрать из избранного | Сессия | — | `204` |

При создании проекта передайте ровно одно поле заказчика — `partnerId` организации
или `userPartnerId` пользователя. В PATCH отсутствие обоих полей оставляет
заказчика прежним. Выбор двух заказчиков даёт ошибку `INVALID_CUSTOMER`.
В ответе у `partner` заполнен один идентификатор — `projectPartnerId` или
`userPartnerId`. Для пользователя возвращаются ID и имя без контактов.

В карточке `GET /projects/{projectId}` поле `roles[].applicationsCount` считает только
отклики типа `Application` в статусе `Pending`. Для пользователя с сессией
`isAppliedByMe` показывает его ожидающий отклик на эту роль, а
`hasPendingInvitation` — ожидающее приглашение на неё. История доступна
через `GET /applications`.

Поиск принимает текст `q`, списки `projectType`, `status`, `tagId`,
`roleTypeId`, `userId`, `managerId` и сортировку `sort` (`relevance`,
`created_asc`, `created_desc`). Начальная страница — `offset=0&limit=20`,
контракт указывает максимум 100. Без `CanSearchAnyProjects` доступны
`Recruiting`, `RecruitmentCompleted`, `InProgress` и `Completed`.
С `onlyApplied=true` гость получает пустую выдачу. Карточка и поиск учитывают
сессию, если она есть. Проверку статусов списка нельзя переносить на чтение
карточки по ID. См. [ProjectService](../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProjectService.scala).

## Личные списки и черновик

[ProjectRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/project/ProjectRoutes.scala)

| Метод и путь | Назначение | Доступ | Тело | Ответ |
| --- | --- | --- | --- | --- |
| `GET /me/projects/liked` | Избранное | Сессия | — | `200 ProjectSearchResponse` |
| `GET /me/projects/managed` | Мои проекты как владельца | Сессия | — | `200 ProjectSearchResponse` |
| `GET /me/projects/participating` | Проекты, в которых я участвую | Сессия | — | `200 ProjectSearchResponse` |
| `GET /me/projects/applied` | Проекты с моими заявками | Сессия | — | `200 ProjectSearchResponse` |
| `GET /me/projects/draft` | Загрузить свой черновик | Сессия | — | `200 ProjectDraftResponse` |
| `PUT /me/projects/draft` | Сохранить произвольный JSON черновика | Сессия | `JSON` | `204` |
| `DELETE /me/projects/draft` | Удалить черновик | Сессия | — | `204` |

Для каждого списка доступны `offset` и `limit`. У пользователя один черновик.
PUT заменяет содержимое, GET возвращает данные с отметкой времени. Чтение
или удаление отсутствующего черновика даёт `422 DRAFT_NOT_FOUND`.

## Модерация проектов

[ProjectRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/project/ProjectRoutes.scala)

| Метод и путь | Назначение | Доступ | Тело | Ответ |
| --- | --- | --- | --- | --- |
| `POST /projects/{projectId}/status/{status}` | Изменить статус проекта | Зависит от [перехода](domain.md#жизненный-цикл-проекта) | `UpdateProjectStatusRequest?` | `204` |
| `GET /projects/{projectId}/review` | Прочитать комментарий модератора | `CanViewAnyReviewComment` либо владелец с `CanViewOwnReviewComment` | — | `200 ModeratorCommentResponse` |
| `PATCH /projects/{projectId}/promoted` | Включить или снять продвижение | `CanPromoteProject` | `PromoteProjectRequest` | `204` |
| `GET /projects/proposals` | Получить очередь правок | `CanReviewProjects` | — | `200 ProposalListResponse` |
| `GET /projects/{projectId}/proposal` | Прочитать ожидающую правку | Владелец или `CanReviewProjects` | — | `200 ProposalResponse` |
| `DELETE /projects/{projectId}/proposal` | Отозвать ожидающую правку | Владелец | — | `204` |
| `GET /projects/{projectId}/my-proposal` | Прочитать ту же правку по альтернативному пути | Владелец или `CanReviewProjects` | — | `200 ProposalResponse` |
| `DELETE /projects/{projectId}/my-proposal` | Отозвать ту же правку | Владелец | — | `204` |
| `POST /projects/proposals/{proposalId}/review` | Вынести решение по правке | `CanReviewProjects` | `ReviewProposalRequest` | `204` |

При переходе самого проекта в `NeedsRework` либо `Rejected` передайте
непустой `comment`. Для остальных допустимых переходов оставьте тело пустым.
У очереди предложений параметры `offset` и `limit`. Решение по предложению
передаётся по **ID предложения** в теле вида `{"verdict":"Approved"}` либо
`{"verdict":"Rejected","comment":"Уточните цель"}`. Пример подготовки правки
есть в [руководстве стенда](local-development.md#изменение-проекта-через-модерацию).

## Заявки и приглашения

[ApplicationRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/application/ApplicationRoutes.scala)

| Метод и путь | Назначение | Доступ | Тело | Ответ |
| --- | --- | --- | --- | --- |
| `GET /applications` | Мои заявки или заявки в мои проекты | Сессия | — | `200 ListApplicationsResponse` |
| `POST /applications` | Подать заявку или пригласить студента | Студент или владелец с соответствующим правом | `CreateApplicationRequest` | `200 CreateApplicationResponse` |
| `POST /applications/{applicationId}/status/{status}` | Принять, отклонить или отменить | Участник операции по [правилам переходов](domain.md#заявки-и-приглашения) | — | `204` |

При чтении обязательны `mode=AsStudent` или `mode=AsOwner`, `offset` и `limit`.
Допустимы фильтры `type`, `status`, `projectId`. При создании укажите
`roleId` роли проекта и `type` (`Application` или `Invitation`).
У одной роли может быть несколько свободных мест.
Для приглашения также нужен числовой `studentId`. Для следующего шага сохраните
`applicationId` ответа. Пока запись ожидает решения, получатель может выбрать
`Approved` или `Rejected`, отправитель — `Cancelled`.

## Календарь

[SprintRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/sprint/SprintRoutes.scala) · [CheckpointRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/checkpoint/CheckpointRoutes.scala)

| Метод и путь | Назначение | Доступ | Тело | Ответ |
| --- | --- | --- | --- | --- |
| `GET /sprints/current` | Текущие спринты | Открыт | — | `200 SprintResponse[]` |
| `GET /sprints` | Спринты за месяц | Открыт | — | `200 SprintResponse[]` |
| `GET /projects/{projectId}/sprints` | Спринты в периоде проекта | Открыт | — | `200 SprintResponse[]` |
| `GET /projects/checkpoints/current` | Текущий набор контрольных точек | Открыт | — | `200 ProjectCheckpoints` |
| `GET /projects/checkpoints/{checkpointId}` | Набор точек по ID | Открыт | — | `200 ProjectCheckpoints` |
| `GET /projects/checkpoints` | Список наборов | `CanEditCheckpoints` | — | `200 CheckpointListResponse` |
| `POST /projects/checkpoints` | Создать набор | `CanEditCheckpoints` | `CreateCheckpointPayload` | `200 CreateCheckpointResponse` |
| `PUT /projects/checkpoints/{checkpointId}` | Обновить набор | `CanEditCheckpoints` | `UpdateCheckpointPayload` | `200 integer` |
| `DELETE /projects/checkpoints/{checkpointId}` | Удалить набор | `CanEditCheckpoints` | — | `200 integer` |

Для `/sprints` можно задать `year` и `month` (1–12), пропущенные части
берутся из текущей даты сервера. Для списка наборов обязательны `offset`
и `limit`. В карточке проекта идентификатор набора находится в
`checkpoints.id`, а при создании набора возвращается в `checkpointId`.
Для записи часов подставьте в `{sprintId}` поле `id` из нужного элемента
массива спринтов проекта.

## Часы и баллы

[TimesheetRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/timesheet/TimesheetRoutes.scala) · [ScoreRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/score/ScoreRoutes.scala)

| Метод и путь | Назначение | Доступ | Тело | Ответ |
| --- | --- | --- | --- | --- |
| `GET /projects/{projectId}/sprints/{sprintId}/grading-status` | Состояние оценивания по неделям | Участник или проверяющий | — | `200 SprintGradingStatusResponse` |
| `GET /projects/{projectId}/timesheet/summary` | Сводка работы по проекту | Участник или проверяющий | — | `200 ProjectTimesheetSummaryResponse` |
| `POST /projects/{projectId}/sprints/{sprintId}/hours` | Передать часы по участникам | Проверяющий | `SubmitSprintHoursPayload` | `204` |
| `POST /admin/projects/{projectId}/unblock` | Разблокировать оценивание на 14 дней | `CanUnblockProjects` | — | `204` |
| `GET /users/me/scores` | Мой суммарный балл | Сессия | — | `200 StudentScoreResponse` |
| `GET /users/{targetId}/scores` | Баллы по ID пользователя | Сам пользователь или `CanViewAnyUserScores` | — | `200 StudentScoreResponse` |

Проверяющий имеет `CanGradeAnySprintHours` либо владеет проектом и имеет
`CanGradeOwnSprintHours`. Участник без этих прав видит свои данные.
В примере участнику с ID 2 записывают шесть часов за первую неделю.

```json
{"records":[{"studentId":2,"weekNumber":1,"hours":6}]}
```

Указывайте итоговое число часов за неделю от 0 до 40. При изменении 4 → 6
начислятся 2 балла. Перед повтором проверьте [состояние оценивания и сроки](domain.md#спринты-часы-и-блокировки).

## Жалобы

[ComplaintRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/complaint/ComplaintRoutes.scala)

| Метод и путь | Назначение | Доступ | Тело | Ответ |
| --- | --- | --- | --- | --- |
| `POST /complaints` | Подать жалобу на пользователя | Сессия | `FileComplaintRequest` | `200 FileComplaintResponse` |
| `GET /moderation/complaints` | Получить очередь жалоб | `CanManageUserComplaints` | — | `200 ComplaintSearchResponse` |
| `PUT /moderation/complaints/{id}` | Принять решение | `CanManageUserComplaints` | `ResolveComplaintRequest` | `204` |

Тело жалобы содержит `targetUserId` и `reason`. В очереди видны записи
со статусом `Pending`, начальная страница — `offset=0&limit=20`.
При рассмотрении передают `status` со значением `Resolved` или `Dismissed`.
Право разбора даёт роль `Moderator`. Одной роли `Admin` недостаточно.

## Файлы

[UploadRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/upload/UploadRoutes.scala) · [FileRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/upload/FileRoutes.scala)

| Метод и путь | Назначение | Доступ | Тело | Ответ |
| --- | --- | --- | --- | --- |
| `POST /files/upload` | Загрузить изображение | Сессия | `multipart/form-data` | `200 UploadResponse` |

Фактический обработчик ожидает часть `image` в `multipart/form-data`,
хотя входное тело отсутствует в OpenAPI. Разрешены JPEG, PNG, GIF и WebP.
При отсутствии части сервер вернёт `400 MISSING_FIELD`, при неподдерживаемом
MIME-типе — `400 INVALID_FILE_TYPE`. Используйте поле `url` ответа.

**За пределами OpenAPI** доступен открытый `GET /files/{filename}`.
Имя состоит из 16 латинских букв, цифр, символов `_` или `-` и расширения
`.jpg`, `.png`, `.gif` или `.webp`. При неправильном имени или отсутствии
файла сервер отвечает 404.

## Справочники

Методы чтения доступны гостю. Для изменения каждого справочника сервер проверяет соответствующее полномочие.

### Партнёры

[PartnerRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/partner/PartnerRoutes.scala)

| Метод и путь | Назначение | Доступ | Тело | Ответ |
| --- | --- | --- | --- | --- |
| `GET /partners` | Поиск партнёров | Открыт | — | `200 PartnerListResponse` |
| `GET /partners/{partnerId}` | Партнёр по ID | Открыт | — | `200 PartnerResponse` |
| `POST /partners` | Добавить партнёра | `CanManagePartners` | `CreatePartnerRequest` | `200 CreatePartnerResponse` |

Поиск принимает `query`, `offset` и `limit`.

### Типы ролей и навыки

[ProjectRoleTypeRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/projectRoleType/ProjectRoleTypeRoutes.scala) · [SkillsRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/skills/SkillsRoutes.scala)

| Метод и путь | Назначение | Доступ | Тело | Ответ |
| --- | --- | --- | --- | --- |
| `GET /role-types` | Типы проектных ролей | Открыт | — | `200 ProjectRoleType[]` |
| `POST /role-types` | Создать тип | `CanManageProjectRoleTypes` | `CreateProjectRoleTypeRequest` | `200 CreateProjectRoleTypeResponse` |
| `PUT /role-types/{roleTypeId}` | Изменить тип | `CanManageProjectRoleTypes` | `UpdateProjectRoleTypeRequest` | `204` |
| `DELETE /role-types/{roleTypeId}` | Удалить тип | `CanManageProjectRoleTypes` | — | `204` |
| `GET /skills` | Найти навыки | Открыт | — | `200 Skill[]` |
| `GET /skills/{skillId}` | Навык по ID | Открыт | — | `200 Skill` |
| `POST /skills` | Добавить навык | `CanEditSkills` | `CreateSkillPayload` | `200 CreateSkillOutputPayload` |
| `PUT /skills/{skillId}` | Изменить навык | `CanEditSkills` | `UpdateSkillPayload` | `204` |
| `DELETE /skills/{skillId}` | Удалить навык | `CanEditSkills` | — | `204` |

Для навыков используйте `query`, `roleType`, `offset` и `limit`. Здесь `roleType` указывает тип проектной роли. Системные роли пользователя меняются в [профиле](#пользователи).

### Теги и группы

[TagRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/tag/TagRoutes.scala) · [TagGroupRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/tag/TagGroupRoutes.scala)

| Метод и путь | Назначение | Доступ | Тело | Ответ |
| --- | --- | --- | --- | --- |
| `GET /tags` | Группы с тегами | Открыт | — | `200 TagGroupWithTagsResponse[]` |
| `GET /tags/{tagId}` | Тег по ID | Открыт | — | `200 ProjectTag` |
| `POST /tags` | Создать тег | `CanEditTags` | `CreateTagRequest` | `200 CreateTagResponse` |
| `PUT /tags/{tagId}` | Изменить тег | `CanEditTags` | `UpdateTagRequest` | `204` |
| `DELETE /tags/{tagId}` | Удалить тег | `CanEditTags` | — | `204` |
| `GET /tag-groups` | Список групп | Открыт | — | `200 TagGroup[]` |
| `GET /tag-groups/{groupId}` | Группа по ID | Открыт | — | `200 TagGroup` |
| `POST /tag-groups` | Создать группу | `CanEditTags` | `CreateTagGroupRequest` | `200 CreateTagGroupResponse` |
| `PUT /tag-groups/{groupId}` | Изменить группу | `CanEditTags` | `UpdateTagGroupRequest` | `204` |
| `DELETE /tag-groups/{groupId}` | Удалить группу | `CanEditTags` | — | `204` |

Сначала создайте группу, затем привяжите к ней теги. Перед удалением проверьте связи с [проектами](backend/database.md).

### Площадки

[PlatformRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/platform/PlatformRoutes.scala)

| Метод и путь | Назначение | Доступ | Тело | Ответ |
| --- | --- | --- | --- | --- |
| `GET /platforms` | Список по категориям | Открыт | — | `200 PlatformCategoryWithPlatformsResponse[]` |
| `GET /platforms/{platformId}` | Площадка по ID | Открыт | — | `200 Platform` |
| `POST /platforms` | Создать площадку | `CanEditPlatforms` | `CreatePlatformRequest` | `200 CreatePlatformResponse` |
| `PUT /platforms/{platformId}` | Изменить площадку | `CanEditPlatforms` | `UpdatePlatformRequest` | `204` |
| `DELETE /platforms/{platformId}` | Удалить площадку | `CanEditPlatforms` | — | `204` |

Фильтр `category` допускает `Repository`, `TaskTracker` и `OtherPlatforms`. URL конкретного проекта хранится отдельно от площадки.

## Ошибки

Прикладные ошибки содержат поля `code` и `msg`. Учитывайте и HTTP-статус,
и конкретный код ошибки. Для нераспознанного маршрута, ошибки
декодирования или сбоя прокси формат ответа может отличаться.

| HTTP | Как интерпретировать | Что проверить |
| --- | --- | --- |
| 400 | Невалидный запрос или переход | Имена полей, формат ID, обязательный комментарий, диапазон часов |
| 401 или 403 с `AUTHORIZATION_FAILED` | Сеанс отсутствует или истёк | Отправку cookie, срок сессии, поведение клиента при обновлении |
| 403 с `INSUFFICIENT_PERMISSIONS`, `INSUFFICIENT_CAPABILITY` или `ACCESS_DENIED` | Недостаточно прав | Роли, исключения и владение объектом |
| 403 с `SPRINT_CLOSED` или `PROJECT_BLOCKED` | Ограничение на запись часов | Даты, долги по прошлым спринтам и срок разблокировки |
| 409 | Конфликт с текущими данными | Перечитать запись и проверить, применялась ли операция |
| 422 | Запись отсутствует в репозитории | Тип и значение идентификатора, наличие объекта |
| 502 или 504 | Ошибка или тайм-аут внешнего сервиса | Состояние интеграции и логи бэкенда |

[AppError.toTapir](../apps/backend/src/main/scala/ru/tpu/project/core/domain/error/error.scala)
сопоставляет `AuthorizationFailed` со статусом 401.
[Защитный обработчик](../apps/backend/src/main/scala/ru/tpu/project/http/middleware/AuthenticationMiddleware.scala)
использует [другое преобразование](../apps/backend/src/main/scala/ru/tpu/project/http/openapi/OpenApiCommon.scala)
и передаёт 403 для того же кода. Конкретный маршрут может переопределить статус.
Например, при отсутствии cookie `/auth/status` отвечает 401, а `/users/me` — 403.
Это важно для [обновления сессии в клиентах](integration.md#сессия-в-двух-приложениях).

## Границы контракта

Проверяйте регистрацию в [local](../apps/backend/src/main/scala/ru/tpu/project/app/run/local/Routes.scala),
[dev](../apps/backend/src/main/scala/ru/tpu/project/app/run/dev/Routes.scala) и
[prod](../apps/backend/src/main/scala/ru/tpu/project/app/run/prod/Routes.scala) отдельно от списка
[GenerateOpenApi](../apps/backend/src/main/scala/ru/tpu/project/app/run/GenerateOpenApi.scala).
Например, [SettingsRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/settings/SettingsRoutes.scala)
существует в исходниках, но ни один из этих профилей не подключает
`/admin/settings/moderation-mode`. Изменив API, обновите таблицу нужного
раздела и выполните [проверку генерации](development.md#изменение-api).
