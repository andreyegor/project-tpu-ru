# Интеграции и фоновые задачи

[Бэкенд](../../apps/backend/README.md) · [Конфигурация](configuration.md) · [Данные](database.md) · [Поиск на стенде](../local-development.md#поиск-и-эмбеддинги)

## Что запускается вместе с сервером

В [local](../../apps/backend/src/main/scala/ru/tpu/project/app/run/local/Server.scala), [dev](../../apps/backend/src/main/scala/ru/tpu/project/app/run/dev/Server.scala)
и [prod](../../apps/backend/src/main/scala/ru/tpu/project/app/run/prod/Server.scala) каждый экземпляр сервера поднимает
свои потоки FS2. Задачи выполняются параллельно с обслуживанием HTTP.
Расписание задаётся в Scala. Время следующего запуска зависит от старта
процесса и типа таймера. Ошибки отдельного запуска попадают в журнал.

| Задача | Первый запуск | Повтор в local | Повтор в dev и prod |
| --- | --- | --- | --- |
| [SyncProjectSearchJob](../../apps/backend/src/main/scala/ru/tpu/project/core/job/SyncProjectSearchJob.scala) | Сразу | Раз в минуту | Раз в час |
| [UpdateVectorsJob](../../apps/backend/src/main/scala/ru/tpu/project/core/job/UpdateVectorsJob.scala) | Сразу | С задержкой 15 секунд после прохода | Раз в 5 минут |
| [UpdateUserDataJob](../../apps/backend/src/main/scala/ru/tpu/project/core/job/UpdateUserDataJob.scala) | Через час | Раз в час | Раз в час |
| [GenerateSprintsJob](../../apps/backend/src/main/scala/ru/tpu/project/core/job/GenerateSprintsJob.scala) | Сразу | Раз в 24 часа | Раз в 24 часа |
| [AdvanceProjectStatusJob](../../apps/backend/src/main/scala/ru/tpu/project/core/job/AdvanceProjectStatusJob.scala) | Сразу | Задержка до ближайшей полуночи UTC, затем повтор с той же задержкой | Как в local |

Для смены статусов сервер один раз вычисляет `delayUntilNextMidnight` при
построении потока. `Stream.awakeDelay` повторяется без ограничения, поэтому
добавленный за ним `awakeEvery(24.hours)` при обычной работе не начинает
выполняться. При расследовании перехода проверьте фактическое время запусков
по сообщениям `AdvanceProjectStatusJob: checking`.

## Поиск проектов

[MeilisearchProjectClient](../../apps/backend/src/main/scala/ru/tpu/project/infra/client/meilisearch/MeilisearchProjectClient.scala)
настраивает индекс `projects`. Фильтры включают ID, статус, теги, типы ролей,
участников, владельца и тип проекта. Внутри фильтра используется `IN`,
разные фильтры соединяются через `AND`. Например, запрос ниже выбирает
короткую страницу проектов одного из двух статусов, начиная с новых.

```bash
curl -q -fsS -G "http://127.0.0.1:${BACKEND_PORT:-8080}/api/projects" \
  -d 'status=Recruiting' -d 'status=InProgress' -d 'sort=created_desc' -d 'limit=3'
```

В [каталоге](architecture.md#чтение-каталога) работают три механизма обновления.

- При создании проекта, применении правок или одобрении предложения
  сервис повторно читает проект и отправляет документ в индекс. При ошибке
  `Project re-index failed` запись в PostgreSQL сохраняется.
- `SyncProjectSearchJob` получает список ID из БД, читает ID в индексе
  страницами по 1000, отправляет проекты пакетами по 100 и удаляет из индекса
  документы, которым больше не соответствует проект в БД. Задача использует
  уже сохранённые векторы.
- `UpdateVectorsJob` выбирает за проход до 20 проектов и затем до 20 пользователей
  с `vectors_outdated = TRUE`. Для каждого объекта готовит два текста,
  отдельно по навыкам и по содержимому. [Клиент Infinity](../../apps/backend/src/main/scala/ru/tpu/project/infra/client/infinity/InfinityEmbeddingClient.scala)
  отправляет `POST /embeddings` и восстанавливает порядок результатов по `index`.
  Для каждого текста нужен один результат с уникальным индексом от 0 до числа
  текстов минус один. Все векторы должны быть непустыми и одной размерности.
  При нарушении этих условий клиент отклоняет весь ответ до записи данных.
  Задача сохраняет векторы в PostgreSQL и передаёт документы проектов в Meilisearch.
  При наличии обоих векторов используется их покомпонентное среднее.

При `sort=relevance` [ProjectService](../../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProjectService.scala)
загружает вектор вошедшего пользователя. Если он есть, клиент поиска включает
гибридный поиск с `semanticRatio=0.5`. Для гостя, сортировки по дате и при
отсутствии вектора запрос обходится без гибридного режима.
Значение `roles[].relevance` в [ответе](../../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProjectRoleView.scala)
сервис считает отдельно по навыкам. Например, совпадение двух навыков из трёх
для того же типа роли даёт `0.67`. Этот расчёт выполняется для вошедшего
пользователя при поиске по релевантности.

### Как проверить рассинхронизацию

1. Сравните карточку по ID и выдачу с теми же правами, статусом и фильтрами.
   Проверьте `offset`, `onlyApplied` и наличие нужной страницы.
2. Выполните [контрольный запрос размерностей](../local-development.md#поиск-и-эмбеддинги).
   Для чистого локального набора ожидаются восемь проектов с двумя векторами
   размерности 312 и ни одного проекта с `vectors_outdated = TRUE`.
3. Сопоставьте логи трёх сервисов. Перед публикацией удалите персональные данные.

```bash
python3 infra/local/local-stand.py logs backend sentence-transformer meilisearch
```

| Признак | Что проверить |
| --- | --- |
| `MEILI_ERROR`, `MEILI_TIMEOUT`, `Failed to patch Meilisearch settings` | Доступность узла из сети бэкенда и права ключа на индекс. [MeilisearchRawClient](../../apps/backend/src/main/scala/ru/tpu/project/infra/client/meilisearch/MeilisearchRawClient.scala) регистрирует сбой настройки без остановки сервера. |
| `INFINITY_TIMEOUT`, `INFINITY_ERROR` | Готовность модели и журналы `sentence-transformer`. В [local](../../apps/backend/src/main/scala/ru/tpu/project/app/run/local/ModulesBuilder.scala) клиент Infinity имеет таймаут 10 минут. |
| `VECTOR_COUNT_MISMATCH`, `INFINITY_INVALID_JSON` или ошибка размерности | Проверьте число ответов на тексты и размерность. [InfinityConfig](../../apps/backend/src/main/scala/ru/tpu/project/infra/client/infinity/InfinityConfig.scala) передаёт `sentence-transformers/all-mpnet-base-v2`, а [локальный Compose](../../infra/local/compose.yml) и [dev](../../infra/dev/compose.yml) загружают `cointegrated/rubert-tiny2`. Для БД и индекса ожидается 312 чисел. При замене образа проверьте реальный ответ. |
| Векторы рассчитаны, но документ не находится | Проверьте выполнение задач самого Meilisearch. HTTP-успех при отправке пакета подтверждает его приём. Завершение индексации проверяйте повторным поиском. |

## Обновление пользователей

[OauthSessionsDoobie.findNewestOlderThanAndRevoke](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/OauthSessionsDoobie.scala)
выбирает пользователей, чья последняя неотозванная OAuth-сессия выдана
как минимум пять суток назад. Репозиторий помечает их прежние активные OAuth-сессии
отозванными. `UpdateUserDataJob` обновляет данные через
[UniversityApi](../../apps/backend/src/main/scala/ru/tpu/project/core/algebra/client/university/UniversityApi.scala),
синхронизирует роль студента и сохраняет новую OAuth-сессию.

При `ClientError` задача вызывает `sessionRepo.revokeAll` для пользователя.
Другие типизированные ошибки на этапе обработки пользователя отмечаются как
`Transient error`. При неожиданных выходах из аккаунта сопоставьте время
ошибки с журналом этой задачи и [правилами обновления сессии](access.md#жизненный-цикл-сессии).

## Спринты и статусы проектов

`GenerateSprintsJob` обрабатывает текущий месяц и три следующих включительно.
Для каждого месяца [Sprint.calculateDefaultSprints](../../apps/backend/src/main/scala/ru/tpu/project/core/domain/project/sprint/Sprint.scala)
формирует два спринта. [SprintDoobie.saveMany](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/SprintDoobie.scala)
пропускает уже существующие ID. Текущий месяц берётся через `YearMonth.now()`
с часовым поясом JVM.

`AdvanceProjectStatusJob` сверяет дедлайны с датой UTC. За один проход для
проекта возможен один [переход](../domain.md#жизненный-цикл-проекта).
Если несколько дедлайнов уже прошли, проверьте результат следующего
прохода и отдельно дождитесь обновления каталога через `SyncProjectSearchJob`.

## Изображения

[UploadRoutes](../../apps/backend/src/main/scala/ru/tpu/project/http/routes/upload/UploadRoutes.scala) реализует загрузку
через http4s. В OpenAPI для `POST /files/upload` есть схема ответа,
а формат отправки определяет сам обработчик.

1. Отправьте от имени вошедшего пользователя `multipart/form-data` с частью
   `image`. Допустимые значения `Content-Type` части — `image/jpeg`,
   `image/png`, `image/gif` и `image/webp`. Браузер выставляет границу
   multipart при передаче `FormData`.
2. Лимит сервера составляет 6 МиБ для всего тела запроса вместе с полями
   и заголовками частей. Нет поля — `400 MISSING_FIELD`, другой MIME-тип —
   `400 INVALID_FILE_TYPE`. Превышение лимита даёт `413 FILE_TOO_LARGE`
   в local и dev или `413 PAYLOAD_TOO_LARGE` в prod.
3. [LocalFileStorage](../../apps/backend/src/main/scala/ru/tpu/project/infra/storage/LocalFileStorage.scala) записывает
   данные в `UPLOAD_DIR` под случайным именем из 16 символов и расширением.
   Ответ содержит `url` вида `{PUBLIC_BASE_URL}/api/files/{filename}`.
4. [FileRoutes](../../apps/backend/src/main/scala/ru/tpu/project/http/routes/upload/FileRoutes.scala) выдаёт изображение
   через публичный `GET /api/files/{filename}`. Этот маршрут реализован
   отдельно от Tapir. Для некорректного имени или отсутствующего файла
   возвращается 404. При ошибке после пересоздания контейнера проверьте
   подключение тома и адрес, который видит браузер.
5. Для смены аватара передайте полученный URL полем `profilePicture`
   в `PUT /api/users/me/profilePicture`. Значение `null` очищает ссылку
   и снимает признак пользовательского аватара в
   [UserDoobie](../../apps/backend/src/main/scala/ru/tpu/project/infra/repository/UserDoobie.scala).
