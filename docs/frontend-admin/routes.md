# Панель управления. Экраны и полномочия

[Панель управления](../../apps/frontend-admin/README.md) · [Архитектура](architecture.md) · [Проверка и диагностика](development.md) · [Методы API](../api.md)

Для проверки на [локальном стенде](../local-development.md#вход-через-браузер)
откройте [панель](http://localhost:5174/) после входа на витрину.
Пути в первой таблице относятся к браузеру. Пути запросов дальше по тексту
отсчитываются от базы API, локально это `/api`.

## Все маршруты

Адреса задаёт [ROUTES](../../apps/frontend-admin/src/shared/config/routes.ts),
вложенность и перенаправления — [router.tsx](../../apps/frontend-admin/src/app/routes/router.tsx).
Защищённые страницы открываются внутри [MainLayout](../../apps/frontend-admin/src/app/layouts/main/MainLayout.tsx).
В настройках дополнительно работают [вкладки](../../apps/frontend-admin/src/widgets/settings-tabs/ui/SettingsTabs.tsx).

| Путь в браузере | Действие | Где реализовано |
| --- | --- | --- |
| `/login` | Вход через ТПУ, доступен без сессии | [LoginPage](../../apps/frontend-admin/src/pages/login/ui/LoginPage.tsx) |
| `/` | Сводка проектов, открытые жалобы и ссылки в разделы | [MainPage](../../apps/frontend-admin/src/pages/main/ui/MainPage.tsx) |
| `/projects` | Поиск, фильтрация, быстрый переход к статусу | [ProjectsList](../../apps/frontend-admin/src/widgets/projects-list/ui/ProjectsList.tsx) |
| `/projects/:id` | Карточка, команда, комментарий, смена статуса, продвижение, разблокировка часов | [ProjectPage](../../apps/frontend-admin/src/pages/project/ui/ProjectPage.tsx) |
| `/users` | Поиск пользователей и быстрая выдача роли ментора | [UsersPage](../../apps/frontend-admin/src/pages/users/ui/UsersPage.tsx) |
| `/user/:id` | Профиль, системные роли, баллы, проекты пользователя | [UserPage](../../apps/frontend-admin/src/pages/user/ui/UserPage.tsx) |
| `/roles` | Компетенции в проектах и привязанные к ним навыки | [RolesPage](../../apps/frontend-admin/src/pages/roles/ui/RolesPage.tsx) |
| `/reports` | Вкладка «Проекты». Для «Участников» добавьте `?tab=participants` | [ReportsPage](../../apps/frontend-admin/src/pages/reports/ui/ReportsPage.tsx) |
| `/settings` | Переход на `/settings/tags` с заменой записи истории | [SettingsLayout](../../apps/frontend-admin/src/app/layouts/settings/SettingsLayout.tsx) |
| `/settings/tags` | Теги и их группы | [TagsSettingsPage](../../apps/frontend-admin/src/pages/tags-settings/ui/TagsSettingsPage.tsx) |
| `/settings/partners` | Поиск и добавление партнёров | [PartnersSettingsPage](../../apps/frontend-admin/src/pages/parnters-settings/ui/PartnersSettingsPage.tsx) |
| `/settings/checkpoints` | Наборы контрольных точек | [CheckpointsSettingsPage](../../apps/frontend-admin/src/pages/checkpoints-settings/ui/CheckpointsSettingsPage.tsx) |
| `/settings/platforms` | Справочник репозиториев и трекеров | [PlatformsSettingsPage](../../apps/frontend-admin/src/pages/platforms-settings/ui/PlatformsSettingsPage.tsx) |
| `/settings/complaints` | Разбор обращений пользователей | [ComplaintsSettingsPage](../../apps/frontend-admin/src/pages/complaints-settings/ui/ComplaintsSettingsPage.tsx) |
| `/settings/project-roles` | Старый адрес, перенаправляет на `/roles` | [Navigate](../../apps/frontend-admin/src/app/routes/router.tsx) |
| `*` | «Страница не найдена», ссылка на главную. Доступна без сессии | [NotFoundPage](../../apps/frontend-admin/src/pages/not-found/ui/NotFoundPage.tsx) |

Для ссылок на профиль и проект используйте `userPath(id)` и `projectPath(id)`.
Обратите внимание на единственное число в `/user/:id`. Запрос профиля при этом
идёт на `GET /users/{targetId}`.

## Кто может действовать

[ProtectedRoute](../../apps/frontend-admin/src/features/protected-route/ui/ProtectedRoute.tsx)
пропускает пользователя с любой из четырёх ролей ниже. Эта проверка общая
для всех разделов, кроме страницы входа и 404. Студент, ментор или преподаватель
без дополнительной служебной роли увидит «Доступ ограничен».

| Роль | Что даёт сама роль на сервере | Что проверить на свежем стенде |
| --- | --- | --- |
| [Admin](../../apps/backend/src/main/scala/ru/tpu/project/core/domain/user/roles/admin/Admin.scala) | Модерация проектов, роли, справочники, управление командой, продвижение, разблокировка, просмотр чужих баллов | Пользователь 1 имеет также `Mentor`. Он видит проекты на модерации, но не получает доступ к жалобам |
| [Moderator](../../apps/backend/src/main/scala/ru/tpu/project/core/domain/user/roles/moderator/Moderator.scala) | Поиск во всех статусах, проверка проектов и чтение комментариев, разбор жалоб | Пользователь 4 может открыть очередь жалоб, но не назначать роли |
| [Curator](../../apps/backend/src/main/scala/ru/tpu/project/core/domain/user/roles/curator/Curator.scala) | Вход в интерфейс. У самой роли пока нет дополнительных полномочий | Пользователь 6 может открыть каталог, запрос `Pending` вернёт 403 |
| [Roop](../../apps/backend/src/main/scala/ru/tpu/project/core/domain/user/roles/roop/Roop.scala) | Вход в интерфейс. У самой роли пока нет дополнительных полномочий | Пользователь 8 может открыть каталог, запрос `Pending` вернёт 403 |

Сервер [объединяет полномочия ролей и вычитает исключения](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/UserDoobie.scala).
Поэтому для конкретного пользователя проверьте `GET /users/me` и ответ
на саму операцию. Наличие кнопки в панели не гарантирует разрешения.
Состав тестовых учётных записей определяет [seed.py](../../infra/local/scripts/seed.py).

## Проверка проекта

1. Откройте [очередь модерации](http://localhost:5174/projects?status=pending).
   В свежем наборе данных есть проект `y4LZHC84`. Поиск и фильтры записываются
   в URL, например `/projects?status=pending&projectType=Case&limit=10`.
   Доступные типы — `Study`, `Case` и `Real`.
2. В карточке сверьте описание, владельца, роли, занятые места и сроки.
   Групповые и индивидуальные контрольные точки выводятся вместе по дате.
   Данные проекта, команды и комментария загружаются отдельными запросами.
3. Для `Pending` выберите «Набор», «На доработке» или «Отклонён».
   В последних двух случаях введите непустой комментарий. Во всех остальных
   случаях оставьте его пустым, иначе сервер вернёт `COMMENT_NOT_REQUIRED`.
4. Нажмите «Обновить статус». При успехе проверьте статус в заголовке
   и результат в каталоге. Если получили `INVALID_STATUS_TRANSITION`,
   сверьте [допустимые переходы](../domain.md#жизненный-цикл-проекта).
   Список в форме содержит все восемь статусов без фильтрации по текущему.

[Клиент проектов](../../apps/frontend-admin/src/entities/project/api/requests.ts)
отправляет `POST /projects/{projectId}/status/{status}` с объектом
`{"comment":"Уточните требования к участникам"}` либо `{}`.
Сегмент пути получает [значение из контракта](../../apps/frontend-admin/src/entities/project/lib/getStatusTranslation.ts),
например `NeedsRework`. Правила проверяет [ProjectService](../../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProjectService.scala).
Отдельного экрана согласования предложенных правок к уже опубликованным
проектам в маршрутизаторе панели пока нет.

| Действие в карточке | Запрос | Условие |
| --- | --- | --- |
| «Продвинуть» или «Снять promo» | `PATCH /projects/{projectId}/promoted` с `isPromoted` | `CanPromoteProject` |
| «Удалить» в блоке команды | `DELETE /projects/{projectId}/team/{userId}` после подтверждения | `CanManageAnyProjectTeams`, только при открытом наборе |
| «Разблокировать timesheet» | `POST /admin/projects/{projectId}/unblock` после подтверждения | `CanUnblockProjects`, [исключение на 14 дней](../domain.md#спринты-часы-и-блокировки) |

## Пользователи и роли

Чтобы дать человеку права в системе, найдите его в [списке пользователей](../../apps/frontend-admin/src/widgets/users-list/ui/UsersList.tsx)
и откройте профиль. В списке отображается роль с наибольшим
[весом](../../apps/frontend-admin/src/entities/user/config/constants.ts).
В профиле виден весь набор переключаемых ролей. Вызовы
`PUT` и `DELETE /users/{targetId}/roles/{roleName}` требуют `CanManageRoles`.

- В [форме ролей](../../apps/frontend-admin/src/features/update-user-roles/ui/UserRolesUpdateForm.tsx)
  выберите роль и подтвердите действие. Сервер запрещает снимать с себя
  `Admin` (`ADMIN_SUICIDE`).
- `Default` скрыта в форме. Для `Student` интерфейс запрашивает курс,
  школу и группу. Обеими ролями управляет система. [UserService](../../apps/backend/src/main/scala/ru/tpu/project/core/service/user/UserService.scala)
  отклоняет ручную выдачу и снятие с кодом `AUTO_MANAGED`.
- Для нескольких менторов используйте [«Быстрые действия»](../../apps/frontend-admin/src/widgets/quick-actions/ui/users/QuickActionsUsers.tsx)
  на `/users`. Выберите людей по имени или ID и подтвердите. Для каждого
  отправляется отдельный запрос. При частичном отказе сверьте профили по одному.
- [Проекты в профиле](../../apps/frontend-admin/src/widgets/user-projects-list/ui/UserProjectsList.tsx)
  объединяют две выдачи по `userId` и `managerId` до 100 записей каждая.
  Из второй выборки добавляются проекты владельца. После удаления дублей
  по ID клиент фильтрует результат и показывает по 10 строк.

Для описания работы в команде перейдите в **«Роли»**. Здесь меняют типы
проектных ролей (`/role-types`) и их навыки (`/skills`).
Выбранная компетенция задаёт `roleType` для загрузки первых 100 навыков.
Создание, переименование и удаление требуют `CanManageProjectRoleTypes`
и `CanEditSkills` соответственно. Эти операции не меняют права пользователей.

## Настройки и жалобы

| Вкладка | Как работать | Граница функции |
| --- | --- | --- |
| [Теги](../../apps/frontend-admin/src/widgets/tag-list/ui/TagList.tsx) | Создайте группу, затем укажите название тега и выберите группу. Доступны изменение и удаление | `/tags` возвращает группы с тегами, `/tag-groups` наполняет выбор группы. Для записи нужно `CanEditTags` |
| [Партнёры](../../apps/frontend-admin/src/features/manage-partners/add-partner/ui/AddPartnerForm.tsx) | Найдите организацию или укажите имя и необязательный URL изображения. Без URL форма подставит стандартную картинку | Для добавления нужно `CanManagePartners`. Панель поддерживает поиск и создание, без редактирования и удаления |
| [Чекпоинты](../../apps/frontend-admin/src/widgets/checkpoint-list/ui/CheckpointList.tsx) | Создайте набор, заполните названия и даты точек. Вы можете изменить или удалить набор | Даже список наборов требует `CanEditCheckpoints`. Название всего набора существует в форме, но [сервер принимает только массив точек](../../apps/backend/src/main/scala/ru/tpu/project/http/routes/checkpoint/CheckpointRoutes.scala) |
| [Платформы](../../apps/frontend-admin/src/features/manage-platforms/ui/CreatePlatformForm.tsx) | Укажите название и категорию `Repository`, `TaskTracker` или `OtherPlatforms`. Возможны правка и удаление | Запись требует `CanEditPlatforms`. Клиент объединяет платформы из групп в один список |
| [Жалобы](../../apps/frontend-admin/src/pages/complaints-settings/ui/ComplaintsSettingsPage.tsx) | Откройте профили автора и адресата, прочитайте причину и нажмите «Принять» либо «Отклонить» | Просмотр и решение требуют `CanManageUserComplaints`. В этом разделе нужна роль модератора |

[Сервер жалоб](../../apps/backend/src/main/scala/ru/tpu/project/core/service/complaint/ComplaintService.scala)
возвращает только ожидающие обращения. После `PUT /moderation/complaints/{id}`
со статусом `Resolved` или `Dismissed` клиент обновляет очередь, и строка
исчезает из неё. Счётчик на главной считает элементы первой страницы
(`offset=0`, `limit=50`). При 60 открытых жалобах панель покажет 50.
Прочерк вместо числа может означать, что запрос ещё не завершился или отклонён.

## Как читать отчёты

**Проекты.** [Сводка](../../apps/frontend-admin/src/pages/reports/ui/ReportsPage.tsx)
строится по первым 100 доступным проектам с сортировкой `created_desc`.
Доли воронки вычисляются среди `Pending`, `Recruiting`, `InProgress`
и `Completed`. Остальные статусы видны отдельно. Главная страница при
неполной выборке делает отдельные запросы за `total` по статусам, поэтому
её счётчики могут отличаться от отчёта.

[Готовность команды](../../apps/frontend-admin/src/entities/project/lib/teamStats.ts)
проверяется по каждой роли. Если ролей нет или хотя бы один минимум
не достигнут, команда не готова. При выполненных минимумах и занятых
местах во всём проекте команда считается собранной, если мест больше нуля.
Остальные команды попадают в «Только основные роли».

**Участники.** Откройте [вторую вкладку](http://localhost:5174/reports?tab=participants).
По умолчанию видны только студенты. Виджет запрашивает до 2000 пользователей
страницами по 50 и до 1000 проектов страницами по 100. При предупреждении
о неполной выборке сверяйте результаты с карточками. В отчёт попадают
только проекты, которые разрешено видеть текущему пользователю.

- [Расчёт участия](../../apps/frontend-admin/src/widgets/participants-analytics/lib/buildParticipantsReport.ts)
  использует занятые места в ролях. Учитываются проекты на проверке,
  доработке, наборе, после завершения набора и в работе, а также старые
  статусы `active` и `approved`. Одна заявка или владение проектом
  без места в команде не дают статус «В команде».
- [Фильтры и экспорт](../../apps/frontend-admin/src/widgets/participants-analytics/ui/ParticipantsAnalytics.tsx)
  работают в браузере. Переключатель «только студенты» меняет сводку.
  Поиск и фильтр участия уточняют таблицу. CSV включает всю отфильтрованную
  выборку, даже если на экране только 25 строк. Файл содержит имена и email.
- [Окно спринтов](../../apps/frontend-admin/src/widgets/participants-analytics/ui/SprintScoresModal.tsx)
  читает баланс через `GET /users/{targetId}/scores` отдельно от спринтов
  проекта и `/timesheet/summary`. Для чужого баланса нужно
  `CanViewAnyUserScores`. [Сводку всей команды](../../apps/backend/src/main/scala/ru/tpu/project/core/service/timesheet/TimesheetService.scala)
  получают пользователи с правом оценивания этого проекта. Участник без
  такого права видит только свои строки.
