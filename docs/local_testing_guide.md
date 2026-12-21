# Руководство по локальному тестированию API бэкенда

Для первого запуска нужны Git, Python 3 и Docker Compose с поддержкой `up --wait`.
Из корня репозитория выполните

```bash
git submodule update --init --recursive frontend-main frontend-admin
python3 dev-local/local-stand.py init
python3 dev-local/local-stand.py config
python3 dev-local/local-stand.py start
python3 dev-local/local-stand.py seed
python3 dev-local/local-stand.py smoke
```

Откройте [витрину](http://localhost:5173/login) или [админку](http://localhost:5174)
и выберите аккаунт. Витрина и админка используют общие cookie. Для остановки
запустите `python3 dev-local/local-stand.py stop`. Тома с данными сохранятся.

`init` создаёт `dev-local/.env` с двумя случайными ключами, сохраняя уже
существующий файл. Для локального входа не требуются ключи ТПУ.
Порты опубликованы только на `127.0.0.1`, поскольку на стенде доступны
тестовые аккаунты с правами администратора и прямой доступ к БД через DbGate.
Порты задавайте в оболочке или флагами CLI из раздела 1.1.

Последняя миграция этой ветки — `V14__project_update_proposals.sql`.
Если в томе применена другая V14, Flyway остановит запуск при проверке истории.
Для запуска с чистой БД укажите новое имя проекта через `--project` во всех
командах стенда. Данные прежнего проекта останутся в его томах.

---

## 1. Архитектура локального окружения

Локальный стек разворачивается через Docker Compose из каталога `dev-local/`:

* **Backend (`http://localhost:8080`)** работает в контейнере `backend`. При изменении исходников sbt-revolver (`~reStart`) пересобирает проект и перезапускает `ru.tpu.project.app.run.local.Main`. CORS разрешает локальные адреса на любом порту.
* **PostgreSQL**: Контейнер compose-сервиса `postgres` (по умолчанию `tpu-local-dev-postgres-1`). Порт 5432 в этом compose НЕ публикуется на хост (у сервиса только `expose`): изнутри compose-сети сервис доступен как `postgres:5432`; с хоста подключайтесь через `docker compose exec` (см. ниже) или через DbGate (`http://localhost:8081`).
* **DbGate (`http://localhost:8081`)**: Веб-интерфейс для работы с БД.

> [!IMPORTANT]
> Все маршруты бэкенда монтируются с префиксом `/api` (например, `http://localhost:8080/api/users/me`, а не `http://localhost:8080/users/me`).

Параметры подключения к БД берутся из `dev-local/.env` (шаблон конфигурации: `dev-local/.env.example`).

Подключение через CLI (PowerShell / Bash):

```bash
docker compose -f dev-local/compose.yml exec postgres psql -U docker -d mydb
```

Если стек поднят под другим именем проекта (`COMPOSE_PROJECT_NAME`), укажите ту же переменную перед командой (для `exec` достаточно одного имени проекта):

```bash
COMPOSE_PROJECT_NAME=tpu-acceptance \
  docker compose -f dev-local/compose.yml exec postgres psql -U docker -d mydb
```

> [!IMPORTANT]
> Каталоги хоста внутрь контейнера `postgres` не смонтированы: запуск SQL-файла
> с хоста через `psql -f` невозможен. Подавайте SQL через stdin (флаг `-T` у
> `compose exec` при подаче через stdin обязателен):
>
> ```bash
> docker compose -f dev-local/compose.yml exec -T postgres psql -U docker -d mydb \
>   -v ON_ERROR_STOP=1 -At < "$COUNTS_SQL"
> # либо: ... psql -U docker -d mydb -f - < "$COUNTS_SQL"
> ```
>
> Копировать SQL-файл (и тем более секреты) в контейнер не нужно.

### 1.1. Полный стек с витриной и админкой (Docker Compose)

Перед первым запуском из корня репозитория загрузите обе клиентские части.

```bash
git submodule update --init --recursive frontend-main frontend-admin
```

После запуска стенда откройте [админку](http://localhost:5174) и на странице
локального OAuth выберите «Администратор» (`local-admin`). Витрина и админка
на `localhost` используют общие cookie, поэтому смена аккаунта затронет обе.

| Сервис | URL (по умолчанию) | Назначение |
| --- | --- | --- |
| backend | `http://localhost:8080` | Scala API (префикс `/api`) |
| frontend | `http://localhost:5173` | Витрина (Vite dev-сервер, тот же origin, что и `/api`) |
| admin | `http://localhost:5174` | Админка (Vite dev-сервер, тот же origin, что и `/api`) |
| oauth-stub | `http://localhost:8083` | Страница выбора локального OAuth-аккаунта (`/authorize`), проверка живости `/healthz` |
| dbgate | `http://localhost:8081` | Админка БД |
| scalar | `http://localhost:8082` | Сваггер по `openapi.yaml` |

Compose запускает в `sentence-transformer` одну модель `cointegrated/rubert-tiny2`.
Она возвращает векторы размерности 312 для PostgreSQL и Meilisearch. Бэкенд
передаёт в запросе `sentence-transformers/all-mpnet-base-v2` из `InfinityConfig`.
При одной загруженной модели Infinity использует её независимо от имени в запросе.

Сервис доступен только внутри Compose. Бэкенд ждёт успешной проверки
`curl -fsS http://localhost:7997/health` (`condition: service_healthy`). Порт
Infinity открывается только после полной загрузки модели — холодный старт занимает
минуты (под QEMU-эмуляцией amd64 на arm64 healthy наблюдался на ~12-й минуте;
окно healthcheck — 20m), и backend в это время ещё не поднимается.

Порты хоста параметризуются переменными окружения (значения по умолчанию
`8080` / `5173` / `5174` / `8083` / `8081` / `8082`):

```bash
BACKEND_PORT=8080 FRONTEND_PORT=5173 ADMIN_PORT=5174 DBGATE_PORT=8081 SCALAR_PORT=8082 OAUTH_STUB_PORT=8083
```

Те же семь переменных (`COMPOSE_PROJECT_NAME` и шесть портов) читает и CLI
`dev-local/local-stand.py` — приоритет настроек: CLI-опция > env > default (см.
«Основной workflow: `python3 dev-local/local-stand.py`» ниже).

Контейнеру порт frontend'а всегда маппится как `FRONTEND_PORT:5173`, а сам
Vite слушает 5173 внутри сети (override-конфигурация).
Порт oauth-stub
маппится как `OAUTH_STUB_PORT:8000`, и той же переменной формируется
URL авторизации на фронтенде — если 8083 занят, правьте только
`OAUTH_STUB_PORT`.

**Контракт frontend'а:**

* приложение работает с API **same-origin**: `VITE_API_BASE_URL=/api`
  (задаётся контейнеру в `compose.yml`);
* вход через OAuth: compose дополнительно задаёт контейнеру
  `VITE_OAUTH_AUTHORIZE_URL=http://localhost:${OAUTH_STUB_PORT:-8083}/authorize`
  и `VITE_TPU_OAUTH_CLIENT_ID=local-showcase` (флоу — в разделе 3);
* запросы вида `/api/**` Vite проксирует на backend
  (`http://backend:8080`) без rewrite — путь `/api` сохраняется;
* override-конфигурация Vite: `dev-local/vite.config.local.ts` монтируется
  read-only поверх `/app/vite.config.ts` (замещает его только внутри
  контейнера) — исходный `frontend-main/vite.config.ts` (подмодуль) не изменяется;
* исходники подмодуля монтируются напрямую в рабочий каталог Vite `/app`
  (bind из `../frontend-main`): правки `frontend-main/**` на хосте видны в контейнере и
  подхватываются HMR без пересоздания контейнера; на Docker Desktop/macOS
  события ФС не транслируются в bind, поэтому watcher включён в polling-режиме
  (`server.watch.usePolling` в `vite.config.local.ts`);
* зависимости ставятся строго по `package-lock.json` (`npm ci` при каждом
  старте контейнера, том `tpu-local-dev_frontend-node-modules` перекрывает
  `node_modules` внутри bind'а и отделён от node_modules хоста — первый
  запуск занимает ~2 минуты).

**Контракт admin:** подмодуль `frontend-admin` (ветка `develop`) монтируется в отдельный Vite-контейнер
с `dev-local/vite.config.admin.local.ts` (внутренний порт 5174, polling HMR и
proxy `/api` → `http://backend:8080` без rewrite). `ADMIN_PORT` задаёт host-порт
(по умолчанию 5174), `VITE_API_BASE_URL=/api` и auth endpoint-переменные
`VITE_REF_*`, `VITE_OAUTH_AUTHORIZE_URL` и `VITE_TPU_OAUTH_CLIENT_ID=local-showcase`
передаются в `compose.yml`; `admin-node-modules` — отдельный volume.

**Основной workflow: `python3 dev-local/local-stand.py`** — единый CLI настроек и
lifecycle стека (только stdlib, shell не используется): оборачивает docker
compose (эффективное имя проекта и `-f dev-local/compose.yml` всегда в
команде) и делегирует seed/smoke существующим скриптам. Работает из любого
cwd — пути определяются от расположения самого файла. Его настройки — те же
`--project`/порты, что описаны выше (таблица ниже). Команды:

| Команда | Действие |
| --- | --- |
| `init` | Создаёт локальный `.env` из шаблона, если его ещё нет |
| `start` | `docker compose up -d --build --wait` дожидается миграций, API, OAuth и обоих Vite |
| `stop` | `docker compose down` — **никогда** не с `-v`: локальные данные (том БД, sbt-кэш) не удаляются |
| `restart` | `stop`, затем `start`; при ошибке `stop` `start` не запускается, код возврата `stop` сохраняется |
| `status` | `docker compose ps` |
| `logs [--follow] [SERVICE ...]` | `docker compose logs`; `--follow` передаёт флаг `-f`, сервисы — positional-аргументы в порядке следования |
| `config` | печатает эффективные настройки (сводка ниже), затем валидирует конфиг `docker compose config --quiet` — его код возврата сохраняется; секреты и содержимое `.env` не печатаются |
| `seed` | делегирует `dev-local/scripts/seed.py --compose-project <project>` (раздел 2); код возврата скрипта — passthrough |
| `smoke` | сверяет три порта с выбранным Compose-проектом и передаёт URL скрипту `dev-local/scripts/smoke.py` |

Сводка `config` при дефолтных настройках:

```text
project: tpu-local-dev
frontend-port: 5173
admin-port: 5174
backend-port: 8080
dbgate-port: 8081
scalar-port: 8082
oauth-stub-port: 8083
frontend-url: http://localhost:5173
admin-url: http://localhost:5174
backend-url: http://localhost:8080
oauth-stub-url: http://localhost:8083
```

Настройки (приоритет: **CLI-опция > env > default**) задаются глобальными
опциями — **строго до команды** (опция/команда после слова команды — ошибка
аргументов, код возврата 2):

| Опция | env | Default |
| --- | --- | --- |
| `--project NAME` | `COMPOSE_PROJECT_NAME` | `tpu-local-dev` |
| `--frontend-port N` | `FRONTEND_PORT` | 5173 |
| `--admin-port N` | `ADMIN_PORT` | 5174 |
| `--backend-port N` | `BACKEND_PORT` | 8080 |
| `--dbgate-port N` | `DBGATE_PORT` | 8081 |
| `--scalar-port N` | `SCALAR_PORT` | 8082 |
| `--oauth-stub-port N` | `OAUTH_STUB_PORT` | 8083 |

Порты должны различаться и лежать в диапазоне 1..65535, невалидное CLI- или env-значение завершает
работу с ненулевым кодом до любого docker/seed/smoke-вызова. Эффективные имя
проекта и порты передаются через окружение (с наследованием остального
`os.environ`) во все subprocess: docker compose, `seed.py`, `smoke.py`.

```bash
# На холодном старте backend начнёт сборку после прогрева Infinity.
# На ARM под эмуляцией первый запуск может занять десятки минут.
python3 dev-local/local-stand.py start

python3 dev-local/local-stand.py status        # состояние контейнеров
python3 dev-local/local-stand.py config        # сводка настроек + валидация compose config
python3 dev-local/local-stand.py logs backend frontend admin oauth-stub
python3 dev-local/local-stand.py seed          # тестовые данные (раздел 2)
python3 dev-local/local-stand.py smoke         # smoke-проверка (ниже)
python3 dev-local/local-stand.py stop          # down без -v: данные БД и sbt-кэш сохраняются
python3 dev-local/local-stand.py restart       # stop → start
```

**Прямые compose-команды (эквиваленты `local-stand.py`):** каждую операцию можно
выполнить и напрямую — CLI лишь добавляет `--project-name` и `-f
dev-local/compose.yml` к каждой команде и прокидывает эффективные настройки
в env:

```bash
docker compose -f dev-local/compose.yml up -d --build --wait   # = local-stand.py start
docker compose -f dev-local/compose.yml ps              # = local-stand.py status
docker compose -f dev-local/compose.yml logs -f backend frontend admin oauth-stub  # = local-stand.py logs --follow backend frontend admin oauth-stub
docker compose -f dev-local/compose.yml down            # = local-stand.py stop

# Полного сброса (данные БД и sbt-кэш будут потеряны) у local-stand.py stop нет — только вручную:
docker compose -f dev-local/compose.yml down -v
```

Имена контейнеров начинаются с `tpu-local-dev-` (задано `name:` в
`compose.yml`). Если на машине уже запущен стек `dev-local` из другого
рабочего дерева, запускайте этот стек под отдельным именем проекта и на
других портах — имена проекта (`--project` / `COMPOSE_PROJECT_NAME`) и
порты полностью независимы:

```bash
python3 dev-local/local-stand.py --project tpu-acceptance \
  --frontend-port 5273 --admin-port 5274 --backend-port 8280 --dbgate-port 8281 \
  --scalar-port 8282 --oauth-stub-port 2883 start

# эквивалент напрямую через compose (local-stand.py прокидывает эти же значения в
# env своим subprocess — вручную они нужны только прямому вызову):
COMPOSE_PROJECT_NAME=tpu-acceptance \
FRONTEND_PORT=5273 ADMIN_PORT=5274 BACKEND_PORT=8280 DBGATE_PORT=8281 SCALAR_PORT=8282 \
OAUTH_STUB_PORT=2883 \
  docker compose -f dev-local/compose.yml up -d --build --wait
```

> Нельзя запускать этот стек под именем проекта `dev-local`, когда
> существующий стек `dev-local` запущен: compose посчитает их одним проектом
> и попытается пересоздать существующие контейнеры (для `local-stand.py` это
> значит не передавать `--project dev-local` в такой ситуации).

**Smoke-проверка стека** (`dev-local/scripts/smoke.py`, только стандартная
библиотека Python): проверяет `GET /api/tags` на backend'е, HTML-каркас
frontend'а и сквозной путь `GET /api/tags` через Vite proxy, а также HTML
админки и её сквозной `GET /api/tags`. Шестая проверка запрашивает
`GET /api/projects?status=Recruiting&limit=100` через витрину и ждёт появления
`XnOVKCvP`, `aVJb9TQK` и `AtR2Wn3l` со статусом `Recruiting` у каждого.
При первом заполнении стенда поиск может быть пустым до расчёта векторов.
Если за время ожидания проекты не появились, проверьте расчёт и индексацию
по разделу 4.3 и повторите `smoke`.

Команда `local-stand.py smoke` сначала сверяет порты витрины, админки и
бэкенда с публикациями на `127.0.0.1` через `docker compose port`. Если
сервис не запущен или порт принадлежит другому проекту, проверка завершится
с ошибкой до первого HTTP-запроса. Укажите то же имя проекта и порты,
что и при запуске.

```bash
python3 dev-local/local-stand.py smoke
# для второго стека на других портах и под другим именем:
python3 dev-local/local-stand.py --project tpu-acceptance \
  --frontend-port 5273 --admin-port 5274 --backend-port 8280 smoke
```

При прямом запуске `smoke.py` проверяются только URL без сверки с Compose.
Аргументы имеют приоритет над переменными окружения.

```bash
# по умолчанию: frontend 5173, admin 5174 и backend 8080
python3 dev-local/scripts/smoke.py

# со своими URL (переменные окружения или аргументы; аргументы приоритетнее)
FRONTEND_URL=http://localhost:5273 ADMIN_URL=http://localhost:5274 BACKEND_URL=http://localhost:8280 \
  python3 dev-local/scripts/smoke.py
# либо
python3 dev-local/scripts/smoke.py --frontend-url http://localhost:5273 \
  --backend-url http://localhost:8280 --admin-url http://localhost:5274
```

По умолчанию скрипт делает до 150 попыток для поиска проектов и до 40
для каждой из остальных проверок. Пауза между попытками — 2 секунды
(`--retry-delay`), таймаут одного запроса — 10 секунд (`--timeout`).
При прямом запуске `--retries` задаёт единое число попыток для всех проверок.

При ручной настройке `dev-local/.env` задайте независимые ключи
`TOKENS_SECRET_KEY` и `TOKENS_ENCRYPTION_KEY` в Base64 по 32 случайных байта.
Compose задаёт `PUBLIC_BASE_URL=http://127.0.0.1:<BACKEND_PORT>`, поэтому URL
из `POST /api/files/upload` проходит проверку при установке аватара. Оба Vite
игнорируют файлы `.env` подмодулей и получают переменные из Compose. Контейнер
backend использует свой каталог `target` и том для `/app/uploads`. Если нужны
файлы из прежнего каталога `uploads/`, они остаются на хосте.

**Обновление админки**

```bash
git -C frontend-admin fetch origin develop
git -C frontend-admin checkout --detach origin/develop
git add frontend-admin
docker compose -f dev-local/compose.yml restart admin
```

При правках в `frontend-admin/src` Vite обновляет страницу автоматически. Перезапуск
нужен при изменении `package-lock.json`, чтобы повторно выполнить `npm ci`.

**Обновление витрины**

```bash
git -C frontend-main fetch origin
git -C frontend-main checkout --detach 84cd2d4   # текущий фикс: 84cd2d4
git add frontend-main                             # перезакрепить gitlink (без коммита)
```

Исходники нового коммита попадают в контейнер через тот же bind — копировать
ничего не нужно. Пока `package-lock.json` не изменился, правки `frontend-main/**`
на хосте Vite подхватывает HMR'ом без пересоздания контейнера. Если gitlink
переведён на коммит с другим lockfile или зависимостями, пересоздайте
контейнер frontend, чтобы `npm ci` переустановил зависимости:

```bash
docker compose -f dev-local/compose.yml restart frontend
```

Статическая проверка и сборка на хосте: `cd frontend-main && npm run check &&
npm run build` (замечание:
на закреплённом коммите `84cd2d4` `npm run check` падает на 459 известных
lint-ошибках `fsd/*`; `type-check` и `npm run build` проходят).

---

## 2. Тестовые данные: сид-скрипт `dev-local/scripts/seed.py`

При первой инициализации БД таблица пользователей пуста. Вместо ручных
`INSERT` используйте сид-скрипт: одним запуском он заполняет пользователей,
каталоги и проекты данными из снимка `dev-local/seed/source-data.json` и
безопасен для повторных прогонов.

### 2.1. Запуск seed

Предусловия:

* стек поднят (раздел 1.1) и backend полностью стартовал: он применяет
  миграции Flyway (`V1..V14`) при запуске, а seed берёт id ролей, курсов,
  школ, типов проектов и статусов подзапросами из catalog-таблиц миграций;
* Docker CLI доступен в `PATH`.

Основной способ — через `local-stand.py`, который сам передаёт эффективное имя
проекта: CLI `--project` > `COMPOSE_PROJECT_NAME` > `tpu-local-dev`. Итог
тот же, что и при прямом запуске с наследованием `COMPOSE_PROJECT_NAME`
(`local-stand.py seed` всегда передаёт `--compose-project`, разрешённый из той же
цепочки настроек):

```bash
python3 dev-local/local-stand.py seed        # работает из любого cwd
```

Прямой запуск (эквивалент для дефолтного проекта), из корня worktree:

```bash
python3 dev-local/scripts/seed.py
```

Опции прямого запуска:

* `--compose-project NAME` — добавляет `--project-name NAME` к команде
  compose (для стека, поднятого под собственным именем; перекрывает
  переменную окружения `COMPOSE_PROJECT_NAME`);
* `--snapshot PATH` — путь к альтернативному снимку данных (по умолчанию
  `dev-local/seed/source-data.json`).

Скрипт использует только стандартную библиотеку Python и не запускает и не
останавливает Docker-stack. Сгенерированный SQL доставляется в БД через

```bash
docker compose -f dev-local/compose.yml exec -T postgres psql -U docker -d mydb -v ON_ERROR_STOP=1
```

(`COMPOSE_PROJECT_NAME` наследуется из окружения автоматически) и
выполняется **одной транзакцией**: любое нарушение ограничений — полный
откат, в БД ничего не останется. Успешный вывод:

```text
seed: 8 аккаунтов, 8 проектов, 95 upsert-вставок, today=2026-11-10, одна транзакция ON_ERROR_STOP.
seed: транзакция применена.
```

### 2.2. Что сидируется

* **8 локальных аккаунтов** (таблица в 2.3) с ролями из `user_roles_catalog`
  (миграция V2) и анкетой студента;
* **каталоги**: 1 группа тегов с 7 тегами; 7 типов проектных ролей; 55
  навыков; 6 платформ в 3 категориях (`Repository` / `TaskTracker` /
  `OtherPlatforms`); 3 партнёра. Вместо загрузки внешних изображений браузер показывает инициалы партнёров;
* **8 проектов** (таблица в 2.4): исходные ID снимка, названия/описания,
  PRD-блоки по типу (`Study` / `Case` / `Real`), аудитории, проектные роли с
  навыками, теги, ссылки на платформы;
* **чекпоинты** объединены в три непересекающихся периода по три этапа.
  В `checkpoint_items` девять записей с относительными датами (2.5).

Seed не пишет в auth/сессии/финансы (сессии, oauth-сессии, кошельки и
баллы), проверяет email аккаунта, владельца проекта и принадлежность роли до записи.
Конфликт отменяет всю транзакцию. Для повторного прогона используйте отдельный
проект Compose. Seed обновляет записи с идентификаторами из снимка.

### 2.3. Локальные аккаунты (8)

Коды аккаунтов — единый контракт трёх сторон: сид-скрипта, `MockAPIClient`
бэкенда (только локальная сборка, раздел 3) и страницы oauth-stub. Email
сид-аккаунтов — `<code>@local.test`; `first_name` всегда «Локальный»,
`last_name` — обозначение роли; bio — «Локальный тестовый аккаунт витрины
проектов ТПУ: <роль>».

| Код (`code`) | `user_id` | Email (seed = после входа) | Роли (имена из `user_roles_catalog`) | Сид-профиль (last_name) |
| --- | --- | --- | --- | --- |
| `local-admin` | 1 | `local-admin@local.test` | Admin, Mentor | Администратор |
| `local-student` | 2 | `local-student@local.test` | Default, Student | Студент |
| `local-mentor` | 3 | `local-mentor@local.test` | Default, Mentor | Ментор — владелец всех 8 проектов |
| `local-moderator` | 4 | `local-moderator@local.test` | Default, Moderator | Модератор |
| `local-teacher` | 5 | `local-teacher@local.test` | Default, Teacher | Преподаватель |
| `local-curator` | 6 | `local-curator@local.test` | Default, Curator | Куратор |
| `local-user` | 7 | `local-user@local.test` | Default | Пользователь |
| `local-roop` | 8 | `local-roop@local.test` | Default, Roop | Рооп |

Порядок `role_id` в каталоге ролей миграции V2: 1 Admin, 2 Curator,
3 Default, 4 Mentor, 5 Moderator, 6 Roop, 7 Student, 8 Teacher.

Особые поля: только у `local-student` (курс «2», школа «ИШИТР», группа
`ЛТ-401`) создаются записи `user_student_details` и `user_roles_schools`;
остальные аккаунты студентами не являются.

> [!NOTE]
> При входе через `POST /api/auth/login` (раздел 3) backend обновляет
> профиль пользователя данными локального мока API ТПУ. Email стабилен:
> мок возвращает ровно сидовый формат `<code>@local.test`, поэтому email
> после входа совпадает с сидовым (таблица выше), и повторный seed не нужен
> для его восстановления. bio сохраняется — обновление профиля из мока его
> не передаёт. Фамилии в моке совпадают с таблицей выше.

### 2.4. Проекты (8): фильтрация 11 → 8

Seed открывает набор на три проекта. При старте бэкенда и в полночь UTC
`AdvanceProjectStatusJob` переводит проект из `Recruiting` в
`RecruitmentCompleted`, если наступила дата первого чекпоинта.
Поэтому у всех трёх проектов первый срок наступает через 7 дней после seed.

Источник снимка — сохранённые без токенов ответы публичного API витрины
`https://tpu.community.design/dev/api` (список проектов и каталоги). Из 11
исходных проектов в снимок отобраны ровно 8: исключены мусорные `TTDozS0F`,
`jHlo8v9v` и дублирующий `BZ_20GAU` (оставлен более полный `mIADnl56`). У
отобранных 8 сохранены исходные ID, названия, типы, роли и навыки,
PRD и ссылки. Владелец заменён на локального ментора (`user_id` 3), места
команд очищены от реальных пользователей, `isLikedByMe` = false,
`isPromoted` = false.

Валидатор seed при каждом запуске отклоняет снимок (код возврата 2,
`seed: snapshot не принят`), если в нём: project id вне этого контракта;
расхождение type/status/смещений чекпоинтов по id; абсолютные даты
(`YYYY-MM-DD` — допустимы только смещения); production user id, email и
имена; подстроки секретов (`token`, `cookie`, `bearer`, `eyJ`, …). См.
Ошибку 8 в разделе 6.

| Период | Статус и проекты | Завершение набора | Старт работ | Защита |
| --- | --- | ---: | ---: | ---: |
| `seed_completed_1` | Completed — `mIADnl56`, `We3JC08b` | −90 | −60 | −45 |
| `seed_progress_01` | InProgress — `j-9xik6V`, `GICejsH1` | −40 | −15 | +5 |
| `seed_upcoming_01` | Recruiting — `XnOVKCvP`, `aVJb9TQK`, `AtR2Wn3l`. Pending — `y4LZHC84` | +7 | +12 | +35 |

### 2.5. Относительные даты

В таблице указаны сдвиги в днях относительно даты запуска seed (`date.today()`).
Для уже начавшихся периодов дата создания проекта предшествует первому
чекпоинту на сутки. Для будущего периода это день запуска seed.
В обоих случаях время создания — 12:00 UTC.

### 2.6. Идемпотентность и повторные прогоны

* Повторный запуск сохраняет ID аккаунтов, проектов и наборов чекпоинтов.
  Скрипт восстанавливает названия этапов из снимка и пересчитывает даты.
  Один набор этапов относится ко всем проектам своего периода.
* При переходе со старого seed скрипт переносит восемь проектов на общие
  наборы. Удаляются только прежние наборы этих проектов без оставшихся ссылок.
  Если новые периоды пересекаются с посторонними или общий набор используется
  сторонним проектом, транзакция откатывается. Для проверки на чистых данных
  запустите отдельный проект по инструкции ниже.
* Уже назначенные роли пользователей сохраняются. Основной тег хранится
  отдельно от списка дополнительных тегов. Seed убирает его дубликаты
  только у проектов снимка. Изменения текста и навыков этих проектов
  помечают векторы для повторного расчёта.

### 2.7. Изолированные повторные прогоны

Повторный запуск в том же стеке безопасен (проверка — 4.2). Для второй
копии стека на той же машине (свой `--project`/`COMPOSE_PROJECT_NAME` и
порты — раздел 1.1) seed адресуется в её postgres по имени compose-проекта:

```bash
python3 dev-local/local-stand.py --project tpu-acceptance \
  --frontend-port 5273 --admin-port 5274 --backend-port 8280 --dbgate-port 8281 \
  --scalar-port 8282 --oauth-stub-port 2883 start

# после полного старта backend (миграции применены) — те же глобальные опции:
python3 dev-local/local-stand.py --project tpu-acceptance seed

# эквивалент напрямую через compose/env:
COMPOSE_PROJECT_NAME=tpu-acceptance \
FRONTEND_PORT=5273 ADMIN_PORT=5274 BACKEND_PORT=8280 DBGATE_PORT=8281 SCALAR_PORT=8282 \
OAUTH_STUB_PORT=2883 \
  docker compose -f dev-local/compose.yml up -d --build --wait
# после полного старта backend (миграции применены):
python3 dev-local/scripts/seed.py --compose-project tpu-acceptance
```

Сброс данных: `docker compose -f dev-local/compose.yml down -v` удаляет том
БД (это делает только прямой compose: `local-stand.py stop` — `down` без `-v`,
локальные данные всегда сохраняются); после следующего `up` /
`local-stand.py start` миграции применяются при старте backend, затем снова
выполняется seed. Для изолированной копии под чужими данными не
используйте `-v`.

---

## 3. Авторизация: локальный OAuth-логин (8 ролевых аккаунтов)

В локальном профиле запуска (`ru.tpu.project.app.run.local`) клиент API
университета заменён `MockAPIClient`'ом: эндпоинт логина принимает только 8
кодов из таблицы 2.3, и каждый код логинит строго своего пользователя
(`user_id` 1..8) с ролями сид-аккаунта. Логин с неизвестным кодом даёт
`AUTH_FAILED` (502) — Ошибка 10; prod/dev-wiring не затрагивается. Ручная
генерация JWT из прежней версии руководства не используется: токены выдаёт
реальный login-эндпоинт.

Перед входом выполните `local-stand.py seed`. Локальная синхронизация профиля
при входе и в фоновом задании требует совпадения ID и email с существующей
записью. Если запись отсутствует или ID занят другим пользователем, вход
вернёт `409 LOCAL_ACCOUNT_MISMATCH`. Проверьте проект Compose и результат
seed. При конфликте используйте отдельный стенд, чтобы сохранить данные.

### 3.1. OAuth-стаб (страница выбора аккаунта)

* Сервис `oauth-stub` (`dev-local/oauth-stub`, stdlib Python) поднимается
  compose'ом: порт хоста `OAUTH_STUB_PORT` (по умолчанию 8083), порт
  контейнера фиксированный 8000.
* **URL**: `http://localhost:8083/authorize` — страница выбора аккаунта;
  `http://localhost:8083/healthz` → `200 {"status":"ok"}`.
* `/authorize` валидирует параметры запроса: `client_id` =
  `local-showcase`, `response_type` = `code`, непустой `state`, наличие
  `code_challenge` и `code_challenge_method=S256`, `redirect_uri` — абсолютный http(s) URL на
  loopback-хост (`localhost` / `127.0.0.1` / `[::1]`); нарушение —
  JSON-ошибка 400. Дубли параметров запрещены. Выбор аккаунта делает **302** на `redirect_uri` с
  `?code=<код>&state=<исходный state>`.
* Фронтенд строит PKCE-флоу сам: при нажатии входа он генерирует
  `code_verifier` (64 символа, хранится в `sessionStorage`) и `state`,
  считает `code_challenge` (S256) и ведёт браузер на
  `VITE_OAUTH_AUTHORIZE_URL`
  (`http://localhost:${OAUTH_STUB_PORT:-8083}/authorize`) с
  `client_id=local-showcase` и `redirect_uri=<origin фронта>`. На обратном
  вызове фронт сверяет `state` и вызывает `POST /api/auth/login`.

### 3.2. Логин через API (curl) — получение кук

```bash
curl -s -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"code": "local-admin", "codeVerifier": "local-dev-verifier"}' \
  -c cookies.txt
```

* Оба строковых поля обязательны. Пропущенное поле даёт `400 INVALID_REQUEST`.
  Локальный мок ищет аккаунт по точному значению `code`. Пустой или незнакомый
  код даёт `502 AUTH_FAILED`. Значение `codeVerifier` мок не проверяет.
* При успехе backend возвращает HTTP 200 и две cookie, `accessToken` и
  `refreshToken`. Локальный профиль использует `HttpOnly; SameSite=Lax; Path=/`
  без `Secure`, чтобы вход работал по HTTP. У refresh cookie срок 31 день.
* Локальный провайдер явно задаёт **`Path=/`** при создании и удалении обеих
  cookie. Без `Path` браузер берёт default-path из URI входа
  (`/api/auth`) — куки не отправляются на `/api/users/me`, и
  browser-логин даёт 403 при живой сессии.
* `accessToken` — JWT **HS256**: `sub` — строковый `user_id` (например,
  `"1"`), `iat`, `exp = iat + 3600` (1 час); секрет подписи —
  `TOKENS_SECRET_KEY` из `dev-local/.env`. `refreshToken` — случайный
  opaque-токен, привязанный к сессии в БД.

### 3.3. Куки в запросах, обновление, выход

* Дальнейшие запросы — с cookie-jar:
  `curl -b cookies.txt http://localhost:8080/api/users/me`.
* `GET /api/auth/status` — текущий пользователь (требует куку):
  `{"userID": 1}`.
* `POST /api/auth/refresh` — обновление обеих кук по `refreshToken` (403
  `INVALID_COOKIE` — куки нет или невалидна; 403 `SESSION_NOT_FOUND` или
  `SESSION_EXPIRED` при отозванной или истёкшей сессии).
* `POST /api/auth/logout` — отзыв сессии и очистка кук.

### 3.4. Роли и права

`GET /api/users/me` возвращает `capabilities` — агрегат прав по всем ролям
пользователя (полный реестр —
`core/domain/user/roles/UserCapability.scala`). Ориентиры: `Mentor` даёт
`CanCreateProjects` и `CanManageOwnProjects`, но без `Admin`/`Moderator`
ментор не может редактировать роли, чекпоинты и теги проекта (Ошибка 7);
модерация проектов — у `Moderator` и `Admin`. Доступ к жалобам
(`CanManageUserComplaints`) есть только у `local-moderator`. Поэтому для
`local-admin` виджет жалоб в админке показывает прочерк, API возвращает 403.
Для теста от другой личности повторно
залогиньтесь другим кодом из таблицы 2.3: код всегда указывает на одного и
того же пользователя.

---

## 4. Проверка сидированных данных

### 4.1. SQL-проверка

```bash
docker compose -f dev-local/compose.yml exec -T postgres psql -U docker -d mydb -tA <<'SQL'
SELECT 'users',            count(*) FROM users;             -- 8
SELECT 'user_roles',       count(*) FROM user_roles;        -- 15
SELECT 'projects',         count(*) FROM projects;          -- 8
SELECT 'project_roles',    count(*) FROM project_roles;     -- 30
SELECT 'checkpoints',      count(*) FROM checkpoints;       -- 3
SELECT 'checkpoint_items', count(*) FROM checkpoint_items;  -- 9
SELECT 'tags',             count(*) FROM tags;              -- 7
SELECT 'skills',           count(*) FROM skills;            -- 55
SQL
```

Роли аккаунтов — сгруппированный запрос (результат построчно соответствует
таблице 2.3: у `local-user` одна роль, у остальных по две):

```sql
SELECT u.user_id, string_agg(r.role_name, ', ' ORDER BY r.role_name) AS roles
FROM users u
JOIN user_roles ur ON ur.user_id = u.user_id
JOIN user_roles_catalog r ON r.role_id = ur.role_id
GROUP BY u.user_id ORDER BY u.user_id;
```

### 4.2. Идемпотентность повторным прогоном

```bash
python3 dev-local/local-stand.py seed                  # второй прогон
docker compose -f dev-local/compose.yml exec -T postgres psql -U docker -d mydb -tAc \
  "SELECT count(*) FROM projects"                # 8 — не изменилось
```

После прогона в другой день: `SELECT min(deadline), max(deadline) FROM
checkpoint_items` — границы сместились к новому «сегодня», все количества
те же (раздел 2.6).

### 4.3. API-проверка

* Вход `local-admin` (3.2) → `GET /api/users/me` — `userId: 1`, роли
  `Admin` и `Mentor` (пример в 5.2); `GET /api/auth/status` —
  `{"userID": 1}`.
* Каталоги наполнились: `GET /api/tags`, `GET /api/platforms` и т. п.
* Проекты — после seed обязателен гейт эмбеддингов. `UpdateVectorsJob`
  проверяет устаревшие векторы при старте и через 15 секунд после каждого
  прохода. Задание сохраняет векторы в PostgreSQL и отправляет проекты
  в Meilisearch. Пока векторы рассчитываются, Meilisearch может отклонить
  пакет документов без векторов, и поиск на новом стенде останется пустым.
  Под QEMU расчёт для 8 проектов (16 текстов) занял около 131 секунды.
  Таймаут локального HTTP-клиента Ember для запросов к Infinity — 10 минут.
  Дождитесь расчёта и индексации в пределах этого времени.
  Критерии гейта:
  * SQL: `project_vectors = 8` и `outdated = 0` (команда — в Ошибке 11);
  * роль-контракт поиска (`ProjectService.searchProjects`): без куки (и под любой
    ролью без `CanSearchAnyProjects` — есть она только у Admin и Moderator)
    `GET /api/projects?limit=100` → `"total": 7` и 7 уникальных хитов: `Pending`
    (`y4LZHC84`) скрыт, остаются только публичные статусы
    (`Recruiting`/`RecruitmentCompleted`/`InProgress`/`Completed`), явный
    `?status=Pending` без capability — 403 `INSUFFICIENT_PERMISSIONS`;
  * после входа admin (3.2) тот же запрос с cookie-jar (`-b cookies.txt`) →
    `"total": 8` (8 уникальных хитов, включая `y4LZHC84`);
  * `GET /api/projects/<id>` → `200 OK` (`checkpoints_id` — валидный
    NanoId[16], 2.6).
  `total: 0` приёмку НЕ проходит — это не «индекс прогревается»: см. Ошибку 11.
  Ждать `"total": 8` до admin-входа не нужно: анонимный `"total": 7` — норма
  домена. Лог `SyncProjectSearchJob: indexed 8 projects` успеха не подтверждает —
  джоба не дожидается приёма батча Meili. Обновление проекта — раздел 5.3.

---

## 5. Примеры проверки эндпоинтов

### 5.1. Публичный эндпоинт (Public)

Проверка доступности сервера и маршрутизации без авторизации:

```bash
curl -i http://localhost:8080/api/sprints/current
```

**Ожидаемый ответ:**

```http
HTTP/1.1 200 OK
Content-Type: application/json

[]
```

---

### 5.2. Защищенный эндпоинт (Authed): получение профиля текущего пользователя

Вход и запрос с кукой из jar (раздел 3.2):

```bash
curl -s -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"code": "local-admin", "codeVerifier": "local-dev-verifier"}' \
  -c cookies.txt

curl -si -b cookies.txt http://localhost:8080/api/users/me
```

**Ожидаемый ответ (сразу после логина; email совпадает с сидовым,
остальное — сидовые значения):**

```http
HTTP/1.1 200 OK
Content-Type: application/json

{
  "userId": 1,
  "email": "local-admin@local.test",
  "capabilities": ["CanManageOwnProjects", "CanCreateProjects", "CanPromoteProject", ...],
  "roles": { "Admin": {}, "Mentor": {} },
  "meta": {
    "firstName": "Локальный",
    "lastName": "Администратор",
    "bio": "Локальный тестовый аккаунт витрины проектов ТПУ: администратор."
  }
}
```

Без куки — `403 AUTHORIZATION_FAILED` (Ошибка 1); пользователь из токена
отсутствует в БД — `422` (Ошибка 2).

---

### 5.3. Защищенный эндпоинт: частичное обновление проекта

Обновление **только заголовка** проекта (остальные поля не передаются и
остаются нетронутыми). Кука должна принадлежать владельцу проекта
(`local-mentor`, `user_id` 3). Даже администратору запрещено изменять
чужой проект этим методом.

```bash
curl -s -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"code":"local-mentor","codeVerifier":"local-dev-verifier"}' -c cookies.txt
curl -si -X PATCH http://localhost:8080/api/projects/j-9xik6V \
  -H "Content-Type: application/json" \
  -b cookies.txt \
  -d '{
    "type": "Study",
    "title": "Новый заголовок проекта через Patch API"
  }'
```

Ожидаемый ответ — `200 OK`: в объекте ответа и в PostgreSQL обновится
только `title`, а описание, теги, чекпоинты и детали сохранят прежние
значения.

---

## 6. Решение частых ошибок (Troubleshooting)

### Ошибка 1: `403 Forbidden` (`AUTHORIZATION_FAILED`)

* **Причина:**
  1. Не передана куки `accessToken`: не выполнен вход (раздел 3.2) или
     cookie-jar не подан (`-b cookies.txt`).
  2. Токен подписан не тем секретом (не совпадает с `TOKENS_SECRET_KEY`
     из `dev-local/.env`).
  3. Истёк срок годности токена (`exp` — 1 час после логина).
* **Решение:** Залогиньтесь заново (3.2) и работайте через cookie-jar; при
  истечении access-токена — `POST /api/auth/refresh`.

---

### Ошибка 2: `422 Unprocessable Content` (`USER_NOT_FOUND`)

* **Причина:** Кука расшифрована, но пользователя с данным ID (claim `sub`)
  нет в базе данных (БД пересоздана после логина или seed не выполнялся).
* **Решение:** Выполните seed (раздел 2) и заново пройдите логин — код из
  таблицы 2.3 всегда указывает на существующего пользователя.

> [!NOTE]
> В архитектуре проекта согласно соглашениям Tapir ошибка `AppError.NotFound` транслируется в HTTP-статус **422 Unprocessable Entity**, а не 404.

---

### Ошибка 3: `500 Internal Server Error` (`requirement failed: Invalid NanoId: ...`)

* **Причина:** Домен читает идентификаторы строгого формата: `NanoId.isValid`
  требует ровно N символов алфавита `[0-9a-zA-Z_-]` (`NanoId.unsafe` в
  `core/domain/common/id/NanoId.scala`; чтение сидированных проектов —
  `infra/repository/ProjectDoobie.scala` и `CheckpointDoobie.scala`). Seed
  совместим с этим контрактом: его `checkpoints_id` — NanoId[16] (2.6),
  поэтому на сидированных данных ошибка не возникает. Она означает ручные
  вставки со значениями не той длины или с символами вне алфавита в
  `checkpoints.checkpoints_id`, `checkpoint_items.checkpoints_id` или
  `projects.checkpoint_id` — чтение такого проекта падает с 500.
* **Решение:** Приведите ручные идентификаторы к правилам ниже либо
  удалите такие строки и выполните seed заново (повторный прогон безопасен,
  2.6).
* **Правила длины NanoID** (для любых ручных данных, чтобы не воспроизвести
  ошибку): `ProjectId` — **8** символов; `ProjectPartnerId` — **8**;
  `ProjectTagId`, `TagGroupId`, `CheckpointsId`, `ProjectRoleId`,
  `SkillId` — **16**; алфавит `[0-9a-zA-Z_-]`.

---

### Ошибка 4: `500 Internal Server Error` (`IllegalStateException: Project ... has no partner!`)

* **Причина:** При загрузке проекта Doobie пытается разрешить партнера. Если в таблице `projects` указан `real_partner_id`, но соответствующей записи нет в `project_partners`, маппинг выбрасывает исключение.
* **Решение:** Seed создаёт всех трёх партнёров автоматически. Для ручных данных создайте партнера в таблице `project_partners` перед привязкой его к проекту:

  ```sql
  INSERT INTO project_partners (partner_id, name) VALUES ('part0001', 'Партнер ТПУ');
  ```

---

### Ошибка 5: `400 Bad Request` (`expected " got '\'`) при вызове через PowerShell

* **Причина:** PowerShell парсит экранированные кавычки `\"` внутри строки `-d "{...}"` нестандартным образом.
* **Решение:**
  1. Либо использовать синтаксис остановки парсинга `--%`:

     ```powershell
     curl.exe --% -i -X PATCH -H "Content-Type: application/json" -b "accessToken=..." -d "{\"type\":\"Study\"}" http://localhost:8080/api/...
     ```

  2. Либо сохранять JSON во временный файл и передавать через `-d @payload.json`.
  3. Либо отправлять запросы через Python-скрипт (`urllib.request` / `requests`) или HTTP-клиенты (Postman / Bruno / VSCode REST Client).

---

### Ошибка 6: `400 Bad Request` (`String length ... is not in range [100, 500]`)

* **Причина:** Валидаторы Tapir строго проверяют ограничения доменных типов `SafeString[Min, Max]`:
  * `title`: от 35 до 100 символов.
  * `description`: от 100 до 500 символов.
* **Решение:** Убедитесь, что передаваемый текст удовлетворяет ограничениям по длине (заголовки и описания сид-проектов им соответствуют).

---

### Ошибка 7: `403 Forbidden` (`FORBIDDEN_EDIT_FIELD: Mentors are not allowed to edit roles...`)

* **Причина:** В домене действует бизнес-правило: если у пользователя есть роль `Mentor`, но **нет** роли `Admin` или `Moderator`, ему запрещено редактировать роли, чекпоинты и теги проекта.
* **Решение:** Используйте аккаунт владельца проекта с ролью `Admin` или `Moderator` и правом редактирования собственных проектов.

---

### Ошибка 8: `seed: snapshot не принят: ...` (код возврата 2)

* **Причина:** Валидатор seed отклонил снимок: project id вне контракта 2.4,
  расхождение type/status/offsets, абсолютные даты (`YYYY-MM-DD`),
  production-значения или запрещённые подстроки.
* **Решение:** Не редактируйте `dev-local/seed/source-data.json` под
  произвольные данные — контракт фиксирован (2.4). Для экспериментов
  скопируйте снимок и укажите свой файл:
  `python3 dev-local/scripts/seed.py --snapshot <путь>`.

---

### Ошибка 9: `seed: docker/cli не найден в PATH` или `seed: psql завершился с кодом N; откат транзакции`

* **Причина:** Docker CLI недоступен; стек не поднят; backend ещё не
  применял миграции (catalog-таблиц нет — seed-запросы по именам ролей /
  курсов / школ / типов / статусов падают с FK-ошибкой); стек под другим
  именем compose-проекта.
* **Решение:** Дождитесь полного старта backend (миграции Flyway в логах:
  `python3 dev-local/local-stand.py logs --follow backend` — эквивалент
  `docker compose -f dev-local/compose.yml logs -f backend`) и повторите
  seed (`python3 dev-local/local-stand.py seed` — имя проекта берётся из
  `--project`/`COMPOSE_PROJECT_NAME`; при прямом запуске `seed.py` для
  чужого имени проекта добавьте `--compose-project NAME` или задайте
  `COMPOSE_PROJECT_NAME`). Повторный запуск безопасен: транзакция
  откатилась целиком (раздел 2.6).

---

### Ошибка 10: `502 Bad Gateway` (`AUTH_FAILED: Unknown local login code`) при `POST /api/auth/login`

* **Причина:** `code` не входит в 8 локальных кодов — `MockAPIClient`
  логинит только их (локальный контракт, не баг).
* **Решение:** Используйте коды `local-*` из таблицы 2.3 (на странице
  oauth-stub отдаются ровно те же 8 аккаунтов).

---

### Ошибка 11: `GET /api/projects` → `total: 0` при 8 сидированных проектах в БД

* Проверьте `logs backend meilisearch` на ошибки индексирования и
  `INFINITY_TIMEOUT`. Задание синхронизации отправляет документы раз в минуту.
  Строка `indexed 8 projects` подтверждает отправку, за ней ещё может последовать
  асинхронный отказ Meilisearch. Если список пуст, проверьте наличие документов
  и векторов независимо друг от друга.

  ```bash
  docker compose -f dev-local/compose.yml exec -T postgres psql -U docker \
    -d mydb -v ON_ERROR_STOP=1 -At \
    -c "SELECT 'project_vectors', count(*) FROM projects WHERE tags_vector IS NOT NULL AND text_vector IS NOT NULL" \
    -c "SELECT 'outdated', count(*) FROM projects WHERE vectors_outdated"
  # ожидание: project_vectors|8 и outdated|0

  curl -s 'http://localhost:8080/api/projects?limit=100'
  # анонимно: "total": 7; Pending y4LZHC84 скрыт без CanSearchAnyProjects — норма

  curl -s -b cookies.txt 'http://localhost:8080/api/projects?limit=100'
  # admin (вход 3.2): "total": 8, 8 уникальных хитов, включая Pending y4LZHC84
  ```

  (при переопределённых портах воспроизводите точную конфигурацию запуска
  стека: через `local-stand.py` — те же глобальные опции `--project`/`--backend-port`,
  1.1; для прямого compose — те же `COMPOSE_PROJECT_NAME` / `BACKEND_PORT`,
  1.1.) Если `total: 0` не уходит: в `python3 dev-local/local-stand.py status`
  (или `docker compose ps`) контейнер `sentence-transformer` должен быть
  `(healthy)` (гейт `service_healthy`; холодная загрузка модели — в окне
  `start_period: 20m`, под QEMU-эмуляцией healthy наблюдался на ~12-й
  минуте), далее `python3 dev-local/local-stand.py logs backend meilisearch`
  (или `docker compose logs backend meilisearch`) по причинам выше.
  Контроль «под кукой admin API отдаёт 8 проектов (вкл. Pending)» обязателен
  для acceptance; анонимный `"total": 7` до входа — контракт домена, а не
  недостающие данные; `total: 0` — провал, а не «прогрев».
