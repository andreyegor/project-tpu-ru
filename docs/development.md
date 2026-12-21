# Разработка в монорепозитории

[Документация](README.md) · [Локальный стенд](local-development.md) · [Сквозные сценарии](integration.md)

Подробные примеры изменений, тесты и диагностика собраны отдельно для
[бэкенда](backend/development.md), [витрины](frontend-main/development.md)
и [админки](frontend-admin/development.md).

## Подготовка

Для работы с тестовыми данными начните с [Docker Compose](local-development.md).
Он запускает оба интерфейса и API с локальной авторизацией. Для тестов
и сборки на хосте установите инструменты для нужной части проекта.

| Задача | Что понадобится |
| --- | --- |
| Scala | JDK 25, как в [CI](../.github/workflows/backend.yml), и sbt. Версия sbt задана в [build.properties](../apps/backend/project/build.properties) |
| React и TypeScript | Node.js от 22.12 и pnpm версии из поля `packageManager` в [package.json](../package.json) |
| Генерация OpenAPI и типов клиента | Оба набора инструментов |

Все команды ниже выполняются из корня репозитория. Перед первой сборкой
фронтендов и после изменения [lock-файла](../pnpm-lock.yaml) выполните
`make install`. Эта команда устанавливает зависимости всего [workspace](../pnpm-workspace.yaml)
с зафиксированными версиями.

## Выбор проверок

| Что вы меняете | Команды |
| --- | --- |
| [Бэкенд](../apps/backend/README.md) | `make test-backend` |
| [Витрина](../apps/frontend-main/README.md) | `make test-frontend-main build-frontend-main` |
| [Админка](../apps/frontend-admin/README.md) | `make test-frontend-admin build-frontend-admin` |
| [Скрипты стенда](../infra/local/tests) | `make test-infra` |
| Общий пакет | `make test-frontend-main test-frontend-admin build` |
| API | [Обновите контракт](#изменение-api), затем выполните `make test` и `make build` |

`make test` запускает тесты скриптов стенда, MUnit без PostgreSQL, проверку типов и Vitest обоих
приложений, а также проверку границ FSD витрины. `make build` собирает оба фронтенда в их
собственные каталоги `dist/`. Полный список целей приведён в [Makefile](../Makefile).

ESLint запускается отдельно. В админке он также проверяет границы FSD.

```bash
pnpm --filter @tpu/frontend-main run lint
pnpm --filter @tpu/frontend-admin run lint
```

При изменении поведения проверьте на [стенде](local-development.md) успешное
действие и отказ. Если действие зависит от прав, повторите его для разных
ролей. Убедитесь, что после обновления страницы виден сохранённый результат.

## Покрытие тестами

После `make install` команда `make coverage` измеряет покрытие трёх приложений.
Нужны JDK, sbt, Node.js, pnpm, Python 3, OpenSSL и Docker.
[Отчёт о тестировании](test-coverage.md) содержит результаты по компонентам,
проверку порогов и список исправленных дефектов. Отдельно можно выполнить
одну из команд ниже.

| Команда | Что запускает | Минимум покрытия | Отчёт |
| --- | --- | --- | --- |
| `make coverage-backend` | MUnit, включая [PostgreSQL](backend/development.md#тесты-с-postgresql) | 65% выражений, 40% ветвей | `apps/backend/target/scala-*/scoverage-report/index.html` |
| `make coverage-frontend-main` | Витрина и исходники `@tpu/api-client` и `@tpu/ui` | 90% строк, 85% выражений, 77% ветвей, 80% функций | `apps/frontend-main/coverage/index.html` |
| `make coverage-frontend-admin` | Админка | 93% строк, 91% выражений, 83% ветвей, 90% функций | `apps/frontend-admin/coverage/index.html` |

В [build.sbt](../apps/backend/build.sbt) заданы два независимых порога scoverage.
`coverageMinimumStmtTotal` проверяет выражения, `coverageMinimumBranchTotal` проверяет
ветви. Если хотя бы одна метрика ниже своего порога, `coverageFailOnMinimum`
завершает `coverageReport` с ошибкой. В CI выполняется та же команда Make.
В отчёт входят и выражения, которые Scala генерирует для схем и кодеков.

Во фронтендах Vitest использует V8 и учитывает в том числе файлы, которые
тесты не импортируют. Декларации, сгенерированные типы API и сами тесты
исключены из расчёта. Пороги для строк, выражений, функций и ветвей заданы
в конфигурациях [витрины](../apps/frontend-main/vite.config.ts) и
[админки](../apps/frontend-admin/vite.config.ts). Сценарии в jsdom используют
[общий адаптер Axios](../packages/test-utils/src/index.ts). Он фиксирует
запросы и завершает тест с ошибкой при обращении к неизвестному маршруту.

### Скрипты локального стенда

`make test-infra` проверяет CLI, снимок данных и генерацию SQL, OAuth-заглушку и
smoke-проверки. Нужна только стандартная библиотека Python. Тесты поднимают
HTTP-сервер на свободном порту `127.0.0.1`. Команды Docker подменяются, данные
запущенных стендов остаются без изменений.

Для отдельного отчёта установите coverage.py в виртуальное окружение и выполните
`make coverage-infra`. Порог составляет 95% исполняемых строк. Откройте
`target/coverage-infra/index.html`, чтобы увидеть пропущенные участки.

```bash
python3 -m venv target/coverage-venv
target/coverage-venv/bin/python -m pip install coverage
make coverage-infra PYTHON=target/coverage-venv/bin/python
```

## Проверки GitHub Actions

При открытии и обновлении PR, а также при push в `dev` или `main` фильтры
`paths` выбирают проверки по изменённым файлам. Каждую из четырёх проверок
можно запустить вручную через **Actions → Run workflow**.

| Проверка | Что выполняется |
| --- | --- |
| [Бэкенд](../.github/workflows/backend.yml) | MUnit с PostgreSQL и проверкой покрытия, проверка Compose, автоформатирование и генерация OpenAPI и типов |
| [Витрина](../.github/workflows/frontend-main.yml) | TypeScript, границы FSD, Vitest с проверкой покрытия и сборка |
| [Админка](../.github/workflows/frontend-admin.yml) | TypeScript, Vitest с проверкой покрытия и сборка |
| [Локальный стенд](../.github/workflows/smoke.yml) | Тесты скриптов, запуск изолированного Compose, загрузка данных и smoke-тесты |

В PR из ветки этого репозитория workflow **Backend** запускает Scalafmt и
Scalafix, затем `make generate-api`. Бот фиксирует форматирование Scala и
обновление контракта с типами отдельными коммитами и отправляет их одним
push в исходную ветку PR. Если изменений нет или ветка уже обновилась,
бот пропускает push. Перед продолжением работы подтяните коммиты бота
через `git pull --ff-only`.

Для PR из форков, запусков от Dependabot, ручных запусков и push в `dev`
или `main` CI только проверяет форматирование и актуальность файлов.
Если GitHub запросит подтверждение [повторных проверок после автокоммита](https://docs.github.com/en/actions/how-tos/write-workflows/choose-when-workflows-run/trigger-a-workflow#triggering-a-workflow-from-a-workflow),
нажмите **Approve workflows to run** в PR.

Оба фронтенда используют [общие шаги](../.github/workflows/frontend-build.yml).
Изменение `packages/` запускает обе веб-проверки. Для `packages/api-client/`
и `contracts/` дополнительно проверяется бэкенд. CI не публикует сборки
и не развёртывает приложения.

### Синхронизация с Codelab

После каждого push в `dev` или `main` на GitHub [Sync to Codelab](../.github/workflows/sync-codelab.yml)
отправляет текущую вершину этой ветки в одноимённую ветку
[проекта на Codelab](https://codelab.tpu.ru/andreevegor/project-tpu-ru).
Синхронизация работает только в сторону Codelab. Другие ветки, теги и удаления
она не переносит. Если в Codelab есть отдельные коммиты, push завершится
ошибкой. Сначала сверьте историю и перенесите нужные изменения в GitHub.

Для записи нужен секрет `CODELAB_TOKEN` в окружении GitHub Actions `codelab`.
Доступ к окружению ограничьте ветками `dev` и `main`. Используйте проектный
токен Codelab с областью доступа `write_repository` и ролью, которой разрешена
запись в защищённую `main`. До истечения срока действия токена обновите секрет.

Для повторной синхронизации откройте **Actions → Sync to Codelab → Run workflow**
и выберите `dev` или `main`. Ручной запуск станет доступен после включения
workflow в основную ветку `main`.

## Общие пакеты

| Пакет | Что использовать |
| --- | --- |
| [@tpu/api-client](../packages/api-client/src/index.ts) | Типы `paths`, `components`, `operations` и общие методы для пользователей и авторизации |
| [@tpu/ui](../packages/ui/src/index.ts) | React-компоненты с общим поведением, например `TextSkeleton` |
| [@tpu/eslint-config](../packages/eslint-config/index.js) | Общие правила, которые расширяют конфигурации приложений |

Импортируйте пакет по имени из его публичной точки входа. Приложения передают
в `createUserClient` собственные экземпляры Axios и наборы адресов. Так сохраняются
настройки cookie, обновления сессии и сериализации параметров. Преобразования
ответов API для экранов остаются в [витрине](../apps/frontend-main/src/entities/user/lib/mappers.ts)
и [админке](../apps/frontend-admin/src/entities/user/lib/mappers.ts).

Добавляйте зависимость в конкретное приложение через
`pnpm --filter @tpu/frontend-main add <пакет>` или
`pnpm --filter @tpu/frontend-admin add <пакет>`. Для локальных пакетов
используйте `workspace:*`. Фиксируйте изменённый манифест вместе с корневым
`pnpm-lock.yaml`.

## Изменение API

Сверьте [метод и условия доступа](api.md). При изменении ответа,
общего для обоих интерфейсов, пройдите [путь до экранов](integration.md#как-изменить-поле-в-обоих-приложениях).

1. Измените [маршрут Tapir](../apps/backend/src/main/scala/ru/tpu/project/http/routes)
   и модели запроса, ответа или ошибки. Для нового маршрута проверьте подключение
   в профилях бэкенда и список публичных либо защищённых эндпоинтов
   в [GenerateOpenApi](../apps/backend/src/main/scala/ru/tpu/project/app/run/GenerateOpenApi.scala).
2. Выполните `make generate-api`. Сначала sbt обновит
   [контракт OpenAPI](../contracts/openapi.yaml), затем `openapi-typescript`
   сгенерирует [схему TypeScript](../packages/api-client/src/schema.ts).
   Оба файла генерируются. Исправляйте расхождения в описании маршрута.
3. Проверьте изменения через `git diff -- contracts/openapi.yaml packages/api-client/src/schema.ts`.
   Сверьте обязательность полей, HTTP-статусы и формат ошибок. Обновите
   затронутые типы и запросы в обоих клиентах. В схеме пути указаны без
   префикса окружения, например `paths['/users']`.
4. Добавьте сгенерированные файлы к правкам API. Если пропустить этот шаг
   во внутреннем PR, [CI обновит файлы](#проверки-github-actions) отдельным коммитом.
   Для проверки воспроизводимости запустите `make check-api` после добавления
   проверенных изменений в индекс Git или на чистом коммите. Команда заново
   генерирует файлы и сравнивает результат с индексом. Ожидаемые изменения,
   ещё не добавленные в индекс, тоже дадут ненулевой код возврата.

На локальном стенде [Scalar](http://localhost:8082) читает контракт из репозитория.
Проверьте также сам запрос к работающему API через оба прокси Vite.

## История Git

Бэкенд вошёл в монорепозиторий на коммите `7ae910ac`,
[витрина](https://github.com/Mys2018/ProjectShowcaseTPU) — на `b47bcb22`.
Из истории [админки](https://github.com/Mys2018/ProjectShowcaseTPUAdmin) убраны
архивы и копии спецификации API. Исходному `2a9d967d` соответствует `474dce3b`
в очищенной истории. Бэкенд, инфраструктура и контракт перенесены в коммите
`735a7fdf`. Коммит `1ee146e3` объединил три истории и заменил сабмодули
каталогами `apps/frontend-main/` и `apps/frontend-admin/`.

Чтобы проследить изменения конкретного файла, укажите его путь на выбранной
ревизии. В исходных репозиториях фронтендов `package.json` лежал в корне.

```bash
git log --first-parent --oneline
git log --follow -- apps/backend/build.sbt
git log --follow b47bcb22 -- package.json
git log --follow 474dce3b -- package.json
```

При первом включении монорепозитория в `dev` используйте merge с сохранением
родителей или fast-forward. Squash и rebase могут разорвать связь с историей.
