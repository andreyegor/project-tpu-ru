# Панель управления

В [`@tpu/frontend-admin`](package.json) сотрудники управляют проектами,
пользователями и справочниками, рассматривают жалобы и просматривают отчёты.
Приложение использует React, TypeScript и Vite.

В списке проектов можно искать по тексту или полному ID. Если текстовых
совпадений нет, сервис проверяет ID с учётом регистра и выбранных фильтров.

| Что нужно сделать | Руководство |
| --- | --- |
| Найти страницу, выбрать роль, проверить проект или понять цифры в отчёте | [Маршруты и полномочия](../../docs/frontend-admin/routes.md) |
| Проследить запуск, авторизацию, запрос и обновление кеша | [Архитектура админки](../../docs/frontend-admin/architecture.md) |
| Настроить Vite, добавить фильтр или раздел, собрать и проверить приложение | [Разработка и диагностика](../../docs/frontend-admin/development.md) |
| Сверить правила переходов и параметры методов | [Предметная область](../../docs/domain.md) и [справочник HTTP API](../../docs/api.md) |

## Запуск и проверка доступа

1. Поднимите [локальный стенд](../../docs/local-development.md) с тестовыми данными.
2. Откройте [вход на витрину](http://localhost:5173/login) и выберите администратора.
   В том же браузере перейдите к [списку проектов](http://localhost:5174/projects).
   Для обеих страниц используйте одно имя хоста, чтобы браузер передал cookie сессии.
3. Проверьте вход под студентом в отдельном профиле браузера. Вместо списка
   проектов должна появиться страница «Доступ ограничен».
4. Для проверки [очереди жалоб](http://localhost:5174/settings/complaints)
   войдите под модератором. В стандартных тестовых данных администратор
   может одобрять проекты, но у него нет полномочия на разбор жалоб.

Указаны стандартные порты. Текущие адреса показывает `make config`.
В Compose сервис `admin` использует [локальную конфигурацию Vite](../../infra/local/vite.config.admin.local.ts).
Она направляет `/api` в контейнер бэкенда и игнорирует файлы `.env` админки.

Для отдельного запуска Vite с **удалённым dev API** выполните `make install`
из корня репозитория. Создайте `apps/frontend-admin/.env.local` по
[образцу](.env.example), задайте `VITE_TPU_OAUTH_CLIENT_ID` для входа
и запустите `pnpm --filter @tpu/frontend-admin run dev`. Откройте адрес,
который напечатает Vite. В образце `VITE_API_BASE_URL` содержит абсолютный URL
`https://project.tpu.ru/dev/api`, поэтому браузер обращается к нему напрямую.
При значении `/dev/api` запросы идут через [прокси Vite](vite.config.ts)
на `tpu.community.design`.

## Где искать код

В [маршрутизаторе](src/app/routes/router.tsx) защищённые страницы обёрнуты в
[ProtectedRoute](src/features/protected-route/ui/ProtectedRoute.tsx).
Для входа в панель нужна хотя бы одна роль из списка `Admin`, `Moderator`,
`Roop`, `Curator`. Права на конкретные операции проверяет бэкенд.

| Раздел | Код |
| --- | --- |
| `/`, `/login` | [Сводка и быстрые переходы](src/pages/main/ui/MainPage.tsx), [вход](src/pages/login/ui/LoginPage.tsx) |
| `/projects` | [Список, поиск и фильтры](src/widgets/projects-list/ui/ProjectsList.tsx), [запросы проектов](src/entities/project/api/queries.ts) |
| `/projects/:id` | [Карточка проекта](src/pages/project/ui/ProjectPage.tsx), [смена статуса и управление командой](src/features/manage-project/api/mutations.ts) |
| `/users`, `/user/:id` | [Список пользователей](src/widgets/users-list), [изменение ролей](src/features/update-user-roles) |
| `/roles` | [Справочник проектных ролей и компетенций](src/pages/roles) |
| `/settings` | [Вкладки настроек](src/widgets/settings-tabs), [обработка жалоб](src/features/manage-complaints) |
| `/reports` | [Страница отчётов](src/pages/reports) и [аналитика участников](src/widgets/participants-analytics) |

Соблюдайте направление импортов Feature-Sliced Design
`app → pages → widgets → features → entities → shared`. Используйте публичные
`index.ts` слайсов. Запросы TanStack Query, ключи кеша и HTTP-вызовы
расположены рядом, например в [модуле проектов](src/entities/project/api).

[Клиент пользователей](src/entities/user/api/requests.ts) использует
[`@tpu/api-client`](../../packages/api-client/src/index.ts) с локальными
[адресами методов](src/shared/config/endpoints.ts) и [настройками Axios](src/shared/api/axiosInstance.ts).
Для фильтров с несколькими значениями сохраняйте формат повторяющихся параметров
`status=A&status=B`. Общие компоненты [`@tpu/ui`](../../packages/ui/src/index.ts)
подключайте через адаптеры админки, как в [TextSkeleton](src/shared/ui/skeleton/text-skeleton/TextSkeleton.tsx).

## Проверки

Запускайте команды из корня после `make install`.

| Команда | Результат |
| --- | --- |
| `make test-frontend-admin` | Только проверка типов TypeScript |
| `pnpm --filter @tpu/frontend-admin run lint` | ESLint с [общими правилами](../../packages/eslint-config) и [проверкой FSD](eslint.config.js) |
| `make build-frontend-admin` | Сборка в `apps/frontend-admin/dist/` |

У админки нет отдельного скрипта модульных тестов. При изменении прав
или экранов проверьте [сценарии в браузере](../../docs/frontend-admin/development.md#проверка-в-браузере)
до и после правки.

При изменении контракта или общего пакета проверьте также
[витрину](../frontend-main/README.md) по [руководству разработчика](../../docs/development.md).
