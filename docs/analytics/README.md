# Выбытие проектов

[Отчёт](project-dropouts.sql) требует журнал `project_status_history` из
[миграции V21](../../apps/backend/src/main/resources/db/migration/V21__project_status_history.sql).
Запустите из корня репозитория в одной сессии PostgreSQL с правами чтения
таблиц и создания временных представлений.

```sh
psql -X -v ON_ERROR_STOP=1 -f docs/analytics/project-dropouts.sql \
  -c 'TABLE project_dropouts' \
  -c 'SELECT previous_status, count(*) FROM project_dropouts GROUP BY previous_status'
```

В отчёте одна строка на проект, который сейчас имеет статус `NotImplemented`.
Удаление через API сохраняет статус, поэтому проект остаётся в историческом
отчёте. Для выборки только действующих карточек соедините `project_dropouts`
с `active_projects` по `project_id`. Само удаление не означает выбытия.
Последний переход выбирается по номеру события, даже если время совпадает.
Для старых записей без перехода и проектов, созданных сразу в этом статусе,
поля события остаются `NULL`.

- `previous_status` и `dropped_at` показывают стадию перед выбытием и время перехода.
- `source` различает ручную смену (`manual`), фоновую задачу (`job`) и прямую запись (`sql`).
  Только фоновый переход из `RecruitmentCompleted` означает отсутствие участников
  (`reason = 'no_participants'`). Сервис не принимает комментарий при ручной остановке,
  поэтому её причина неизвестна.
- При выходе из `Completed` поле `completed_at` содержит время предшествующего
  перехода в этот статус, если он записан. Сам статус и дедлайны не подтверждают
  прохождение MVP или защиты.

[Регрессионный тест](project-dropouts-test.sql) создаёт временные таблицы
и откатывает транзакцию. Его можно выполнить в пустой тестовой базе.

```sh
psql -X -f docs/analytics/project-dropouts-test.sql
```
