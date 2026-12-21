package ru.tpu.project.infra.client.meilisearch

import cats.effect.IO
import cats.effect.Ref
import io.circe.Json
import io.circe.syntax.*
import munit.CatsEffectSuite
import org.http4s.*
import org.http4s.circe.*
import org.http4s.client.Client
import org.http4s.implicits.*
import org.typelevel.ci.CIStringSyntax
import org.typelevel.log4cats.Logger
import org.typelevel.log4cats.slf4j.Slf4jLogger

import ru.tpu.project.core.Fixtures.*
import ru.tpu.project.core.algebra.client.search.*
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.ProjectStatus
import ru.tpu.project.core.domain.project.ProjectType

class MeilisearchProjectClientSpec extends CatsEffectSuite:
  given Logger[IO] = Slf4jLogger.getLogger[IO]
  private val query = ProjectSearchQuery("Scala", Nil, Nil, Nil, Nil, Nil, Nil, SearchSort.Relevance, 0, 20, false)

  private def search(handle: Request[IO] => IO[Response[IO]]): ProjectSearchClient[IO] =
    val http = Client.fromHttpApp(HttpApp[IO](handle))
    MeilisearchProjectClient.impl(MeilisearchRawClient.impl(MeilisearchConfig(uri"http://index.test", "key"), http), "projects")

  test("hybrid search combines all filters, sends the requested page and preserves ranked IDs"):
    val tag = project.primaryTag.tagId
    val role = project.roles.head.roleType.id
    val filtered = query.copy(
      projectTypes = List(ProjectType.Real, ProjectType.Study),
      statuses = List(ProjectStatus.Recruiting, ProjectStatus.Completed),
      tagIds = List(tag), roleTypeIds = List(role), userIds = List(studentId),
      managerIds = List(ownerId), offset = 12, limit = 3, sort = SearchSort.CreatedAtDesc
    )
    val api = search: req =>
      assertEquals(req.method, Method.POST)
      assertEquals(req.uri, uri"http://index.test/indexes/projects/search")
      assertEquals(req.headers.get(ci"Authorization").map(_.head.value), Some("Bearer key"))
      req.as[Json].map: body =>
        val fields = body.hcursor
        val filter = fields.get[String]("filter").fold(throw _, identity)
        assertEquals(filter.split(" AND ").toSet,
          Set(
            """id IN ["PROJECT1"]""", """status IN ["Recruiting", "Completed"]""",
            s"""tagIds IN ["${tag.value}"]""", s"""roleTypeIds IN ["${role.value}"]""",
            "userIds IN [30]", "managerId IN [10]", "projectType IN [Real, Study]"
          ))
        assertEquals(fields.get[String]("q"), Right("Scala"))
        assertEquals(fields.get[Int]("offset"), Right(12))
        assertEquals(fields.get[Int]("limit"), Right(3))
        assertEquals(fields.get[List[String]]("sort"), Right(List("createdAt:desc")))
        assertEquals(fields.get[List[Double]]("vector"), Right(List(1.0, 2.0)))
        assertEquals(fields.downField("hybrid").get[Double]("semanticRatio"), Right(0.5))
        assertEquals(fields.get[List[String]]("attributesToRetrieve"), Right(List("id")))
        Response[IO](Status.Ok).withEntity("""{"hits":[{"id":"PROJECT2"},{"id":"PROJECT1"}],"estimatedTotalHits":27}""")
    api.search(filtered, Some(Array(1d, 2d)), List(projectId)).value.map: result =>
      assertEquals(result, Right(ProjectSearchResult(List(ProjectId.unsafe("PROJECT2"), projectId), 27L)))

  test("simple queries do not send hybrid settings or an empty filter"):
    val api = search: req =>
      req.as[Json].map: body =>
        List("filter", "hybrid", "vector").foreach: key =>
          assertEquals(body.hcursor.get[Option[Json]](key), Right(None))
        assertEquals(body.hcursor.get[List[String]]("sort"), Right(List("createdAt:asc")))
        Response[IO](Status.Ok).withEntity("""{"hits":[],"estimatedTotalHits":0}""")
    assertIO(api.search(query.copy(sort = SearchSort.CreatedAtAsc)).value, Right(ProjectSearchResult(Nil, 0L)))

  test("indexing adds a vector only for supplied projects and skips an empty batch"):
    for
      posted <- Ref.of[IO, List[Json]](Nil)
      api = search: request =>
        assertEquals(request.uri.params.get("primaryKey"), Some("id"))
        request.as[Json].flatMap(body => posted.update(body :: _)).as(Response[IO](Status.Accepted))
      _ <- api.indexMany(Nil).value.rethrow
      _ <- api.indexMany(List(project, project.copy(id = ProjectId.unsafe("PROJECT2"))), Map(projectId -> Array(1d, 3d))).value.rethrow
      bodies <- posted.get
    yield
      assertEquals(bodies.size, 1)
      val docs = bodies.head.as[List[Json]].fold(throw _, identity)
      assertEquals(docs.size, 2)
      assertEquals(docs.head.hcursor.downField("_vectors").get[List[Double]]("default"), Right(List(1d, 3d)))
      assertEquals(docs.head.hcursor.get[List[Int]]("userIds"), Right(List(30)))
      assertEquals(docs.head.hcursor.get[String]("title"), Right(project.meta.title.value))
      assert(docs.last.hcursor.downField("_vectors").failed)

  test("a full page of document IDs triggers the next page, stats decode independently"):
    val ids = (1 to 1001).map(i => f"PRJ$i%05d").toList
    val api = search: req =>
      if req.uri.path.renderString.endsWith("/stats") then
        IO.pure(Response[IO](Status.Ok).withEntity("""{"numberOfDocuments":1001,"lastUpdate":"today"}"""))
      else
        val page = req.uri.params("offset").toInt
        assertEquals(req.uri.params("limit"), "1000")
        assertEquals(req.uri.params("fields"), "id")
        val documents = ids.slice(page, page + 1000).map(id => Json.obj("id" -> id.asJson))
        IO.pure(Response[IO](Status.Ok).withEntity(Json.obj("total" -> 1001.asJson, "results" -> documents.asJson)))
    for
      documents <- api.getAllIds.value
      stats <- api.getIndexStats.value
    yield
      assertEquals(documents.map(_.map(_.value)), Right(ids))
      assertEquals(stats, Right(IndexStats(1001L, Some("today"))))

  test("non-success statuses, invalid response shapes and transport failures retain error categories"):
    val unavailable = search(_ => IO.pure(Response[IO](Status.ServiceUnavailable)))
    val invalid = search(_ => IO.pure(Response[IO](Status.Ok).withEntity(Json.obj())))
    val offline = search(_ => IO.raiseError(new java.net.SocketTimeoutException("timed out")))
    for
      _ <- unavailable.setupIndex
      failedSearch <- unavailable.search(query).value
      failedStats <- unavailable.getIndexStats.value
      failedIds <- unavailable.getAllIds.value
      failedDelete <- unavailable.delete(projectId).value
      badSearch <- invalid.search(query).value
      badStats <- invalid.getIndexStats.value
      badIds <- invalid.getAllIds.value
      timeout <- offline.search(query).value
    yield
      assertEquals(failedSearch.left.map(_.code), Left("MEILI_ERROR"))
      assertEquals(failedStats.left.map(_.code), Left("MEILI_ERROR"))
      assertEquals(failedIds.left.map(_.code), Left("MEILI_ERROR"))
      assertEquals(failedDelete.left.map(_.code), Left("MEILI_ERROR"))
      assertEquals(badSearch.left.map(_.code), Left("MEILI_INVALID_JSON"))
      assertEquals(badStats.left.map(_.code), Left("MEILI_INVALID_JSON"))
      assertEquals(badIds.left.map(_.code), Left("MEILI_INVALID_JSON"))
      assertEquals(timeout.left.map(_.code), Left("MEILI_TIMEOUT"))
