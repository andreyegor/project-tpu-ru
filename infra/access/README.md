# Доступ к dev через Authentik

[Compose](compose.yml) запускает проект `access` с Authentik, worker, собственной
PostgreSQL и OAuth2 Proxy. Nginx и ttyd работают на хосте.
Обновляйте проект отдельно от приложения, из проверенной администратором
ревизии. Команды ниже предназначены для подготовленной ВМ. Они изменяют
настройки Authentik. Не меняйте ключ шифрования действующей установки.
Не запускайте настройку при каждой выкладке dev.

[Архитектура](../../docs/new-deploy.md#единый-вход-на-dev) · [Терминал](../../docs/dev-terminal.md)

## Настройка на подготовленной ВМ

1. Разместите содержимое `infra/access` вне рабочего дерева приложения под
   управлением root. Создайте защищённый `.env` по [шаблону](.env.example)
   с правами `0600`. Используйте отдельные случайные ключи и пароли, свободную
   подсеть и адрес шлюза Docker. Сохраните действующие секреты при обновлении.
   Укажите `TPU_PROFILE_API_KEY` для запросов профиля. Оставьте
   `INITIAL_ADMIN_TPU_USER_ID` и `INITIAL_ADMIN_TPU_UNTIL` пустыми.
2. У ТПУ зарегистрируйте точный callback
   `https://devproject.red.tpu.ru/idp/source/oauth/callback/tpu/`.
   Подготовьте вне Git файл `/etc/project-access/registration.json`
   с правами `0600` в каталоге `0700`. Это объект JSON с пятью строковыми
   полями. В `client_id` и `client_secret` укажите регистрацию ТПУ, в
   `gateway_id` и `gateway_secret` повторите значения `OIDC_CLIENT_ID`
   и `OIDC_CLIENT_SECRET` из `.env`. В `emergency` укажите отдельный
   сильный пароль аварийной записи `akadmin`. Он применяется только при
   отсутствии пригодного пароля. Не передавайте содержимое файла в аргументах.
3. Из каталога проекта запустите Authentik. Порт 9000 должен быть доступен
   только по loopback. Дождитесь HTTP 200 и создания стандартных объектов
   Authentik, в том числе группы `authentik Admins` и сертификата подписи.

```sh
docker compose config --quiet
docker compose up -d postgres server worker
curl -fsS -o /dev/null http://127.0.0.1:9000/idp/-/health/ready/
```

4. Примените [группы и правила](authentik/dev-access.yaml), затем
   [настройте источник, потоки входа и приложение](authentik/provision.py).
   Команда также запрещает доступ к приложениям без привязок политик.
   Последняя команда отдельно проверяет две обязательные политики допуска
   и параметры TOTP. При ошибке оставьте внешний доступ закрытым.

```sh
docker compose exec -T worker ak apply_blueprint /blueprints/custom/dev-access.yaml
docker compose exec -T server python -m data.provision < /etc/project-access/registration.json
docker compose exec -T server python -m data.provision --check
```

5. Сверьте [конфигурацию Nginx](nginx/dev.conf) и её зависимости на ВМ,
   включая сертификаты, CA мониторинга, конфигурацию
   `/etc/nginx/project-sso/` и сокет ttyd. Подключите `dev.conf` один раз
   внутри `http` вместо старых виртуальных хостов. Проверьте `nginx -t`
   перед перезагрузкой конфигурации. Убедитесь, что из сети проекта доступен
   HTTPS с действующим сертификатом для
   `https://devproject.red.tpu.ru/idp/application/o/tpu-dev-access/.well-known/openid-configuration`.
   Значение `issuer` должно оканчиваться на `/idp/application/o/tpu-dev-access/`.
6. Запустите `docker compose up -d gateway`. Проверьте возврат OAuth2 Proxy на
   `https://devproject.red.tpu.ru/oauth2/callback`. Доступ к портам 4180
   и 9000 извне должен быть закрыт. Проверьте, что при остановке шлюза
   закрытые маршруты обоих доменов недоступны.

## Контракт входа

Сверьте источник `tpu` в `Directory → Federation and Social login`
с [адаптером](authentik/tpu_source.py). Каждый стенд использует собственную
регистрацию OAuth. Проверьте ответы ТПУ на тестовой учётной записи.

Адаптер начинает вход с `state`, `nonce` и PKCE S256. После возврата
проверяет состояние и обменивает код на токен. Дальнейшие запросы
относятся к тому же входу и используют один Bearer. Сначала `/check-token`
подтверждает принадлежность личного токена клиенту и его владельца.

| Ответ обмена | Проверка внешней личности |
| --- | --- |
| Есть `id_token` | Ключ из JWKS, подпись RS256, `iss`, `aud`, `iat`, `exp`, `nonce`. Поле `sub` должно совпасть с UserInfo, а почта должна иметь подтверждение `email_verified`. |
| Нет `id_token` | Профиль `/user`, совпадение `user_id`, логина из каталога, имени владельца токена и корпоративного адреса. Эта проверка не означает, что источник прислал `email_verified`. |

Некорректный `id_token` прерывает вход. Переход на упрощённую проверку
при ошибке подписи недопустим. В обеих ветках адаптер запрашивает профиль
API с `TPU_PROFILE_API_KEY` и сверяет `data.user_id` с владельцем токена,
а адрес почты — с данными источника. Явное `email_verified=false`
прерывает вход. Идентификатор проекта берётся только из `data.user_id`.
`sub` связывает идентичность OIDC, а `data.lichnost` даёт отображаемое имя.
Для существующей привязки дополнительно проверяются издатель, внешний
идентификатор, уникальность и активность пользователя. Не записывайте коды,
токены, профили и параметры возврата в журналы приложения.

## Политика доступа

В Authentik откройте `Applications → Applications → Проекты ТПУ · Dev`
и проверьте `Policy / Group / User Bindings`. В режиме `all` обязательны
`tpu-dev-admission` и [дополнительная проверка TOTP](authentik/panel_policy.py).
Администратору и разработчику требуется событие входа с подтверждённым TOTP
собственного устройства. Проверка действует на общий вход обоих сайтов dev.
После регистрации устройства завершите сеанс и войдите повторно с TOTP.

Профиль передаёт в `preferred_username` идентификатор `tpu_subject`
из проверенного профиля ТПУ. Nginx формирует `X-TPU-User` из ответа
шлюза и удаляет одноимённый заголовок клиента. Проверьте отказ при попытке
подмены. Без группы приложения закрыты. Выдавайте и отзывайте членство
по [инструкции администратора](../../docs/new-deploy.md#как-выдать-доступ-в-authentik).
Права в Komodo и PostgreSQL проверяйте отдельно.

## Отдельные клиенты OIDC

Проверьте правила [Blueprint](authentik/dev-access.yaml). Для подключения новых приложений к существующему шлюзу примените обновлённый Blueprint и предварительно проверьте `python -m data.provision --check` внутри server. При переходе со старого правила TOTP только для администраторов выполните `docker compose exec -T server python -m data.provision --upgrade-panel-mfa` до создания дополнительных привязок. Не перезаписывайте настройки уже действующего источника без сверки.

Создайте два confidential OAuth2/OIDC provider в Authentik и по одному Application для каждого. Секреты генерируйте раздельно, храните в закрытых окружениях соответствующих проектов.

| Параметр | Komodo | pgAdmin |
| --- | --- | --- |
| Slug приложения | `tpu-dev-komodo` | `tpu-dev-pgadmin` |
| Строгий redirect URI | `https://devproject.red.tpu.ru/deploy/auth/oidc/callback` | `https://devproject.red.tpu.ru/database/oauth2/authorize` |
| Правило ресурса | `tpu-dev-komodo-access` | `tpu-dev-pgadmin-access` |
| Параметры клиента | `KOMODO_OIDC_CLIENT_ID` и `KOMODO_OIDC_CLIENT_SECRET` в Komodo | `PGADMIN_CLIENT_ID` и `PGADMIN_CLIENT_SECRET` у dev |

Используйте authentication flow `tpu-sign-in`, authorization code, default provider authorization implicit consent, issuer на приложение, ключ подписи RS256, действующий scope `openid`, `tpu-dev-profile` и `tpu-dev-email`. Включите claims в ID token. На каждом приложении проверьте режим `all` для трёх обязательных правил — `tpu-dev-admission`, `tpu-dev-admin-login-totp` и правила ресурса из таблицы. При ошибке политики оставляйте вход закрытым.

Из сетей контейнеров проверьте HTTPS до `/idp/application/o/<slug>/.well-known/openid-configuration`, совпадение issuer с завершающим слешем и JWKS. Проверьте авторизацию через каждый callback в чистом профиле и отказ разработчику в Komodo. Никому не выдавайте глобального администратора через общий OIDC mapping. Для pgAdmin зарегистрируйте PostgreSQL как `postgres:5432` с БД `mydb` и отдельными персональными ролями. Пароль `PGADMIN_DEFAULT_PASSWORD` относится к служебной записи pgAdmin.

Dozzle использует [Forward Proxy](https://dozzle.dev/guide/authentication/forward-proxy). Nginx сам передаёт пользователя и роль `none` для чтения журналов. Оставляйте Docker-сеть Dozzle отдельной и не публикуйте его порт наружу. При смене сотрудника завершите все сессии по [инструкции](../../docs/new-deploy.md#как-отозвать-доступ-в-authentik).

## Одноразовое назначение администратора

1. Сверьте `data.user_id` кандидата с ТПУ по независимому каналу. После
   его первого входа через `/oauth2/start` проверьте в Authentik единственную
   привязку к источнику `tpu` и отсутствие групп. Вход в приложение пока закрыт.
2. В защищённом `.env` временно задайте `INITIAL_ADMIN_TPU_USER_ID` и
   `INITIAL_ADMIN_TPU_UNTIL`. Последнее значение можно вычислить командой
   `date -u -d '+20 minutes' +%s` на Linux. Обработчик принимает только
   будущее время Unix в секундах, до которого осталось не более 30 минут.
   Выполните `docker compose up -d --force-recreate --no-deps server`.
3. В чистом профиле браузера повторите вход кандидата и подтвердите TOTP.
   [Обработчик](authentik/tpu_bootstrap.py) сверяет пользователя, источник,
   свежесть профиля, текущую сессию и устройство. Он добавляет пользователя
   в `authentik Admins` и `tpu-dev-admins`, отзывает прежние сессии Authentik
   и сохраняет пустую группу-отметку `tpu-initial-admin-granted`
   в одной транзакции. Не изменяйте и не удаляйте отметку.
4. После попытки очистите обе переменные и той же командой пересоздайте
   `server`. Сверьте членство, отметку и новый вход с TOTP. Проверьте на
   тестовом стенде, что после отзыва обеих групп права не возвращаются
   при повторном входе и пересоздании контейнера.

## Проверка и восстановление

[Проверки политик](tests/bootstrap.py) выполняются на временной PostgreSQL. [Интеграционные тесты Nginx](tests/nginx.sh) используют изолированные заглушки. На ВМ дополнительно проверьте профиль ТПУ, отрицательный результат для неверного nonce и отсутствие доступа при недоступном шлюзе. Для возврата доступа используйте локальную консоль ВМ и закрытый вход akadmin. Сохраняйте доступ к прежней конфигурации до завершения приёмки. Не выставляйте внутренний порт Authentik наружу.
