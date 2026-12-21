# Известные расхождения между бэкендом и фронтендами

[Карта документации](README.md) · [Сквозные сценарии](integration.md) · [HTTP API](api.md)

Здесь собраны восемь расхождений и один сценарий, доступный только через API.
Они выявлены при сопоставлении кода витрины, админки и бэкенда с
[OpenAPI](../contracts/openapi.yaml). Ниже приведены способы проверки на
[локальном стенде](local-development.md). В браузере эти сценарии отдельно
не проверялись.

## Действия, которые сервер может отклонить

### 1. Приглашение студента в команду

На витрине [панель заявок](../apps/frontend-main/src/widgets/applications-panel/ui/ApplicationsPanel.tsx)
передаёт в `POST /applications` тип `Invitation`, роль проекта и `studentId`
выбранного студента. [ApplicationService](../apps/backend/src/main/scala/ru/tpu/project/core/service/application/ApplicationService.scala)
читает `studentId`, но для проверки роли `Student` и курса загружает профиль
отправителя по `callerId`.

**Как проверить.** Войдите как наставник без роли `Student`. Пригласите
подходящего по курсу студента на свободное место в своём проекте в статусе
`Recruiting`. Возможен отказ `NOT_A_STUDENT`. Если у наставника есть
студенческий профиль, но его курс не подходит для проекта, возможен
отказ `WRONG_COURSE`.

### 2. Часы за неделю

На витрине [поле часов](../apps/frontend-main/src/widgets/scoring-table/model/grading.ts)
допускает целые значения от 0 до 168. На сервере [WorkHours](../apps/backend/src/main/scala/ru/tpu/project/core/domain/project/sprint/WorkHours.scala)
принимает от 0 до 40 за одну неделю. Значения от 41 до 168 проходят проверку
в форме и приводят к отказу при сохранении ведомости.

**Как проверить.** В «Оценке участников» выберите доступную для заполнения
неделю без оценки. Введите 41 и сохраните результат. Сравните ответ
`POST /projects/{projectId}/sprints/{sprintId}/hours` с ответом при вводе 40.

### 3. Обновление сессии в админке

При отсутствующей или недействительной cookie [проверка сессии](../apps/backend/src/main/scala/ru/tpu/project/http/middleware/AuthenticationMiddleware.scala)
может вернуть [`403 AUTHORIZATION_FAILED`](../apps/backend/src/main/scala/ru/tpu/project/http/openapi/OpenApiCommon.scala).
Для обычных защищённых запросов [витрина](../apps/frontend-main/src/shared/api/axiosInstance.ts)
запускает обновление сессии при `401` и при таком `403`.
[Админка](../apps/frontend-admin/src/shared/api/axiosInstance.ts) реагирует только
на `401`, поэтому запрос может завершиться ошибкой даже с действующим refresh-токеном.

**Как проверить.** Проверьте приложения по очереди, поскольку на одном хосте
они [используют общие cookie](backend/access.md#cookie-и-прокси).
В каждой проверке оставьте действующий `refreshToken` и дождитесь истечения
`accessToken`. При ответе `403 AUTHORIZATION_FAILED` на `GET /users/me`
посмотрите в панели Network, вызывается ли `POST /auth/refresh` и повторяется
ли исходный запрос. Код `403 INSUFFICIENT_PERMISSIONS` означает отказ в правах,
который обновление сессии не устранит.

### 4. Назначение и снятие роли Student

В админке [форма ролей](../apps/frontend-admin/src/features/update-user-roles/ui/UserRolesUpdateForm.tsx)
позволяет снять роль `Student` или назначить её, указав курс, школу и группу.
На сервере [Student](../apps/backend/src/main/scala/ru/tpu/project/core/domain/user/roles/student/Student.scala)
помечена как автоматически управляемая роль. [UserService](../apps/backend/src/main/scala/ru/tpu/project/core/service/user/UserService.scala)
отклоняет обе ручные операции с кодом `AUTO_MANAGED`.

**Как проверить.** Под пользователем с `CanManageRoles` заполните форму
назначения роли для тестового пользователя. Затем попробуйте снять роль
у студента. Сравните ответы `PUT` и `DELETE` на `/users/{targetId}/roles/Student`.

## Данные и права в интерфейсе

### 5. Баллы в блоке «Магазин»

[Страница «Моя платформа»](../apps/frontend-main/src/pages/my-platform/main/MyPlatformPage.tsx)
передаёт в [блок «Магазин»](../apps/frontend-main/src/pages/my-platform/main/your-points/YourPointsWidget.tsx)
поле `totalScore` из `GET /users/me/scores`. [ScoreService](../apps/backend/src/main/scala/ru/tpu/project/core/service/score/ScoreService.scala)
складывает баллы за дисциплину (`currentDisciplineScore`) и свободные баллы
(`storeCurrency`). Отдельный остаток для магазина в ответе отсутствует.

**Как проверить.** Для [кошелька](../apps/backend/src/main/scala/ru/tpu/project/core/domain/score/StudentWallet.scala)
с 45 баллами за дисциплину и 0 свободных баллов API вернёт `totalScore = 45`.
В блоке магазина пользователь увидит 45, хотя свободный остаток равен нулю.

### 6. Обращение в поддержку попадает в очередь как жалоба на себя

На главной странице витрины [«Поможем решить проблему»](../apps/frontend-main/src/features/file-complaint/ui/ComplaintBlock.tsx)
передаёт в [форму обращения](../apps/frontend-main/src/features/file-complaint/ui/ComplaintModal.tsx)
ID текущего пользователя как `targetUserId`. Выбора адресата нет.
При `POST /complaints` [ComplaintService](../apps/backend/src/main/scala/ru/tpu/project/core/service/complaint/ComplaintService.scala)
получает автора из сессии и сохраняет его вместе с указанным адресатом.

**Как проверить.** Отправьте тестовое обращение с главной страницы. Под
модератором откройте [очередь жалоб](../apps/frontend-admin/src/pages/complaints-settings/ui/ComplaintsSettingsPage.tsx)
в админке по адресу `/settings/complaints`. У обращения совпадут автор и адресат.

### 7. Название набора чекпоинтов

[Форма создания](../apps/frontend-admin/src/features/manage-checkpoints/create-checkpoint-group/ui/CreateCheckpointGroupForm.tsx)
в админке требует название набора. При создании и изменении клиент
[отправляет](../apps/frontend-admin/src/entities/checkpoint/api/requests.ts) поле `name`
и [ожидает его в списке](../apps/frontend-admin/src/entities/checkpoint/lib/mappers.ts).
[Сервер](../apps/backend/src/main/scala/ru/tpu/project/http/routes/checkpoint/CheckpointRoutes.scala)
принимает массив `checkpoints` и возвращает [набор](../apps/backend/src/main/scala/ru/tpu/project/core/domain/project/checkpoint/ProjectCheckpoints.scala)
с полями `id` и `checkpoints`. Название всего набора не сохраняется.

**Как проверить.** Задайте разные названия набору и отдельной точке, укажите
дату и сохраните. Перезагрузите страницу и найдите набор по ID в ответе
`GET /projects/checkpoints`. У точки останутся `title` и `deadline`,
а у набора поле `name` будет отсутствовать.

### 8. Доступ к разделам админки и права на операции

[ProtectedRoute](../apps/frontend-admin/src/features/protected-route/ui/ProtectedRoute.tsx)
открывает панель для `Admin`, `Moderator`, `Curator` и `Roop`.
Сервер проверяет [полномочия на каждую операцию](frontend-admin/routes.md#кто-может-действовать).
Пользователь может открыть раздел и получить `403` при загрузке данных.

**Как проверить.** Используйте учётные записи без дополнительных ролей
и индивидуальных полномочий.

| Роль | Действие | Результат на сервере |
| --- | --- | --- |
| `Curator` или `Roop` | Выбрать проекты на модерации, `GET /projects?status=Pending` | `403`. Обе роли сами по себе не дают `CanSearchAnyProjects` |
| `Admin` | Открыть жалобы, `GET /moderation/complaints` | `403`. У роли нет `CanManageUserComplaints` |
| `Moderator` | Открыть ту же очередь жалоб | Роль даёт `CanManageUserComplaints`, доступны просмотр и принятие решения |

## Сценарий, доступный только через API

### 9. Модерация правок опубликованного проекта

Для проектов в статусах `Recruiting`, `RecruitmentCompleted` и `InProgress`
[ProjectService](../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProjectService.scala)
при успешном `PATCH /projects/{projectId}` создаёт предложение об изменении.
В ответ приходит прежняя карточка с `hasPendingProposal = true`. Новые данные
попадут в карточку после [одобрения предложения](../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProposalService.scala).

В [витрине](../apps/frontend-main/src/features/moderate-projects) и
[админке](../apps/frontend-admin/src/features/manage-project/api/mutations.ts)
есть модерация самих проектов. В обоих интерфейсах отсутствует отдельная
очередь правок. Смена статуса проекта не закрывает предложение.

**Как проверить.** После [изменения опубликованного проекта](domain.md#когда-правка-попадает-в-карточку)
войдите как пользователь с полномочием `CanReviewProjects`.
Получите очередь через `GET /projects/proposals`.
Для решения по правке используйте `POST /projects/proposals/{proposalId}/review`.
После одобрения повторно запросите карточку и сравните изменённые поля.
