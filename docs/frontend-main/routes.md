# Витрина · маршруты и пользовательские сценарии

[Витрина](../../apps/frontend-main/README.md) · [Архитектура](architecture.md) · [Разработка](development.md) · [Правила сервера](../domain.md)

Все пути указаны относительно [локального адреса витрины](http://localhost:5173).
В [константах ROUTES](../../apps/frontend-main/src/shared/config/routes.ts)
хранятся пути и функции `buildRoute.project`, `buildRoute.profileById`.
[Роутер](../../apps/frontend-main/src/app/router/index.tsx) определяет вложенность
и доступ. Обозначение `:id` замените на строковый ID проекта или числовой ID пользователя.

## Карта страниц

| Адрес | Кто открывает | Что происходит |
| --- | --- | --- |
| `/login` | Любой посетитель | [LoginPage](../../apps/frontend-main/src/pages/login-page/ui/LoginPage.tsx) запускает переход к OAuth. После авторизации приложение принимает ответ на корневом адресе витрины. |
| `/projects` | Все | Переход на `/projects/recruitment` с заменой текущей записи истории. |
| `/projects/recruitment` | Все | [Каталог](../../apps/frontend-main/src/pages/catalog-layout/catalog/ui/Catalog.tsx) запрашивает `Recruiting` и `RecruitmentCompleted`. |
| `/projects/in-progress` | Все | Тот же каталог с фильтром `InProgress`. |
| `/projects/:id` | Все | [Карточка проекта](../../apps/frontend-main/src/pages/catalog-layout/project-page/ui/ProjectPage.tsx) с описанием, требованиями, ролями, сроками и командой. Для действий учитываются сессия и участие. |
| `/profile/:id` | Все | [Профиль для просмотра](../../apps/frontend-main/src/pages/someone-profile/SomeoneProfile.tsx), контакты, компетенции, портфолио и проекты участника. |
| `/` | После входа | [Моя платформа](../../apps/frontend-main/src/pages/my-platform/main/MyPlatformPage.tsx) с этапами, баллами, формой обращения и виджетами выбранной роли. |
| `/profile` | После входа | [Мой профиль](../../apps/frontend-main/src/pages/my-profile/MyProfile.tsx). Редактирование отдельных блоков и просмотр опубликованного профиля. |
| `/notification` | После входа | [Уведомления](../../apps/frontend-main/src/pages/notifications-page/NotificationsPage.tsx) показывают приглашения студенту. Путь в единственном числе. |
| `/activity` | После входа | Открывает `/activity#my-projects`. Студенческие операции требуют соответствующих прав на сервере. |
| `/manage` | `Mentor` или `Curator` | Открывает `/manage#projects`. |
| `/moderation` | `Moderator` | Открывает `/moderation#projects`. |
| `/projects/create` | После входа, далее проверка внутри страницы | [Форма проекта](../../apps/frontend-main/src/pages/create-project/ui/CreateProjectPage.tsx). Режимы нового проекта, черновика и доработки описаны ниже. |
| `*` | Все | [Страница 404](../../apps/frontend-main/src/pages/not-found-page/ui/NotFoundPage.tsx) с переходом на главную. Для неизвестного ID при совпавшем пути ошибку показывает сама страница. |

[ProtectedRoute](../../apps/frontend-main/src/app/router/ProtectedRoute.tsx)
ждёт проверки сессии, сохраняет для гостя запрошенный адрес, кроме `/`, и
открывает каталог набора. Для продолжения нужно войти. На `/manage` и
`/moderation` дополнительно работает [RoleRoute](../../apps/frontend-main/src/app/router/RoleRoute.tsx).
Если профиль не получен, он переводит в каталог через `/projects`, при
отсутствии подходящей роли — на главную.

**Переключатель на главной меняет представление.** [Список режимов](../../apps/frontend-main/src/entities/user/lib/roles.ts)
включает студента, куратора и модератора. Наставник использует вкладку куратора.
[Виджеты проектов](../../apps/frontend-main/src/pages/my-platform/main/MyPlatformProjectsWidgets.tsx)
есть для студента и куратора. Для проверки доступа к разделу роутер читает все
роли в `me.roles`. Роль `Admin` сама по себе не открывает `/manage` или
`/moderation`. У тестового администратора есть также `Mentor`, поэтому
для проверки отсутствия прав используйте аккаунт `local-user`.

## Вкладки личного кабинета

[ProjectActivitiesLayout](../../apps/frontend-main/src/pages/my-platform/project-activities/layout/ProjectActivitiesLayout.tsx)
выбирает содержимое по паре `pathname + hash`. [Панель вкладок](../../apps/frontend-main/src/widgets/project-activities-tabs/ui/ProjectActivitiesTabs.tsx)
заменяет текущую запись истории при переключении. Для неизвестного
фрагмента `ProjectActivitiesLayout` выводит сам фрагмент.

| Адрес | Содержание и отбор |
| --- | --- |
| `/activity#my-projects` | [Мои проекты](../../apps/frontend-main/src/pages/my-platform/project-activities/participating-projects/ParticipatingProjectsPage.tsx). Активное участие и архив с [фильтром по курсу](../../apps/frontend-main/src/pages/my-platform/project-activities/participating-projects/lib/filterParticipatingProjects.ts). |
| `/activity#my-applications` | [Мои отклики](../../apps/frontend-main/src/pages/my-platform/project-activities/my-applications/ui/MyApplicationsPage.tsx). Запрос `AsStudent`, тип `Application`. В активных остаются ожидающие, в [истории](../../apps/frontend-main/src/pages/my-platform/project-activities/my-applications/lib/getFilteredApplications.ts) — закрытые, отменённые и отклонённые за текущий год. |
| `/activity#favorites` | [Понравившиеся](../../apps/frontend-main/src/pages/my-platform/project-activities/liked-projects/LikedProjectsPage.tsx). Сетка в режиме `liked` получает `GET /me/projects/liked`. |
| `/manage#projects` | [Все проекты](../../apps/frontend-main/src/pages/my-platform/project-activities/all-curating-projects/AllCuratingProjects.tsx). Из `/me/projects/managed` формируются активный список и архив, включая `Completed`, `Rejected`, `NotImplemented` и клиентское значение `Archived`. |
| `/manage#teams` | [Отклики и команда](../../apps/frontend-main/src/pages/my-platform/project-activities/applications-and-team/ApplicationsAndTeam.tsx). Только проекты `Recruiting` и `RecruitmentCompleted`. |
| `/manage#grades` | [Оценка участников](../../apps/frontend-main/src/pages/my-platform/project-activities/participants-grading/ParticipantsGrading.tsx). Только управляемые проекты `InProgress`. |
| `/moderation#projects` | [Проверка проектов](../../apps/frontend-main/src/pages/my-platform/project-activities/project-moderation/ProjectModerationPage.tsx). Проекты `Pending`, по 20 за запрос, сначала новые. |
| `/moderation#complaints` | Автоматический возврат на `/moderation#projects`. Пункт скрыт, [экран жалоб](../../apps/frontend-main/src/pages/my-platform/project-activities/reports-moderation/ReportsModeration.tsx) остался заглушкой. |

Для прямой ссылки на проект ставьте `?projectId=…` **перед** фрагментом.
Например, на [демонстрационных данных](../local-development.md#тестовые-данные)
наставник может открыть [команду](http://localhost:5173/manage?projectId=XnOVKCvP#teams)
или [оценивание](http://localhost:5173/manage?projectId=j-9xik6V#grades), модератор —
[проверку проекта](http://localhost:5173/moderation?projectId=y4LZHC84#projects).
Вкладки управления запрашивают до 100 проектов и отбирают их по статусу.
При отсутствии совпадения выбирается первый подходящий. В модерации возможна
дозагрузка проекта по ID, если его нет на текущей странице и у него статус `Pending`.
Внутренний переход также может передать `location.state.projectId` и для оценки
`studentId`, чтобы подсветить строку участника.

## Студент · от выбора проекта до зачисления

1. Откройте каталог. Поиск, теги, типы проектов, компетенции и сортировка влияют
   на выдачу. Карточка использует [публичный статус](../../apps/frontend-main/src/entities/project/lib/publicStatus.ts).
   В двух статусах набора подпись зависит от свободных мест. Для проверки
   возможности подать заявку смотрите также фактический статус в API.
2. Войдите и заполните профиль. [Проверка заполнения](../../apps/frontend-main/src/entities/user/lib/useIsProfileFilled.ts)
   требует непустого `bio` и хотя бы одного навыка в `meta.skills`.
   [Профиль](../../apps/frontend-main/src/pages/my-profile/MyProfile.tsx)
   предупреждает о несохранённых правках при переходе между страницами.
   [Смена фото](../../apps/frontend-main/src/widgets/profile-header/ui/AvatarUploadModal.tsx)
   открывает редактор личного кабинета ТПУ.
3. Откройте проект и выберите свободные роли. [Форма отклика](../../apps/frontend-main/src/widgets/free-competencies/FreeCompetencies.tsx)
   ограничивает выбор двумя ролями в одном проекте с учётом уже отправленных заявок
   и пятью ожидающими заявками суммарно. [Правило курса](../../apps/frontend-main/src/entities/project/lib/courseEligibility.ts)
   для `Study` — 1–2, `Case` — 1–4, `Real` — 3–4. Если курс неизвестен, клиент
   пропускает эту проверку. Окончательное решение по заявке принимает сервер.
4. На каждую роль уходит отдельный `POST /applications` с `type: "Application"`
   и `roleId`. Проверьте результат в «Моих откликах». Пока решение не принято,
   заявку можно отозвать. Зачисление в активную команду влияет на возможность
   откликнуться в других проектах.
5. Если заявку инициировал наставник, откройте `/notification`. Страница
   запрашивает `AsStudent` и `Invitation`. После принятия проверьте состав
   команды и «Мои проекты», после отказа — статус приглашения. Уведомления
   об остальных событиях здесь не выводятся.

[Мобильная панель действий](../../apps/frontend-main/src/widgets/project-action-panel/ui/ProjectActionPanel.tsx)
учитывает владельца, участие, свободные места и уже отправленные заявки.
При разном поведении на двух экранах сравните [подсчёт других проектов](../../apps/frontend-main/src/entities/project/model/participation.ts)
с подсчётом ожидающих заявок в форме. На один проект может приходиться
несколько заявок.

## Наставник · создание и доработка

Форма открывается на ширине от **1200 px**. На узком экране отображается
[подсказка](../../apps/frontend-main/src/shared/ui/desktop-only-stub/DesktopOnlyStub.tsx).
Для входа в мастер нужна роль `Curator`, `Mentor` или полномочие
`CanCreateProjects`. При их отсутствии настольная страница возвращает пустое
содержимое. Отправка нового проекта требует `CanCreateProjects`.

| Путь | Режим |
| --- | --- |
| `/projects/create` | Выбор `Study`, `Case` или `Real`, затем заполнение данных. |
| `/projects/create?draft=true` | Загрузка черновика из `GET /me/projects/draft` с восстановлением шага. |
| `/projects/create?projectId=<id>` | Доработка существующего проекта по его данным и комментарию модератора. Приоритет над `draft=true`. |

Заполните основную информацию, требования к продукту, команду и компетенции,
сроки и ресурсы, затем проверьте данные. Поля требований зависят от типа проекта.
Для всех типов [форма](../../apps/frontend-main/src/features/create-project/model/projectValidation.ts)
требует как минимум одну роль, основной и дополнительный теги, по одной
ссылке на репозиторий и трекер задач. Укажите адреса с `http://` или `https://`.
На этапе заполнения автосохранение ждёт три секунды после изменений, включая
смену шага. Перед закрытием вкладки проверьте индикатор сохранения.

Создание отправляет `POST /projects`. При доработке мастер отправляет изменения
через `PATCH /projects/{projectId}` и переводит проект в `Pending` отдельным запросом.
Если сохранились только изменения, повторите отправку на проверку. После
успеха мастер удаляет черновик и возвращает на предыдущую страницу.
Порядок правок уже опубликованных проектов описан в [правилах сервера](../domain.md#когда-правка-попадает-в-карточку).

## Наставник · команда и часы

В «Откликах и команде» выберите проект. [Панель заявок](../../apps/frontend-main/src/widgets/applications-panel/ui/ApplicationsPanel.tsx)
связывает роли, участников и заявки владельца. Для приглашения выберите
студента и роль. Если сервер отвечает `NOT_A_STUDENT`, проверьте
[ограничение при создании приглашения](../domain.md#заявки-и-приглашения).

В «Оценке участников» выберите проект и спринт, внесите часы и нажмите
«Сохранить результат». [Панель](../../apps/frontend-main/src/widgets/scoring-table/ui/GradingPanel.tsx)
держит изменения в памяти по участнику и неделе. Сохраните их до выбора
другого проекта. Смена проекта пересоздаёт панель. Ноль — выставленная
оценка, пустое поле — пропуск. Один спринт содержит две недели.

**Ограничение ввода расходится с API.** [Клиент](../../apps/frontend-main/src/widgets/scoring-table/model/grading.ts)
допускает до 168 часов, [сервер](../../apps/backend/src/main/scala/ru/tpu/project/core/domain/project/sprint/WorkHours.scala)
принимает от 0 до 40 за неделю. Для записи выбирайте целое значение 0–40.
Уменьшение ранее сохранённого значения запрещено. При `BlockedOverdue`
сверьтесь с [правилами блокировки](../domain.md#спринты-часы-и-блокировки).
Надпись «Посмотреть полную ведомость» пока не открывает отдельный экран.

## Модератор · проект и обращение в поддержку

В [карточке проверки](../../apps/frontend-main/src/widgets/project-moderation/ProjectModeration.tsx)
доступны одобрение с открытием набора (`Recruiting`), возврат на доработку
(`NeedsRework`) и отклонение (`Rejected`). Для двух последних решений нужен
комментарий. После успешной операции проверьте, что проект исчез из очереди
`Pending`, а автор видит актуальное состояние.

Чтобы сообщить о проблеме, пользователь открывает на главной блок
[«Поможем решить проблему»](../../apps/frontend-main/src/features/file-complaint/ui/ComplaintBlock.tsx).
[Форма](../../apps/frontend-main/src/features/file-complaint/ui/ComplaintModal.tsx)
отправляет `POST /complaints` с `reason` и ID текущего пользователя в `targetUserId`.
Выбора другого адресата в этой форме нет. Для обработки обращений откройте
[«Жалобы» в админке](../../apps/frontend-admin/src/pages/complaints-settings/ui/ComplaintsSettingsPage.tsx)
по адресу `/settings/complaints` при наличии прав.
