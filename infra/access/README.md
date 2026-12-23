# Доступ на dev через Authentik

[Архитектура](../../docs/new-deploy.md#единый-вход-на-dev) · [Выдать или отозвать доступ](../../docs/new-deploy.md#как-выдать-доступ-в-authentik) · [Переход с текущего деплоя](../../docs/deploy.md#защита-доменов-dev)

**Статус — шаблон для проверки.** [Compose](compose.yml) запускает Authentik Server и Worker, отдельную PostgreSQL и OAuth2 Proxy. Authentik принимает корпоративный вход ТПУ, управляет членством и выдаёт OIDC-токены. OAuth2 Proxy проверяет их и устанавливает cookie шлюза. [Nginx на хосте](nginx/dev.conf) принимает HTTPS и запрашивает решение шлюза до выдачи статики или обращения к сервису. Интеграция с ТПУ ещё не проверена. Шлюз не заменяет авторизацию приложения, локальный вход Dozzle и DbGate или права PostgreSQL.

Пока не выполнены проверки ниже, оставьте оба домена закрытыми для внешней сети. Для обслуживания нужен независимый административный доступ на ВМ. Персональный состав групп, секреты и ключи хранятся вне репозитория.

## Контракт входа

| Параметр | Значение для согласования с ТПУ |
| --- | --- |
| Существующий вход приложения | `https://oauth.tpu.ru/authorize`, обмен кода через `https://oauth.tpu.ru/access_token`, обновление `https://api.tpu.ru/v2/auth/token`, профиль `https://api.tpu.ru/v2/client/user/auth/info` |
| Издатель для шлюза | `https://auth.devproject.red.tpu.ru/application/o/tpu-dev-access/`. Предложенный домен Authentik требует регистрации. |
| Клиент шлюза | Отдельный конфиденциальный OIDC-клиент, Authorization Code, PKCE S256, подписанный ID token с `iss`, `sub`, `aud`, `exp`, `nonce`, подтверждённым email и массивом `groups` |
| Callback шлюза | Только `https://devproject.red.tpu.ru/oauth2/callback`. Ответ кодом через GET. Не заменять адреса возврата SPA. |
| Разрешённые хосты после входа | `devproject.red.tpu.ru` и `adm.devproject.red.tpu.ru`. Старт `/oauth2/start` возвращает на корень исходного сайта. |
| Scopes | `openid profile email`. Поле `groups` выдаёт собственный маппинг `profile` для этого клиента. |

[Документация ТПУ](https://devdocs.tpu.ru/books/edinaia-avtorizaciia-tpu/page/process-avtorizacii/revisions/2947) и [код приложения](../../apps/backend/src/main/scala/ru/tpu/project/infra/client/tpu/TPUAPIClient.scala) описывают OAuth 2.0 с отдельным получением профиля. Запросите у ТПУ OIDC issuer, discovery, JWKS и правила выхода. Если OIDC нет, проверьте поддержку GET `/access_token` с PKCE и получения профиля с `apiKey` и Bearer в [OAuth Source](https://docs.goauthentik.io/users-sources/sources/protocols/oauth/). При несовместимости потребуется адаптер к ТПУ. Адаптер пока не реализован. Не подставляйте URL OAuth ТПУ вместо issuer Authentik и не отключайте проверку TLS, issuer или nonce.

## Политика доступа

Имена групп, политика и маппинги хранятся в [Blueprint](authentik/dev-access.yaml). Назначайте проверенные корпоративные учётные записи в админке Authentik по стабильной паре `iss` и `sub` либо по источнику и подтверждённому `data.user_id` ТПУ. Саморегистрация, редактируемое пользователем поле профиля и принадлежность к университету не дают членства. Списки людей в Git не нужны.

| Группа | Витрина, админка, API, Scalar и OpenAPI | Dozzle и DbGate dev |
| --- | --- | --- |
| `tpu-dev-admins` | Да | Да, из административной сети |
| `tpu-dev-developers` | Да | Да, из административной сети |
| `tpu-dev-testers` | Да | Нет |
| `tpu-dev-analysts` | Да | Нет, пока подключение DbGate допускает запись |
| Любая другая или отсутствующая | Нет | Нет |

Базовый список задан через [`--allowed-group`](https://oauth2-proxy.github.io/oauth2-proxy/configuration/overview/) в Compose. Достаточно одной разрешённой группы. `--email-domain=*` не обходит эту проверку. Выдавайте реальные персональные учётные записи только через ТПУ. Для панелей [внутренний запрос](nginx/auth.conf) передаёт фиксированный [`allowed_groups`](https://github.com/oauth2-proxy/oauth2-proxy/blob/v7.15.6/oauthproxy.go#L1215-L1296). [Сетевая политика](nginx/admin-network.conf) по умолчанию разрешает только локальный административный туннель. Для VPN добавьте согласованные CIDR перед `deny all` отдельным изменением с ревью. Если перед Nginx есть балансировщик, сначала проверьте реальный адрес источника и цепочку доверия. Нельзя считать все запросы локального балансировщика административными.

Сессия на 15 минут общая для двух хостов. Все поддомены `devproject.red.tpu.ru` должны находиться под тем же доверенным управлением. Проверьте DNS, отсутствие чужих поддоменов и выдачу Secure, HttpOnly, SameSite=Lax. Если это невозможно, используйте отдельные host-only сессии и регистрации клиентов до подключения. Вход в шлюз не назначает роль в бэкенде. Нужны отдельная проверка привязки личностей, смены пользователя, выхода из приложения, шлюза и провайдера, а также отзыва групп. Уже открытые потоки требуют отдельного завершения.

## Установка администратором

1. Сверьте [новые порты](../../docs/deploy.md#переход-на-один-файл-compose), пути `dist` и OpenAPI, свободные `127.0.0.1:4180` и `127.0.0.1:9000`, версии Docker Compose и Nginx с [`auth_request`](https://nginx.org/en/docs/http/ngx_http_auth_request_module.html), поддержку `ssl_reject_handshake`. Сохраните действующие виртуальные хосты, ограничения сети, сертификаты и конфигурацию продления. Выберите свободную подсеть Docker без пересечений с VPN и маршрутами ВМ.
2. Администратор проверяет конкретный SHA отдельно от релиза dev. Из его закрытого экспорта подготовьте каталог root. Установочные команды выполняются только на dev.

```bash
cd /root/project-reviewed
install -d -m 0700 /opt/project-access /opt/project-access/authentik
install -m 0644 infra/access/authentik/{dev-access.yaml,user_settings.py,tpu_bootstrap.py} /opt/project-access/authentik/dev-access.yaml
install -m 0600 infra/access/compose.yml /opt/project-access/compose.yml
test -e /opt/project-access/.env || install -m 0600 infra/access/.env.example /opt/project-access/.env
```

3. Заполните [переменные](.env.example) в `/opt/project-access/.env`. Для новой БД задайте отдельный случайный пароль, например `openssl rand -hex 32`. Для `AUTHENTIK_SECRET_KEY` используйте `openssl rand -base64 60 | tr -d '\n'`. Для `COOKIE_SECRET` нужен независимый ключ из 32 байт в URL-safe base64, например `openssl rand -base64 32 | tr '+/' '-_'`. Подготовьте уникальные `OIDC_CLIENT_ID` и `OIDC_CLIENT_SECRET` для регистрации в Authentik. Эти пять значений требуются Compose уже на первом шаге. Необязательную переменную `INITIAL_ADMIN_TPU_USER_ID` пока оставьте пустой. Генерируйте их в закрытом терминале. Проверьте адрес хоста со стороны Docker. Только этому адресу `/32` разрешено задавать прокси-заголовки. Не используйте `--trusted-ip` для обхода входа. Защитите Docker API и журналы. Не публикуйте полный `config` и `inspect`.

```bash
cd /opt/project-access
docker compose --env-file .env -f compose.yml config --quiet
docker compose --env-file .env -f compose.yml pull
docker compose --env-file .env -f compose.yml up -d postgres server worker
docker compose --env-file .env -f compose.yml ps
```

4. Следуйте [первичной настройке Authentik](https://docs.goauthentik.io/install-config/install/docker-compose/). До открытия домена войдите по закрытому SSH-туннелю на `http://127.0.0.1:9000/` и завершите инициализацию `akadmin`. Проверьте Base URL `https://auth.devproject.red.tpu.ru`. Переменная `AUTHENTIK_WEB__BASE_URL` задаёт начальное значение, существующее меняется в настройках Authentik. Защитите аварийный доступ, настройте MFA, отдельные административные учётные записи и минимальные права управления группами. Убедитесь, что Server и Worker могут писать в общий том `/data`. У worker нет Docker-сокета. Управляемые Docker outposts для этой схемы не нужны.

Сверьте пути сертификатов трёх доменов через `certbot certificates`. Если на хосте уже есть закрытый `default_server`, оставьте один блок отказа. Закройте альтернативные HTTP/HTTPS-виртуальные хосты, IPv6 и прямые порты контейнеров. Порт 80 допускает только согласованное продление ACME и переход на HTTPS для известных имён. Доступ к `443` с моста `access` необходим для discovery и обмена кода. `extra_hosts` направляет шлюз к Nginx через этот мост с проверкой имени и сертификата. Не разрешайте подсеть Docker в административной ACL.

5. Скопируйте набор конфигураций. Внутри `http {}` подключается только `dev.conf`. Остальные файлы включены из него. В окно обслуживания замените старые `sites-enabled/devproject` и `sites-enabled/adm-devproject` одним `include /etc/nginx/project-access/dev.conf;`. Не оставляйте оба варианта активными. Проверьте конфигурацию до перезагрузки.

```bash
cd /root/project-reviewed
install -d -m 0755 /etc/nginx/project-access
install -m 0644 infra/access/nginx/*.conf /etc/nginx/project-access/
# После замены подключений в http {}
nginx -t && systemctl reload nginx
```

6. Выполните настройку Authentik ниже и запустите шлюз. Проверьте `certbot renew --dry-run` на ВМ, вход и отказы ниже, затем ограниченно откройте доступ команде. Включите независимое наблюдение за шлюзом и сертификатами. Контролируйте статусы, запросы и решения провайдера без токенов, параметров URL и персональных данных в открытых журналах. Настройте ротацию `project-access.log`. Перед включением расписания деплоя настройте служебные проверки.

## Настройка Authentik

1. В [Directory → Federation and Social login → New Source](https://docs.goauthentik.io/users-sources/sources/) создайте выделенный OAuth/OIDC источник со slug `tpu`. Установите сопоставление пользователей строго по identifier. Отключите импорт групп из источника, автоматическую привязку и самостоятельное подключение ТПУ к чужой записи. Зарегистрируйте в ТПУ точный callback **источника**, показанный Authentik. Он отличается от callback шлюза и двух приложений. Секреты клиента ТПУ задайте в закрытой админке. В выбранном authentication flow откройте Stage Bindings и разрешите источник ТПУ на этапе Identification. Для команды используйте только проверенный вход ТПУ, без саморегистрации, автоназначения групп, привязки по email или запасного входа по локальному паролю.
2. В доверенном потоке зачисления сохраните подтверждённый идентификатор связи источника строкой в `tpu_subject`. Только после проверки конкретного адреса сохраните его в `email_verified_address`. При смене адреса или потере привязки очистите подтверждение. Запретите пользователю изменять эти атрибуты через профиль, API и произвольные поля регистрации. Если достоверных данных нет, доступ остаётся закрытым.
3. Worker получает [Blueprint](authentik/dev-access.yaml) через `/blueprints/custom/dev-access.yaml`. В **Customization → Blueprints** проверьте обнаружение, применение и результат для `TPU dev access`. Убедитесь, что существуют четыре обычные группы без superuser, политика `tpu-dev-admission` и два маппинга. При ошибке не продолжайте настройку. Участники групп не входят в Blueprint.
4. Создайте [Application с OAuth2/OpenID Provider](https://docs.goauthentik.io/add-secure-apps/providers/oauth2/) для OAuth2 Proxy. Slug приложения `tpu-dev-access`, issuer режима per-provider с завершающим `/`, Confidential, только Strict redirect URI из таблицы, ID и секрет из закрытого `.env`. Укажите асимметричный ключ подписи RSA для RS256 и JWKS. Разрешите Authorization Code с PKCE S256. Включите выдачу claims в ID token. Выберите стандартный `openid`, `tpu-dev-profile` и `tpu-dev-email` вместо стандартных profile и email. Не добавляйте `offline_access`, автоматическое предоставление API-прав и лишние группы.
5. В **Applications → Applications → tpu-dev-access → Policy / Group / User Bindings** привяжите обязательную политику `tpu-dev-admission`. Установите режим `All`, `Failure Result=false`, без инверсии и обходных разрешений. [Без привязок приложение доступно всем](https://docs.goauthentik.io/add-secure-apps/bindings-overview/). Не снимайте политику при отзыве пользователей. Она проверяет членство, активность и привязку ТПУ, а также [подтверждение адреса](https://docs.goauthentik.io/add-secure-apps/providers/oauth2/verify-email-address/). Отсутствие `email_verified` в токене само по себе не блокирует OAuth2 Proxy.
6. Проверьте права на административный API Authentik отдельно от сетевого ограничения `/if/admin/`. Ограничения Nginx для UI не заменяют права Authentik. По [инструкции администратора](../../docs/new-deploy.md#как-выдать-доступ-в-authentik) назначьте тестовому пользователю минимальную группу. Убедитесь, что остальные учётные записи не получили доступа.
7. Проверьте соответствие issuer, discovery, сертификата, JWKS, audience, группы и адреса возврата. Только после этого запускайте шлюз.

```bash
cd /opt/project-access
curl -fsS https://auth.devproject.red.tpu.ru/application/o/tpu-dev-access/.well-known/openid-configuration |
  jq -e '.issuer == "https://auth.devproject.red.tpu.ru/application/o/tpu-dev-access/" and (.jwks_uri | startswith("https://auth.devproject.red.tpu.ru/"))'
docker compose --env-file .env -f compose.yml up -d gateway
curl -fsS --retry 5 --retry-connrefused http://127.0.0.1:4180/ready
```

## Одноразовое назначение администратора

Порядок действий и проверки описан в разделе [Первый администратор Authentik](../../docs/new-deploy.md#первый-администратор-authentik). Это проектное расширение под [Authentik 2026.11.1](https://github.com/goauthentik/authentik/releases/tag/version/2026.11.1). Сервер и worker получают два модуля через Compose configs. [Механизм пользовательских настроек](https://docs.goauthentik.io/install-config/configuration/configuration/#custom-python-settings) загружает `/data/user_settings.py` при старте. Такие изменения официально не поддерживаются разработчиками Authentik. Перед обновлением перепроверьте импорты, сигнал входа, сохранение этапа в сессии и модели на изолированном экземпляре. При отключении очистите переменную, оставив файлы доступными для уже начатых процессов.

- Для выдачи требуется прямой вход через выделенный источник `tpu` в режиме `identifier`. Профиль `oauth_userinfo` формирует сервер по защищённому каналу. После проверки профиля ТПУ адаптер должен сохранить `data.user_id` и выдать тот же номер канонической десятичной строкой как идентификатор связи. [OAuth callback](https://github.com/goauthentik/authentik/blob/version/2026.11.1/authentik/sources/oauth/views/callback.py) берёт верхнеуровневый `id`, [OIDC callback](https://github.com/goauthentik/authentik/blob/version/2026.11.1/authentik/sources/oauth/types/oidc.py) предпочитает `sub`. Для автоматической выдачи они должны быть проверенно сопоставлены с `data.user_id`. Если провайдер не даёт такого контракта, оставьте выдачу отключённой. Обычная подстановка endpoint ТПУ его не гарантирует.
- До выдачи убедитесь, что `tpu_subject` в защищённых атрибутах точно равен строковому идентификатору связи и `email_verified_address` подтверждён. Не принимайте эти поля из форм пользователя. У `tpu-dev-admins` не должно быть родительских групп, суперправ и ролей Authentik. Встроенная группа `authentik Admins` должна сохранять штатное имя. Не привязывайте группы проекта и администраторов к постоянно действующей синхронизации.
- [Сигнал входа](authentik/user_settings.py) добавляет [одноразовый этап](authentik/tpu_bootstrap.py) после [сохранения связи](https://github.com/goauthentik/authentik/blob/version/2026.11.1/authentik/core/sources/stage.py). Проверки требуют обычного завершённого потока источника, текущего события входа и единственной связи. Подмена личности, переключение аккаунта, восстановленный поток, отсутствие ID или неоднозначность связи исключают автоматическую выдачу. Уникальная отметка общая на экземпляр Authentik и не зависит от ID человека.

## Проверка

Из корня репозитория выполняйте `bash infra/access/tests/nginx.sh` с Docker и OpenSSL. Тест использует изолированные заглушки, локальные сертификаты и Nginx. Для проверки логики назначения выполните `python3 infra/access/tests/bootstrap.py` с Django 5.2.20, PyYAML, psycopg 3 и утилитами PostgreSQL `initdb` и `pg_ctl` в PATH. Тест использует временную БД без TCP и тестовые модели Django вместо экземпляра Authentik. На ВМ дополнительно проверьте реальный вход и доступность из разрешённой и посторонней сетей.

```bash
for host in devproject.red.tpu.ru adm.devproject.red.tpu.ru; do
  for path in / /api/sprints/current /docs/ /docs-file/openapi.yaml /logs/ /database/ /_auth; do
    curl -q --noproxy '*' --resolve "$host:443:127.0.0.1" --max-time 8 \
      -H 'X-Auth-Request-Groups: tpu-dev-admins' -H 'X-Forwarded-User: example' \
      -sS -o /dev/null -w '%{url_effective} %{http_code}\n' "https://$host$path"
  done
done
```

- Без сессии ожидаются `302` на вход для страниц и `401` для прямых запросов API. Внутренние проверки и чужие маршруты админки дают `404`. Попытка указать собственный `rd` в `/oauth2/start` отклоняется. Вне разрешённой сети панели закрыты даже для администратора.
- Проверьте все строки матрицы, отсутствие групп, неверный issuer и аудиторию, истечение сессии и удаление из группы. Проверьте подмену параметров `allowed_groups` и заголовков. Шлюз с отказом или тайм-аутом должен блокировать выдачу HTML, файлов и API. Испытайте это на изолированном стенде.
- С разрешённой сессией проверьте глубокую ссылку SPA, вход приложения с PKCE, два пути cookie, загрузку до [лимита API](../../docs/backend/integrations.md#изображения), поиск, Scalar, OpenAPI и потоки Dozzle. В панели по-прежнему действуют её собственные права. Nginx [передаёт только разрешённые заголовки](nginx/upstream.conf). Проверьте WebSocket и особенности установленной редакции DbGate.
- Ручной клиент использует защищённую сессию шлюза и при необходимости cookie приложения. Файл cookie храните с правами `0600` вне Git. Не передавайте секреты в аргументах. Для мониторинга и деплоя требуется отдельная служебная идентификация с коротким сроком, проверкой issuer, audience, срока, scope и разрешённых GET для обоих доменов, например `/`, `/api/sprints/current` и `/api/projects?limit=1`. В шаблоне доступ по произвольному Bearer выключен. До настройки служебного входа не переносите пользовательскую сессию в таймер. Контролируйте ожидаемые данные и тип ответа, отвергайте перенаправление на вход и HTML вместо JSON.

## Обновление и восстановление доступа

До обновления сделайте защищённую резервную копию БД Authentik и `/data`. Отдельно сохраните `AUTHENTIK_SECRET_KEY`, ключи подписи и секреты клиентов. Проверьте восстановление в изоляции. Обновляйте Server и Worker согласованно после проверки миграций. Не откатывайте образ на несовместимую версию БД.

Обычная выкладка dev не обновляет `infra/access` и [`infra/deploy`](../deploy). Администратор отдельно утверждает изменение, сохраняет предыдущие файлы, образ, назначение групп и доступ к секретам в закрытом хранилище, повторяет установку и проверки. Владелец группы пересматривает состав через админку. Правка персонального состава не требует изменения Git.

При отказе используйте защищённую консоль или административный туннель. Оставьте внешний доступ закрытым. Проверьте `/ready`, время ВМ, DNS, TLS, discovery, callback, доступ к ключам и выдачу `groups`. При ошибке политики восстановите ранее проверенный защищённый набор, выполните `nginx -t`, пересоздайте только `gateway` и повторите тесты отказа и разрешения. Если защищённой версии ещё нет, держите сайты в режиме обслуживания. Не отключайте `auth_request` и не открывайте прямые порты.

При компрометации отзовите доступ у провайдера, закройте активные соединения, замените ключ cookie и затронутые секреты, пересоздайте шлюз и проверьте, что старые сессии отвергаются. Отдельно завершите сессии приложений и панелей.
