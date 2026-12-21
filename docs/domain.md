# Как устроена витрина проектов

Наставник отправляет проект на проверку и после одобрения набирает команду.
Студент выбирает роль, подаёт заявку и после зачисления получает баллы за отработанные
часы. Модератор проверяет проекты и изменения, администратор управляет
правами и может снять блокировку оценивания.

Ниже описано поведение [бэкенда](../apps/backend/README.md).
Пути запросов указаны относительно базового адреса [API](../contracts/openapi.yaml).
На стандартном локальном стенде это `http://localhost:8080/api`.

## Роли и доступ

У пользователя может быть несколько [системных ролей](../apps/backend/src/main/scala/ru/tpu/project/core/domain/user/roles).
Сервер [объединяет их полномочия](../apps/backend/src/main/scala/ru/tpu/project/infra/repository/UserDoobie.scala)
и вычитает индивидуальные исключения. Для конкретного действия могут
понадобиться дополнительные условия, например владение проектом.

| Системная роль | Примеры полномочий |
| --- | --- |
| `Student` | Подать заявку и ответить на приглашение |
| `Mentor` | Создать проект, рассматривать заявки и выставлять часы в своём проекте |
| `Moderator` | Искать проекты во всех статусах, проводить модерацию, работать с жалобами |
| `Admin` | Управлять ролями и справочниками, проверять проекты, выставлять часы и снимать блокировки |

**Роль в проекте** описывает работу в команде,
требуемые навыки и число мест. Заявка привязана к конкретной роли через
`roleId`. Зачисление в команду занимает одно место.

## Жизненный цикл проекта

Черновик хранится отдельно в `/me/projects/draft`. При создании через
`POST /projects` проект получает статус `Pending`.

| Переход | Что его вызывает |
| --- | --- |
| `Pending` → `Recruiting` | Модератор или администратор открывает набор |
| `Pending` → `NeedsRework` или `Rejected` | Возврат на доработку или отказ с обязательным комментарием |
| `NeedsRework` → `Pending` | Повторная отправка на проверку |
| `Recruiting` → `RecruitmentCompleted` | Наступил срок первой контрольной точки |
| `RecruitmentCompleted` → `InProgress` | Наступил срок второй контрольной точки |
| `InProgress` → `Completed` | Наступил срок последней контрольной точки |
| `Recruiting`, `RecruitmentCompleted`, `InProgress` или `Completed` → `NotImplemented` | Пользователь с правом `CanNotImplementAnyProject` отмечает проект как нереализованный |

[Фоновая задача](../apps/backend/src/main/scala/ru/tpu/project/core/job/AdvanceProjectStatusJob.scala)
сравнивает сроки с текущей датой UTC и за один проход выполняет не более
одного перехода для каждого проекта. В поиске `GET /projects` без полномочия
`CanSearchAnyProjects` доступны только `Recruiting`, `RecruitmentCompleted`,
`InProgress` и `Completed`. Явный запрос закрытого для пользователя статуса,
например `Pending`, вернёт HTTP 403.

### Когда правка попадает в карточку

[Сервис проектов](../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProjectService.scala)
проверяет владельца, поля и статус при `PATCH /projects/{projectId}`.

- В `Pending` и `NeedsRework` изменения применяются сразу.
- В `Recruiting`, `RecruitmentCompleted` и `InProgress` сервер возвращает
  прежнюю карточку с `hasPendingProposal = true`. Повторная правка заменяет
  [ожидающее предложение](../apps/backend/src/main/scala/ru/tpu/project/infra/repository/ProjectProposalDoobie.scala).
  После [одобрения](../apps/backend/src/main/scala/ru/tpu/project/core/service/project/ProposalService.scala)
  обновляется сам проект. Для отклонения нужен комментарий.
- В `Completed`, `Rejected` и `NotImplemented` редактирование запрещено.

## Заявки и приглашения

Оба вида записей создаются через `POST /applications` при открытом наборе
и наличии свободного места. Пока запись в статусе `Pending`, отправитель может
её отменить (`Cancelled`), получатель — принять (`Approved`) или отклонить
(`Rejected`). Для смены статуса служит `POST /applications/{applicationId}/status/{status}`.

| Тип | Отправитель | Получатель |
| --- | --- | --- |
| `Application` | Студент | Владелец проекта |
| `Invitation` | Владелец проекта | Студент с указанным `studentId` |

У студента может быть до пяти ожидающих заявок. Приглашения в лимит не входят.
На `Study` подают заявки студенты первого и второго курсов, на `Real` —
третьего и четвёртого, на `Case` — с первого по четвёртый.

При создании приглашения [ApplicationService](../apps/backend/src/main/scala/ru/tpu/project/core/service/application/ApplicationService.scala)
сейчас проверяет курс отправителя. Поэтому наставник без студенческого
профиля может получить `NOT_A_STUDENT` даже при корректном `studentId`.

При одобрении [сервер проверяет занятость](../apps/backend/src/main/scala/ru/tpu/project/infra/repository/ApplicationDoobie.scala).
Место в другом проекте препятствует зачислению, пока тот не перешёл
в `Completed` или `NotImplemented`. После заполнения последнего места
остальные ожидающие записи на эту роль получают `Closed`.

## Спринты, часы и блокировки

В каждом месяце [два спринта](../apps/backend/src/main/scala/ru/tpu/project/core/domain/project/sprint/Sprint.scala).
Второй начинается 16-го числа, а в феврале — 15-го. Проекту соответствуют
спринты, которые хотя бы частично пересекают период от второй до последней
контрольной точки включительно.

Владелец с правом оценивания или администратор выставляет часы каждому
участнику за две недели спринта. Допустимы [целые значения от 0 до 40](../apps/backend/src/main/scala/ru/tpu/project/core/domain/project/sprint/WorkHours.scala)
за неделю. [Сервис учёта часов](../apps/backend/src/main/scala/ru/tpu/project/core/service/timesheet/TimesheetService.scala)
открывает оценивание через 3 и 10 дней с начала спринта по UTC. Если спринт
начался 1-го числа, за первую неделю можно выставить часы с 4-го, за вторую —
с 11-го. Последний день спринта входит в срок оценивания.

**Ноль часов и пропуск различаются.** При проверке задолженности сервер учитывает
текущих участников и прошедшие спринты, которые закончились в день вступления
студента или позже. Если хотя бы за одну неделю нет записи, сервер блокирует
выставление часов по всему проекту (`PROJECT_BLOCKED`). Явный ноль закрывает
эту неделю. Через `POST /admin/projects/{projectId}/unblock` администратор
на 14 дней снимает блокировку и разрешает запись за прошедшие спринты.
Срок открытия каждой недели сохраняется.

## Начисление баллов

[Запись часов и начисление](../apps/backend/src/main/scala/ru/tpu/project/infra/repository/SprintStudentHoursDoobie.scala)
происходят в одной транзакции. За каждый дополнительный час студент получает
один балл. Если заменить 4 часа на 6, начислятся 2 балла. Повторная отправка
6 часов не изменит баланс. Уменьшение вернёт `HOURS_DECREASE_NOT_SUPPORTED`.

В [кошельке](../apps/backend/src/main/scala/ru/tpu/project/core/domain/score/StudentWallet.scala)
баллы сначала идут на дисциплину до достижения цели (по умолчанию 60).
Остаток попадает в `storeCurrency`. Метод `GET /users/me/scores` возвращает
сумму `currentDisciplineScore` и `storeCurrency` в поле `totalScore`.
Для чтения чужого баланса через `GET /users/{targetId}/scores` нужно право
`CanViewAnyUserScores`. В текущем HTTP API нет операций покупки и списания.
