# Витрина · архитектура и данные

[Витрина](../../apps/frontend-main/README.md) · [Маршруты](routes.md) · [Разработка](development.md) · [HTTP API](../api.md)

Витрина — клиентское приложение React 19 на TypeScript и Vite 7.
[Манифест](../../apps/frontend-main/package.json) задаёт зависимости
`@tpu/frontend-main`, корневой [pnpm-lock.yaml](../../pnpm-lock.yaml)
фиксирует версии для всего рабочего пространства. Все пути `src/` на этой
странице относятся к [apps/frontend-main](../../apps/frontend-main).

## Запуск приложения

1. [index.html](../../apps/frontend-main/index.html) подключает шрифты,
   [переменные](../../apps/frontend-main/src/app/styles/variables.css)
   и [общие стили](../../apps/frontend-main/src/app/styles/globals.css).
   [main.tsx](../../apps/frontend-main/src/app/main.tsx) добавляет `index.css`
   и монтирует `App` в `#root`.
2. [App](../../apps/frontend-main/src/app/App.tsx) оборачивает `RouterProvider`
   в [AppProvider](../../apps/frontend-main/src/app/providers/index.tsx).
   Внутри дерева доступен единственный [QueryClient](../../apps/frontend-main/src/shared/api/queryClient.ts).
   Настройки отдельных запросов задают хуки сущностей.
3. [RootRoute](../../apps/frontend-main/src/app/router/RootRoute.tsx)
   ведёт историю, монтирует [AuthBootstrapper](../../apps/frontend-main/src/features/auth/ui/AuthBootstrapper.tsx),
   текущую ветку маршрутов через `Outlet` и [ModalRoot](../../apps/frontend-main/src/app/providers/modalRoot/ModalRoot.tsx).
   Большинство страниц [загружается отложенно](../../apps/frontend-main/src/app/router/index.tsx),
   у `Suspense` резервное содержимое равно `null`.
4. [MainLayout](../../apps/frontend-main/src/pages/main-layout/ui/MainLayout.tsx)
   добавляет шапку, для корневых мобильных экранов — нижнее меню. Получив
   незаполненный профиль, открывает `START_MODAL` с переходом в профиль.
   Вход и общая страница 404 находятся вне этого макета.

## Слои и публичные интерфейсы

Слайс — каталог одной сущности или задачи. Верхний слой может использовать
любой нижележащий. Соседние слайсы связываются через вышестоящий компонент.
Например, сетка на уровне `widgets` передаёт в карточку из `entities`
кнопку избранного из `features` через `headerSlot`.

| Слой | Ответственность и примеры |
| --- | --- |
| [app](../../apps/frontend-main/src/app) | Подключение React, маршрутизация, провайдеры, сборка модальных окон и глобальные стили. |
| [pages](../../apps/frontend-main/src/pages) | Чтение параметров URL, состав экрана и взаимодействие виджетов. Например, `catalog-layout` и `my-platform`. |
| [widgets](../../apps/frontend-main/src/widgets) | Крупные блоки, объединяющие сценарии. Сетка проектов, панель заявок, таблица часов, навигация. |
| [features](../../apps/frontend-main/src/features) | Действия пользователя, включая вход, фильтрацию, добавление в избранное, доработку проекта и редактирование профиля. |
| [entities](../../apps/frontend-main/src/entities) | Типы ответов и моделей, преобразования, запросы, ключи кеша и компоненты сущностей. |
| [shared](../../apps/frontend-main/src/shared) | Транспорт, конфигурация, общие хуки, форматирование, хранение истории и базовые компоненты интерфейса. |

Алиас `@/` соответствует `src/` в [TypeScript](../../apps/frontend-main/tsconfig.app.json)
и [Vite](../../apps/frontend-main/vite.config.ts). Снаружи слайса
импортируйте его `index.ts`, например `import { useProjects } from '@/entities/project'`.
Внутри используйте относительные пути. В `shared` публичным входом служит
индекс сегмента или компонента, например `@/shared/api` и `@/shared/ui/drawer`.

Узкое исключение для связи сущностей — `@x`. В [запросах проекта](../../apps/frontend-main/src/entities/project/api/requests.ts)
тип `UserCard` берётся из [user/@x/project.ts](../../apps/frontend-main/src/entities/user/@x/project.ts).
Этот файл доступен именно сущности `project`. [Проверка FSD](../../apps/frontend-main/scripts/check-fsd.js)
находит нарушения слоёв, обходы публичных входов, неверные связи `@x`,
неразрешённые локальные импорты и циклы. Импорты только типов проверяются
на границы, но не образуют рёбер графа исполняемого кода.

## Состояние интерфейса

| Где хранятся данные | Примеры и время жизни |
| --- | --- |
| React Router | ID в пути, режим формы в строке запроса, вкладка кабинета во фрагменте. [История для кнопки «Назад»](../../apps/frontend-main/src/shared/model/usePageHistory.ts) отслеживает `pathname + hash` в памяти. После перезагрузки важен запасной путь `fallback`. |
| TanStack Query | Ответы API, состояние загрузки и обновление после записи. Первичные ключи задают сущности. |
| Zustand | [Состояние сессии](../../apps/frontend-main/src/entities/user/model/store/useAuthStore.ts), [режим кабинета](../../apps/frontend-main/src/entities/user/model/store/usePreferencesStore.ts), фильтры, [редактор компетенций](../../apps/frontend-main/src/features/my-competencies/model/store/useSkillsStore.ts), [модальное окно](../../apps/frontend-main/src/shared/model/useModalStore.ts). |
| TanStack Form и Zod | Поля, валидация и шаги мастера проекта. Серверный черновик сохраняется отдельно. |
| Локальное состояние React | Выбранная строка, открытая панель, несохранённые ячейки часов. При смене ключа компонента данные сбрасываются. |

Для нового глобального окна добавьте имя в [ModalType](../../apps/frontend-main/src/shared/types/modalTypes.ts)
и компонент в `MODAL_COMPONENTS` в `ModalRoot`. Через `openModal` передаются
имя и параметры, тип `modalProps` в хранилище — `unknown`. Проверьте согласованность
переданных свойств с интерфейсом компонента. Смена `pathname` закрывает текущее
окно. Смена одного только фрагмента не запускает это закрытие.

Для повторного использования интерфейса в админке выделяйте общую часть
в [@tpu/ui](../../packages/ui/src/index.ts). Образец — локальная
[обёртка TextSkeleton](../../apps/frontend-main/src/shared/ui/skeleton/text-skeleton/TextSkeleton.tsx),
которая добавляет классы CSS-модуля к общему компоненту.

## Вход и обновление сессии

[useAuthBootstrap](../../apps/frontend-main/src/features/auth/lib/useAuthBootstrap.ts)
различает два способа запуска.

- **Обычный переход.** При `idle` или `loading`, если пользователь явно не вышел
  и в адресе нет пары `code` и `state`, `useAuthStatus` запрашивает
  `GET /auth/status`. Успех переводит приложение в `authenticated`, ошибка —
  в `unauthenticated`. [useMe](../../apps/frontend-main/src/entities/user/api/queries.ts)
  включается после подтверждения сессии и получает `GET /users/me`. Из доступных
  режимов выбирается первый по [весу роли](../../apps/frontend-main/src/entities/user/config/constants.ts).
- **Возврат из OAuth.** При переходе на `/login` [модуль PKCE](../../apps/frontend-main/src/features/auth/lib/pkce.ts)
  сохраняет `code_verifier` и `oauth_state` в `sessionStorage`. Для возврата использует
  `window.location.origin`. На обратном переходе сверяет `state` и забирает
  сохранённый код проверки. В `POST /auth/login` отправляются `code` и `codeVerifier`.
  После успеха [useLogin](../../apps/frontend-main/src/features/auth/api/mutations.ts)
  очищает весь кеш, отклоняет очередь запросов предыдущей сессии и снимает
  запрет на обновление. Сохранённый [внутренний адрес](../../apps/frontend-main/src/shared/lib/auth/returnTo.ts)
  читается однократно из `auth:return_to`, иначе открывается `/`.

[Экземпляр Axios](../../apps/frontend-main/src/shared/api/axiosInstance.ts)
передаёт cookie с `withCredentials: true`. Обновление выполняет
[refreshSession](../../apps/frontend-main/src/shared/api/refreshSession.ts)
отдельным `POST /auth/refresh` с тайм-аутом 15 секунд. Параллельные вызовы
разделяют один выполняющийся запрос.

| Событие | Реакция клиента |
| --- | --- |
| Обычный запрос получил 401 или 403 с `code=AUTHORIZATION_FAILED` | Перехватчик запускает обновление сессии. Параллельные запросы ждут в очереди. При успехе каждый исходный запрос повторяется максимум один раз. Вход, выход, статус и сам refresh исключены. |
| Иной 403 | Ошибка передаётся вызывающему коду. Проверьте полномочия и владельца ресурса. |
| Refresh из перехватчика вернул 403 или 422 | Очередь отклоняется, отправляется событие `auth:unauthorized`, повторные попытки перехватчика приостанавливаются на 30 секунд. При сетевой ошибке или 5xx очередь тоже отклоняется, но это событие не отправляется. |
| Вкладка долго открыта | [Фоновый хук](../../apps/frontend-main/src/features/auth/lib/useProactiveTokenRefresh.ts) обновляет активную сессию каждые 40 минут по умолчанию и при возврате на вкладку после истечения интервала. Ошибку фонового обновления он записывает в консоль. |
| Вкладка снова видима | Независимо от таймера bootstrap для вошедшего пользователя проверяет статус с интервалом между такими проверками не менее 10 секунд. При смене ID сбрасывает приватные данные, при ошибке проверки переводит в гостевой режим. |
| Выход | [useLogout](../../apps/frontend-main/src/features/auth/api/mutations.ts) очищает приватные данные и выбор роли, отклоняет очередь, меняет локальный статус до запроса и после его завершения. Изменение `auth:logout_ts` в `localStorage` сигнализирует другим вкладкам того же origin. |

## От HTTP до карточки проекта

1. [SearchField](../../apps/frontend-main/src/features/filter/ui/search-field/SearchField.tsx)
   и [MobileSearchBar](../../apps/frontend-main/src/widgets/mobile-search-bar/ui/MobileSearchBar.tsx)
   обрезают пробелы по краям и ждут 500 мс перед изменением строки в
   [useFilterStore](../../apps/frontend-main/src/features/filter/model/useFilterStore.ts).
   Значения по умолчанию — 20 записей, страница 1 и порядок `created_desc`.
   Изменение фильтра сбрасывает номер страницы. Фильтры хранятся в памяти.
2. [Catalog](../../apps/frontend-main/src/pages/catalog-layout/catalog/ui/Catalog.tsx)
   и [ProjectsGrid](../../apps/frontend-main/src/widgets/projects-grid/ui/ProjectsGrid.tsx)
   собирают параметры для `useProjects`. Страница читает `total` для пагинации,
   сетка выводит карточки. Наборы превращаются в массивы, смещение считается
   как `(page - 1) * limit`. Обеим точкам нужен одинаковый ключ для одной выдачи.
3. [Хук](../../apps/frontend-main/src/entities/project/api/queries.ts) получает
   [ключ списка](../../apps/frontend-main/src/entities/project/api/queryKeys.ts)
   с объектом параметров. [projectApi.getProjects](../../apps/frontend-main/src/entities/project/api/requests.ts)
   передаёт их в `GET /projects`. Настройка `paramsSerializer.indexes: null`
   даёт повторяющиеся имена, например `status=Recruiting&status=RecruitmentCompleted`.
4. [mapProjectDtoToEntity](../../apps/frontend-main/src/entities/project/lib/mappers.ts)
   преобразует элементы `hits` в `ProjectCardData`, объединяет и сортирует
   контрольные точки, сохраняет ID занявших места в `placeUserIds`. Маркер
   `hasMyReview` с резервным значением `false` не подтверждает наличие в API
   функции отзывов студентов. Комментарий модератора приходит отдельно из `/review`.
5. Сетка различает загрузку, ошибку с повтором, пустой результат и выдачу.
   Переход на карточку использует `buildRoute.project(id)` и запрос детали
   с собственным ключом.

## Запросы и обновление кеша

[Общий клиент](../../packages/api-client/src/index.ts) предоставляет методы
входа, выхода, проверки сессии и поиска пользователей, а также типы схемы.
[Адаптер пользователей](../../apps/frontend-main/src/entities/user/api/requests.ts)
передаёт ему локальные `api` и `ENDPOINTS`. Остальные запросы, включая профиль
и проекты, реализованы в приложении. При изменении API проверьте как
[генерируемую схему](../../packages/api-client/src/schema.ts), так и локальные
[типы проекта](../../apps/frontend-main/src/entities/project/model/types.ts).

| Операция | Что читать и обновлять |
| --- | --- |
| Профиль и поиск | [Ключи пользователей](../../apps/frontend-main/src/entities/user/api/queryKeys.ts) различают текущий профиль, пользователя по ID, поиск и баллы. `staleTime` для профилей — 5 минут, поиска — 2 минуты, баллов — 1 минута. После `PATCH /users/me` инвалидируются `me()` и профили по ID. Поиск обогащает каждую карточку через `GET /users/{id}` с `Promise.allSettled`, поэтому число показанных пользователей может оказаться меньше `total`. |
| Избранное | [Мутация](../../apps/frontend-main/src/features/like-project/api/mutations.ts) останавливает запросы детали и списков, сохраняет прежние данные и сразу меняет `liked`. При ошибке восстанавливает снимки. В конце инвалидирует деталь и списки. |
| Черновик и проект | [Хуки проекта](../../apps/frontend-main/src/entities/project/api/queries.ts) используют ключ `draft()` с минутой актуальности. При чтении 404 и 422 трактуются как отсутствие черновика. Удаление немедленно записывает `null`. Создание инвалидирует `list()`, [правка](../../apps/frontend-main/src/entities/project/api/mutations.ts) и смена статуса — `all`. Методы `managedList` и `curatedList` читают один адрес, но имеют разные ключи. |
| Заявки и команда | [Ключ списка](../../apps/frontend-main/src/entities/application/api/queryKeys.ts) включает режим, фильтры и страницу. [Адаптер](../../apps/frontend-main/src/entities/application/lib/mappers.ts) переводит `status` в нижний регистр, `projectID` в `projectId` и `createdAt` в `Date`. После решения владельца [панель](../../apps/frontend-main/src/widgets/applications-panel/ui/ApplicationsPanel.tsx) обновляет списки заявок и проектов, деталь и команду. |
| Обращения | [useFileComplaint](../../apps/frontend-main/src/entities/complaint/api/queries.ts) обновляет ключи обращений. Очередь модерации обслуживает отдельное приложение со своим кешем. |
| Справочники | [Навыки](../../apps/frontend-main/src/entities/skill/api/requests.ts) загружаются блоками по 100. [Теги](../../apps/frontend-main/src/entities/tag/api/requests.ts) и [компетенции](../../apps/frontend-main/src/entities/competency/api/requests.ts) при ошибке возвращают пустой массив. [Контрольные точки](../../apps/frontend-main/src/entities/checkpoint/api/requests.ts) сначала читают текущий набор, затем пробуют первый из общего списка. |

У нового приватного запроса проверьте поведение при выходе и смене пользователя.
[clearPrivateQueries](../../apps/frontend-main/src/features/auth/lib/clearPrivateQueries.ts)
отменяет и удаляет данные по явному списку префиксов, оставляя публичный каталог
и справочники. Если новый ключ не покрыт, включите его в список и проверьте
смену аккаунта в той же вкладке.

## Как собирается таблица часов

[useProjectScoring](../../apps/frontend-main/src/widgets/scoring-table/model/useProjectScoring.ts)
запрашивает спринты, команду и проект. Для уже начавшихся по локальной дате
спринтов параллельно запрашивает `grading-status`. При недоступности команды
или карточки таблица может собраться из табеля без части подписей.
[Преобразователь](../../apps/frontend-main/src/widgets/scoring-table/model/toScoringModel.ts)
сортирует спринты и распределяет данные по двум неделям. Проектная компетенция
определяется по занятым местам в ролях.

[GradingPanel](../../apps/frontend-main/src/widgets/scoring-table/ui/GradingPanel.tsx)
объединяет изменения по спринту, отправляет для каждого свой массив `records`
с полями `studentId`, `weekNumber` и `hours`. `useSubmitSprintHours` вызывает
`Promise.all` и после общего успеха инвалидирует префикс `sprints(projectId)`.
При частичном сбое проверьте каждый ответ и заново загрузите данные перед
повтором. Ветка `timesheetSummary(projectId)` и баллы пользователя имеют
другие ключи.

[Просмотр часов студента](../../apps/frontend-main/src/widgets/scoring-table/model/useMyProjectHours.ts)
читает сводку и спринты. На главной [виджет баллов](../../apps/frontend-main/src/pages/my-platform/main/your-points/YourPointsWidget.tsx)
получает от [MyPlatformPage](../../apps/frontend-main/src/pages/my-platform/main/MyPlatformPage.tsx)
два разных показателя. Прогресс «УИРС» использует часы первого активного проекта
со шкалой до 100. В блоке «Магазин» показано поле `totalScore` из `/users/me/scores`.
Для расчёта доступного остатка смотрите [правила кошелька](../domain.md#начисление-баллов).
