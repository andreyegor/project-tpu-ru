# Вход, права и ошибки HTTP

[Бэкенд](../../apps/backend/README.md) · [HTTP API](../api.md) · [Сценарии ролей](../domain.md) · [Проверка входа](../local-development.md#вход-обновление-сессии-и-выход)

## Жизненный цикл сессии

У приложения и провайдера ТПУ разные сессии. Браузер работает с двумя
cookie витрины. Сервер хранит данные для повторного обращения к ТПУ отдельно.
Пути в этом разделе указаны относительно `/api`.

```mermaid
sequenceDiagram
    participant UI as Браузер
    participant API as AuthRoutes и AuthService
    participant Provider as ТПУ или MockAPIClient
    participant DB as PostgreSQL
    UI->>API: POST /auth/login (code, codeVerifier)
    API->>Provider: Обмен кода и загрузка профиля
    Provider-->>API: Сессия, профиль, данные студента при наличии
    API->>DB: Профиль, роли и две сессии
    API-->>UI: Два заголовка Set-Cookie
    UI->>API: GET /auth/status
    API-->>UI: userID из accessToken
    UI->>API: POST /auth/refresh
    API->>DB: Замена сессии
    API-->>UI: Новая пара cookie
    UI->>API: POST /auth/logout
    API->>DB: Отзыв сессии
    API-->>UI: Обе cookie с Max-Age=0
```

1. [AuthRoutes](../../apps/backend/src/main/scala/ru/tpu/project/http/routes/auth/AuthRoutes.scala) принимает JSON с полями
   `code` и `codeVerifier`. Для [клиента ТПУ](../../apps/backend/src/main/scala/ru/tpu/project/infra/client/tpu/TPUAPIClient.scala)
   значение `redirect_uri` берётся из `Origin` запроса, при его отсутствии —
   из `TPU_OAUTH_REDIRECT_URI`. В [local](../../apps/backend/src/main/scala/ru/tpu/project/infra/client/uniMock/MockApiClient.scala)
   код выбирает одну из тестовых учётных записей. Заглушка в браузере
   и обработчик входа API проверяются [по отдельности](../local-development.md#отказ-при-неверном-коде).
2. [AuthService.login](../../apps/backend/src/main/scala/ru/tpu/project/core/service/auth/AuthService.scala) получает профиль,
   обновляет пользователя, при создании назначает `Default` и синхронизирует
   роль `Student` по учебным данным. В local репозиторий сверяет ID и email
   с загруженными аккаунтами. При `409 LOCAL_ACCOUNT_MISMATCH` проверьте
   выбранный стенд и [результат seed](../local-development.md#проверка-данных).
3. [TokensBuilder](../../apps/backend/src/main/scala/ru/tpu/project/infra/crypto/TokensBuilder.scala) выпускает JWT на один час
   с ID пользователя в `subject` и отдельный случайный refresh-токен.
   [Сессия приложения](../../apps/backend/src/main/scala/ru/tpu/project/core/domain/session/Session.scala) содержит хеш
   refresh-токена и действует 31 день. [OAuth-сессия](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/OauthSessionsDoobie.scala)
   хранит зашифрованный токен ТПУ для [фонового обновления профиля](integrations.md#обновление-пользователей).
4. `GET /auth/status` читает идентификатор из токена и возвращает поле `userID`.
   Чтобы получить актуальные роли и данные профиля, вызовите `GET /users/me`,
   где поле идентификатора называется `userId`.
5. `POST /auth/refresh` и `POST /auth/logout` требуют `refreshToken`.
   [SessionDoobie.findAndRevoke](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/SessionDoobie.scala)
   одним `UPDATE … RETURNING` находит сессию по хешу и помечает её отозванной.
   Сервис проверяет дату окончания. При обновлении создаёт новую сессию.
   Два одновременных обновления со старой cookie могут дать `SESSION_NOT_FOUND`
   у второго запроса. В клиенте объединяйте параллельные попытки обновления.
6. При успешном выходе сервер очищает обе cookie. Проверка уже выданного
   access-токена использует подпись и срок действия без чтения `sessions`
   на каждом запросе. Обновление университетского профиля выполняется независимо.

## Cookie и прокси

[SecurityCookiesProvider](../../apps/backend/src/main/scala/ru/tpu/project/infra/http/SecurityCookiesProvider.scala)
создаёт обе cookie с `HttpOnly`. Для удаления используются те же пути.

| Профиль | Путь `accessToken` | Путь `refreshToken` | Настройки |
| --- | --- | --- | --- |
| [local](../../apps/backend/src/main/scala/ru/tpu/project/app/run/local/ModulesBuilder.scala) | `/` | `/` | `SameSite=Lax`, доступ по HTTP |
| [dev](../../apps/backend/src/main/scala/ru/tpu/project/app/run/dev/ModulesBuilder.scala) | `/dev/api` | `/dev/api/auth` | `Secure`, `SameSite=None` |
| [prod](../../apps/backend/src/main/scala/ru/tpu/project/app/run/prod/ModulesBuilder.scala) | `/api/` | `/api/auth/` | `Secure`, `SameSite=None` |

В локальном профиле используйте один хост для обоих интерфейсов, например
`localhost:5173` и `localhost:5174`. Если один из них открыт через `127.0.0.1`,
браузер хранит его cookie отдельно. В dev обратный прокси должен привести
внешний путь `/dev/api/...` к ожидаемому приложением `/api/...`.
При диагностике проверяйте путь, хост, флаги и факт отправки cookie без копирования значений.

## Как проверяется доступ

[AuthenticationMiddleware](../../apps/backend/src/main/scala/ru/tpu/project/http/middleware/AuthenticationMiddleware.scala)
возвращает `UserId` для обязательной авторизации. При отсутствии или ошибке
токена `optionalSecurityLogic` передаёт `None`. Например, каталог остаётся
доступным гостю, но без персональных отметок и закрытых статусов.

[UserDoobie.combineCapabilities](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/UserDoobie.scala)
объединяет полномочия всех [ролей](../../apps/backend/src/main/scala/ru/tpu/project/core/domain/user/roles) и вычитает
индивидуальные исключения. [CheckCapabilities](../../apps/backend/src/main/scala/ru/tpu/project/core/service/common/CheckCapabilities.scala)
требует весь указанный набор. Сервис дополнительно проверяет владельца,
участие в проекте, срок или статус. В интерфейсе ориентируйтесь на результат
конкретного действия, особенно когда у пользователя несколько ролей.

| Действие | Где и что проверяется |
| --- | --- |
| Профиль и роли | [UserService](../../apps/backend/src/main/scala/ru/tpu/project/core/service/user/UserService.scala) требует `CanUpdateProfileDescription` для профиля и аватара, `CanManageRoles` для назначения ролей. `Default` и `Student` управляются автоматически. Снять у себя `Admin` нельзя. |
| Создание проекта и редактирование | [ProjectService](../../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProjectService.scala) требует `CanCreateProjects` при создании, `CanManageOwnProjects` и владение для PATCH. У наставника без ролей модератора или администратора ограничены поля ролей и тегов. |
| Модерация | [ProposalService](../../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProposalService.scala) проверяет `CanReviewProjects` при чтении очереди и вынесении решения. Автор проекта может просмотреть и отозвать свою ожидающую правку. |
| Заявки и приглашения | [ApplicationService](../../apps/backend/src/main/scala/ru/tpu/project/core/service/application/ApplicationService.scala) проверяет `CanApplyOnProjectRoles` для студента и `CanManageOwnProjectsApplications` вместе с владением для наставника. См. [правила курсов и мест](../domain.md#заявки-и-приглашения). |
| Удаление участника | `ProjectService.removeTeamMember` требует `CanManageAnyProjectTeams` и статус `Recruiting`. Одного `CanManageOwnProjectTeams` у владельца недостаточно. |
| Ведомость и баллы | [TimesheetService](../../apps/backend/src/main/scala/ru/tpu/project/core/service/timesheet/TimesheetService.scala) проверяет `CanGradeAnySprintHours` либо `CanGradeOwnSprintHours` вместе с владением. Участник без права оценивания видит только свои строки. Для [чужого баланса](../../apps/backend/src/main/scala/ru/tpu/project/core/service/score/ScoreService.scala) требуется `CanViewAnyUserScores`. |
| Жалобы | [ComplaintService](../../apps/backend/src/main/scala/ru/tpu/project/core/service/complaint/ComplaintService.scala) проверяет `CanManageUserComplaints` для работы с очередью. Полномочие есть у [Moderator](../../apps/backend/src/main/scala/ru/tpu/project/core/domain/user/roles/moderator/Moderator.scala). Самостоятельная роль [Admin](../../apps/backend/src/main/scala/ru/tpu/project/core/domain/user/roles/admin/Admin.scala) его не даёт. |
| Справочники | Для изменений сервисы проверяют соответствующее полномочие, например `CanEditTags` у [тегов и групп](../../apps/backend/src/main/scala/ru/tpu/project/core/service/tag), `CanEditSkills` у [навыков](../../apps/backend/src/main/scala/ru/tpu/project/core/service/skill) и `CanManagePartners` у [партнёров](../../apps/backend/src/main/scala/ru/tpu/project/core/service/partner). |

У `Teacher`, `Curator` и `Roop` сейчас нет собственных полномочий.
Доступ этих пользователей определяется другими назначенными им ролями.

## Ошибки HTTP

Типизированные ошибки передают JSON `{"code":"…","msg":"…"}`.
Для выбора действия на клиенте используйте `code` вместе с HTTP-статусом.
Строка `msg` может меняться. При отказе проверьте, где возникла ошибка.

| Статус | Типичная причина | Следующий шаг |
| --- | --- | --- |
| 400 | Неверный JSON, поле или доменное ограничение | Сверьте путь поля, формат ID и тело запроса с [контрактом](../../contracts/openapi.yaml). |
| 401 или 403 | `AUTHORIZATION_FAILED` | Проверьте срок действия и отправку `accessToken`. Для `/auth/status` задан 401, запрос `/users/me` без cookie на локальном стенде даёт 403. |
| 403 | `INVALID_COOKIE`, `SESSION_NOT_FOUND`, `SESSION_EXPIRED` при обновлении | Проверьте отправку `refreshToken` и отсутствие параллельного refresh. Для истёкшей или отозванной сессии пройдите вход заново. |
| 403 | `INSUFFICIENT_PERMISSIONS`, `ACCESS_DENIED`, `PROJECT_BLOCKED` | Сверьте полномочия, владение и состояние объекта. Повторный вход сам по себе этих условий не меняет. |
| 409 | Конфликт данных, например `LOCAL_ACCOUNT_MISMATCH` | Проверьте существующую запись и ограничения БД. |
| 413 | Превышение лимита тела запроса | Проверьте [размер multipart-запроса](integrations.md#изображения). |
| 422 | `RepositoryError.NotFound`, например `PROJECT_NOT_FOUND` | Сверьте ID и связанные сущности. Неизвестный маршрут и отсутствующий статический файл могут вернуть 404. |
| 502 или 504 | Ошибка ответа внешнего клиента либо таймаут | Уточните источник по `code` и журналу, проверьте доступность конкретного сервиса. |

[TapirCommon](../../apps/backend/src/main/scala/ru/tpu/project/http/common/TapirCommon.scala) обрабатывает ошибки разбора входа.
[AppError.toTapir](../../apps/backend/src/main/scala/ru/tpu/project/core/domain/error/error.scala) переводит
`AuthorizationFailed` в 401, [OpenApiCommon.appErrorToTapir](../../apps/backend/src/main/scala/ru/tpu/project/http/openapi/OpenApiCommon.scala)
в middleware — в 403. Вариант `oneOf` конкретного маршрута может закрепить
статус по коду, как в [AuthErrors](../../apps/backend/src/main/scala/ru/tpu/project/http/routes/auth/AuthErrors.scala).
При изменении ошибки проверьте и обработчик, и описание ответа Tapir,
и поведение обоих HTTP-клиентов.
