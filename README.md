# Витрина проектов ТПУ

Студенты находят проекты и подают заявки на роли. Наставники собирают команды
и выставляют часы. В панели управления администраторы и модераторы работают
с проектами, жалобами и справочниками.

[Карта документации](docs/README.md) · [Локальный стенд](docs/local-development.md) · [Методы HTTP](docs/api.md) · [Разработка](docs/development.md) · [CI](docs/development.md#проверки-github-actions)

[Выпуск dev и prod](docs/deploy.md) · [Сборка пакета](infra/ops/README.md) · [Доступ к панелям](infra/access/README.md) · [Терминал dev](docs/dev-terminal.md)

## Руководства по приложениям

| Приложение | Как устроено | Работа с приложением |
| --- | --- | --- |
| [Бэкенд](apps/backend/README.md) | [Архитектура](docs/backend/architecture.md) · [База данных](docs/backend/database.md) | [Настройки](docs/backend/configuration.md) · [Права](docs/backend/access.md) · [Интеграции](docs/backend/integrations.md) · [Тесты](docs/backend/development.md) |
| [Витрина](apps/frontend-main/README.md) | [Архитектура](docs/frontend-main/architecture.md) | [Экраны студента, наставника и модератора](docs/frontend-main/routes.md) · [Разработка](docs/frontend-main/development.md) |
| [Админка](apps/frontend-admin/README.md) | [Архитектура](docs/frontend-admin/architecture.md) | [Экраны, права и отчёты](docs/frontend-admin/routes.md) · [Разработка](docs/frontend-admin/development.md) |

Чтобы проследить одно действие от экрана до базы и проверить результат
во втором интерфейсе, откройте [сквозные сценарии](docs/integration.md).

## Первый запуск

Понадобятся Git, Make, Python 3 и Docker Compose v2 с поддержкой `up --wait`.
Обычный клон содержит все три приложения. Для запуска в контейнерах Java,
Node.js и pnpm на хосте не требуются. Команды выполняйте из корня репозитория.

Сначала проверьте, какие стенды уже работают.

```bash
docker compose ls -a
make init
make config status
```

Если проект `tpu-local-dev` или его порты заняты, выберите
[другое имя и свободные порты](docs/local-development.md#выбор-проекта).
Сохраните эти параметры в терминале до конца работы.

На своём стенде запустите сервисы и загрузите демонстрационные данные.
При первом запуске Docker скачает модель поиска, а sbt скомпилирует бэкенд.
Повторный `make seed` может перезаписать изменения в тестовых проектах.

```bash
make up
make config status
make seed
make smoke
```

Когда все шесть проверок пройдут, откройте [страницу входа](http://localhost:5173/login)
и выберите аккаунт в локальной заглушке ТПУ. Для админки выберите администратора
и откройте её в том же браузере. Ниже указаны адреса по умолчанию.

| Компонент | Адрес | Код и инструкции |
| --- | --- | --- |
| Витрина | [Каталог проектов](http://localhost:5173/projects/recruitment) | [apps/frontend-main](apps/frontend-main/README.md) |
| Панель управления | [Админка](http://localhost:5174) | [apps/frontend-admin](apps/frontend-admin/README.md) |
| Бэкенд | [Текущий спринт](http://localhost:8080/api/sprints/current) | [apps/backend](apps/backend/README.md) |
| Документация API | [Scalar](http://localhost:8082) | [OpenAPI](contracts/openapi.yaml) |

Для диагностики используйте `make status` и `make logs`. Перед остановкой
сверьте проект через `make config status`, затем выполните `make down`.
Данные останутся в томах Docker.

## Работа с кодом

- [Настройка окружения, тесты и сборки](docs/development.md) для Scala и обоих фронтендов.
- [Изменение API](docs/development.md#изменение-api) от маршрута Tapir до типов TypeScript.
- [Роли, проекты и оценивание](docs/domain.md) с пояснениями к правилам доступа.
- [История объединения репозиториев](docs/development.md#история-git) и поиск старых коммитов.
