# Исследование: API обновления проекта vs обновления пользователя

## TL;DR

API обновления проекта (`PATCH /api/projects/{projectId}`) использует **полную замену** (replace-all) для всего запроса — все поля обязательны. API обновления пользователя (`PATCH /api/users/me`) — **частичное обновление** (patch-merge), каждое поле `Option`-ально. Семантика ролей проекта особенно неочевидна.

---

## 1. Как работает обновление пользователя (`PATCH /api/users/me`)

### DTO: [`UpdateProfileMetaRequest`](file:///c:/Users/Pavel/IdeaProjects/tpu-vitrina-test/src/main/scala/ru/tpu/project/core/service/user/UpdateProfileMetaRequest.scala)

```scala
case class UpdateProfileMetaRequest(
  bio: Option[SafeString[0, 512]] = None,
  skills: Option[List[UserRoleTypeSkillIds]] = None,
  messengers: Option[UserMessengers] = None,
  portfolioLink: Option[Option[Link]] = None,
  interests: Option[SafeString[100, 500]] = None
)
```

**Семантика**: каждое поле обёрнуто в `Option`. `None` = "не трогать", `Some(v)` = "обновить". Клиент передаёт **только те поля**, которые хочет поменять.

---

## 2. Как работает обновление проекта (`PATCH /api/projects/{projectId}`)

### DTO: [`UpdateProjectRequest`](file:///c:/Users/Pavel/IdeaProjects/tpu-vitrina-test/src/main/scala/ru/tpu/project/core/service/project/UpdateProjectRequest.scala)

```scala
sealed trait UpdateProjectRequest:
  def title: SafeString[35, 100]       // ОБЯЗАТЕЛЬНО
  def description: SafeString[100, 500] // ОБЯЗАТЕЛЬНО
  def roles: List[RoleUpdateDto]        // ОБЯЗАТЕЛЬНО (!)
  def primaryTagId: ProjectTagId        // ОБЯЗАТЕЛЬНО
  def tagIds: Set[ProjectTagId]         // ОБЯЗАТЕЛЬНО
  def repository: List[ProjectPlatformLink]
  def taskTracker: List[ProjectPlatformLink]
  def otherPlatforms: List[ProjectPlatformLink]
  def customCheckpoints: List[ProjectCheckpoint]
```

> [!WARNING]
> **Все поля обязательны, нет ни одного `Option`.** Несмотря на `PATCH`-метод, это по факту **полная замена** всего состояния проекта.

---

## 3. Неочевидная семантика ролей (`ProjectRole`)

Роли передаются через [`RoleUpdateDto`](file:///c:/Users/Pavel/IdeaProjects/tpu-vitrina-test/src/main/scala/ru/tpu/project/core/service/project/UpdateProjectRequest.scala#L133-L138):

```scala
case class RoleUpdateDto(
  roleId: Option[ProjectRoleId],  // None = СОЗДАТЬ НОВУЮ роль; Some(id) = ОБНОВИТЬ существующую
  roleTypeId: ProjectRoleTypeId,
  placesCount: Int,
  minPlacesCount: Int,
)
```

### Логика в [`ProjectService.updateProject`](file:///c:/Users/Pavel/IdeaProjects/tpu-vitrina-test/src/main/scala/ru/tpu/project/core/service/project/ProjectService.scala#L198-L288)

existingRoleIds  = существующие роли проекта в БД
incomingRoleIds  = req.roles.flatMap(_.roleId)   // только те, где roleId задан

roleIdsToDelete  = existingRoleIds -- incomingRoleIds  // удалить всё, что не прислано
rolesToUpdate    = req.roles где roleId.isDefined       // обновить
rolesToInsert    = req.roles где roleId.isEmpty         // создать новые

### Фактическая семантика: **set-reconciliation** (согласование множеств)

Клиент передаёт **полный желаемый список ролей**:

- Роль с `roleId = Some(existingId)` → **UPDATE** записи
- Роль с `roleId = None` → **INSERT** новой роли
- Существующая роль, **не упомянутая** в запросе → **DELETE** (если не занята участником)

> [!CAUTION]
> **Забыть передать роль = удалить её из проекта.** Клиент обязан каждый раз присылать весь список ролей. Это "молчаливый" побочный эффект, который трудно заметить.

### Защита от удаления занятых ролей

```scala
occupiedRoles <- projectRepo.getOccupiedRoles(roleIdsList)
_ <- EitherT.cond[F](
  occupiedRoles.isEmpty,
  (),
  ValidationError.Invalid("ROLES_OCCUPIED", "...")
)
```

Если роль, которую хотят удалить, уже занята участником — возвращается ошибка `422`. Это единственная защита.

### Ограничения для менторов

```scala
val attemptsToModifyRolesOrTags = req.roles.nonEmpty || req.tagIds.nonEmpty
EitherT.cond[F](!attemptsToModifyRolesOrTags, (), AccessError.Forbidden(...))
```

> [!NOTE]
> Ментор не может менять роли и теги. Но проблема в том, что `roles` — обязательное поле! Ментор вынужден передавать `roles = []`, а это будет воспринято как «удалить все роли» и упадёт ошибкой `ROLES_OCCUPIED` или — хуже — удалит незанятые роли. Логика для менторов broken by design.

---

## 4. Сравнительная таблица подходов

| Аспект | `PATCH /users/me` | `PATCH /projects/{id}` |
| --- | --- | --- |
| **Стиль** | Patch-merge (RFC 7396) | Replace-all (де-факто PUT) |
| **Поля** | Все `Option`, по умолчанию `None` | Все обязательны |
| **Отсутствие поля** | «Не трогать» | Ошибка десериализации |
| **Семантика ролей** | N/A | Set-reconciliation (неявная) |
| **Риск случайного удаления** | Нет | Да (если забыть роль в списке) |
| **Удобство клиента** | Высокое | Низкое |
| **HTTP-семантика PATCH** | ✅ Корректная | ❌ Нарушена |

---

## 5. Что нужно изменить (по словам напарника)

Привести `UpdateProjectRequest` к той же модели, что и `UpdateProfileMetaRequest`:

### Желаемое состояние

```scala
case class UpdateProjectRequest(
  title: Option[SafeString[35, 100]] = None,
  description: Option[SafeString[100, 500]] = None,
  roles: Option[List[RoleUpdateDto]] = None,   // None = не трогать роли
  primaryTagId: Option[ProjectTagId] = None,
  tagIds: Option[Set[ProjectTagId]] = None,
  repository: Option[List[ProjectPlatformLink]] = None,
  taskTracker: Option[List[ProjectPlatformLink]] = None,
  otherPlatforms: Option[List[ProjectPlatformLink]] = None,
  customCheckpoints: Option[List[ProjectCheckpoint]] = None,
  // prdMeta тоже Option по типу проекта
)
```

- `None` для `roles` = «не трогать роли»
- `Some(List(...))` = «применить set-reconciliation к этому списку»
- Убрать discriminated union (`Study`/`Case`/`Real`) или сделать `prdMeta: Option[UpdatePrdMeta]`

### Затронутые файлы

| Файл | Изменение |
| --- | --- |
| [`UpdateProjectRequest.scala`](file:///c:/Users/Pavel/IdeaProjects/tpu-vitrina-test/src/main/scala/ru/tpu/project/core/service/project/UpdateProjectRequest.scala) | Все поля → `Option`, рефакторинг sealed trait |
| [`ProjectService.scala`](file:///c:/Users/Pavel/IdeaProjects/tpu-vitrina-test/src/main/scala/ru/tpu/project/core/service/project/ProjectService.scala#L198) | Обработка `Option`-полей в `updateProject` |
| [`DtoProjectUpdate.scala`](file:///c:/Users/Pavel/IdeaProjects/tpu-vitrina-test/src/main/scala/ru/tpu/project/core/domain/project/usecase/dto/DtoProjectUpdate.scala) | Поля также становятся `Option` |
| [`ProjectDoobie.scala`](file:///c:/Users/Pavel/IdeaProjects/tpu-vitrina-test/src/main/scala/ru/tpu/project/infra/repository/ProjectDoobie.scala#L478) | Условные SQL-запросы только для заданных полей |
| [`ProjectServiceSpec.scala`](file:///c:/Users/Pavel/IdeaProjects/tpu-vitrina-test/src/test/scala/ru/tpu/project/core/service/project/ProjectServiceSpec.scala) | Обновление тестов |
