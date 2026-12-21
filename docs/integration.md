# Как витрина и админка работают с одним API

[Карта документации](README.md) · [Методы HTTP](api.md) · [Правила системы](domain.md) · [Локальный стенд](local-development.md)

Начните со [сценария по ролям](#проверка-на-демонстрационных-данных),
если хотите увидеть результат изменения сразу в двух интерфейсах.
Для разработки используйте [карту кода](#от-экрана-до-данных) и
[пример изменения контракта](#как-изменить-поле-в-обоих-приложениях).
Если результат отличается от ожидаемого, сверьтесь с [известными расхождениями](discrepancies.md).

## От экрана до данных

Обе сборки используют React, Axios и TanStack Query. У каждого приложения
свой маршрутизатор, экземпляр Axios и кеш запросов. В обе сборки входят
исходники общих [пакетов pnpm](development.md#общие-пакеты).

```mermaid
flowchart TB
    Main["Витрина · 5173"] -->|"/api"| API["Scala API · 8080"]
    Admin["Админка · 5174"] -->|"/api"| API
    Tapir["Описание маршрутов Tapir"] --> API
    Tapir --> YAML["contracts/openapi.yaml"]
    YAML --> TS["Типы @tpu/api-client"]
    YAML --> Scalar["Scalar · 8082"]
    TS -.-> Main
    TS -.-> Admin
```

Порты соответствуют локальным настройкам. Сплошные стрелки к API показывают
запросы через прокси Vite. Пунктиром показано использование типов при разработке
и сборке. Изменение YAML не меняет поведение работающего сервера.

| Задача | Витрина | Админка | Сервер |
| --- | --- | --- | --- |
| Вход, профиль и пользователи | [Профиль и поиск](../apps/frontend-main/src/entities/user/api/requests.ts) | [Поиск, роли и баллы](../apps/frontend-admin/src/entities/user/api/requests.ts) | [AuthRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/auth/AuthRoutes.scala) · [UserService](../apps/backend/src/main/scala/ru/tpu/project/core/service/user/UserService.scala) |
| Поиск, карточка и команда | [projectApi](../apps/frontend-main/src/entities/project/api/requests.ts) | [Фильтры и DTO](../apps/frontend-admin/src/entities/project/api/requests.ts) | [ProjectService](../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProjectService.scala) · [индекс](backend/integrations.md#поиск-проектов) |
| Модерация проекта | [Действия модератора](../apps/frontend-main/src/features/moderate-projects) | [Изменение статуса](../apps/frontend-admin/src/features/manage-project/api/mutations.ts) | [ProjectRoutes](../apps/backend/src/main/scala/ru/tpu/project/http/routes/project/ProjectRoutes.scala) |
| Заявки и приглашения | [Создание и решение](../apps/frontend-main/src/entities/application/api/requests.ts) | Просмотр состава в [карточке](../apps/frontend-admin/src/pages/project/ui/ProjectPage.tsx) | [ApplicationService](../apps/backend/src/main/scala/ru/tpu/project/core/service/application/ApplicationService.scala) · [зачисление](backend/database.md#две-операции-где-важна-транзакция) |
| Ведомость и блокировка | [Панель оценки](../apps/frontend-main/src/widgets/scoring-table/ui/GradingPanel.tsx) | [Сводка и разблокировка](../apps/frontend-admin/src/entities/project/api/requests.ts) | [TimesheetService](../apps/backend/src/main/scala/ru/tpu/project/core/service/timesheet/TimesheetService.scala) · [запись баллов](backend/architecture.md#граница-транзакции-на-примере-часов) |
| Жалобы | [Обращение](../apps/frontend-main/src/features/file-complaint/ui/ComplaintBlock.tsx) | [Очередь и решения](../apps/frontend-admin/src/entities/complaint/api/requests.ts) | [ComplaintService](../apps/backend/src/main/scala/ru/tpu/project/core/service/complaint/ComplaintService.scala) |

### Что именно общее

[createUserClient](../packages/api-client/src/index.ts) принимает транспорт
и адреса приложения. В нём реализованы `login`, `logout`, `getAuthStatus`
и `getUsers`. Чтобы описание Tapir попало в типы, добавьте его в
`publicEndpoints` или `authedEndpoints` группы, проверьте подключение
этого списка в [GenerateOpenApi](../apps/backend/src/main/scala/ru/tpu/project/app/run/GenerateOpenApi.scala)
и выполните `make generate-api`. Чтобы вызвать операцию, добавьте HTTP-метод
и адаптер в нужное приложение или общий клиент.

Например, при поиске людей витрина запрашивает карточки, а затем догружает
профиль каждого найденного пользователя через `Promise.allSettled`.
Если часть профилей недоступна, число видимых людей может быть меньше
`total`. Админка отображает карточки списка через `mapUserBaseDto`.
При добавлении поля в `UserResponse` проверьте, достаточно ли этого
для списка в панели, использующего `UserCard`.

[TextSkeleton](../packages/ui/src/TextSkeleton.tsx) показывает, как разделить
общую разметку и оформление экрана. Компонент принимает количество строк,
ширину и высоту. [Витрина](../apps/frontend-main/src/shared/ui/skeleton/text-skeleton/TextSkeleton.tsx)
и [админка](../apps/frontend-admin/src/shared/ui/skeleton/text-skeleton/TextSkeleton.tsx)
подключают его через свои обёртки. Общие правила TypeScript и React заданы в
[@tpu/eslint-config](../packages/eslint-config/index.js). Проверки границ
слоёв различаются — смотрите [витрину](frontend-main/development.md)
и [админку](frontend-admin/development.md).

## Сессия в двух приложениях

На локальном стенде войдите на [витрине](http://localhost:5173/login)
и откройте [админку](http://localhost:5174) в том же профиле браузера.
Оба адреса должны использовать один хост. Смена порта сохраняет доступ
к cookie этого хоста. При проверке двух пользователей одновременно
используйте разные профили браузера.

| Этап | Что проверить в Network |
| --- | --- |
| Вход | `POST /auth/login` передаёт `code` и `codeVerifier`. В ответе сервер устанавливает cookie. Не копируйте их в отчёты. |
| Проверка сессии | `GET /auth/status` возвращает `userID`, затем профиль `GET /users/me` содержит `userId` и роли. Отдельно проверяйте право на целевое действие. |
| Обычный запрос с истёкшей сессией | [Витрина](../apps/frontend-main/src/shared/api/axiosInstance.ts) запускает обновление при 401 и при 403 с кодом `AUTHORIZATION_FAILED`. [Перехватчик админки](../apps/frontend-admin/src/shared/api/axiosInstance.ts) реагирует на 401. |
| Отказ в полномочиях | При 403 с кодом `INSUFFICIENT_PERMISSIONS` проверьте роли, исключения и действие. Обновление токена не добавляет права. |
| Обновление | После `POST /auth/refresh` повторяется исходный запрос. Очереди запросов у приложений раздельные. Если в двух вкладках одновременно обновлялась одна сессия, проверьте последовательность ответов и [отзыв старой сессии](backend/access.md#жизненный-цикл-сессии). |

Проверка роли в браузере влияет на видимость страницы. Например, `Curator`
открывает панель и раздел управления на витрине. Без дополнительных ролей
пользователь с этим профилем не может редактировать справочники и проекты.
Для сверки используйте [таблицу серверных проверок](backend/access.md#как-проверяется-доступ).

## Проверка на демонстрационных данных

Примеры рассчитаны на [свой стенд с загруженными тестовыми данными](local-development.md#тестовые-данные).
Первые два шага выполняют только чтение после входа. Следующие сценарии
меняют проекты, заявки либо обращения. При нестандартных портах используйте
адреса из `make config`. Для новой роли заново выберите аккаунт на странице входа.

### 1. Сравнить выдачу двух клиентов

1. Как гость откройте [каталог набора](http://localhost:5173/projects/recruitment).
   Убедитесь, что в списке есть `XnOVKCvP`. Вкладка запрашивает два статуса.
2. Как `local-moderator` откройте [список панели](http://localhost:5174/projects?status=pending).
   Ожидается проект `y4LZHC84`. В адресе страницы используется `pending`,
   а в запросе к API — `Pending`.
3. Сравните с [гостевым запросом](local-development.md#гостевой-доступ)
   к `/projects?status=Pending`. Сервер вернёт 403. Если различаются результаты
   одного фильтра, сначала сверьте хост, пользователя, повторяющиеся ключи
   параметров и пагинацию. Затем проверьте [индекс](local-development.md#поиск-и-эмбеддинги).

### 2. Проверить границы доступа

Под `local-student` откройте [свой профиль](http://localhost:5173/profile)
и [панель управления](http://localhost:5174/projects). Витрина показывает
данные студента, панель — «Доступ ограничен». Под `local-admin` откройте
[профиль того же студента](http://localhost:5174/user/2) и сверьте ID.
Адреса профилей отличаются в [витрине](frontend-main/routes.md#карта-страниц)
и [админке](frontend-admin/routes.md#все-маршруты).

### 3. Открыть набор и проверить публикацию

1. Под `local-moderator` откройте [карточку на проверке](http://localhost:5174/projects/y4LZHC84).
   Если статус уже изменился, используйте другой проект в `Pending`.
2. Переведите его в набор без комментария. В Network проверьте
   `POST /projects/{projectId}/status/Recruiting` и код 204.
3. Откройте ту же карточку в витрине по ID. После обновления индекса
   проверьте наличие в каталоге и отсутствие в очереди `Pending`.
   Обновите список в другой вкладке — у приложения свой кеш.

При [правке уже опубликованного проекта](local-development.md#изменение-проекта-через-модерацию)
сервер создаёт предложение. Получите очередь через `GET /projects/proposals`
и передайте решение через `POST /projects/proposals/{proposalId}/review`.
В обоих интерфейсах отдельная очередь таких предложений пока не подключена.
Смена статуса самого проекта не даёт решения по предложению.

### 4. Подать заявку и проверить команду

1. Под `local-student` заполните описание и добавьте навык в профиле.
   Откройте [учебный проект](http://localhost:5173/projects/aVJb9TQK)
   в наборе. Выберите свободную роль и отправьте отклик.
2. Найдите `applicationId` в ответе `POST /applications`. Проверьте
   [мои отклики](http://localhost:5173/activity#my-applications) в режиме
   `AsStudent`. При отказе проверьте курс, статус, лимит и доступность места.
3. Под `local-mentor` откройте [команду проекта](http://localhost:5173/manage?projectId=aVJb9TQK#teams).
   В запросе списка ожидается `mode=AsOwner`. Примите заявку.
4. После ответа 204 проверьте `GET /projects/aVJb9TQK/team` и
   [карточку в панели](http://localhost:5174/projects/aVJb9TQK) под служебной ролью.
   В составе должен появиться пользователь 2. Если состав и счётчик расходятся,
   сравните [план и занятые места в БД](backend/database.md#запросы-для-диагностики).

### 5. Передать обращение модератору

На главной витрины отправьте короткое тестовое обращение. В текущей
[форме](../apps/frontend-main/src/features/file-complaint/ui/ComplaintBlock.tsx)
в `targetUserId` подставляется ID текущего аккаунта. Под `local-moderator`
откройте [жалобы в панели](http://localhost:5174/settings/complaints),
найдите обращение, примите решение и проверьте, что запись исчезла
из ожидающих после нового GET. У `local-admin` в демонстрационном наборе
нет роли `Moderator`, поэтому этот аккаунт не подходит для проверки очереди.

## Как изменить поле в обоих приложениях

Предположим, в выдаче проектов нужен дополнительный признак, который виден
в каталоге и в панели. До изменения согласуйте, кто может получить поле,
когда оно отсутствует и требуется ли оно при чтении карточки по ID.

1. Начните с [ProjectResponse](../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProjectResponse.scala)
   и кода заполнения ответа в [ProjectService](../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProjectService.scala).
   Сравните `searchProjects` с `getProject`. Если поле хранится в БД, проверьте
   чтение одного проекта и группы проектов. Правила приватности применяйте на сервере.
2. Выполните `make generate-api`. Сверьте изменения в
   [OpenAPI](../contracts/openapi.yaml) и [типах](../packages/api-client/src/schema.ts).
   Используйте `components['schemas']['ProjectResponse']` для сверки DTO.
   В обоих приложениях есть собственные преобразования данных проекта.
3. Обновите [модель витрины](../apps/frontend-main/src/entities/project/model)
   и [модель админки](../apps/frontend-admin/src/entities/project/model),
   затем их адаптеры и места вывода. Проверьте отсутствующее значение,
   пустую выдачу, загрузку, успешный ответ и отказ сервера.
4. При добавлении фильтра передайте его и в HTTP-параметры, и в ключ кеша.
   На витрине [команда](../apps/frontend-main/src/entities/project/api/queryKeys.ts)
   вложена в ключ карточки. В панели [команда и карточка](../apps/frontend-admin/src/entities/project/api/queryKeys.ts)
   используют независимые ключи. После записи пометьте устаревшими все затронутые
   списки, карточку и зависимые представления в конкретном клиенте.
5. Проверьте оба клиента из корня репозитория после `make install`.
   На чистом коммите или после добавления сгенерированных файлов в индекс
   выполните также `make check-api`.

```bash
make test
make build
make check-api
```

Последний шаг сравнивает результат с индексом Git. [Автокоммит в PR](development.md#проверки-github-actions)
не заменяет проверку отображения поля. `make smoke` проверяет доступность
сервисов, прокси и выдачу каталога. Права и сценарии записи проверяйте отдельно.
