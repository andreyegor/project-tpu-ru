# Витрина проектов

Студенты ищут проекты и подают заявки. Наставники управляют командами и
выставляют часы. Модераторы проверяют проекты. Обращение в поддержку можно
отправить с главной, а очередь жалоб доступна в [админке](../frontend-admin/README.md).
Приложение [`@tpu/frontend-main`](package.json) использует React, TypeScript и Vite.

| Что нужно сделать | Руководство |
| --- | --- |
| Открыть экран от имени нужной роли, проверить заявку, оценивание или модерацию | [Маршруты и пользовательские сценарии](../../docs/frontend-main/routes.md) |
| Проследить запрос от страницы до API, разобраться в сессии, кеше и слоях FSD | [Архитектура витрины](../../docs/frontend-main/architecture.md) |
| Настроить Vite, добавить фильтр или поле формы, выполнить проверки, разобрать ошибку | [Разработка и диагностика](../../docs/frontend-main/development.md) |
| Сверить ограничения сервера и формат запроса | [Предметная область](../../docs/domain.md) и [справочник HTTP API](../../docs/api.md) |

Витрина определяет участие студента по составу команды и занятым местам.
После исключения прежнее одобрение не мешает снова откликнуться при открытом наборе.

## Запуск

Для работы с тестовыми данными поднимите [локальный стенд](../../docs/local-development.md).
При вводе текста каталог показывает «Результаты поиска». Очистите строку поиска, чтобы вернуться к каталогу и переключателю «Персональный подбор».

По умолчанию каталог открыт на [localhost:5173/projects/recruitment](http://localhost:5173/projects/recruitment).
Для входа перейдите на [/login](http://localhost:5173/login) и выберите аккаунт.
Главная страница после входа зависит от ролей профиля. Для проверки
откликов выберите студента, для управления тестовыми проектами — наставника.

В Compose сервис `frontend` использует [локальную конфигурацию Vite](../../infra/local/vite.config.local.ts).
Она направляет `/api` в контейнер бэкенда и игнорирует файлы `.env` витрины.

Для отдельного запуска Vite с **удалённым dev API** выполните `make install`
из корня репозитория. Создайте `apps/frontend-main/.env.local` по
[образцу](.env.example), укажите `VITE_TPU_OAUTH_CLIENT_ID` для входа и запустите
`pnpm --filter @tpu/frontend-main run dev`. При `VITE_API_BASE_URL=/dev/api`
[прокси Vite](vite.config.ts) отправляет запросы на `tpu.community.design`.
Лог прокси может содержать cookie. Удалите их перед публикацией лога.

## Где искать код

| Задача | Точка входа |
| --- | --- |
| Проследить запуск | [Точка входа](src/app/main.tsx), [App](src/app/App.tsx) и [провайдеры](src/app/providers/index.tsx) |
| Изменить навигацию | [Маршруты](src/app/router/index.tsx) и [адреса страниц](src/shared/config/routes.ts) |
| Проверить доступ | [ProtectedRoute](src/app/router/ProtectedRoute.tsx) проверяет вход, [RoleRoute](src/app/router/RoleRoute.tsx) сверяет роли профиля |
| Изменить фильтры каталога | [Страница каталога](src/pages/catalog-layout/catalog/ui/Catalog.tsx), [сетка проектов](src/widgets/projects-grid/ui/ProjectsGrid.tsx) и [запросы TanStack Query](src/entities/project/api/queries.ts) |
| Изменить форму проекта | [Шаги формы](src/features/create-project/model/useProjectWizard.ts), [валидация](src/features/create-project/model/projectValidation.ts) и [тип проекта](src/entities/project/model/types.ts) |
| Изменить оформление | [Глобальные стили](src/app/styles), CSS-модули рядом с компонентами и [общие компоненты](src/shared/ui) |

### Границы модулей

Слои Feature-Sliced Design зависят друг от друга сверху вниз по цепочке
`app → pages → widgets → features → entities → shared`. Слайс объединяет
код одной задачи или сущности. Открывайте через его `index.ts` только то,
что нужно другим модулям. В `shared` импортируйте через публичный вход
сегмента или конкретного компонента.

Прямые импорты между слайсами одного слоя запрещены. Если одной сущности
нужны типы или компоненты другой, выделите узкий вход `entities/<сущность>/@x/<потребитель>.ts`,
как в [связи пользователя с проектом](src/entities/user/@x/project.ts).

[Запросы пользователя](src/entities/user/api/requests.ts) передают в
`createUserClient` из [`@tpu/api-client`](../../packages/api-client/src/index.ts)
[экземпляр Axios](src/shared/api/axiosInstance.ts) и [адреса API](src/shared/config/endpoints.ts).
Преобразования ответов для интерфейса остаются в [адаптерах витрины](src/entities/user/lib/mappers.ts).
Компоненты [`@tpu/ui`](../../packages/ui/src/index.ts) можно адаптировать к стилям
витрины, как в [TextSkeleton](src/shared/ui/skeleton/text-skeleton/TextSkeleton.tsx).

## Проверки

Запускайте команды из корня после `make install`.

| Команда | Результат |
| --- | --- |
| `make test-frontend-main` | TypeScript, [границы FSD и циклы импортов](scripts/check-fsd.js), тесты Vitest |
| `pnpm --filter @tpu/frontend-main run lint` | ESLint с [общими правилами](../../packages/eslint-config) |
| `make build-frontend-main` | Сборка в `apps/frontend-main/dist/` |

При изменении контракта или общего пакета проверьте также
[админку](../frontend-admin/README.md) по [руководству разработчика](../../docs/development.md).
