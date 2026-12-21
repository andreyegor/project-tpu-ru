package ru.tpu.project.integration

import cats.effect.IO
import io.circe.Json
import org.http4s.Method.GET
import org.http4s.Method.POST

import ru.tpu.project.integration.TestApi.*

/** Catalogue IDs come from the API, just as they do in the project editor. */
object ProjectData:
  val originalTitle = "Система учёта результатов студенческих проектов"
  val updatedTitle = "Новая система учёта результатов студенческих проектов"
  val description = "Команда разрабатывает сервис для совместной работы над задачами. " * 2
  val checkpoints = json("""{"checkpoints":[
    {"title":"Набор","deadline":"2024-01-20"},
    {"title":"Начало","deadline":"2024-02-01"},
    {"title":"Завершение","deadline":"2024-02-29"}
  ]}""")

  def details(kind: String, goal: String): Json =
    val audience = json(s"""[{"title":"Студенты","minAge":18,"maxAge":30,"description":"$description"}]""")
    val prerequisites = description * 2
    kind match
      case "Study" => json(s"""{"prerequisites":"$prerequisites","projectGoal":"$goal","keyFunctionality":["$description"]}""")
      case "Case" => json(s"""{"prerequisites":"$prerequisites","projectGoal":"$goal","audience":$audience,
        "functional":["$description"],"problemStatement":"$description"}""")
      case "Real" => json(s"""{"productVision":"$description","projectGoal":"$goal","audience":$audience,
        "businessGoal":"$description","functional":["$description"],"nonFunctional":["$description"],
        "businessMetrics":["$description"],"projectPlan":["$description"]}""")

  def payload(api: TestApi, kind: String = "Study"): IO[Json] =
    import api.admin
    for
      partner <- admin.create("/partners", json("""{"name":"ТПУ"}"""), "partnerId")
      role <- admin.create("/role-types", json("""{"name":"Разработчик"}"""), "roleTypeId")
      skill <- admin.create("/skills", json(s"""{"skillName":"Scala","roleTypeId":"$role"}"""), "skillId")
      group <- admin.create("/tag-groups", json("""{"groupName":"Направление"}"""), "groupId")
      primary <- admin.create("/tags", json(s"""{"tagName":"Образование","groupId":"$group"}"""), "tagId")
      tag <- admin.create("/tags", json(s"""{"tagName":"Сервисы","groupId":"$group"}"""), "tagId")
      repository <- admin.create("/platforms", json("""{"name":"Git","category":"Repository"}"""), "platformId")
      tracker <- admin.create("/platforms", json("""{"name":"Issues","category":"TaskTracker"}"""), "platformId")
      points <- admin.create("/projects/checkpoints", checkpoints, "checkpointId")
    yield json(s"""{
      "type":"$kind","partnerId":"$partner","primaryTagId":"$primary","tagIds":["$tag"],
      "meta":{"title":"$originalTitle","description":"$description"},
      "prdMeta":${details(kind, description)},
      "roles":[{"roleTypeId":"$role","placesCount":1,"minPlacesCount":1,"skillIds":["$skill"]}],
      "checkpoints":"$points","customCheckpoints":[{"title":"Демонстрация","deadline":"2024-02-14"}],
      "repository":[{"platformId":"$repository","name":"Git","url":"https://example.org/repo"}],
      "taskTracker":[{"platformId":"$tracker","name":"Issues","url":"https://example.org/board"}],
      "otherPlatforms":[]
    }""")

  def create(api: TestApi): IO[String] =
    payload(api).flatMap(api.mentor.create("/projects", _, "projectId"))

  def recruit(api: TestApi): IO[(String, String)] =
    payload(api).flatMap(publish(api)(api.mentor, _))

  def publish(api: TestApi)(owner: api.ClientAs, data: Json): IO[(String, String)] =
    for
      id <- owner.create("/projects", data, "projectId")
      _ <- api.moderator.noContent(POST, s"/projects/$id/status/Recruiting", Json.obj())
      card <- api.student.request(GET, s"/projects/$id")
    yield (id, card.field[List[Json]]("roles").head.field[String]("roleId"))

  def applyFor(roleId: String): Json = json(s"""{"type":"Application","roleId":"$roleId"}""")
