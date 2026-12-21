# Панель управления. Архитектура

[Панель управления](../../apps/frontend-admin/README.md) · [Маршруты и права](routes.md) · [Окружение и разработка](development.md)

Админка — отдельное приложение на React 19, React Router 7 и Vite 8.
Серверные данные хранит TanStack Query 5, статусы входа и уведомления —
Zustand. Версии библиотек и команды определены в [package.json](../../apps/frontend-admin/package.json).

## От загрузки страницы до виджета

1. [index.html](../../apps/frontend-admin/index.html) подключает шрифты,
   переменные и стили обеих тем. Для приложения и модальных окон
   предусмотрены `#root` и `#modal-root`.
2. [main.tsx](../../apps/frontend-admin/src/app/main.tsx) читает
   `tpu-admin-theme` из `localStorage`. Значение `light` включает светлую
   тему, по умолчанию используется тёмная. Класс добавляется до отрисовки React.
3. [App](../../apps/frontend-admin/src/app/App.tsx) монтирует `RouterProvider`
   внутри [AppProvider](../../apps/frontend-admin/src/app/providers/index.tsx).
   Провайдер подключает единый [QueryClient](../../apps/frontend-admin/src/shared/api/queryClient.ts)
   и [ToastProvider](../../apps/frontend-admin/src/widgets/toast-provider).
4. [RootRoute](../../apps/frontend-admin/src/app/routes/router.tsx) запускает
   `AuthBootstrapper` из `@/features/auth` и выводит текущий маршрут в `Outlet`.
   [ProtectedRoute](../../apps/frontend-admin/src/features/protected-route/ui/ProtectedRoute.tsx)
   проверяет сессию и роль до появления боковой панели и защищённой страницы.
5. [MainLayout](../../apps/frontend-admin/src/app/layouts/main/MainLayout.tsx)
   оставляет боковую панель на месте при переходах. Для настроек
   [SettingsLayout](../../apps/frontend-admin/src/app/layouts/settings/SettingsLayout.tsx)
   добавляет ещё один `Outlet` под вкладками.

## Где размещать код

Импорты Feature-Sliced Design направлены от верхних слоёв к нижним.
Алиас `@` указывает на `apps/frontend-admin/src`. Границы проверяет
[ESLint](../../apps/frontend-admin/eslint.config.js) с `fsdPlugin.configs.strict`.

| Слой | Ответственность | Пример |
| --- | --- | --- |
| [app](../../apps/frontend-admin/src/app) | Запуск, глобальные стили, провайдеры, маршруты и макеты | Регистрация `/projects/:id` |
| [pages](../../apps/frontend-admin/src/pages) | Композиция одного экрана, параметры URL и локальное состояние формы | [Карточка проекта](../../apps/frontend-admin/src/pages/project/ui/ProjectPage.tsx) |
| [widgets](../../apps/frontend-admin/src/widgets) | Самостоятельная часть страницы, сборка нескольких функций | [Каталог проектов](../../apps/frontend-admin/src/widgets/projects-list/ui/ProjectsList.tsx) |
| [features](../../apps/frontend-admin/src/features) | Действия пользователя, мутации, сообщения и обновление кеша | [Модерация проекта](../../apps/frontend-admin/src/features/manage-project/api/mutations.ts) |
| [entities](../../apps/frontend-admin/src/entities) | Типы и отображение сущностей, HTTP-методы, преобразование ответов, чтение через хуки | [Модуль проекта](../../apps/frontend-admin/src/entities/project/index.ts) |
| [shared](../../apps/frontend-admin/src/shared) | Транспорт, переиспользуемые компоненты, функции, адреса и ресурсы | [Публичный API](../../apps/frontend-admin/src/shared/index.ts) |

Между модулями импортируйте через `index.ts`, например
`import { useProjectById } from '@/entities/project'`. Внутри одного модуля
используйте относительные пути. Общие для двух приложений функции выносите в
[пакеты монорепозитория](../development.md#общие-пакеты). Например, локальный
[TextSkeleton](../../apps/frontend-admin/src/shared/ui/skeleton/text-skeleton/TextSkeleton.tsx)
передаёт CSS-класс и количество строк в `@tpu/ui`. Для SVG-компонентов
используется импорт с `?react`, для стилей компонентов — `*.module.css`.

## Сессия и проверка прав

[useAuthStore](../../apps/frontend-admin/src/entities/user/model/store/useAuthStore.ts)
хранит в памяти `status` и флаг явного выхода `isLoggedOut`.
После перезагрузки приложение определяет сессию через API.
На локальном стенде оба фронтенда используют одну cookie на общем хосте,
но у каждого собственный кеш запросов.

| Событие | Действие приложения |
| --- | --- |
| Открыли обычную страницу | [useAuthBootstrap](../../apps/frontend-admin/src/features/auth/lib/useAuthBootstrap.ts) переводит `idle` в `loading`, вызывает `GET /auth/status`. При успехе устанавливает `authenticated`, при ошибке — `unauthenticated` |
| Нажали «Войти через ТПУ» | [Сервис PKCE](../../apps/frontend-admin/src/features/auth/lib/pkce.ts) записывает `code_verifier` и `oauth_state` в `sessionStorage`, передаёт провайдеру challenge S256 и `redirect_uri=window.location.origin` |
| Вернулись с `code` и `state` | Клиент проверяет состояние и наличие verifier, удаляет одноразовые данные. При совпадении выполняет `POST /auth/login` с `code` и `codeVerifier`. После успеха открывает `/`, при отказе — `/login` |
| Сессия подтверждена | Защищённый маршрут вызывает `GET /users/me`. Ошибка профиля даёт экран с повтором и выходом. Если нет [служебной роли](routes.md#кто-может-действовать), появляется «Доступ ограничен» |
| Выход с экрана отказа | `ProtectedRoute` вызывает `POST /auth/logout`, затем очищает кеш и локальный статус даже при ошибке запроса. В этом случае серверная сессия может сохраниться |

[Перехватчик Axios](../../apps/frontend-admin/src/shared/api/axiosInstance.ts)
работает с `withCredentials: true`. При HTTP 401 для обычного запроса
он запускает `POST /auth/refresh` отдельным вызовом Axios. Параллельные
запросы ждут обновления в очереди. При успехе запросы выполняются повторно,
при сбое обработчик переводит приложение в `unauthenticated`.
Для входа, проверки статуса и самого refresh перехватчик отключён.

**Важный случай при диагностике.** Отсутствующая или просроченная cookie
может дать `403 AUTHORIZATION_FAILED` через
[AuthenticationMiddleware](../../apps/backend/src/main/scala/ru/tpu/project/http/middleware/AuthenticationMiddleware.scala)
и [преобразование ошибок](../../apps/backend/src/main/scala/ru/tpu/project/http/openapi/OpenApiCommon.scala).
Эта ветка не запускает обработку 401. Сверяйте поле `code` ответа с причиной
ошибки перед повторным входом или проверкой служебной роли.

## Как проходит запрос

[shared/api](../../apps/frontend-admin/src/shared/api/index.ts) экспортирует
настроенный клиент под именем `api`. Адреса HTTP-методов собираются в
[ENDPOINTS](../../apps/frontend-admin/src/shared/config/endpoints.ts).
Общий [createUserClient](../../packages/api-client/src/index.ts) обслуживает
вход, выход, статус и поиск пользователей. Профиль, изменение ролей и
баллы вызываются через тот же Axios в [модуле пользователя](../../apps/frontend-admin/src/entities/user/api/requests.ts).
Часть типов взята из `@tpu/api-client`, например `UserCardDto` и
`StudentScoreResponse`. [Подробный UserDto](../../apps/frontend-admin/src/entities/user/model/types.ts)
и [ProjectDto](../../apps/frontend-admin/src/entities/project/model/types.ts)
всё ещё описаны локально.

### Пример поиска по проектам

1. [ProjectsList](../../apps/frontend-admin/src/widgets/projects-list/ui/ProjectsList.tsx)
   читает `query`, `page`, `limit`, `status` и `projectType` из URL.
   [useQuerySync](../../apps/frontend-admin/src/shared/lib/hooks/useQuerySync.ts)
   откладывает перенос текста на 500 мс. [useQueryFilters](../../apps/frontend-admin/src/shared/lib/hooks/useQueryFilters.ts)
   сбрасывает страницу на первую при смене фильтра и считает
   `offset = (page - 1) * limit`. Для проектов и партнёров по умолчанию
   выводится 10 записей, для пользователей — 20.
2. Хук `useProjectsByName` — экспорт [useProjects](../../apps/frontend-admin/src/entities/project/api/queries.ts).
   Ключ кеша включает весь переданный объект фильтров.
3. В [buildProjectParams](../../apps/frontend-admin/src/entities/project/api/requests.ts)
   поле `query` становится `q`. Например, для второй страницы из 10 элементов
   при `status=pending` и `projectType=Case` сервер получает
   `GET /projects?offset=10&limit=10&status=Pending&projectType=Case`.
   Массивы сериализуются как повторяющиеся ключи
   `status=Pending&status=NeedsRework`. В самом каталоге селект статуса одиночный.
4. [mapProjectDto](../../apps/frontend-admin/src/entities/project/lib/mappers.ts)
   приводит статусы к нижнему регистру, ID владельца и участников к строкам,
   даты к `Date`. Тип выводится по полям `prdMeta` — `productVision` для
   `Real`, `problemStatement` для `Case`, иначе `Study`. Список строится
   по `hits`, число страниц зависит от `total`.

### Ключи и актуальность кеша

`staleTime` задаёт срок свежести данных. По его окончании новый запрос
может произойти при следующем открытии страницы или возврате фокуса.
Периодического опроса этот параметр сам по себе не запускает.

| Данные | Свежесть | Что меняет кеш |
| --- | --- | --- |
| [Сессия, свой и чужой профиль](../../apps/frontend-admin/src/entities/user/api/queries.ts) | `Infinity`, повтор после ошибки отключён | [Изменение ролей](../../apps/frontend-admin/src/features/update-user-roles/api/mutations.ts) обновляет через `setQueryData` уже загруженный `userKeys.user(id)` и инвалидирует поиск. `userKeys.me()` — отдельный ключ |
| Поиск пользователей, баллы, снимок пользователей | 60 с | В [ключе поиска](../../apps/frontend-admin/src/entities/user/api/queryKeys.ts) есть запрос и границы страницы. Для снимка отчёта отдельный ключ |
| [Проекты](../../apps/frontend-admin/src/entities/project/api/queryKeys.ts) | Карточка 30 с, списки, счётчики, отчёты и спринты 60 с. Для команды и комментария используются настройки клиента | [Смена статуса](../../apps/frontend-admin/src/features/manage-project/api/mutations.ts) обновляет карточку, списки и комментарий. Продвижение затрагивает карточку и списки, удаление участника — команду и карточку, разблокировка — карточку |
| [Жалобы](../../apps/frontend-admin/src/entities/complaint/api/queries.ts) | 30 с | [Решение по жалобе](../../apps/frontend-admin/src/features/manage-complaints/api/mutations.ts) инвалидирует все ключи `complaints`, включая данные на главной |
| Справочники | 60 с | Для [тегов и групп](../../apps/frontend-admin/src/entities/tag/api/queryKeys.ts) общий префикс `tags`. У навыков, платформ, партнёров и проектных ролей отдельные ключи |

Два случая требуют внимания при доработке. Изменение проекта не обновляет
сразу счётчики и снимки аналитики. Кроме того, [useCheckpointGroups](../../apps/frontend-admin/src/entities/checkpoint/api/queries.ts)
передаёт `limit` и `offset` в запрос, но использует один ключ для всех страниц.
Если при переключении номера страницы список прежний, сравните параметры
запроса и содержимое кеша.
