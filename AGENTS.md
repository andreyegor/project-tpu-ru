# Витрина проектов ТПУ — разработка в монорепозитории

Эти правила действуют для всего репозитория. Перед правками в `apps/backend`
прочитай также [инструкции бэкенда](apps/backend/AGENTS.md). Команды ниже
выполняй из корня. Начни с [карты документации](docs/README.md).
Предметная область описана в [обзоре ролей и сценариев](docs/domain.md).

## Где вносить изменения

| Область | Ответственность |
| --- | --- |
| [apps/backend](apps/backend) | Scala 3, Tapir, бизнес-правила, права доступа, PostgreSQL и миграции |
| [apps/frontend-main](apps/frontend-main) | Витрина проектов, кабинет студента и наставника |
| [apps/frontend-admin](apps/frontend-admin) | Панель управления и модерация |
| [packages/api-client](packages/api-client/src/index.ts) | Типы OpenAPI и общий клиент пользователей и сессий |
| [packages/ui](packages/ui/src/index.ts) | Общие React-компоненты без привязки к приложению |
| [packages/eslint-config](packages/eslint-config) | Базовые правила ESLint для обоих приложений |
| [infra/local](infra/local) и [infra/dev](infra/dev) | Локальный стенд и окружение dev |

Перед изменением проверь `git status -sb`. Сохраняй посторонние правки.
Проследи затронутый сценарий от действия пользователя до обработчика и обратно.
Определи, какие роли и приложения используют данные. Проверяй права на сервере,
даже если интерфейс скрывает действие.

## Изменение API

1. Меняй описание маршрута, входные и выходные модели и ошибки в Tapir.
   Проверь регистрацию маршрута и его включение в генератор OpenAPI.
2. Выполни `make generate-api`. Проверь изменения в [openapi.yaml](contracts/openapi.yaml)
   и [schema.ts](packages/api-client/src/schema.ts). Оба файла генерируются.
   Не редактируй их вручную. Включай их изменения в тот же коммит, что и правки API.
3. Используй `paths` и `components` из `@tpu/api-client`. Проверь оба приложения,
   включая обработку отсутствующих полей, ошибок и отказа в доступе.
   Преобразования DTO в модели интерфейса оставляй в приложениях.
4. Для проверки воспроизводимости запусти `make check-api` после добавления
   ожидаемых изменений в индекс или на чистом коммите. Команда повторно
   генерирует оба файла и сравнивает их с индексом Git.

## Фронтенды и общие пакеты

- Оба приложения используют React, TypeScript, Vite и Feature-Sliced Design.
  Импортируй из нижележащих слоёв в порядке `app → pages → widgets → features → entities → shared`.
  Обращайся к другим слайсам через их публичный `index.ts`. Правила для
  `shared` и связей `@x` витрины описаны в [её README](apps/frontend-main/README.md).
- Сохраняй настройки Axios из `src/shared/api/axiosInstance.ts` каждого приложения,
  включая cookie, обновление сессии и сериализацию фильтров. Для работы
  с пользователями используй `createUserClient(api, ENDPOINTS)`, как в
  [витрине](apps/frontend-main/src/entities/user/api/requests.ts)
  и [админке](apps/frontend-admin/src/entities/user/api/requests.ts).
  Запросы TanStack Query и ключи кеша держи рядом в `api/queries.ts` и `api/queryKeys.ts`.
- Не импортируй исходники одного приложения в другое. Общий код экспортируй
  через публичный API соответствующего пакета. В `@tpu/ui` оставляй общую
  разметку и поведение. Стили и адаптеры конкретного приложения держи в нём.
- Для экранов с запросами проверь загрузку, пустую выдачу, ошибку и успешный
  ответ. После записи обнови затронутые данные в кеше TanStack Query.
- Используй Node.js от 22.12 и pnpm из [packageManager](package.json).
  Устанавливай зависимости через `make install`. В репозитории один `pnpm-lock.yaml`.
  Для добавления пакета используй `pnpm --filter @tpu/frontend-main add <пакет>`
  или фильтр `@tpu/frontend-admin`. Локальные пакеты подключай через `workspace:*`.

## Как проверить результат

| Что изменилось | Команды из корня |
| --- | --- |
| Бэкенд | `make test-backend` без БД, `make test-backend-integration` с PostgreSQL. [Оба набора и пороги CI](docs/development.md#покрытие-тестами) проверяет `make coverage-backend` |
| Витрина | `make test-frontend-main build-frontend-main` проверяет типы и границы FSD, запускает Vitest и сборку |
| Админка | `make test-frontend-admin build-frontend-admin` проверяет типы, запускает Vitest и сборку |
| Скрипты локального стенда | `make test-infra` |
| Общие веб-пакеты | `make test-frontend-main test-frontend-admin build` |
| Контракт API | `make test`, `make build` и `make check-api` |
| Только документация | Проверь ссылки, пути и команды без запуска стенда |

ESLint запускай отдельно для затронутых приложений через
`pnpm --filter @tpu/frontend-main run lint` и `pnpm --filter @tpu/frontend-admin run lint`.
В админке ESLint проверяет и границы FSD. Сравнивай ошибки с исходным состоянием.

## Локальный стенд

При функциональных изменениях приложений, общих пакетов или инфраструктуры
открой [local-fullstack-testing](.agents/skills/local-fullstack-testing/SKILL.md).

1. Проверь работающие стенды через `docker compose ls -a`. Для изоляции выбери
   [отдельное имя и шесть свободных портов](docs/local-development.md#выбор-проекта).
   Сохраняй эти параметры для всех команд. Выполни `make init`.
2. Перед `make up`, `make seed` и `make down` сверяй проект и порты через
   `make config status`. Команда `make seed` меняет данные. Не меняй чужие
   стенды и не удаляй тома Docker.
3. После запуска и загрузки тестовых данных выполни `make smoke`. Проверь
   успешный и ошибочный сценарии. При изменениях входа или прав проверь
   в браузере доступ студента и администратора. Не публикуй `.env`, токены,
   cookie или секреты. После проверки останови только свой временный стенд.

## CI

При изменении путей или сборки сверь фильтры `paths` в
[workflow проверок](.github/workflows) с [командами Make](Makefile)
и [локальным Compose](infra/local/compose.yml). Оба фронтенда используют
[общий workflow](.github/workflows/frontend-build.yml). Имена сервисов
`frontend` и `admin` в Compose соответствуют `frontend-main` и `frontend-admin`.
