# Локальный стенд

[Вся документация](README.md) · [Запуск](#быстрый-старт) · [Сервисы](#сервисы) ·
[Тестовые данные](#тестовые-данные) · [Вход](#вход-через-браузер) ·
[Проверка API](#проверка-api) · [Проверка данных](#проверка-данных) ·
[Диагностика](#диагностика) · [Остановка](#остановка)

Стенд запускает витрину, админку и Scala API вместе с базой, поиском и локальной
страницей выбора аккаунта. Для первого входа пройдите [быстрый старт](#быстрый-старт),
затем откройте [витрину](http://localhost:5173/login). Ключи ТПУ не нужны.

## Быстрый старт

Установите Git, Make, Python 3 и Docker с Compose v2 и поддержкой `up --wait`.
Сборка идёт в контейнерах. При первом запуске нужен доступ к сети для загрузки
образов, зависимостей и модели. Примеры рассчитаны на Bash. Выполняйте их
из корня репозитория в одном терминале. Для ручных HTTP-проверок понадобится curl.

```bash
git status -sb
docker compose ls -a
make init
```

`make init` создаёт `infra/local/.env` по [шаблону](../infra/local/.env.example)
с двумя случайными ключами. Существующий файл сохраняется. Не публикуйте
содержимое `.env`, значения cookie или полные заголовки ответов.

### Выбор проекта

Имя проекта определяет контейнеры, сеть и тома с данными. Смена портов меняет
только адреса на хосте. Выберите **один** блок и проверьте, что порты свободны.

**Основной стенд.** Подходит для первого запуска или работы со своей базой.
Значения по умолчанию указаны явно для примеров SQL и curl ниже.

```bash
export COMPOSE_PROJECT_NAME=tpu-local-dev
export FRONTEND_PORT=5173 ADMIN_PORT=5174 BACKEND_PORT=8080
export DBGATE_PORT=8081 SCALAR_PORT=8082 OAUTH_STUB_PORT=8083
```

**Изолированный стенд.** Используйте для чистой базы и работы в отдельном
рабочем дереве, а также когда основной стенд занят. Запишите получившееся имя
и шесть портов. В другом терминале восстановите их явно.

```bash
COMPOSE_PROJECT_NAME=$(python3 -c 'import uuid; print("tpu-acceptance-" + uuid.uuid4().hex[:12])')
export COMPOSE_PROJECT_NAME
export FRONTEND_PORT=5273 ADMIN_PORT=5274 BACKEND_PORT=8280
export DBGATE_PORT=8281 SCALAR_PORT=8282 OAUTH_STUB_PORT=8283
printf 'Проект проверки %s\n' "$COMPOSE_PROJECT_NAME"
```

### Запуск

Выполните этот блок после выбора проекта. Переменная `API` задаёт адрес для
примеров curl. Команды Make читают имя проекта и порты из окружения.

```bash
API="http://127.0.0.1:${BACKEND_PORT:?Укажите порт API}/api"
make config status
docker volume ls --filter "label=com.docker.compose.project=${COMPOSE_PROJECT_NAME:?}"
```

Сверьте имя, порты и существующие тома. Если вы не знаете, кому принадлежат
контейнеры или данные, выберите [изолированный стенд](#выбор-проекта).
Когда настройки верны, запустите сервисы.

```bash
make up
make config status
```

`make up` собирает образы и запускает девять сервисов. Команда ждёт, пока
контейнеры с проверкой готовности перейдут в состояние `healthy`. При первом
запуске это может занять несколько минут, особенно на ARM. Проверьте состояния
в выводе `make status`. При сбое перейдите к [диагностике](#диагностика).

**Загрузка тестовых данных меняет базу.** Для первого запуска на собственной
базе выполните обе команды. Если вы уже загрузили данные и хотите сохранить
правки тестовых проектов, пропустите `make seed` и выполните `make smoke`.

```bash
make seed && make smoke
```

При успехе увидите `seed: транзакция применена.`, шесть строк `[PASS]` и
`smoke: OK`. Зайдите на `/login` по адресу `frontend-url` из `make config`
и выберите [тестовый аккаунт](#тестовые-данные). Для проверки админки выберите
«Администратор» и откройте `admin-url` в том же браузере.
После работы [остановите стенд](#остановка).

## Сервисы

| Сервис Compose | Адрес по умолчанию | Переменная | Флаг CLI |
| --- | --- | --- | --- |
| `frontend` · витрина | [localhost:5173/login](http://localhost:5173/login) | `FRONTEND_PORT` | `--frontend-port` |
| `admin` · админка | [localhost:5174](http://localhost:5174) | `ADMIN_PORT` | `--admin-port` |
| `backend` · Scala API | [localhost:8080/api/sprints/current](http://localhost:8080/api/sprints/current) | `BACKEND_PORT` | `--backend-port` |
| `dbgate` · доступ к БД | [localhost:8081](http://localhost:8081) | `DBGATE_PORT` | `--dbgate-port` |
| `scalar` · справочник OpenAPI | [localhost:8082](http://localhost:8082) | `SCALAR_PORT` | `--scalar-port` |
| `oauth-stub` · проверка готовности | [localhost:8083/healthz](http://localhost:8083/healthz) | `OAUTH_STUB_PORT` | `--oauth-stub-port` |

Порты опубликованы на `127.0.0.1`. Только в сети Compose доступны `postgres:5432`
(PostgreSQL 18, pgvector и pg_cron), `meilisearch:7700` и `sentence-transformer:7997`
(Infinity).

### Команды Make и Python

[Makefile](../Makefile) вызывает [local-stand.py](../infra/local/local-stand.py).
Если Make недоступен, используйте `python3 infra/local/local-stand.py <команда>`.
Для `make up` команда CLI называется `start`, для `make down` — `stop`.
Имена `init`, `config`, `status`, `seed`, `smoke`, `logs` и `restart` совпадают.
Команда `restart` последовательно выполняет `stop` и `start`, сохраняя тома.

Глобальные флаги ставятся перед командой. Они действуют только для одного
вызова и имеют приоритет над переменными окружения. Например, `--project`
переопределяет `COMPOSE_PROJECT_NAME`. Параметры логов идут после `logs`.

```bash
python3 infra/local/local-stand.py --help
python3 infra/local/local-stand.py --project "${COMPOSE_PROJECT_NAME:?}" status
python3 infra/local/local-stand.py logs --follow backend
```

### Что обновляется автоматически

- Бэкенд отслеживает исходники через sbt `~reStart`. На старте Flyway применяет
  [миграции](../apps/backend/src/main/resources/db/migration). Файлы загрузок и `target` хранятся в отдельных томах.
- Vite читает `src/`, `public/` и `index.html` каждого фронтенда с хоста.
  Конфигурации [витрины](../infra/local/vite.config.local.ts) и
  [админки](../infra/local/vite.config.admin.local.ts) включают опрос файлов
  и пересылают `/api` на `http://backend:8080` с сохранением пути.
  Настройки поступают из [Compose](../infra/local/compose.yml). Файлы
  `.env` фронтендов игнорируются.
- Изменения в `packages/api-client/src` и `packages/ui/src` сразу видны обоим
  приложениям. Зависимости устанавливаются [внутри образа](../infra/local/frontend.dockerfile)
  через pnpm. После изменения `pnpm-lock.yaml`, манифестов, tsconfig или
  переменных окружения сверьте проект и повторите `make up`.

## Проверки модулей

Для тестов и сборки на хосте см. [руководство по разработке](development.md).
Команды `make test-backend`, `make test-frontend-main`, `make test-frontend-admin`
и `make build` выполняются из корня. Команда [make test-infra](development.md#скрипты-локального-стенда)
проверяет скрипты на хосте без Docker. Проверка `make smoke` обращается к уже
запущенному стенду по HTTP. Проверяйте пользовательский сценарий отдельно.

## Тестовые данные

[Скрипт seed](../infra/local/scripts/seed.py) проверяет
[снимок](../infra/local/seed/source-data.json) и передаёт SQL через stdin в
`psql` с `ON_ERROR_STOP=1`. Запись проходит одной транзакцией после запуска
бэкенда. Скрипт загружает аккаунты, проекты, этапы, партнёров, теги,
навыки, платформы и проектные роли. Сессии создаются при входе.

| Код входа | ID | Роли | Особенности |
| --- | ---: | --- | --- |
| `local-admin` | 1 | Admin, Mentor | Вход в админку |
| `local-student` | 2 | Default, Student | Курс 2, ИШИТР, ЛТ-401 |
| `local-mentor` | 3 | Default, Mentor | Владелец восьми проектов |
| `local-moderator` | 4 | Default, Moderator | Видит проекты на модерации |
| `local-teacher` | 5 | Default, Teacher | Преподаватель |
| `local-curator` | 6 | Default, Curator | Куратор |
| `local-user` | 7 | Default | Пользователь без дополнительных ролей |
| `local-roop` | 8 | Default, Roop | РООП |

Адрес каждого аккаунта имеет вид `<код>@local.test`. Коды должны совпадать
в скрипте seed, [OAuth-заглушке](../infra/local/oauth-stub/server.py)
и [MockAPIClient](../apps/backend/src/main/scala/ru/tpu/project/infra/client/uniMock/MockApiClient.scala).

Проекты одного периода делят общий набор этапов. Три числа в последнем столбце
задают сдвиги в днях от даты запуска seed для конца набора, старта работ и защиты.

| Статус | ID проектов | Период | Сдвиги |
| --- | --- | --- | --- |
| Completed | `mIADnl56`, `We3JC08b` | `seed_completed_1` | −90, −60, −45 |
| InProgress | `j-9xik6V`, `GICejsH1` | `seed_progress_01` | −40, −15, +5 |
| Recruiting | `XnOVKCvP`, `aVJb9TQK`, `AtR2Wn3l` | `seed_upcoming_01` | +7, +12, +35 |
| Pending | `y4LZHC84` | `seed_upcoming_01` | +7, +12, +35 |

Повторный запуск сохраняет ID и пересчитывает даты. Скрипт проверяет владельцев,
адреса аккаунтов и конфликты периодов. Он может перенести старые наборы этапов и
удалить оставшиеся без ссылок наборы прежнего seed. Для экспериментов выбирайте
отдельный проект.

Для собственного снимка укажите в `FILE` путь к JSON и проверьте содержимое
до загрузки. Валидация сверяет ID, типы проектов, статусы, смещения, длины
полей и ряд известных строк, включая отдельные имена, ID и домен.
Скрипт не обезличивает снимок. Удалите персональные данные и секреты вручную.

```bash
make config status
python3 infra/local/scripts/seed.py --compose-project "${COMPOSE_PROJECT_NAME:?}" --snapshot "${FILE:?Укажите путь к снимку}"
```

## Вход через браузер

1. Откройте `/login` на витрине. В той же вкладке выберите «Администратор»
   на странице OAuth. Для PKCE браузер хранит `oauth_state` и `code_verifier` в этой вкладке.
2. В сетевой панели проверьте `GET /api/users/me`. Должны прийти `userId=1`
   и роль `Admin`. В выдаче `GET /api/projects?limit=100` на чистом стенде
   должны быть все восемь проектов, включая `y4LZHC84` на модерации.
   Откройте админку и убедитесь, что доступны проекты.
3. Выйдите, вернитесь на `/login` витрины и выберите «Студент».
   Проверьте `userId=2`, роль `Student` и отсутствие `y4LZHC84` в выдаче поиска.
   При переходе в админку студент видит «Доступ ограничен».
4. В каталоге `/projects/recruitment` найдите карточку «Умная порция» (`XnOVKCvP`).
   Страница отбирает `Recruiting` и `RecruitmentCompleted`. В исходном снимке
   фильтру соответствуют три проекта. На главной показаны личные проекты.

Оба фронтенда на одном хосте делят cookie. Используйте один адрес хоста
для обоих сайтов. У `localhost` и `127.0.0.1` разные хранилища cookie.
Для одновременной проверки разных ролей или стендов используйте отдельные
профили браузера. Локальные cookie имеют `HttpOnly`, `SameSite=Lax`, `Path=/`
и работают по HTTP. Сроки хранения — час для access и 31 день для refresh.

### Отказ при неверном коде

Для следующих запросов задайте переменные из [быстрого старта](#быстрый-старт).
Заглушка принимает `client_id=local-showcase`, `response_type=code`, обратный
адрес на loopback, непустые `state` и `code_challenge` с методом `S256`.
Проверьте два независимых отказа. Заглушка должна вернуть 400 `unknown_code`,
а прямой запрос к API — 502 `AUTH_FAILED`. Используйте вымышленные значения
вместо параметров рабочей сессии.

```bash
curl -q -sS -G "http://127.0.0.1:${OAUTH_STUB_PORT:?}/authorize" \
  -d 'client_id=local-showcase&response_type=code&state=check&code=unknown' \
  -d 'code_challenge=check&code_challenge_method=S256' \
  --data-urlencode "redirect_uri=http://localhost:${FRONTEND_PORT:?}" -w '\nHTTP %{http_code}\n'
curl -q -sS "${API:?}/auth/login" -H 'Content-Type: application/json' \
  -d '{"code":"unknown","codeVerifier":"check"}' -w '\nHTTP %{http_code}\n'
```

## Проверка API

Выполняйте примеры в той же оболочке, где при [запуске](#запуск) задан `API`.

### Гостевой доступ

Оба запроса без cookie должны вернуть HTTP 403. Первый проверяет защиту
профиля, второй — доступ к проектам на модерации.

```bash
curl -q -sS "${API:?}/users/me" -w '\nHTTP %{http_code}\n'
curl -q -sS "${API:?}/projects?status=Pending" -w '\nHTTP %{http_code}\n'
```

### Вход, обновление сессии и выход

Для входа нужен `make seed`. API требует поле `codeVerifier`. В локальном
профиле для него подходит тестовое значение. Каждый пример входа создаёт отдельный
временный каталог для cookie и удаляет его при выходе. Флаг `-b` отправляет
cookie, а `-c` сохраняет изменения после обновления и выхода.

```bash
(
  set -euo pipefail
  : "${API:?Задайте адрес API}"
  CHECK_DIR=$(mktemp -d "${TMPDIR:-/tmp}/tpu-login.XXXXXXXX")
  jar="$CHECK_DIR/admin.cookies"
  trap 'rm -f -- "$jar" && rmdir "$CHECK_DIR"' EXIT
  curl -q -fsS -o /dev/null -c "$jar" "$API/auth/login" \
    -H 'Content-Type: application/json' \
    -d '{"code":"local-admin","codeVerifier":"local-dev"}'
  curl -q -fsS -b "$jar" "$API/users/me" | python3 -c '
import json, sys
user = json.load(sys.stdin)
print(user["userId"], sorted(user["roles"]))'
  curl -q -fsS -X POST -b "$jar" -c "$jar" -o /dev/null "$API/auth/refresh"
  curl -q -fsS -b "$jar" "$API/auth/status"
  curl -q -fsS -X POST -b "$jar" -c "$jar" -o /dev/null "$API/auth/logout"
  curl -q -sS -b "$jar" -o /dev/null -w '\nПосле выхода HTTP %{http_code}\n' "$API/users/me"
)
```

У администратора `userId=1` и роли `Admin`, `Mentor`. После обновления
`/auth/status` возвращает `{"userID":1}`. После выхода `/users/me` отвечает
`403 AUTHORIZATION_FAILED`, как и при запросе без cookie.

### Изменение проекта через модерацию

**Только на своём тестовом стенде.** Этот пример создаёт заявку и оставляет её
на рассмотрении. Повторный PATCH заменил бы ожидающую заявку, поэтому перед
отправкой проверяем её отсутствие. Проект `j-9xik6V` принадлежит `local-mentor`.
Изменить его может только владелец, даже администратор с другим ID получит 403.

```bash
(
  set -euo pipefail
  : "${API:?Задайте адрес API}"
  CHECK_DIR=$(mktemp -d "${TMPDIR:-/tmp}/tpu-login.XXXXXXXX")
  jar="$CHECK_DIR/mentor.cookies"
  trap 'rm -f -- "$jar" && rmdir "$CHECK_DIR"' EXIT
  project="$API/projects/j-9xik6V"
  curl -q -fsS -o /dev/null -c "$jar" "$API/auth/login" \
    -H 'Content-Type: application/json' \
    -d '{"code":"local-mentor","codeVerifier":"local-dev"}'
  curl -q -fsS -b "$jar" "$project" | python3 -c '
import json, sys
p = json.load(sys.stdin)
if p["status"] != "InProgress" or p.get("hasPendingProposal") is not False:
    sys.exit("Проверьте статус проекта и наличие заявки. PATCH отменён.")
print("До PATCH", p["meta"]["title"])'
  curl -q -fsS -X PATCH -b "$jar" "$project" \
    -H 'Content-Type: application/json' \
    -d '{"type":"Study","title":"Новый заголовок проекта для проверки модерации"}' |
    python3 -c 'import json, sys; p=json.load(sys.stdin); print("После PATCH", p["meta"]["title"], p["hasPendingProposal"])'
  curl -q -fsS -b "$jar" "$project" |
    python3 -c 'import json, sys; p=json.load(sys.stdin); print("После GET", p["meta"]["title"], p["hasPendingProposal"])'
  curl -q -fsS -b "$jar" "$project/proposal" |
    python3 -c 'import json, sys; p=json.load(sys.stdin); print(p["status"], p["patch"]["title"])'
  curl -q -fsS -X POST -b "$jar" -c "$jar" -o /dev/null "$API/auth/logout"
)
```

Для `InProgress`, `Recruiting` и `RecruitmentCompleted` успешный PATCH возвращает
HTTP 200, прежний `meta.title` и `hasPendingProposal=true`. Владелец и пользователи
с `CanReviewProjects` видят в `GET /projects/{id}/proposal` статус `Pending`
и новый `patch.title`. Заголовок проекта изменится после одобрения.
Для проектов в статусах `Pending` и `NeedsRework` изменения применяются сразу.
Подробнее о переходах между статусами см. в [описании предметной области](domain.md).

## Проверка данных

### Повторная загрузка

После первого `seed` выполните блок ниже. Функция `tpu_sql` направляет запрос
в PostgreSQL выбранного проекта. Для файла на хосте используйте `tpu_sql < "$FILE"`.
Путь хоста недоступен внутри контейнера.

```bash
tpu_sql() {
  docker compose -p "${COMPOSE_PROJECT_NAME:?Выберите проект}" -f infra/local/compose.yml \
    exec -T postgres psql -X -U docker -d mydb -v ON_ERROR_STOP=1 -At "$@"
}
tpu_seed_counts() {
  tpu_sql <<'SQL'
WITH accounts AS (
  SELECT user_id FROM users WHERE user_id BETWEEN 1 AND 8
    AND email = 'local-' || (ARRAY['admin','student','mentor','moderator',
                                   'teacher','curator','user','roop'])[user_id] || '@local.test'
), periods AS (
  SELECT checkpoints_id FROM checkpoints
  WHERE checkpoints_id IN ('seed_completed_1','seed_progress_01','seed_upcoming_01')
)
SELECT (SELECT count(*) FROM accounts),
       (SELECT count(*) FROM user_roles JOIN accounts USING (user_id)),
       (SELECT count(*) FROM projects WHERE owner_id = 3 AND project_id IN
         ('j-9xik6V','XnOVKCvP','y4LZHC84','mIADnl56','GICejsH1','aVJb9TQK','AtR2Wn3l','We3JC08b')),
       (SELECT count(*) FROM periods),
       (SELECT count(*) FROM checkpoint_items JOIN periods USING (checkpoints_id));
SQL
}
tpu_seed_counts
```

На чистом стенде ожидается `8|15|8|3|9` — аккаунты с ожидаемыми адресами,
назначенные роли, проекты владельца, наборы этапов и сами этапы.
На существующем стенде возможны дополнительные роли. Сравните результаты
между запусками и разберите расхождения.

Чтобы заметить дубли с новыми ID, до и после входов дополнительно сравните
общее число пользователей и назначенных ролей. В свежей базе это `8|15`.
При наличии других данных проверьте, какие строки добавились за время проверки.

```bash
tpu_sql -c 'SELECT (SELECT count(*) FROM users), (SELECT count(*) FROM user_roles)'
```

Для проверки идемпотентности выполните следующий блок только на своей тестовой базе.
Входы через браузер тоже не должны увеличивать число аккаунтов и ролей.
Сохраните исходные числа для сравнения после входа.

```bash
(
  set -eu
  before=$(tpu_seed_counts)
  test -n "$before"
  make config status
  make seed
  after=$(tpu_seed_counts)
  printf 'До %s\nПосле %s\n' "$before" "$after"
  test "$before" = "$after"
)
```

### Поиск и эмбеддинги

`make smoke` проверяет API тегов напрямую, HTML обоих фронтендов, запрос тегов через
каждый прокси и выдачу `Recruiting` через витрину. Перед этим CLI сверяет
фактические порты контейнеров. Поиск получает до 150 попыток с паузой в две
секунды, остальные проверки — до 40. [Прямой запуск smoke.py](../infra/local/scripts/smoke.py)
позволяет задать URL и число попыток, но пропускает сверку с Compose.

Проверьте размерности и актуальность векторов только для проектов снимка.
Используйте функцию `tpu_sql` из [предыдущего примера](#повторная-загрузка)
и переменную `API` из [запуска](#запуск).

```bash
tpu_sql <<'SQL'
SELECT count(*) FILTER (WHERE vector_dims(tags_vector) = 312 AND vector_dims(text_vector) = 312),
       count(*) FILTER (WHERE vectors_outdated)
FROM projects
WHERE project_id IN ('j-9xik6V','XnOVKCvP','y4LZHC84','mIADnl56',
                     'GICejsH1','aVJb9TQK','AtR2Wn3l','We3JC08b');
SQL
curl -q -fsS "${API:?}/projects?limit=100" | python3 -c '
import json, sys
page = json.load(sys.stdin)
print(page["total"], [hit["id"] for hit in page["hits"]])'
```

Ожидайте `8|0` в SQL. Отдельно проверьте, что поиск отдаёт документы.
На чистом стенде гость и студент видят семь уникальных ID без `y4LZHC84`.
Администратор и модератор с правом `CanSearchAnyProjects` видят все восемь.
На стенде с другими данными сравнивайте ID из таблицы проектов выше.
При необходимости запросите следующие страницы с `offset=100`, `offset=200` и т. д.
Встроенный smoke ищет три проекта набора только на первой странице из 100.
Если они вышли за её пределы, для воспроизводимой проверки используйте свежий проект.

## Диагностика

Начните с `make status` и логов нужного сервиса. Например,
`python3 infra/local/local-stand.py logs --follow backend` показывает миграции и запуск приложения.
Для краткого отчёта выбирайте только нужные строки без секретов.

| Симптом | Что проверить |
| --- | --- |
| Python CLI возвращает код 2 | Сверьте флаги с `--help`. Нужны разные порты в диапазоне 1–65535. Проверьте наличие `pnpm-lock.yaml` и манифестов приложений и пакетов. |
| Порт уже занят | Проверьте `docker compose ls -a` и прослушиваемые порты на хосте. Выберите [другое имя и порты](#выбор-проекта) для независимого стенда. |
| `smoke` сообщает, что сервис не опубликован на нужном порту | Сравните `make config status` с параметрами запуска. Проверьте имя проекта и переменные окружения в текущем терминале. |
| Ошибка при первом запуске | Убедитесь, что Docker доступен, `init` создал `.env` и `config` прошёл. В старом `.env` могут оставаться пустые ключи. Для обоих ключей нужны независимые случайные значения по 32 байта в Base64. |
| Flyway сообщает о другой V14 | В этой ветке V14 создаёт таблицу предложений. Для чистого запуска выберите новое имя проекта и свободные порты. Сохраните прежние тома и историю миграций. |
| `seed: snapshot не принят` | Проверьте контракт проектов, смещения вместо абсолютных дат, ограничения строк и запрещённые значения в [seed.py](../infra/local/scripts/seed.py). |
| `psql` завершился с ошибкой | Сверьте имя проекта, состояние PostgreSQL и миграции бэкенда. При конфликте владельца, email или периода используйте изолированный проект. |
| `409 LOCAL_ACCOUNT_MISMATCH` | В выбранной БД отсутствует аккаунт с ожидаемой парой ID и email. Сверьте проект и результаты seed. |
| `502 AUTH_FAILED` при входе | Сверьте код с таблицей аккаунтов. Отсутствующее обязательное поле в запросе даёт 400. |
| `403 AUTHORIZATION_FAILED` | Проверьте вход, хост, срок действия и путь cookie. API ожидает cookie `accessToken`. |
| `403 INSUFFICIENT_PERMISSIONS` | Проверьте роль и право на скрытые статусы. Для гостя запрос `GET /api/projects?status=Pending` должен вернуть 403. |
| `403 ACCESS_DENIED` или `FORBIDDEN_EDIT_FIELD` | Проверьте владельца проекта. Ментор без роли администратора или модератора не может изменять роли или теги проекта. |
| Ошибка при PATCH | Укажите тип проекта и проверьте длины полей. Для заголовка допустимы 35–100 символов, для описания 100–500. Завершённый проект редактировать нельзя. |
| `422` или ошибка при чтении проекта | Проверьте существование записи, ссылки на партнёра и набор этапов. Доменный `NotFound` возвращает 422. Для ID проекта нужны 8 символов NanoID, для набора этапов — 16. |

### Если каталог пуст

Сначала проверьте [векторы и API](#поиск-и-эмбеддинги), затем
`python3 infra/local/local-stand.py logs backend sentence-transformer meilisearch`.
До запуска бэкенда контейнер Infinity должен пройти проверку готовности.
Сервис загружает `cointegrated/rubert-tiny2` для векторов размерности 312.
На ARM образ `linux/amd64` запускается через эмуляцию. Для ускорения
прогрева Infinity обрабатывает по два текста в пакете.
[InfinityConfig](../apps/backend/src/main/scala/ru/tpu/project/infra/client/infinity/InfinityConfig.scala)
передаёт в запросе имя `sentence-transformers/all-mpnet-base-v2`.
На текущем стенде с одной загруженной моделью результат проверяется по размерности
в БД и выдаче поиска. После смены образа перепроверьте оба условия.

Бэкенд запускает `UpdateVectorsJob` на старте и через 15 секунд после каждого
прохода. Расчёт на CPU может занять несколько минут. Таймаут локального клиента
Infinity — 10 минут. Если SQL показывает готовые векторы, а поиск пуст,
проверьте ошибки задач Meilisearch. Сообщение об отправке пакета в логе бэкенда
само по себе не подтверждает индексацию.

## Остановка

В том же терминале выполните `make config status`. Если параметры потеряны,
восстановите записанное имя и все шесть портов по [инструкции](#выбор-проекта)
и сверьте проект ещё раз. Останавливайте только свой стенд.

```bash
make down
```

Команда сохраняет PostgreSQL, индекс, загруженные файлы и кеши в томах проекта.
Для повторного запуска используйте то же имя. Для чистой базы выберите новое
имя проекта. Удалять тома для этого не нужно.
