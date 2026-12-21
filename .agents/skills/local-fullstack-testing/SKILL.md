---
name: local-fullstack-testing
description: "Локальный стенд: CLI, seed, smoke, role-login."
version: 0.3.10
platforms: [linux, macos]
---

# Локальное fullstack-тестирование (frontend + backend)

Project-local skill репозитория «Витрина проектов ТПУ» (ветка разработки локального
frontend). Проверяет, что локальный fullstack-стек собирается, стартует и по-настоящему
работает: статические проверки frontend, компиляция и тесты backend, стек-CLI
`python3 dev-local/local-stand.py` (единая точка lifecycle, настроек, seed и smoke — только
stdlib) над одним Compose-стеком `dev-local/compose.yml` (девять сервисов, включая
`admin` (подмодуль `frontend-admin` на ветке `develop`) и OAuth-заглушку `oauth-stub`), где сервисы `frontend` и `admin` сами поднимают Vite с
override-конфигом `dev-local/vite.config.local.ts` (backend и frontend стартуют одной
командой `local-stand.py start` = `up -d --build --wait`), затем **обязательный** сеанс local-seed
через `python3 dev-local/local-stand.py seed` (делегирует `dev-local/scripts/seed.py`;
идемпотентные данные: 8 аккаунтов,
8 проектов, каталоги), HTTP-smoke `python3 dev-local/local-stand.py smoke` (делегирует
`dev-local/scripts/smoke.py`: direct backend,
HTML frontend/admin, сквозные proxy `/api`), **обязательный** embeddings-гейт
после seed (SQL `project_vectors=8`/`outdated=0`; API по роли: без куки
`"total": 7` — 7 публичных проектов без скрытого `Pending`, `"total": 8`
только под кукой Admin/Moderator (`CanSearchAnyProjects`) после логина;
`total: 0` приёмку НЕ проходит), негативные HTTP-контролы и **обязательный**
browser role-login acceptance: реальный вход под ролью Admin и Student через OAuth-стаб
с подтверждением идентичности по `GET /api/users/me` и проверкой отсутствия дублей
после повторных прогонов seed. Хостовый dev-сервер frontend не запускается: Vite живёт
только в Compose-сервисе. Skill хранится в `<root>/.agents/skills` — кросс-инструментальном
каталоге, который читают совместимые агенты без привязки к конкретному vendor. Секреты
(`dev-local/.env`, ключи, cookie `accessToken`) не читать в открытую и не печатать в
чат/отчёт — только
проверять существование и использовать по необходимости; в рамках этого skill JWT/токены
вручную не генерируются и не хранятся — идентичность подтверждается реальным OAuth-входом.

## Когда применять

- Изменение затрагивает подмодули `frontend-main/` или `frontend-admin/`, Scala-бэкенд или `dev-local/`
  (compose, `local-stand.py`, seed, oauth-stub, scripts) и нужно подтверждение сборки и живого стека
  перед передачей работы.
- Задача затрагивает seed-данные, пользователей/роли или OAuth-логин — нужна проверка
  admin/student-входа и идемпотентности seed.
- Нужен regression-прогон до/после правок (сверка с baseline-счётчиками, см. Шаги 1–2, 7).
- Нужен acceptance-вердикт «пройден / не пройден» по живому стеку с реальными входами
  под ролями, а не только «сервисы отвечают 200».

Не применять для production-стека и реального деплоя: production-конфигурация прокси в
`frontend-main/vite.config.ts` Compose-стеком не используется и критерием этого skill не является.

## Предпосылки

- Docker с `docker compose` v2; JDK и `sbt` в корне репо. Node на хосте для запуска стека
  не нужен: сервис `frontend` ставит зависимости (`npm ci`) и запускает Vite внутри контейнера.
- На первом запуске инициализируйте подмодули командой
  `git submodule update --init --recursive frontend-main frontend-admin`. Если `dev-local/.env`
  отсутствует, выполните `python3 dev-local/local-stand.py init`. Команда создаёт
  файл с независимыми случайными ключами, сохраняя уже существующий файл.
  Локальный профиль использует MockAPIClient и не требует секретов ТПУ.
  Вход до seed или с занятым ID при другом email вернёт `409 LOCAL_ACCOUNT_MISMATCH`.
- Единый стек-CLI lifecycle/настроек — `python3 dev-local/local-stand.py` (только stdlib;
  корень репозитория и путь compose.yml определяются от `__file__` скрипта — работает
  из любого cwd; секреты и содержимое `.env` не читаются и не печатаются):

  ```bash
  python3 dev-local/local-stand.py [ГЛОБАЛЬНЫЕ-ОПЦИИ] <COMMAND> [ARGS]
  ```

  Глобальные опции строго **до** команды, сокращения не допускаются
  (argparse `allow_abbrev=False`); приоритет настройки: **CLI-опция > env > default**:

  | Опция | Env | Default |
  |-------|-----|---------|
  | `--project NAME` | `COMPOSE_PROJECT_NAME` | `tpu-local-dev` |
  | `--frontend-port N` | `FRONTEND_PORT` | `5173` |
  | `--admin-port N` | `ADMIN_PORT` | `5174` |
  | `--backend-port N` | `BACKEND_PORT` | `8080` |
  | `--dbgate-port N` | `DBGATE_PORT` | `8081` |
  | `--scalar-port N` | `SCALAR_PORT` | `8082` |
  | `--oauth-stub-port N` | `OAUTH_STUB_PORT` | `8083` |

  Команды: `start` = `up -d --build --wait`; `stop` = `down` (никогда не добавляет
  `-v/--volumes` — данные не сносит); `restart` = stop, затем start (при ошибке
  stop start не запускается); `status` = `ps`; `logs [--follow] [SERVICE ...]` —
  SERVICE имена сервисов compose в порядке аргументов; `config` — печатает сводку
  настроек (project, шесть портов, frontend/admin/backend/oauth-stub URL) и выполняет
  `docker compose config --quiet`, сохраняя его код возврата; `seed` — делегирует
  `dev-local/scripts/seed.py --compose-project <project>`; `smoke` сверяет порты
  frontend, backend и admin через `docker compose port` для выбранного проекта,
  затем запускает `dev-local/scripts/smoke.py` с проверенными URL на 127.0.0.1.
  Коды возврата: passthrough от subprocess; `2` — неверные аргументы/настройки
  (в т.ч. глобальная опция после команды и невалидный порт/env — ничего не
  запускается), `127` — исполняемый не найден, `1` — другая ошибка запуска;
  `--help` → 0. Env каждого subprocess = копия `os.environ` +
  `COMPOSE_PROJECT_NAME` + шесть порт-переменных.
- Порты параметризуемые (env-overrides в `dev-local/compose.yml`, значения по умолчанию):
  `FRONTEND_PORT=5173` (Vite), `ADMIN_PORT=5174` (admin Vite), `BACKEND_PORT=8080` (backend `/api`), `DBGATE_PORT=8081`
  (DbGate), `SCALAR_PORT=8082` (Scalar), `OAUTH_STUB_PORT=8083` (oauth-stub: `/authorize`,
  `/healthz`). Перед запуском убедиться, что нужные порты свободны или заняты только
  твоим же стеком; чужие занятые порты не освобождать — запусти свой стек на других
  портах и имени проекта (см. Ямы). Значения фиксируются на момент `up`:
  `OAUTH_STUB_PORT` и порт фронтенда запекаются в `VITE_OAUTH_AUTHORIZE_URL` контейнера
  `frontend` — смена после `up` требует `up -d frontend` (recreate).
- Эмбеддинги: сервис `sentence-transformer` (Infinity, модель
  `cointegrated/rubert-tiny2`, векторы 312-d, контракт `vector(312)`/Meili
  `userProvided`) — healthcheck `curl -fsS http://localhost:7997/health`
  внутри контейнера (`start_period: 20m`), backend стартует только по
  `service_healthy`; хостового порта нет (health видно только в
  `docker compose ps`). Холодная загрузка модели — в окне healthcheck
  20 минут (под QEMU-эмуляцией amd64 на arm64 healthy наблюдался на ~12-й
  минуте). Локальный HTTP-клиент Ember ждёт ответ Infinity до 10 минут.
  Под QEMU расчёт для 8 проектов (16 текстов) занял около 131 секунды.
  Холодная сборка sbt начинается после загрузки модели. `start` ждёт
  успешных healthcheck для PostgreSQL, Infinity, backend, обоих Vite и oauth-stub.
- Имя проекта Compose: `name: tpu-local-dev` в `dev-local/compose.yml`, можно переопределить
  через `COMPOSE_PROJECT_NAME` или глобальную опцию `--project` стек-CLI (CLI-опция
  приоритетнее). Имена контейнеров зависят от имени проекта — их не
  хардкодить: состояние и логи — через стек-CLI (`local-stand.py status`, `local-stand.py logs`),
  `exec` (в т.ч. seed-доставка psql) — через
  `docker compose --project-name <проект> -f dev-local/compose.yml exec` (на
  изолированном стеке — со своим `--project-name`).
- OAuth-контракт login-флоу (сверять при правках oauth-stub/фронтенда):
  `client_id=local-showcase` (`VITE_TPU_OAUTH_CLIENT_ID`), `redirect_uri` = origin
  фронтенда и обязан быть loopback-хостом (`localhost`, `127.0.0.1`, `::1`),
  `response_type=code`, PKCE S256 (`state` и `code_challenge` обязательны — стаб отвечает
  400 c JSON `{"error": ...}` на любое нарушение). Коды аккаунтов (`local-admin`,
  `local-student`, …) совпадают с кодами `MockAPIClient` и seed.
- Seed (`dev-local/scripts/seed.py`, только stdlib, запуск **из корня worktree**):
  `python3 dev-local/scripts/seed.py [--compose-project NAME] [--snapshot PATH]`.
  Создаёт/обновляет 8 локальных аккаунтов (user_id 1..8: 1=`local-admin` Admin+Mentor,
  2=`local-student` Student (курс 2, ИШИТР, ЛТ-401), 3=`local-mentor` Mentor — владелец
  всех проектов, 4=`local-moderator`, 5=`local-teacher`, 6=`local-curator`, 7=`local-user`
  (только Default), 8=`local-roop`), 8 проектов с тремя общими непересекающимися периодами и
  каталоги из `dev-local/seed/source-data.json`. Все даты = `date.today()` + offsets
  snapshot. Идемпотентность: стабильные seed-ID и `ON CONFLICT ... DO UPDATE` по ключам
  миграций V1..V14, одна транзакция `BEGIN..COMMIT`; массовых DELETE нет; seed не пишет
  в auth/финансовые/системные таблицы. Доставка —
  `docker compose -f dev-local/compose.yml exec -T postgres psql -U docker -d mydb -v
  ON_ERROR_STOP=1` изнутри скрипта (стек должен быть уже поднят, Шаг 3). Общее
  правило psql этого стека: каталоги хоста (включая scratch) внутрь контейнера
  `postgres` не смонтированы — SQL-файл подаётся через stdin
  (`psql ... -v ON_ERROR_STOP=1 -At < файл.sql`), а не через `psql -f <host-путь>`.

## Сводная таблица

| № | Проверка | Команда | Критерий успеха |
|---|----------|---------|-----------------|
| 1a | Статика admin | `npm run build` с workdir `<repo>/frontend-admin` | коды возврата ≤ baseline; число новых ошибок = 0 |
| 1 | Статика frontend | `npm run check`, `npm run build` с workdir `<repo>/frontend-main` | коды возврата ≤ baseline; число новых ошибок = 0 |
| 2 | Тесты backend | `sbt test` (или обоснованный `sbt Test/compile`) | коды возврата ≤ baseline; новых ошибок = 0 |
| 3 | Валидация и запуск стека | `python3 dev-local/local-stand.py config`, затем `start`, `status`, `logs backend frontend oauth-stub`, healthz-`curl` | exit 0 у stack-команд (`config` сохраняет код `compose config --quiet`); Up для всех девяти сервисов, включая `admin` и `oauth-stub` |
| 4 | Обязательный seed + идемпотентность | `python3 dev-local/local-stand.py seed`, два прогона, счётчики строк psql | Оба прогона завершаются с кодом 0. Счётчики и список email совпадают. На свежем стеке ожидаются `users_local=8`, `projects=8`, `seed_roles=15`, `checkpoint_items=9` |
| 5 | HTTP smoke + негативные контролы + embeddings-гейт | `python3 dev-local/local-stand.py smoke`; curl-контролы 403/логин-негатив/стаб-негатив; SQL `project_vectors`/`outdated`; `GET /api/projects?limit=100` | exit 0; шесть строк `[PASS]`; негативы подтверждены; `project_vectors=8`, `outdated=0`; API по роли: аноним `"total": 7` (без Pending), под кукой admin `"total": 8`; `total: 0` = провал |
| 6 | Browser role-login acceptance | `browser_exec(..., local=true)` | явный вердикт ПРОЙДЕН/НЕ ПРОЙДЕН: admin `userId=1` roles∋`Admin` (same-origin API `total=8`, вкл. Pending), student `userId=2` roles∋`Student` (`total=7`, seeded-карточки видны) |
| 7 | Regression-прогон | повтор Шагов 1–2, 4, 5 после browser-входов | ни один счётчик не вырос; diff seed-счётчиков снова пуст |

## Процедура

Пути репо-относительные; всё через инструмент `terminal`; критерии каждого шага
обязательны к записи. Lifecycle/seed/smoke/config идут через стек-CLI
`python3 dev-local/local-stand.py` (сводка эффективных настроек — вывод `local-stand.py config`);
при переопределённых настройках используй те же значения во всех командах стека
(глобальные опции `local-stand.py` строго до команды, `--project-name` в прямых
`docker compose`-командах, browser-URL). Промежуточные артефакты
(файлы счётчиков seed) пиши только в scratch вне репозитория
(`${TMPDIR:-$HOME/.cache}/tpu-local-fullstack/...`).

### Шаг 0. Фиксация исходного состояния

```bash
git rev-parse HEAD && git status --short --branch && git submodule status frontend-main frontend-admin
ls dev-local/.env 2>/dev/null || echo 'MISSING dev-local/.env'
python3 dev-local/local-stand.py status   # какие сервисы уже работают (и не чужой ли это стек)
```

Критерий: записаны HEAD/ветка, флаг наличия `.env`, какие сервисы уже работают.
Если `.env` нет, выполните `init` (см. Предпосылки). Если стек уже поднят кем-то другим
(то же имя проекта или занятые порты) — не перезапускать и не глушить его без
подтверждения; при необходимости запусти свой стек изолированно (см. Ямы). Seed и
`exec`-команды направлять только в свой стек — `exec` в чужой проект равносилен записи
в чужие данные.

### Шаг 1. Статические проверки frontend (workdir <repo>/frontend-main)

```text
terminal(command="npm run check", workdir="<repo>/frontend-main")   # = type-check (tsc) + eslint
terminal(command="npm run build", workdir="<repo>/frontend-main")   # = tsc -b && vite build
```

Из корня репозитория эти команды frontend-пакета не относятся ни к чему —
workdir `<repo>/frontend-main` обязателен для обеих.

Критерий: `npm run check` — число eslint-ошибок не выросло; `npm run build` — exit 0
(предупреждение о chunk >500 kB — не провал). На исходной версии фронтенда
`npm run check` выдаёт 459 ошибок ESLint, а type-check и `npm run build` проходят.
Проверяйте рост числа ошибок и появление новых типов ошибок.

### Шаг 2. Тесты backend

Запустите тесты из корня репозитория.

```bash
sbt test   # timeout 1800
```

Быстрая итерация — только **с обоснованием** (правишь компиляцию/сборку и уже запускал
`sbt test` на этом этапе задачи):

```bash
sbt Test/compile   # timeout 600
```

Запишите код возврата и сравните ошибки с результатом до изменений.
Любая новая ошибка компиляции или падение ранее работавшего теста — регрессия.

### Шаг 3. Валидация и запуск compose-стека (backend, frontend, admin, oauth-stub)

```bash
python3 dev-local/local-stand.py config    # сводка настроек + docker compose config --quiet (exit 0 — ОК)
python3 dev-local/local-stand.py start     # = up -d --build --wait; сначала загружается модель, затем запускается sbt и Vite
python3 dev-local/local-stand.py status    # = docker compose ps
python3 dev-local/local-stand.py logs backend frontend oauth-stub   # при длинной истории: ... | tail -n 100
curl -sf "http://localhost:${OAUTH_STUB_PORT:-8083}/healthz"   # {"status":"ok"}
curl -sf -o /dev/null -w '%{http_code}\n' "http://localhost:${BACKEND_PORT:-8080}/api/sprints/current"   # 200
```

`local-stand.py start` всегда вызывает compose с `-d --build`: он собирает образы
(`db.dockerfile`, `frontend.dockerfile`,
`oauth-stub/Dockerfile`, `admin.dockerfile`) и поднимает backend, frontend, admin и oauth-stub за один прогон;
правки compose/dockerfile/override-конфига без rebuild не применяются.

В логах frontend дождаться строки запуска Vite (`ready` / вывод URL): сервис frontend
при холодном старте сначала делает `npm ci`, это занимает время; smoke Шага 5 умеет
дожидаться (у `dev-local/scripts/smoke.py` есть `--retries`/`--retry-delay`; `local-stand.py
smoke` их не передаёт — при затяжном старте вызвать скрипт напрямую).

Критерий: `python3 dev-local/local-stand.py status` — статус Up (не Restarting/Exited)
у всех девяти сервисов: `postgres`, `dbgate`, `meilisearch`, `sentence-transformer`,
`backend`, `scalar`, **`oauth-stub`**, **`frontend`**, **`admin`**; `/healthz` oauth-stub отвечает
`{"status":"ok"}`; в `logs backend frontend` нет фатальных ошибок старта
(Flyway-миграции backend отработали, `npm ci` frontend завершился). Если сервис не Up —
диагностировать по `python3 dev-local/local-stand.py logs <имя-сервиса>`.
`sentence-transformer` должен быть `(healthy)`, а не `starting`: backend стартует
только после его `service_healthy` — модель грузится до открытия порта, в окне
`start_period: 20m` (под QEMU-эмуляцией amd64 на arm64 healthy наблюдался на
~12-й минуте); холодная сборка sbt backend (~30 мин) следует за прогревом —
это ожидаемое ожидание, а не зависание. Реальная готовность API — только 200 `/api/sprints/current`.

### Шаг 4. Обязательный seed и проверка идемпотентности

Запуск без привязки к cwd (корень репозитория стек-CLI определяет от `__file__`),
стек уже поднят (Шаг 3). На дефолтном стеке — без флагов:

```bash
python3 dev-local/local-stand.py seed
```

На изолированном стеке — глобальная опция строго до команды; то же имя проекта, что
во всех compose-командах (env `COMPOSE_PROJECT_NAME` тоже работает — CLI-опция
приоритетнее; seed внутри делегируется с `--compose-project`):

```bash
python3 dev-local/local-stand.py --project "$PROJECT" seed
```

Скрипт сам валидирует snapshot (запрещённые production-ID/emails/имена, абсолютные даты),
строит SQL (одна транзакция, всё UPSERT) и доставляет его через
`docker compose ... exec -T postgres psql ... ON_ERROR_STOP=1`. Первый прогон печатает
сводку аккаунтов/проектов и завершается `seed: транзакция применена.`

Идемпотентность — обязательный контрол: выгрузить счётчики, перезапустить seed и
выгрузить снова; `diff` должен быть пустым. SQL-выгрузку сохранить один раз в scratch
и использовать для обоих прогонов (не дублировать руками, не подставлять
заглушки-комментарии — пустой вывод psql нельзя засчитать). На изолированном стеке
добавь к обеим psql-командам ту же привязку проекта, что и у seed
(`--project-name "$PROJECT"` или env `COMPOSE_PROJECT_NAME`).

```bash
SCRATCH="${TMPDIR:-$HOME/.cache}/tpu-local-fullstack"; mkdir -p "$SCRATCH"
cat > "$SCRATCH/seed-counts.sql" <<'SQL'
SELECT 'users_local', count(*)::text FROM users WHERE user_id BETWEEN 1 AND 8
UNION ALL SELECT 'seed_roles', count(*)::text FROM user_roles WHERE user_id BETWEEN 1 AND 8
UNION ALL SELECT 'projects', count(*)::text FROM projects
UNION ALL SELECT 'checkpoint_items', count(*)::text FROM checkpoint_items
UNION ALL SELECT 'emails', (SELECT string_agg(user_id::text || ':' || email, ',' ORDER BY user_id) FROM users WHERE user_id BETWEEN 1 AND 8);
SQL

# прогон 1: сразу после первого seed; SQL подаётся через stdin — host-путь
# ($SCRATCH/…) в контейнер postgres не смонтирован, `psql -f <host-путь>` не работает
python3 dev-local/local-stand.py seed
docker compose -f dev-local/compose.yml exec -T postgres psql -U docker -d mydb \
  -v ON_ERROR_STOP=1 -At < "$SCRATCH/seed-counts.sql" > "$SCRATCH/seed-counts-1.txt"

# прогон 2: повторный seed (тот же стек и имя проекта), выгрузка тем же файлом
python3 dev-local/local-stand.py seed
docker compose -f dev-local/compose.yml exec -T postgres psql -U docker -d mydb \
  -v ON_ERROR_STOP=1 -At < "$SCRATCH/seed-counts.sql" > "$SCRATCH/seed-counts-2.txt"

diff -u "$SCRATCH/seed-counts-1.txt" "$SCRATCH/seed-counts-2.txt"   # пусто = идемпотентно
```

На свежем изолированном стеке (volumes пусты до seed) ожидаемые значения:
`users_local=8`, `projects=8`, `seed_roles=15`, `checkpoint_items=9`, `emails=` строка
из 8 пар `user_id:local-<роль>@local.test` в порядке 1..8. На переиспользуемом стеке
жёсткие равенства не гарантированы (могут быть чужие данные) — тогда критерий только
равенство между прогонами. Отклонение от ожиданий на свежем стеке — фиксировать как
блокер, «дочищать» SQL вручную нельзя.

Критерий: оба прогона `seed.py` — exit 0; `diff` счётчиков пусто; ожидания свежего
стека подтверждены или отклонение зафиксировано. Seed использует стабильные ID и UPSERT,
убирает дубли основного тега и устаревшие этапы набора у `XnOVKCvP` и `aVJb9TQK`.
Если diff непуст, проверка не пройдена. Не исправляйте БД вручную.

### Шаг 5. HTTP-smoke (direct backend, HTML frontend/admin, сквозные proxy) + негативные контролы

Целевой контракт прокси (фиксируется перед интерпретацией): frontend запускается
с `dev-local/vite.config.local.ts`, где proxy `'/api'` целится в
`http://backend:8080` без rewrite — путь `/api` сохраняется. Оба браузерных
приложения работают same-origin (`VITE_API_BASE_URL=/api`). Admin использует
`dev-local/vite.config.admin.local.ts` с тем же proxy и внутренним портом 5174.
Production-файлы `frontend-main/vite.config.ts` и `frontend-admin/vite.config.ts` в стеке не
участвуют и критерием не считаются.

```bash
python3 dev-local/local-stand.py smoke   # по умолчанию frontend 5173, admin 5174 и backend 8080
```

При переопределённых портах — глобальные опции строго до команды
(env `FRONTEND_PORT`/`ADMIN_PORT`/`BACKEND_PORT` стек-CLI тоже читает; CLI-опция приоритетнее):

```bash
python3 dev-local/local-stand.py --project tpu-acceptance --frontend-port 5273 --admin-port 5274 --backend-port 8280 smoke
```

(`local-stand.py smoke` передаёт скрипту `--frontend-url/--backend-url/--admin-url` из эффективных
портов; собственные флаги `smoke.py` — `--frontend-url/--backend-url/--admin-url/--timeout/
--retries/--retry-delay` — для нестандартных проверок, вызов напрямую.)

Скрипт (только stdlib Python, без зависимостей, `.env` не читает) с ретраями проверяет:
1) `GET /api/tags` прямо на backend → 200 JSON-список (после seed каталоги заполнены);
2) `GET /` на frontend → 200 HTML-каркас; 3) `GET /api/tags` сквозь Vite-proxy →
200 JSON-список; 4) `GET /` на admin → 200 HTML с `Витрина проектов ТПУ — Панель управления`;
5) `GET /api/tags` через admin proxy → 200 JSON-список от локального backend.
6) `GET /api/projects?status=Recruiting&limit=100` через frontend proxy → 200.
В выдаче у `XnOVKCvP`, `aVJb9TQK` и `AtR2Wn3l` должен быть статус `Recruiting`.
По умолчанию для поиска проектов предусмотрено до 150 попыток, для остальных
проверок — до 40, с паузой 2 секунды. Если поиск ещё пуст, проверьте расчёт
векторов и индексацию по инструкции ниже и повторите `smoke`.
Критерий: код возврата 0, шесть строк `[PASS]`;
вывод записать в отчёт.

Обязательные негативные контролы (без них smoke не засчитан; токены/JWT вручную
не генерировать — идентичность проверяется настоящим входом в Шаге 6):

```bash
# 1) без cookie accessToken вход запрещён:
curl -s -o /dev/null -w '%{http_code}\n' "http://localhost:${BACKEND_PORT:-8080}/api/users/me"   # 403 AUTHORIZATION_FAILED
# 2) login с неизвестным кодом аккаунта:
curl -s -X POST -H 'Content-Type: application/json' \
  -d '{"code":"local-hacker","codeVerifier":"negative"}' \
  "http://localhost:${BACKEND_PORT:-8080}/api/auth/login"   # не-2xx; ErrorPayload.code=AUTH_FAILED
# 3) стаб: неизвестный account code:
curl -s "http://localhost:${OAUTH_STUB_PORT:-8083}/authorize?client_id=local-showcase&redirect_uri=http%3A%2F%2Flocalhost%3A5173%2F&response_type=code&state=negative&code_challenge=negative&code_challenge_method=S256&code=local-hacker"   # 400 {"error":"unknown_code",...}
```

(`redirect_uri` в негативе №3 — любой loopback; фактический порт фронтенда значения не
имеет. В негативе №2 статус может быть 400/401/403/502 — записать фактический; ключевой
признак — не-2xx и `AUTH_FAILED` в теле.)

После seed дождитесь расчёта векторов и проверьте результаты индексации.
До завершения расчёта поиск на новом стенде может временно вернуть `total: 0`.

```bash
# 1) векторы посчитаны и не устарели (печатает project_vectors|8, outdated|0):
docker compose -f dev-local/compose.yml exec -T postgres psql -U docker -d mydb \
  -v ON_ERROR_STOP=1 -At \
  -c "SELECT 'project_vectors', count(*) FROM projects WHERE tags_vector IS NOT NULL AND text_vector IS NOT NULL" \
  -c "SELECT 'outdated', count(*) FROM projects WHERE vectors_outdated"
# 2) анонимный API: 7 публичных сид-проектов; Pending y4LZHC84 скрыт без
#    CanSearchAnyProjects (есть только у ролей Admin и Moderator):
curl -s "http://localhost:${BACKEND_PORT:-8080}/api/projects?limit=100"   # "total": 7
# 3) явный непубличный статус без capability запрещён:
curl -s -o /dev/null -w '%{http_code}\n' \
  "http://localhost:${BACKEND_PORT:-8080}/api/projects?limit=100&status=Pending"   # 403
```

Критерий: `project_vectors=8`, `outdated=0`; роль-контракт API поиска (`searchProjects`
в `core/service/project/ProjectService.scala`): аноним и все роли без
`CanSearchAnyProjects` (есть только у Admin и Moderator) видят `"total": 7` и 7
уникальных id без `Pending y4LZHC84` — сервис подставляет только публичные статусы
(`Recruiting`/`RecruitmentCompleted`/`InProgress`/`Completed`), явный непубличный
`?status=Pending` без capability даёт 403 `INSUFFICIENT_PERMISSIONS`.
`"total": 8` до логина НЕ требуется — он валиден только под кукой Admin (или
Moderator) после входа Шага 6.
`UpdateVectorsJob` запускает круги с паузой 15 секунд (первый — сразу со стартом
backend): после seed векторы доезжают в ближайшем круге. Эмбеддинг-батч
приёмки (8 проектов × 2 входа = 16 входов) измерен под QEMU-эмуляцией в
~131 с. Если через 10 минут поиск по-прежнему пуст, проверьте `logs backend`
(`INFINITY_TIMEOUT`, `UpdateVectorsJob failed: ...`) и `logs meilisearch`
(`Batch failed ... no vectors provided ...`). В `ps` сервис
`sentence-transformer` должен иметь статус `(healthy)`.
Лог `SyncProjectSearchJob: indexed 8 projects` успехом НЕ считается — джоба не
дожидается приёма батча Meili.

Критерий негативов: бизнес-запрос `/api/users/me` без cookie — 403; оба негатива +
embeddings-гейт подтверждены (`total: 0` — вердикт НЕ ПРОЙДЕН, а не «поздний прогрев»).
Помнить доменные контракты проекта: `NotFound` → HTTP **422** (не 404); авторизация —
только cookie `accessToken`, не заголовок Authorization. Значения cookie/токенов не
печатать ни при каком исходе.

### Шаг 6. Browser role-login acceptance (обязательный, явный вердикт)

Через `browser_exec(..., local=true)` (localhost должен открываться в локальной сессии
браузера). Все входы выполнять в одной и той же вкладке/контексте: PKCE-состояние
(`state`, `code_verifier`) живёт в sessionStorage вкладки, где начат вход — если браузер
перезапущен между стартом и обратным колбэком, фронтенд не распознает колбэк и вернёт
на `/login`.

**Admin-вход:**

1. Открыть `http://localhost:${FRONTEND_PORT:-5173}/login` — фронтенд сам делает
   PKCE-редирект на стаб: `http://localhost:${OAUTH_STUB_PORT:-8083}/authorize?
   client_id=local-showcase&redirect_uri=http%3A%2F%2Flocalhost%3A<FRONTEND_PORT>...
   &response_type=code&state=<rnd>&code_challenge=<rnd>&code_challenge_method=S256`.
   Проверить, что в URL стаба `redirect_uri` — loopback-origin твоего фронтенда.
2. На странице стаба должно быть 8 ссылок-аккаунтов
   (`a.account[data-code="local-admin"|"local-student"|...]` с подписями «Администратор»,
   «Студент», «Ментор», «Модератор», «Преподаватель», «Куратор», «Пользователь», «РООП»).
   Кликнуть ссылку «Администратор» (`data-code="local-admin"`).
3. Стаб отвечает 302 на `redirect_uri` с `?code=local-admin&state=...`; фронтенд
   распознаёт колбэк, обменивает `(code, codeVerifier)` через `POST /api/auth/login`
   (куку `accessToken`/`refreshToken` устанавливает backend) и переводит на главную `/`.
4. Дождаться отрисовки главной страницы. Подтвердить идентичность same-origin запросом
   на фронте: `fetch('/api/users/me')` → 200 и тело: `userId=1`, ключи `roles`
   содержат `Admin` (и `Mentor`), `email=local-admin@local.test`,
   `meta` с фамилией «Администратор».
5. Admin-фильтрация API: same-origin `fetch('/api/projects?limit=100')` → 200 и
   тело с `"total": 8` и 8 уникальными id, включая Pending `y4LZHC84` (роль `Admin`
   даёт capability `CanSearchAnyProjects`).
6. UI-доказательство: главная отрисована данными из seed (список проектов непуст,
   ожидается 8 seeded-проектов; при `"total": 0` в API — НЕ ПРОЙДЕН: embeddings-гейт
   Шага 5 не закрыт, формулировка «UI пуст из-за прогрева» не принимается), ошибок
   консоли уровня `error` нет; скриншот как доказательство.

**Student-вход (в той же вкладке):**

7. Вернуться на стаб (повторно открыть `/login` — фронтенд снова уйдёт в PKCE-редирект)
   и кликнуть «Студент» (`data-code="local-student"`). После обмена backend перезапишет
   куки нового пользователя; фронтенд сбрасывает кэш при смене идентичности. Если UI
   удерживает админскую сессию — выполнить штатный выход через UI и повторить вход.
8. Подтвердить смену идентичности: `fetch('/api/users/me')` → 200 и тело:
   `userId=2`, `roles` содержат `Student`, `email=local-student@local.test`, фамилия
   «Студент». Скриншот.
9. Student-фильтрация API: `fetch('/api/projects?limit=100')` → 200 и
   `"total": 7` без `y4LZHC84` (у `Student` нет `CanSearchAnyProjects`); seeded-
   карточки 7 публичных проектов в UI видны (напр. `XnOVKCvP`, «Умная порция»).
   Скриншот.

Вердикт формулируется явно и по факту, например: «ПРОЙДЕН: admin вошёл через стаб
(userId=1, roles⊇Admin), student вошёл (userId=2, roles⊇Student), `/api/users/me`
подтверждён для обоих, данные из `/api` отрисованы, негативные контролы Шага 5 сработали;
скриншоты приложены» либо «НЕ ПРОЙДЕН: … причина». **HTTP 200 и отсутствие ошибок сети —
не вердикт**: идентичность и роли подтверждает только тело `/api/users/me`
+ фактически выполненный вход/выход в UI. Откат входа на `/login` после клика по
аккаунту = НЕ ПРОЙДЕН (разбирать по логам `logs backend` / `logs oauth-stub` и сети
браузера). Доменные контракты: `NotFound` → 422; `roles` в ответе — map по именам
ролей, пустые роли или чужой userId — провал acceptance; фильтрация поиска по роли:
аноним/student `"total": 7` (без `Pending`), Admin/Moderator — `"total": 8`.

### Шаг 7. Regression-прогон

Перед завершением задачи повторить в том же прогоне и сравнить:

- счётчик eslint-ошибок (`npm run check`) — на baseline 459;
- код возврата и список новых ошибок `sbt test` / `sbt Test/compile`;
- HTTP-smoke `python3 dev-local/local-stand.py smoke` — exit 0;
- **seed-идемпотентность после реальных логинов**: повторный прогон
  `python3 dev-local/local-stand.py seed` + выгрузка
  счётчиков (как в Шаге 4) — `diff` с предыдущей выгрузкой пуст. Логины через
  OAuth-стаб не должны плодить дубликаты/лишние записи локальных аккаунтов
  (`MockApiClient` пишет тех же user_id 1..8).

Критерий: ни один счётчик не вырос, новых ошибок/падений нет, diff пуст; результат сведён
в отчёт (команда + код возврата + ключевая строка вывода).

## Остановка стека

Остановить **только тот стек, который запустил сам агент в этой сессии**:

```bash
python3 dev-local/local-stand.py stop
```

- `local-stand.py stop` выполняет `docker compose down` с эффективными настройками
  (приоритет CLI-опция > env > default): сверить сводку `local-stand.py config` с теми
  значениями `--project`/порт-опций (`COMPOSE_PROJECT_NAME` и все
  `FRONTEND_PORT`/`ADMIN_PORT`/`BACKEND_PORT`/`DBGATE_PORT`/`SCALAR_PORT`/`OAUTH_STUB_PORT`), с
  которыми стек поднимался `local-stand.py start`, — иначе стоп попадёт в чужой проект
  (`tpu-local-dev` по умолчанию). `stop` никогда не добавляет `-v/--volumes` —
  локальные данные не сносит.
- `down -v` (сносит volumes вместе с БД и seed-данными) — только для своего изолированного
  проекта этой сессии и только если ты сам его там поднял; стек-CLI режима с `-v` не
  имеет — только прямой `docker compose --project-name <свой-проект> -f
  dev-local/compose.yml down -v`; для общего `tpu-local-dev` —
  никогда без явного решения пользователя.
- `exec`/psql/seed-команды всегда направлять в свой стек (`--project-name` у прямых
  docker-команд — те же значения, что у `local-stand.py`; `local-stand.py seed` сам передаёт
  `--compose-project`): `exec -T postgres` в чужой проект —
  запись в чужие данные.
- Vite-процесса на хосте нет (frontend живёт в Compose) — отдельный процесс останавливать
  не нужно. Стек, поднятый до твоей работы (его сервисы и его порты), — не трогать; если
  он мешает, запросить решение у пользователя.

## Ямы

- **Не хардкодить имена контейнеров**: имя вида `<проект>-backend-1` зависит от
  `name: tpu-local-dev` / `COMPOSE_PROJECT_NAME`; `docker logs <имя>` по хардкоду —
  источник ложных «нет такого контейнера». Логи и состояние — через стек-CLI
  (`local-stand.py logs <SERVICE>`, `local-stand.py status`); `exec` (в т.ч. seed-доставка psql) —
  через `docker compose --project-name <проект> -f dev-local/compose.yml exec`.
- **Изоляция от чужих стеков**: имя проекта и порты полностью независимы. Если порт занят
  другим стеком — не глушить его, а поднять свой на других значениях, например:

  ```bash
  python3 dev-local/local-stand.py --project tpu-acceptance --frontend-port 5273 --admin-port 5274 \
    --backend-port 8280 --dbgate-port 8281 --scalar-port 8282 --oauth-stub-port 18082 \
    start
  ```

  Дальше всюду использовать те же значения: `logs`/`status`/`stop`/`config` — `local-stand.py`
  с теми же глобальными опциями (строго до команды) или тем же env
  (`COMPOSE_PROJECT_NAME`/порт-переменные); seed и smoke — `local-stand.py seed`,
  `local-stand.py smoke` с тем же набором опций; browser — `http://localhost:5273/login`
  (редирект уйдёт на `http://localhost:18082/authorize`, возврат на
  `http://localhost:5273/?code=...`).
- **Порты запекаются при `up`**: `VITE_OAUTH_AUTHORIZE_URL` (из `OAUTH_STUB_PORT`) и
  `redirect_uri` (origin фронтенда) фиксируются в контейнере `frontend` при его создании.
  Смена портов после `up` без recreate контейнера `frontend` оставит браузерный
  login-флоу на старых URL — «редирект в никуда» или 400 от стаба; целостный вариант —
  `local-stand.py restart` (down+start пересоздаёт контейнеры).
- **Глобальные опции стек-CLI — только до команды**: `local-stand.py seed --project X` — это
  код `2` (unknown option) ещё до любого subprocess, а не «seed с дефолтом»; та же
  семантика у невалидных env-портов (`FRONTEND_PORT=abc` → `2`, ничего не запуская).
  Правильная форма: `local-stand.py --project X seed`; сокращения вроде `--proj` отвергаются
  (`allow_abbrev=False`). Памятка кодов: `0` — успех (и `--help`), `2` — неверные
  аргументы/настройки, `127` — исполняемый не найден, `1` — иная ошибка запуска,
  остальные коды — passthrough subprocess.
- **PKCE в sessionStorage**: вход «не подхватился» с жалобой на колбэк (возврат на
  `/login`) почти всегда значит, что старт входа и обратный колбэк случились в разных
  браузерных контекстах/вкладках. Держать весь admin→student acceptance в одной вкладке
  одной `browser_exec`-сессии.
- **Коды аккаунтов стаба = кодам seed/MockAPIClient** (`local-admin`, `local-student`,
  …). Незнакомый код стаба отклоняет до обмена (400 `unknown_code`), backend — при обмене
  (`AUTH_FAILED`); если добавлен новый аккаунт — править `seed.py`/`MockAPIClient`
  синхронно, иначе acceptance разъедется.
- **OAuth-контракт стаба**: 400 с JSON `{"error": ...}` при
  неверном `client_id`/`response_type`/`code_challenge_method=S256`, пустом `state`/`code_challenge` или не-loopback
  `redirect_uri` — это диагностика контракта, а не «стек сломан».
- **Лжекритерии embeddings-гейта**: «сервис Up», «HTTP 200» и лог `indexed 8
  projects` ничего не доказывают — `SyncProjectSearchJob` не дожидается приёма
  батча Meili. Meilisearch может отклонить весь пакет, если в нём есть новые
  проекты без векторов.
  Единственные критерии: SQL `project_vectors=8`/`outdated=0` и API по роли —
  аноним/student `"total": 7` без `Pending` (норма, а не недостающие данные),
  Admin/Moderator `"total": 8`; `total: 0` и пустой список проектов в UI — тот же
  провал гейта, а не «задержка индексации».
- **Интервал джобы**: круги `UpdateVectorsJob` с паузой 15 секунд (первый — сразу
  при старте backend); батч приёмки из 16 входов измерен под QEMU-эмуляцией
  в ~131 с — после seed векторы пересчитаются в ближайшем круге, приёмка ждёт
  до 10 минут. Раньше срока не делать вывод «сломалось», но и после ~10 минут
  `total: 0` вердикта ПРОЙДЕН не меняет.
- При создании и удалении `accessToken` и `refreshToken` локальный провайдер
  задаёт `Path=/`. Без этого параметра браузер ограничивает область действия cookie
  путём `/api/auth`, и запрос `/api/users/me` возвращает 403 при активной сессии.
- **Same-origin 200 обманчив**, если прокси целится не в локальный backend: перед smoke
  сверить target в `dev-local/vite.config.local.ts` (`/api` → `http://backend:8080`,
  без rewrite); smoke-скрипт проверяет сквозной JSON от локального
  backend, а не только код ответа.
- Механика правок `frontend-main/**`: исходники подмодуля смонтированы прямым bind
  `../frontend-main:/app` (workdir Vite), именованный volume `frontend-node-modules`
  перекрывает `/app/node_modules`, локальный конфиг смонтирован read-only поверх
  `/app/vite.config.ts`; в `dev-local/vite.config.local.ts` включён
  `server.watch.usePolling` (macOS/Docker Desktop не транслирует события ФС хоста в bind).
  Правки `frontend-main/**` на хосте подхватываются живым HMR **без** recreate; recreate
  сервиса (`docker compose --project-name <проект> -f dev-local/compose.yml restart
  frontend`; `local-stand.py restart` — целостный, но более тяжёлый вариант) нужен только при смене
  lockfile, чтобы повторно выполнился `npm ci`.
- **Критерий живого HMR** (проверять после правок `frontend-main/**`, без recreate): убедиться,
  что существующий модуль загружен в граф Vite —
  `curl -s -o /dev/null -w '%{http_code}' "http://localhost:${FRONTEND_PORT:-5173}/src/app/App.tsx"`
  → 200; затем `touch <repo>/frontend-main/src/app/App.tsx` (изменяется только mtime — содержимое
  и git-статус не меняются) и в течение ~5 c найти в
  `python3 dev-local/local-stand.py logs frontend` событие вида
  `[vite] (client) hmr update /src/app/App.tsx`. Событие в логах при непересозданном
  контейнере — HMR подтверждён; события нет — проверять bind/usePolling в compose-схеме.
- Контракт «NotFound»: ожидай 422, а не 404 — иначе ложный провал в негативных кейсах.
- Не путать порты (при overrides — фактические значения из `ps`): `BACKEND_PORT` —
  backend API (`/api`, внутри сети `backend:8080`), `DBGATE_PORT` — DbGate,
  `SCALAR_PORT` — Scalar, `OAUTH_STUB_PORT` — стаб авторизации, `FRONTEND_PORT`/`ADMIN_PORT` — Vite;
  `/api` живёт на хостовом Vite-порте только как same-origin путь прокси.
- При включённом `-Werror` предупреждения компилятора останавливают сборку.
- `npm run check` красный на baseline (eslint 459) — не «чинить» массовым автолинтом
  без задачи, это отдельная работа; следи только за дельтой.
- **Seed**: запуск только после `up` (нужен сервис postgres) и только в свой стек;
  идемпотентность обеспечивает UPSERT по стабильным ключам. После повторного
  прогона `diff` счётчиков обязан быть пуст. Не править сгенерированный SQL руками,
  не добавлять «очистки». Даты пересчитываются от `date.today()` каждого прогона —
  различия в датах между прогонами в разных сутках ожидаемы и к дублям не относятся.
- **psql и host-пути**: `psql -f <путь на хосте>` в `docker compose exec -T postgres`
  не работает — каталог хоста (в т.ч. scratch с SQL-файлом) не смонтирован в
  контейнер postgres, psql падает «No such file or directory» и проваливает шаг без
  всякой связи с БД. SQL-файл подавай через stdin
  (`psql ... -v ON_ERROR_STOP=1 -At < file.sql` или `-f - < file.sql`) — копировать
  файл (и подавно секреты) никуда не нужно.
- Секреты: значения из `dev-local/.env` не печатать в чат, отчёт и не писать в файлы
  репозитория; `dev-local/.env` не коммитится; куки `accessToken`/`refreshToken` из
  браузера не выгружать; JWT/токены в рамках этого skill вручную не генерируются.

## Валидация этого skill

Frontmatter и границы YAML проверяются stdlib-скриптом (запуск из корня репозитория):

```bash
python3 - <<'PY'
import re, pathlib
c = pathlib.Path('.agents/skills/local-fullstack-testing/SKILL.md').read_text(encoding='utf-8')
assert c.startswith('---\n'), 'frontmatter должен начинаться с ---'
assert '\n---\n' in c, 'frontmatter должен закрываться ---'
fm_raw = c.split('---\n')[1]
assert 'name:' in fm_raw and 'description:' in fm_raw and 'version:' in fm_raw and 'platforms:' in fm_raw
d = re.search(r'description:\s*"(.+?)"', fm_raw).group(1)
assert len(d) <= 60 and d.endswith('.'), f'description {len(d)} символов'
assert 'version: 0.3.10' in fm_raw and 'platforms: [linux, macos]' in fm_raw
# нет значений секретов/токенов и machine-local путей вне репозитория;
# сканируем тело документа (до этого блока), иначе needle совпадал бы сам с собой
body = c.split('## Валидация этого skill')[0]
for needle in ('eyJ', '/Users/', 'bearer ', 'Bearer '):
    assert needle not in body, f'запрещённый фрагмент: {needle}'
# psql: SQL из файла — только через stdin; host-путь в -f запрещён
assert '< "$SCRATCH/seed-counts.sql"' in body, 'выгрузка счётчиков seed обязана подаваться через stdin'
for bad in ('-f "$SCRATCH', 'psql -f /', '-f ~'):
    assert bad not in body, f'psql -f с host-путём запрещён: {bad}'
# роль-контракт API поиска: аноним/student=7 (Pending скрыт), Admin/Moderator=8
assert 'CanSearchAnyProjects' in body, 'роль-фильтрация API поиска обязана быть описана'
assert '"total": 7' in body and '"total": 8' in body, 'контракт аноним=7/admin=8 обязан присутствовать'
assert 'y4LZHC84' in body, 'ожидание по Pending y4LZHC84 обязано присутствовать'
assert 'seed.py' in c and 'oauth-stub' in c, 'seed/role-login процедуры обязаны присутствовать'
# единый стек-CLI: lifecycle/seed/smoke/config идут через local-stand.py; команды и опции
# сверяются с парсером dev-local/local-stand.py (start/stop/restart/status/logs/config/seed/smoke;
# --project + шесть порт-опций, дефолт tpu-local-dev, глобальные опции строго до команды)
assert 'dev-local/local-stand.py' in body, 'lifecycle/seed/smoke/config обязаны идти через local-stand.py'
for cmd in ('start', 'stop', 'restart', 'status', 'logs', 'config', 'seed', 'smoke'):
    assert cmd in body, 'команда local-stand.py не описана: ' + cmd
for opt in ('--project', '--frontend-port', '--admin-port', '--backend-port', '--dbgate-port', '--scalar-port', '--oauth-stub-port'):
    assert opt in body, 'глобальная опция local-stand.py не описана: ' + opt
# таблица настроек сверяется построчно; bt = backtick через chr(96), чтобы сам код
# валидатора не содержал обратных кавычек и не зависел от оболочки запуска
# (heredoc-обёртка <<'PY' дополнительно гарантирует отсутствие подстановок bash)
bt = chr(96)
for row_opt, env_name, default in (('--project NAME', 'COMPOSE_PROJECT_NAME', 'tpu-local-dev'),
                                   ('--frontend-port N', 'FRONTEND_PORT', '5173'),
                                   ('--admin-port N', 'ADMIN_PORT', '5174'),
                                   ('--backend-port N', 'BACKEND_PORT', '8080'),
                                   ('--dbgate-port N', 'DBGATE_PORT', '8081'),
                                   ('--scalar-port N', 'SCALAR_PORT', '8082'),
                                   ('--oauth-stub-port N', 'OAUTH_STUB_PORT', '8083')):
    row = '| ' + bt + row_opt + bt + ' | ' + bt + env_name + bt + ' | ' + bt + default + bt + ' |'
    assert row in body, 'таблица настроек local-stand.py обязана присутствовать: ' + row_opt
assert 'up -d --build --wait' in body, 'контракт local-stand.py start = up -d --build --wait обязан быть описан'
print('OK:', len(d), 'симв. description; version 0.3.10; local-stand.py-контракт сверен')
PY
```

Критерий (GREEN): вывод `OK: <N> симв. description; version 0.3.10; local-stand.py-контракт
сверен`, N ≤ 60; код возврата 0. Также убедиться,
что в файле нет значений секретов, готовых токенов и опасных команд к чужому dev-local
(`down`/`down -v`/`exec` без привязки к своему проекту).
