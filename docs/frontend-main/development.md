# Витрина · разработка и диагностика

[Витрина](../../apps/frontend-main/README.md) · [Маршруты](routes.md) · [Архитектура](architecture.md) · [Общие команды](../development.md)

Все команды выполняйте из корня монорепозитория. Для работы с демонстрационными
данными выберите Compose. Отдельный Vite удобен для проверки интеграции с
удалённым dev API. Там действия в форме меняют данные общего окружения.

## Локальный стенд

Следуйте [быстрому старту](../local-development.md#быстрый-старт), включая
выбор проекта и портов. При работающем стенде достаточно сверить адреса и
состояние сервисов. На стандартных портах следующий запрос проверяет весь
путь от прокси витрины до API без входа.

```bash
make config status
curl -fsS "http://localhost:${FRONTEND_PORT:-5173}/api/sprints/current"
```

Сервис витрины называется `frontend`. [Compose](../../infra/local/compose.yml)
монтирует `src/`, `public/`, `index.html` и исходники `@tpu/api-client` и
`@tpu/ui`. [Конфигурация локального Vite](../../infra/local/vite.config.local.ts)
включает опрос файлов, слушает 5173 внутри контейнера, игнорирует локальные
`.env` и пересылает `/api` на `http://backend:8080` с сохранением пути.
Хостовый порт задаётся через `FRONTEND_PORT`.

Зависимости и конфигурации TypeScript попадают в
[образ](../../infra/local/frontend.dockerfile) при сборке. После изменения
манифестов, lock-файла, `tsconfig` или параметров Compose сверьте
`make config status` и повторите `make up` на своём стенде.
Для OAuth используйте [вход через браузер](../local-development.md#вход-через-браузер)
в одной вкладке на `localhost`. Пройдите весь переход через заглушку, даже
если знаете код тестового пользователя.

## Vite на хосте и удалённый API

Для этого режима нужны Node.js от 22.12 и версия pnpm из поля
[packageManager](../../package.json). Установите зависимости и подготовьте
локальные параметры. Команда сохраняет существующий `.env.local`.

```bash
make install
test -f apps/frontend-main/.env.local || cp apps/frontend-main/.env.example apps/frontend-main/.env.local
```

Замените `your_client_id` идентификатором клиента с зарегистрированным
адресом возврата для вашей среды. Запустите Vite.

```bash
pnpm --filter @tpu/frontend-main run dev
```

Откройте выведенный Vite адрес. В [vite.config.ts](../../apps/frontend-main/vite.config.ts)
прокси `/dev/api` указывает на `https://tpu.community.design`, снимает
привязку cookie к удалённому домену и переписывает путь на `/`.
Если существуют оба файла `apps/frontend-main/certs/dev.key` и
`apps/frontend-main/certs/dev.crt`, Vite включает HTTPS. Схема, имя хоста
и порт должны совпадать с адресом возврата OAuth.

**Перед передачей логов удаляйте cookie и коды OAuth.** Этот прокси выводит
`Cookie` для запросов аутентификации и профиля, а также `Set-Cookie` для ответов
аутентификации. В клиентские переменные `VITE_*` помещайте только публичные
значения. После их изменения перезапустите Vite или заново соберите приложение.

## Переменные окружения

[Образец для хоста](../../apps/frontend-main/.env.example) содержит параметры
удалённого окружения. В Compose действуют настройки из `frontend.environment`.
Полный список переопределений путей хранится в
[ENDPOINTS](../../apps/frontend-main/src/shared/config/endpoints.ts).

| Переменная | Назначение |
| --- | --- |
| `VITE_API_BASE_URL` | Префикс Axios, обычно `/dev/api` на хосте и `/api` в Compose. Используйте без конечного слеша. |
| `VITE_TPU_OAUTH_CLIENT_ID` | Идентификатор приложения OAuth. Для локальной заглушки Compose использует `local-showcase`. |
| `VITE_OAUTH_AUTHORIZE_URL` | Адрес авторизации. В Compose это `http://localhost:8083/authorize` при стандартном `OAUTH_STUB_PORT`. |
| `VITE_AUTH_REFRESH_INTERVAL_MS` | Интервал фонового обновления сессии, в миллисекундах. Пустое, неположительное или нечисловое значение даёт 2 400 000 мс. |
| `VITE_API_PROJECTS_URL` и `VITE_API_PROJECTS_REVIEW_URL` | Для чтения комментария модератора задайте оба пути, `/projects` и `/review`. В `PROJECT_REVIEW(id)` они подставляются напрямую без значений по умолчанию. |
| `VITE_API_AUTH_STATUS_URL`, `VITE_API_RELOGIN_URL`, `VITE_API_LOGIN_URL`, `VITE_API_LOGOUT_URL` | Проверка сессии, обновление, вход и выход. По умолчанию используются `/auth/status`, `/auth/refresh`, `/auth/login`, `/auth/logout`. |
| `VITE_API_ME_URL`, `VITE_API_USERS_URL`, `VITE_API_SCORES_ME_URL` | Собственный профиль, поиск и баллы. Учитывайте, что [getUserById](../../apps/frontend-main/src/entities/user/api/requests.ts) формирует `/users/{id}` прямо в запросе. |
| `VITE_API_LIKED_PROJECTS_URL`, `VITE_API_MANAGED_PROJECTS_URL`, `VITE_API_PARTICIPATING_PROJECTS_URL`, `VITE_API_APPLIED_PROJECTS_URL`, `VITE_API_PROJECT_DRAFT_URL` | Личные списки и черновик под `/me/projects/`. |
| `VITE_API_TAGS_URL`, `VITE_API_PARTNERS_URL`, `VITE_API_COMPETENCIES_URL`, `VITE_API_SKILLS_URL`, `VITE_PLATFORMS_URL` | Справочники. Компетенции запрашиваются через `/role-types`. Обратите внимание на имя `VITE_PLATFORMS_URL` без `API_`. |
| `VITE_API_CHECKPOINTS_URL`, `VITE_API_CHECKPOINTS_CURRENT_URL` | Наборы контрольных точек и текущий набор. |
| `VITE_APPLICATIONS_URL`, `VITE_API_COMPLAINTS_URL`, `VITE_API_MODERATION_COMPLAINTS_URL` | Заявки и приглашения, подача обращения, очередь обращений. Наличие адреса в конфигурации само по себе не подключает страницу к роутеру. |

## Как внести изменение

### Добавить фильтр каталога

1. Сверьте параметр `GET /projects` с [контрактом](../../contracts/openapi.yaml)
   и `GetProjectsQueryParams` в [модели проекта](../../apps/frontend-main/src/entities/project/model/types.ts).
   Если нужен новый параметр сервера, начните с [изменения API](../development.md#изменение-api).
2. В [useFilterStore](../../apps/frontend-main/src/features/filter/model/useFilterStore.ts)
   определите начальное значение, операцию изменения со сбросом `page` в 1
   и поведение `reset`. Для множественного выбора создавайте новый `Set`.
3. Подключите поле в [Filter](../../apps/frontend-main/src/features/filter/ui/Filter/Filter.tsx).
   Проверьте признак активного фильтра в [мобильном поиске](../../apps/frontend-main/src/widgets/mobile-search-bar/ui/MobileSearchBar.tsx)
   и доступность сброса при пустой выдаче.
4. Передайте одинаковые параметры в [Catalog](../../apps/frontend-main/src/pages/catalog-layout/catalog/ui/Catalog.tsx)
   и [ProjectsGrid](../../apps/frontend-main/src/widgets/projects-grid/ui/ProjectsGrid.tsx).
   Массивы передавайте в формате [клиента проектов](../../apps/frontend-main/src/entities/project/api/requests.ts).
   Если счётчик страниц отличается от выдачи, сначала сравните оба объекта параметров.
5. Расширьте [тест фильтров](../../apps/frontend-main/src/features/filter/model/useFilterStore.test.ts).
   Проверьте переход со второй страницы, пустую выдачу, сброс, возврат из карточки
   и обе вкладки каталога.

### Добавить поле в форму проекта

| Этап | Что проверить |
| --- | --- |
| Значения по умолчанию и восстановление | [useProjectWizard](../../apps/frontend-main/src/features/create-project/model/useProjectWizard.ts) и [mapProjectToDraftValues](../../apps/frontend-main/src/features/create-project/model/mapProjectToDraftValues.ts). У старых черновиков нового поля может не быть. |
| Ограничения | [projectLimits](../../apps/frontend-main/src/features/create-project/config/projectLimits.ts) и [схемы Zod](../../apps/frontend-main/src/features/create-project/model/projectValidation.ts). Учтите общую схему отправки и проверку конкретного шага. Требования различаются для `Study`, `Case` и `Real`. |
| Отображение | [ProjectInfoStep](../../apps/frontend-main/src/features/create-project/ui/ProjectInfoStep.tsx) объединяет форму и итоговую проверку. Добавьте отображение ошибки у самого поля и на нужной вкладке. |
| Черновик | [toDraftSavePayload](../../apps/frontend-main/src/pages/create-project/model/toDraftSavePayload.ts) сохраняет поля, `currentStep`, `highestStep` и [прогресс](../../apps/frontend-main/src/entities/project/model/draftProgress.ts). Проверьте повторное открытие `?draft=true`. |
| Создание | [toCreateProjectDto](../../apps/frontend-main/src/features/create-project/model/toCreateProjectDto.ts) переводит данные формы в запрос, исключает устаревшие теги и группирует ссылки. |
| Доработка | [buildUpdateProjectPayload](../../apps/frontend-main/src/features/create-project/model/buildUpdateProjectPayload.ts) сравнивает значения с исходной карточкой. Отправляйте только нужные изменения. Лишнее защищённое поле может вызвать `FORBIDDEN_EDIT_FIELD`. Сохраните ID существующих ролей. |

Например, для изменения длины названия проверьте `PROJECT_LIMITS.meta.title`,
валидатор `meta.title`, ограничение поля в интерфейсе и [тесты схемы](../../apps/frontend-main/src/features/create-project/model/projectValidation.test.ts).
При создании название входит в `meta.title`, в частичном обновлении — в
`title`. У каждого непустого `PATCH` должно быть поле `type` со значением
`Study`, `Case` или `Real`. Если правок нет, отправьте только запрос смены
статуса. Проверьте оба запроса и сценарий повторной отправки на модерацию.

### Добавить страницу или вкладку

1. Зарегистрируйте адрес в [ROUTES](../../apps/frontend-main/src/shared/config/routes.ts).
   Для самостоятельной страницы подготовьте публичный экспорт слайса и подключите
   его в [роутере](../../apps/frontend-main/src/app/router/index.tsx).
   Выберите публичную ветку, `ProtectedRoute` или вложенную `RoleRoute`.
2. Если это вкладка существующего раздела, сопоставьте `pathname + hash`
   с компонентом в [ProjectActivitiesLayout](../../apps/frontend-main/src/pages/my-platform/project-activities/layout/ProjectActivitiesLayout.tsx)
   и добавьте подпись в [ProjectActivitiesTabs](../../apps/frontend-main/src/widgets/project-activities-tabs/ui/ProjectActivitiesTabs.tsx).
3. Обновите [подписи возврата](../../apps/frontend-main/src/shared/config/backTargets.ts),
   [шапку](../../apps/frontend-main/src/widgets/header) и по необходимости
   [мобильное меню](../../apps/frontend-main/src/widgets/mobile-nav-bar).
   Для нового корневого экрана проверьте список `isRootPage` в
   [MainLayout](../../apps/frontend-main/src/pages/main-layout/ui/MainLayout.tsx).
4. Добавьте страницу в [карту маршрутов](routes.md). Откройте прямую ссылку
   без истории, после входа и без нужной роли. Проверьте кнопку «Назад»,
   перезагрузку и смену аккаунта.

## Тесты и сборка

После `make install` выполните проверки по порядку. Первая команда запускает
проверку типов приложения, анализ границ FSD и Vitest. ESLint запускается отдельно.
Последняя команда проверяет наличие точки входа собранного приложения.

```bash
make test-frontend-main
pnpm --filter @tpu/frontend-main run lint
make build-frontend-main
test -s apps/frontend-main/dist/index.html
```

Для [измерения покрытия](../development.md#покрытие-тестами) выполните
`make coverage-frontend-main`. Сценарии с навигацией, формами и запросами
находятся в [tests/](../../apps/frontend-main/tests). Для локализации ошибки
можно запускать отдельные этапы или файлы тестов.
Пути для Vitest указывайте относительно каталога пакета.

```bash
pnpm --filter @tpu/frontend-main run type-check
pnpm --filter @tpu/frontend-main run check:fsd
pnpm --filter @tpu/frontend-main run test tests/catalog.test.tsx
pnpm --filter @tpu/frontend-main run test src/features/filter/model/useFilterStore.test.ts
pnpm --filter @tpu/frontend-main run test src/features/create-project/model/buildUpdateProjectPayload.test.ts
```

| Изменение | Примеры тестов |
| --- | --- |
| Вход, cookie и обновление сессии | [PKCE](../../apps/frontend-main/src/features/auth/lib/pkce.test.ts), [повторное обновление](../../apps/frontend-main/src/shared/api/refreshSession.test.ts), [адаптер общего клиента](../../apps/frontend-main/src/entities/user/api/requests.test.ts) |
| Каталог и карточка | [Преобразование проекта](../../apps/frontend-main/src/entities/project/lib/mappers.test.ts), [правила участия](../../apps/frontend-main/src/entities/project/lib/projectRules.test.ts), [пагинация](../../apps/frontend-main/src/shared/ui/Pagination/getPaginationRange.test.ts) |
| Создание и доработка | [Сохранение черновика](../../apps/frontend-main/src/pages/create-project/model/toDraftSavePayload.test.ts), [восстановление](../../apps/frontend-main/src/features/create-project/model/mapProjectToDraftValues.test.ts), [частичное обновление](../../apps/frontend-main/src/features/create-project/model/buildUpdateProjectPayload.test.ts) |
| Заявки и часы | [Модель заявок](../../apps/frontend-main/src/widgets/applications-panel/model/toApplicationsPanelModel.test.ts), [модели таблиц](../../apps/frontend-main/src/widgets/scoring-table/model/scoringModels.test.ts), [состояния ячеек](../../apps/frontend-main/src/widgets/scoring-table/model/grading.test.ts) |
| Навигация | [Стек переходов](../../apps/frontend-main/src/shared/model/usePageHistory.test.ts), [подписи возврата](../../apps/frontend-main/src/shared/config/backTargets.test.ts) |

[Команда сборки](../../apps/frontend-main/package.json) запускает `tsc -b`
и `vite build`. Результат в `apps/frontend-main/dist/` можно посмотреть через
`pnpm --filter @tpu/frontend-main run preview`. При размещении статических
файлов настройте возврат `index.html` по клиентским адресам, например
`/projects/recruitment`, сохраняя обработку путей API и ресурсов отдельно.
Убедитесь, что адрес API и OAuth задан при сборке.

[Workflow витрины](../../.github/workflows/frontend-main.yml) реагирует на
изменения своего приложения, `packages/`, `contracts/`, общих манифестов
и файлов сборки. [Общий workflow](../../.github/workflows/frontend-build.yml)
выполняет тесты, сборку и проверку `dist/index.html`. При изменении общих
пакетов проверьте также [админку](../../apps/frontend-admin/README.md).

## Проверка в браузере

На [своём тестовом стенде](../local-development.md#выбор-проекта) проверьте
загрузку, успешный ответ, пустой результат и ошибку. Для сценариев с записью
используйте отдельные тестовые данные. Проверяйте результат после перезагрузки.

| Проверка | Ожидаемое поведение |
| --- | --- |
| Гость открывает `/profile` | Переход на каталог набора. При последующем входе в той же вкладке открывается сохранённый адрес. |
| Студент открывает `/manage#teams` и `/moderation#projects` | Оба перехода возвращают на главную. В личном кабинете видны студенческие вкладки. |
| Поиск в каталоге и возврат из проекта | Меняются список и счётчик страниц, по «Назад» восстанавливается положение прокрутки. Повторите на ширине 1199 и 1200 px. |
| Наставник открывает `/projects/create` | На широком экране отображается форма, на узком — приглашение открыть её на компьютере. |
| Модератор открывает `/moderation#projects` | В свежем наборе данных есть проект `y4LZHC84` в статусе `Pending`. |
| Выход и повторный вход другим пользователем | Профиль, отклики и персональные списки соответствуют новому аккаунту. |

## Диагностика

| Симптом | Что проверить |
| --- | --- |
| Белый экран при `/login` | В консоли найдите ошибку начала OAuth. Проверьте `VITE_TPU_OAUTH_CLIENT_ID` и `VITE_OAUTH_AUTHORIZE_URL`. Страница входа сразу запускает перенаправление. |
| После OAuth снова начинается вход | Сравните origin до и после перехода, вкладку и параметры `code` и `state`. Не смешивайте `127.0.0.1` и `localhost`. В DevTools проверьте последовательность `/auth/login` и `/users/me`. |
| Ответ HTML вместо JSON | Сравните префикс API с режимом запуска и правилами прокси. Изменение `.env.local` на хосте не влияет на Compose. |
| У комментария модератора в URL есть `undefined` | Проверьте обе переменные пути `PROJECT_REVIEW` и повторите сборку или запуск. |
| Уведомления пусты или нет вариантов фильтра | Сверьте статусы `GET /applications`, `GET /tags`, `GET /role-types` в Network. [Уведомления](../../apps/frontend-main/src/pages/notifications-page/NotificationsPage.tsx) показывают одинаковую заглушку при ошибке и пустой выдаче, некоторые справочники при ошибке возвращают пустой список. |
| После решения по заявке остался старый состав команды | Сравните `projectId`, параметры ключей и [обновление кеша](architecture.md#запросы-и-обновление-кеша). Отдельно проверьте деталь, команду и персональные списки. |
| Нет нужного проекта в команде или оценивании | Проверьте владельца и статус по [карте вкладок](routes.md#вкладки-личного-кабинета). Сверьте `projectId` в строке запроса. |
| Не записываются часы | Посмотрите статус каждой недели, `BlockedOverdue`, дату спринта и ответы по каждой отправленной группе. [Ограничения сервера](../domain.md#спринты-часы-и-блокировки) строже клиентского ограничения ввода. |
| Рабочий экран открывается через меню, но возвращает 404 при F5 | Проверьте выдачу `index.html` сервером статических файлов при прямом переходе на этот путь. |
