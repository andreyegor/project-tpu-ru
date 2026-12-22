package ru.tpu.project.http.routes.checkpoint

import cats.data.EitherT
import cats.data.OptionT
import cats.effect.IO
import io.circe.parser.parse
import munit.CatsEffectSuite
import org.http4s.*
import org.http4s.implicits.*
import org.typelevel.ci.CIString

import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.algebra.repository.checkpoint.CheckpointRepository
import ru.tpu.project.core.algebra.repository.checkpoint.FindAllCheckpointsResult
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.AccessError
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoint
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpointId
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoints
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.session.SessionRefreshToken
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.service.checkpoint.CheckpointService
import ru.tpu.project.core.service.common.CheckCapabilities

class CheckpointRoutesSpec extends CatsEffectSuite:

  private val adminId = UserId(1)
  private val adminToken = "valid-admin-token"
  private val cpId = ProjectCheckpointId.unsafe("1234567890123456")

  private val initialItems = List(
    ProjectCheckpoint(SafeString.trust("Старт набора"), LocalDate.of(2026, 2, 1))
  )

  private val threeItemsJson =
    """{
      |  "checkpoints": [
      |    { "title": "Точка 1", "deadline": "2026-03-01" },
      |    { "title": "Точка 2", "deadline": "2026-04-01" },
      |    { "title": "Точка 3", "deadline": "2026-05-01" }
      |  ]
      |}""".stripMargin

  private def buildRoutes(): HttpRoutes[IO] =
    val store = new ConcurrentHashMap[String, ProjectCheckpoints]()
    store.put(cpId.value, ProjectCheckpoints(cpId, initialItems))

    val repo = new CheckpointRepository[IO]:
      override def create(checkpoints: List[ProjectCheckpoint]): EitherT[IO, RepositoryError, ProjectCheckpointId] =
        val newId = ProjectCheckpointId.random
        store.put(newId.value, ProjectCheckpoints(newId, checkpoints))
        EitherT.pure(newId)

      override def get(id: ProjectCheckpointId): EitherT[IO, RepositoryError, Option[ProjectCheckpoints]] =
        EitherT.pure(Option(store.get(id.value)))

      override def getCurrent: EitherT[IO, RepositoryError, Option[ProjectCheckpoints]] =
        EitherT.pure(Option(store.get(cpId.value)))

      override def findAll(offset: Int, limit: Int): EitherT[IO, RepositoryError, FindAllCheckpointsResult] =
        val all = store.values().toArray.toList.asInstanceOf[List[ProjectCheckpoints]].sortBy(_.id.value)
        EitherT.pure(FindAllCheckpointsResult(all.slice(offset, offset + limit), all.size.toLong, offset, limit))

      override def update(id: ProjectCheckpointId, checkpoints: List[ProjectCheckpoint]): EitherT[IO, RepositoryError, Int] =
        if store.containsKey(id.value) then
          store.put(id.value, ProjectCheckpoints(id, checkpoints))
          EitherT.pure(1)
        else
          EitherT.pure(0)

      override def delete(id: ProjectCheckpointId): EitherT[IO, RepositoryError, Int] =
        if store.remove(id.value) != null then EitherT.pure(1)
        else EitherT.pure(0)

    val checkCaps = new CheckCapabilities[IO]:
      override def find(u: UserId): EitherT[IO, AppError, Set[UserCapability]] =
        EitherT.pure(if u == adminId then Set(UserCapability.CanEditCheckpoints) else Set.empty)
      override def isSubset(u: UserId, caps: Set[UserCapability]): EitherT[IO, AppError, Boolean] =
        find(u).map(caps.subsetOf)
      override def subsetOrError(u: UserId, caps: Set[UserCapability]): EitherT[IO, AppError, Unit] =
        isSubset(u, caps).flatMap(ok =>
          EitherT.cond[IO](ok, (), AccessError.Forbidden("INSUFFICIENT_PERMISSIONS", "Insufficient permissions"): AppError)
        )

    val tokensBuilder = new TokensBuilder[IO]:
      override def buildAccessToken(userId: UserId): IO[SessionAccessToken] = ???
      override def buildRefreshToken: SessionRefreshToken = ???
      override def decodeAccessToken(accessToken: SessionAccessToken): OptionT[IO, UserId] =
        if accessToken.value == adminToken then OptionT.some(adminId)
        else OptionT.none

    CheckpointRoutes.routes(CheckpointService.impl[IO](repo, checkCaps), tokensBuilder)

  private def withAdminCookie(req: Request[IO]): Request[IO] =
    req.addCookie("accessToken", adminToken)

  test("GET, PUT (replace 1 with 3), and DELETE work on /projects/checkpoints/{id} without 405"):
    val routes = buildRoutes().orNotFound
    for
      // GET returns initial 1 checkpoint
      getInitial <- routes.run(Request[IO](Method.GET, uri"/projects/checkpoints/1234567890123456"))
      _ = assertEquals(getInitial.status, Status.Ok)
      initialBody <- getInitial.as[String]
      _ = assertEquals(
        parse(initialBody).flatMap(_.hcursor.downField("checkpoints").as[List[io.circe.Json]]).map(_.size),
        Right(1)
      )

      // GET /current hits static endpoint
      getCurrent <- routes.run(Request[IO](Method.GET, uri"/projects/checkpoints/current"))
      _ = assertEquals(getCurrent.status, Status.Ok)

      // Unauthenticated PUT/DELETE return 403 AUTHORIZATION_FAILED, NOT 405
      unauthPut <- routes.run(
        Request[IO](Method.PUT, uri"/projects/checkpoints/1234567890123456")
          .withEntity(threeItemsJson)
          .putHeaders(Header.Raw(CIString("Content-Type"), "application/json"))
      )
      _ = assertEquals(unauthPut.status, Status.Forbidden)

      unauthDelete <- routes.run(Request[IO](Method.DELETE, uri"/projects/checkpoints/1234567890123456"))
      _ = assertEquals(unauthDelete.status, Status.Forbidden)

      // Authenticated PUT replaces 1 checkpoint with 3
      putResp <- routes.run(
        withAdminCookie(
          Request[IO](Method.PUT, uri"/projects/checkpoints/1234567890123456")
            .withEntity(threeItemsJson)
            .putHeaders(Header.Raw(CIString("Content-Type"), "application/json"))
        )
      )
      _ = assertEquals(putResp.status, Status.Ok)

      // Subsequent GET returns the 3 new checkpoints
      getUpdated <- routes.run(Request[IO](Method.GET, uri"/projects/checkpoints/1234567890123456"))
      _ = assertEquals(getUpdated.status, Status.Ok)
      updatedBody <- getUpdated.as[String]
      _ = assertEquals(
        parse(updatedBody).flatMap(_.hcursor.downField("checkpoints").as[List[io.circe.Json]]).map(_.size),
        Right(3)
      )

      // Authenticated DELETE removes the calendar
      deleteResp <- routes.run(withAdminCookie(Request[IO](Method.DELETE, uri"/projects/checkpoints/1234567890123456")))
      _ = assertEquals(deleteResp.status, Status.Ok)

      // List no longer contains it and GET returns 404 CHECKPOINT_NOT_FOUND
      listAfterDelete <- routes.run(withAdminCookie(Request[IO](Method.GET, uri"/projects/checkpoints?offset=0&limit=20")))
      _ = assertEquals(listAfterDelete.status, Status.Ok)
      listBody <- listAfterDelete.as[String]
      _ = assertEquals(
        parse(listBody).flatMap(_.hcursor.downField("total").as[Long]),
        Right(0L)
      )

      getAfterDelete <- routes.run(Request[IO](Method.GET, uri"/projects/checkpoints/1234567890123456"))
      _ = assertEquals(getAfterDelete.status, Status.NotFound)
    yield ()
