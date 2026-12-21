# Изменение и проверка Scala API

[Бэкенд](../../apps/backend/README.md) · [Архитектура](architecture.md) · [Разработка в монорепозитории](../development.md) · [HTTP API](../api.md)

## Быстрая проверка

Запускайте команды из корня репозитория. [Сборка](../../apps/backend/build.sbt) использует
Scala 3.7.1, [проект sbt](../../apps/backend/project/build.properties) фиксирует sbt 1.11.5.
Используйте JDK 25, как в [Backend CI](../../.github/workflows/backend.yml).
Для проверки только Scala можно обойтись без фронтендов и Docker.

```bash
java -version
(cd apps/backend && sbt "compile" "Test/compile")
(cd apps/backend && sbt "testOnly *ProjectServiceSpec")
make test-backend
```

`Test/compile` проверяет компиляцию тестов. `testOnly` запускает выбранный
набор, `make test-backend` — все тесты без PostgreSQL. Если не выбрано ни одного
теста, проверьте имя класса и кавычки вокруг команды с `*`.

[OpenApiContractSpec](../../apps/backend/src/test/scala/ru/tpu/project/app/run/OpenApiContractSpec.scala)
запускает генератор в отдельной JVM и проверяет YAML во временном каталоге.
Тесты проверяют уникальность идентификаторов операций, ссылки на схемы, методы
редактирования чекпоинтов и профиля, обязательность тела при смене статуса
и варианты правок проекта. Для сравнения с файлами репозитория запускайте
[`make check-api`](../development.md#изменение-api).

## Тесты с PostgreSQL

`make test-backend-integration` запускает [PostgresIntegrationSpec](../../apps/backend/src/test/scala/ru/tpu/project/integration/PostgresIntegrationSpec.scala).
`make coverage-backend` запускает и обычные, и интеграционные тесты с
[измерением покрытия](../development.md#покрытие-тестами). Запускайте эти
команды по очереди, они используют один каталог сборки sbt.

[Скрипт](../../apps/backend/scripts/with-test-postgres.sh) собирает образ
из [Dockerfile локального стенда](../../infra/local/db.dockerfile) и запускает
отдельный контейнер с временным хранилищем и случайным портом на `127.0.0.1`.
Он передаёт тестам порт и одноразовый пароль и останавливает контейнер при
выходе. Указывать параметры подключения к рабочей базе или запускать
Compose не требуется. Нужны Docker и OpenSSL.

[Тестовое приложение](../../apps/backend/src/test/scala/ru/tpu/project/integration/TestApi.scala)
применяет миграции Flyway и перед каждым сценарием заново создаёт тестовые
данные. Запросы проходят через маршруты локального профиля, сервисы и
репозитории Doobie. Ответы внешнего поиска и векторной модели подменяются
в памяти. Для проверки реальных сервисов используйте [стенд](#проверка-на-стенде).

## Как добавить метод

Для примера рассмотрим запрос к проектам, доступный только владельцу.
За образец проверки владельца можно взять
[ProposalService.cancelMyProposal](../../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProposalService.scala).
До изменения решите, какие роли могут читать и менять объект, что вернётся
при отсутствии объекта и как обработать повторную запись.

1. **Модели.** Проверьте существующие [доменные типы](../../apps/backend/src/main/scala/ru/tpu/project/core/domain).
   Для запроса и ответа определите ограничения полей, кодеки Circe и `Schema`
   Tapir. Для полиморфной модели сравните сериализацию каждой ветви и поле
   `type`, как в [ProjectResponse](../../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProjectResponse.scala).
   Тестируйте декодирование невалидного значения. В OpenAPI ограничение
   доменного типа может быть выражено только как `string`.
2. **Хранение.** Опишите метод в [ProjectRepository](../../apps/backend/src/main/scala/ru/tpu/project/core/algebra/repository/project/ProjectRepository.scala),
   реализуйте SQL в [ProjectDoobie](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/ProjectDoobie.scala).
   Для изменения схемы добавьте [миграцию](database.md).
   Связанные записи объединяйте в одну [транзакцию](architecture.md#граница-транзакции-на-примере-часов).
3. **Сервис.** Принимайте ID действующего пользователя из серверной проверки
   сессии. Загрузите ресурс и проверьте владельца. Если сценарий требует
   отдельного полномочия, проверьте и его. Для отсутствующего объекта
   преобразуйте `Option` в `RepositoryError.NotFound` через `EitherT.fromOption`.
   Поднимайте ошибки репозитория к `AppError` через `.leftWiden[AppError]`.
4. **Маршрут.** В [ProjectRoutes](../../apps/backend/src/main/scala/ru/tpu/project/http/routes/project/ProjectRoutes.scala)
   задайте путь, входы, успешный ответ и `errorOut`. Для обязательного
   входа подключите `securityIn(accessCookieInput)` и
   [securityLogic](../../apps/backend/src/main/scala/ru/tpu/project/http/middleware/AuthenticationMiddleware.scala).
   Передайте ID и декодированные параметры в сервис. Добавьте серверный
   обработчик в список `serverInterpreter.toRoutes` и описание метода
   в `authedEndpoints`. Для гостевой операции используйте `publicEndpoints`.
5. **Регистрация.** Если нужна новая группа маршрутов, обновите
   [Modules](../../apps/backend/src/main/scala/ru/tpu/project/app/domain/Modules.scala), сборку зависимостей и `Routes.make`
   во всех профилях. Добавьте группу в [GenerateOpenApi](../../apps/backend/src/main/scala/ru/tpu/project/app/run/GenerateOpenApi.scala).
   Регистрация в сервере и генераторе выполняется раздельно. Например,
   [SettingsRoutes](../../apps/backend/src/main/scala/ru/tpu/project/http/routes/settings/SettingsRoutes.scala) существует
   в исходниках, но в текущих профилях и контракте группа не подключена.
6. **Клиенты.** Перегенерируйте контракт и сверьте ответ с моделями
   [витрины](../../apps/frontend-main/README.md) и [админки](../../apps/frontend-admin/README.md).
   При изменении полей проекта проверьте поисковый документ и состав текстов
   в [UpdateVectorsJob](../../apps/backend/src/main/scala/ru/tpu/project/core/job/UpdateVectorsJob.scala).

| Профиль | Сборка зависимостей | Публикация маршрутов |
| --- | --- | --- |
| local | [ModulesBuilder](../../apps/backend/src/main/scala/ru/tpu/project/app/run/local/ModulesBuilder.scala) | [Routes](../../apps/backend/src/main/scala/ru/tpu/project/app/run/local/Routes.scala) |
| dev | [ModulesBuilder](../../apps/backend/src/main/scala/ru/tpu/project/app/run/dev/ModulesBuilder.scala) | [Routes](../../apps/backend/src/main/scala/ru/tpu/project/app/run/dev/Routes.scala) |
| prod | [ModulesBuilder](../../apps/backend/src/main/scala/ru/tpu/project/app/run/prod/ModulesBuilder.scala) | [Routes](../../apps/backend/src/main/scala/ru/tpu/project/app/run/prod/Routes.scala) |

## Что проверять тестами

| Изменение | Образец теста | Обязательная для сценария проверка |
| --- | --- | --- |
| Ограничения полей | [LimitedStringSpec](../../apps/backend/src/test/scala/ru/tpu/project/core/domain/common/strings/LimitedStringSpec.scala), [CourseAndSchoolSpec](../../apps/backend/src/test/scala/ru/tpu/project/core/domain/user/roles/student/CourseAndSchoolSpec.scala) | Граничные значения и ошибки декодирования |
| Создание и редактирование проекта | [ProjectServiceSpec](../../apps/backend/src/test/scala/ru/tpu/project/core/service/project/ProjectServiceSpec.scala) | Разрешённый переход, отказ в доступе, занятые места, пропущенные и явно удаляемые роли |
| Вход и обновление сессии | [AuthServiceSpec](../../apps/backend/src/test/scala/ru/tpu/project/core/service/auth/AuthServiceSpec.scala), [SessionSpec](../../apps/backend/src/test/scala/ru/tpu/project/core/domain/session/SessionSpec.scala) | Успех, истечение, отзыв и повторное использование |
| Профиль и права | [UserServiceSpec](../../apps/backend/src/test/scala/ru/tpu/project/core/service/user/UserServiceSpec.scala), [UserDoobieSpec](../../apps/backend/src/test/scala/ru/tpu/project/infra/repository/UserDoobieSpec.scala) | Несколько ролей, исключённое полномочие, попытка изменить автоматически управляемую роль |
| Университетский клиент | [TpuApiClientSpec](../../apps/backend/src/test/scala/ru/tpu/project/infra/client/tpu/TpuApiClientSpec.scala), [MockApiClientSpec](../../apps/backend/src/test/scala/ru/tpu/project/infra/client/uniMock/MockApiClientSpec.scala) | Успех и отказ внешней системы, локальный профиль без ключей ТПУ |
| Фоновые обновления | [UpdateUserDataJobSpec](../../apps/backend/src/test/scala/ru/tpu/project/core/job/UpdateUserDataJobSpec.scala) | Пустая выборка, обновление роли, отказ клиента, отзыв сессий |
| Запуск local | [LocalStartupSpec](../../apps/backend/src/test/scala/ru/tpu/project/app/run/local/LocalStartupSpec.scala), [LocalStandSpec](../../apps/backend/src/test/scala/ru/tpu/project/app/run/local/LocalStandSpec.scala) | Изолированное окружение, cookie, зависимости и конфигурация модели |

Отделяйте проверки бизнес-логики от реальных запросов к PostgreSQL.
Например, [SessionDoobieSpec](../../apps/backend/src/test/scala/ru/tpu/project/infra/repository/SessionDoobieSpec.scala)
проверяет данные сессии в памяти. Для изменения `UPDATE … RETURNING`
воспроизведите обновление и повторное использование одной сессии
на [изолированном стенде](../local-development.md#выбор-проекта).
Для изменений часов проверьте повторную отправку, попытку уменьшения,
задолженность и срок действия [разблокировки](../domain.md#спринты-часы-и-блокировки).

## Форматирование и контракт

Сначала посмотрите рабочее дерево. Команда форматирования перезаписывает
исходники и тесты по [Scalafmt](../../apps/backend/.scalafmt.conf) и [Scalafix](../../apps/backend/.scalafix.conf).
Проверьте итоговый diff перед коммитом.

```bash
git status -sb
(cd apps/backend && sbt "scalafmtAll; compile; Test/compile; scalafixAll")
git diff -- apps/backend/src
```

Для изменения HTTP-контракта понадобятся [Node.js и pnpm](../development.md#подготовка).
`make generate-api` запускает Scala-генератор, затем `openapi-typescript`.
Проверьте поля и ошибки, обновите оба интерфейса и тесты.

```bash
make install
make generate-api
git diff -- contracts/openapi.yaml packages/api-client/src/schema.ts
make test
make build
```

На чистом коммите или после добавления ожидаемых изменений в индекс
выполните `make check-api`. Команда проверяет воспроизводимость файлов.
Затем сравните сам ответ сервера с описанием операции, включая один
успех и один отказ. [GitHub Actions](../development.md#проверки-github-actions)
может отправить исправления форматирования и сгенерированные файлы в ветку
внутреннего PR. Изменения поведения обоих клиентов проверяйте отдельно.

## Проверка на стенде

- [Вход и профиль](../local-development.md#вход-обновление-сессии-и-выход).
  Проверьте обновление и выход, затем запрос без сессии. После правок OAuth
  пройдите [вход в браузере](../local-development.md#вход-через-браузер).
- [Модерация проекта](../local-development.md#изменение-проекта-через-модерацию).
  Сопоставьте ответ на PATCH, содержимое предложения и повторное чтение карточки.
- [Поиск и эмбеддинги](../local-development.md#поиск-и-эмбеддинги).
  Сравните результаты для гостя и модератора, проверьте размерности векторов.
- [Диагностика](../local-development.md#диагностика). Если прямой запрос
  работает, повторите его через прокси обоих приложений. При несовпадении
  проверьте адрес, префикс маршрута и [условия передачи cookie](access.md#cookie-и-прокси).
