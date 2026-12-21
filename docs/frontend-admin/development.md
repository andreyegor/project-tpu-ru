# Панель управления. Разработка и диагностика

[Панель управления](../../apps/frontend-admin/README.md) · [Маршруты и права](routes.md) · [Архитектура](architecture.md) · [Общие проверки](../development.md)

Запускайте команды из корня монорепозитория. Сначала выберите, с какими
данными будет работать панель. При проверке смены ролей, модерации и удаления
используйте собственный локальный стенд с тестовыми записями.

## Локальный стенд

Следуйте [инструкции запуска](../local-development.md#быстрый-старт).
Проверьте выбранный проект Compose и адреса через `make config status`.
Порт панели по умолчанию — 5174. Войдите под администратором через
[витрину](http://localhost:5173/login) и откройте
[каталог в админке](http://localhost:5174/projects) в том же профиле браузера.

Сервис [admin](../../infra/local/compose.yml) использует
[отдельный конфиг Vite](../../infra/local/vite.config.admin.local.ts).
Он работает на внутреннем порту 5174, отслеживает изменения файлов опросом
и направляет `/api` в `http://backend:8080`. Внешний порт меняет
`ADMIN_PORT`. Значение `envDir: false` отключает чтение файлов `.env`
приложения. Адрес заглушки OAuth и параметры API передаёт Compose.

В контейнер монтируются `src/`, `public/`, `index.html`, исходники
`@tpu/api-client` и `@tpu/ui`. Для изменений манифеста или зависимостей
проверьте [когда нужна пересборка](../local-development.md#что-обновляется-автоматически).

## Отдельный Vite и удалённый API

На хосте нужны Node.js от 22.12 и версия pnpm из
[packageManager](../../package.json). Установите зависимости всего workspace.
Создайте `.env.local` по [образцу](../../apps/frontend-admin/.env.example),
если файла ещё нет.

```bash
make install
test -f apps/frontend-admin/.env.local || cp apps/frontend-admin/.env.example apps/frontend-admin/.env.local
```

Уточните базу API и идентификатор OAuth-клиента для своего окружения.
Параметры `VITE_*` доступны коду браузера, поэтому сюда не помещают секреты.
После изменения переменных перезапустите Vite.

```bash
pnpm --filter @tpu/frontend-admin run dev
```

Откройте адрес из вывода Vite. В [стандартном конфиге](../../apps/frontend-admin/vite.config.ts)
порт не закреплён. Если в каталоге приложения присутствуют оба файла
`certs/dev.key` и `certs/dev.crt`, сервер использует HTTPS.
Для OAuth сверьте зарегистрированный адрес возврата с фактическим
`window.location.origin`, включая схему и порт.

| Значение `VITE_API_BASE_URL` | Куда поступит запрос к профилю |
| --- | --- |
| `https://project.tpu.ru/dev/api` из образца | Браузер напрямую вызовет `https://project.tpu.ru/dev/api/users/me`. Проверьте разрешённый origin и передачу cookie |
| `/dev/api` или пустое значение при запуске на хосте | Браузер вызовет `/dev/api/users/me`. Прокси Vite отправит этот путь на `https://tpu.community.design` |
| `/api` в Compose | Локальный прокси направит `/api/users/me` в контейнер бэкенда. В стандартном конфиге хоста такого прокси нет |

## Переменные окружения

[Типы переменных](../../apps/frontend-admin/vite-env.d.ts) описаны в приложении.
[Сервис входа](../../apps/frontend-admin/src/features/auth/lib/pkce.ts) читает
`VITE_TPU_OAUTH_CLIENT_ID` при нажатии «Войти через ТПУ». Без идентификатора
кнопка выдаёт ошибку. Адрес `VITE_OAUTH_AUTHORIZE_URL` по умолчанию равен
`https://oauth.tpu.ru/authorize`, в Compose — `http://localhost:8083/authorize`
при стандартном порте заглушки.

Для HTTP-методов [endpoints.ts](../../apps/frontend-admin/src/shared/config/endpoints.ts)
берёт первое непустое значение в строке слева направо. По умолчанию к базе
добавляется относительный путь из правой колонки. Сохраняйте начальный слеш
в путях методов и задавайте базу без конечного слеша, поскольку refresh
собирает URL конкатенацией строк.

| Основная переменная | Запасное имя | По умолчанию |
| --- | --- | --- |
| `VITE_REF_POST_LOGIN` | `VITE_API_LOGIN_URL` | `/auth/login` |
| `VITE_REF_GET_AUTH_STATUS` | `VITE_API_AUTH_STATUS_URL` | `/auth/status` |
| `VITE_REF_POST_RELOGIN` | `VITE_API_RELOGIN_URL` | `/auth/refresh` |
| `VITE_REF_POST_LOGOUT` | `VITE_API_LOGOUT_URL` | `/auth/logout` |
| `VITE_REF_GET_ME_DATA` | `VITE_API_ME_URL` | `/users/me` |
| `VITE_REF_GET_USERS` | `VITE_API_USERS_URL` | `/users` |
| `VITE_REF_ROLES` | — | `/roles` после ID пользователя |
| `VITE_REF_GET_PROJECTS` | `VITE_API_PROJECTS_URL` | `/projects` |
| `VITE_API_TAGS_URL` | — | `/tags` |
| `VITE_API_TAG_GROUPS_URL` | — | `/tag-groups` |
| `VITE_API_PROJECT_ROLES_URL` | `VITE_API_COMPETENCIES_URL` | `/role-types` |
| `VITE_API_SKILLS_URL` | — | `/skills` |
| `VITE_API_PARTNERS_URL` | — | `/partners` |
| `VITE_API_CHECKPOINTS_URL` | — | `/projects/checkpoints` |
| `VITE_API_PLATFORMS_URL` | `VITE_PLATFORMS_URL` | `/platforms` |
| `VITE_API_COMPLAINTS_URL` | — | `/moderation/complaints` |
| `VITE_API_FILES_URL` | — | `/files/upload`, адрес зарезервирован, форма партнёра использует URL |

Разблокировка обращается к фиксированному пути
`/admin/projects/{projectId}/unblock` относительно базы API.
Изменение `VITE_REF_GET_PROJECTS` на него не влияет.

## Как изменить приложение

### Добавить фильтр каталога

Допустим, нужен фильтр по тегу. В [запросе проектов](../../apps/frontend-admin/src/entities/project/api/requests.ts)
уже есть `tagId`, а экран передаёт только текст, статус и тип.

1. Добавьте чтение и запись `tagId` по образцу `projectType` в
   [useQueryFilters](../../apps/frontend-admin/src/shared/lib/hooks/useQueryFilters.ts).
   При смене тега возвращайтесь на первую страницу. При очистке удаляйте
   параметр из URL.
2. В [ProjectsList](../../apps/frontend-admin/src/widgets/projects-list/ui/ProjectsList.tsx)
   загрузите варианты через `useTags` из [публичного API тега](../../apps/frontend-admin/src/entities/tag/index.ts).
   Передайте выбранный ID в `useProjectsByName`. Объект фильтров входит
   в ключ списка, поэтому старые результаты останутся у своего запроса.
3. Проверьте в Network параметр `tagId`, сочетание со статусом, пустой
   результат, переход между страницами, возврат по истории и очистку.
   Сравните `total` ответа с количеством страниц.

### Добавить раздел настроек

1. Сверьте методы чтения и записи со [справочником API](../api.md).
   При изменении сервера обновите [контракт и типы](../development.md#изменение-api).
2. В `entities` опишите клиентскую модель, преобразование DTO, методы
   и ключи кеша. Пример — [модуль платформ](../../apps/frontend-admin/src/entities/platform).
   Включайте в ключ все параметры, влияющие на результат, в том числе пагинацию.
3. Формы и мутации разместите в `features`. По образцу
   [useCreatePlatform](../../apps/frontend-admin/src/features/manage-platforms/api/mutations.ts)
   обновляйте связанные запросы после успешной записи. Показывайте ошибку
   через `useToastsStore`, учитывайте отсутствие `error.response` при сбое сети.
4. Соберите экран по образцу [PlatformsSettingsPage](../../apps/frontend-admin/src/pages/platforms-settings/ui/PlatformsSettingsPage.tsx)
   и экспортируйте через `index.ts`. Добавьте адрес в [ROUTES.SETTINGS](../../apps/frontend-admin/src/shared/config/routes.ts)
   и относительный дочерний путь в [router.tsx](../../apps/frontend-admin/src/app/routes/router.tsx).
   Обновите [вкладки](../../apps/frontend-admin/src/widgets/settings-tabs/ui/SettingsTabs.tsx),
   [ссылки главной](../../apps/frontend-admin/src/pages/main/ui/MainPage.tsx) и [карту экранов](routes.md).
5. Проверьте прямой переход по URL и доступ под двумя ролями. Решение
   о допустимости операции должен принимать сервер даже при скрытой кнопке.

## Сборка и проверки

После `make install` запустите команды из корня.

```bash
make test-frontend-admin
make coverage-frontend-admin
pnpm --filter @tpu/frontend-admin run lint
make build-frontend-admin
test -s apps/frontend-admin/dist/index.html
```

- `make test-frontend-admin` проверяет типы приложения и [тестов](../../apps/frontend-admin/tests),
  затем запускает Vitest. Отдельный файл можно выполнить командой
  `pnpm --filter @tpu/frontend-admin run test tests/settings.test.tsx`.
- `make coverage-frontend-admin` строит [отчёт о покрытии](../development.md#покрытие-тестами).
- `lint` проверяет код, React Hooks и границы FSD. Команда
  `pnpm --filter @tpu/frontend-admin run check` проверяет типы, запускает тесты и линтер.
- `make build-frontend-admin` выполняет `tsc -b && vite build`.
  Для просмотра собранных файлов запустите
  `pnpm --filter @tpu/frontend-admin run preview`. Проверяйте адрес API,
  использованный при сборке. При публикации SPA сервер должен возвращать
  `index.html` для прямых переходов вроде `/user/2` и отдельно обслуживать API.
- [GitHub Actions](../../.github/workflows/frontend-admin.yml) выбирает проверку
  по путям админки, общих пакетов, контрактов и файлов сборки.
  [Общий workflow](../../.github/workflows/frontend-build.yml) проверяет типы,
  тесты, покрытие, сборку и наличие непустого `dist/index.html`. Линтер запускайте отдельно.

## Проверка в браузере

Выполняйте операции записи на собственной тестовой базе. Перед началом
сверьте [тестовые аккаунты](../local-development.md#тестовые-данные).
Для независимых сессий используйте разные профили браузера.

| Проверка | Действия | Ожидаемый результат |
| --- | --- | --- |
| Доступ | Откройте `/projects` без сессии, затем под студентом и администратором | Вход, «Доступ ограничен», каталог соответственно |
| Фильтры | Под администратором выберите «На модерации» и «Кейсовый» на свежих данных, затем введите заведомо отсутствующее название | Есть `y4LZHC84`, затем «Проекты не найдены». После очистки карточка возвращается |
| Смена статуса | Для `Pending` выберите «На доработке», попробуйте сохранить пустой комментарий, затем заполните его | В первый раз нет POST. Во второй раз видны новый статус и комментарий, проект исчезает из очереди `Pending` |
| Разные полномочия | Сравните `/settings/complaints` под администратором и модератором | Для стандартного администратора отказ. Для модератора список или «Жалоб нет» |
| Справочник | Создайте тестовую платформу, переименуйте её, обновите страницу и удалите созданную запись | Список и сообщения отражают каждый результат, после перезагрузки видны сохранённые данные |
| Отчёт | Откройте `/reports?tab=participants`, смените аудиторию, отфильтруйте таблицу и выгрузите CSV | Число строк данных соответствует [отфильтрованной выборке](routes.md#как-читать-отчёты) |
| Ошибка сети | На тестовом стенде заблокируйте в DevTools запрос каталога, перезагрузите страницу и снимите блокировку | После загрузки появляется ошибка. Повторный запрос без блокировки возвращает данные |

## Диагностика

| Симптом | Что проверить |
| --- | --- |
| Приложение обращается к другому API | В Network найдите полный URL запроса. Сверьте способ запуска и `VITE_API_BASE_URL`. В Compose изменения в `.env.local` приложения не применяются |
| Вход возвращает на `/login` | Доведите OAuth до конца в той же вкладке и на том же origin. Проверьте ID клиента, адрес возврата и статус `POST /auth/login`. Не используйте повторно старый адрес с `code` |
| На витрине вход есть, в панели его нет | Сравните хосты, путь cookie, `GET /auth/status` и `GET /users/me`. Перезагрузите вкладку после смены аккаунта на витрине |
| HTTP 403 | Сверьте код [серверной ошибки](../backend/access.md). Для `AUTHORIZATION_FAILED` проверьте сессию. Для `INSUFFICIENT_CAPABILITY` или `INSUFFICIENT_PERMISSIONS` проверьте полномочия на операцию |
| «Проект не найден» или «Комментариев нет» | Проверьте ответы карточки и `/review` отдельно. Страница показывает первое сообщение при любой ошибке карточки, а второе возможно при отказе чтения комментария |
| После записи остались старые данные | Сравните ключ запроса и [инвалидацию кеша](architecture.md#ключи-и-актуальность-кеша). Отчёты и главная используют собственные снимки |
| Нет изменений после правки кода | Сверьте выбранный стенд, каталог приложения и подключённые тома по [руководству стенда](../local-development.md#диагностика). Для новой переменной окружения требуется перезапуск процесса |

В отчёте об ошибке укажите маршрут, роли тестовой записи, метод, HTTP-статус
и поле `code`. Не прикладывайте cookie, коды входа, полные заголовки,
данные реальных пользователей и файлы окружения.
