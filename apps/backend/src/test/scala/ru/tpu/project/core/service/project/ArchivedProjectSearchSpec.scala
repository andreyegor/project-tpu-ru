package ru.tpu.project.core.service.project

import cats.data.EitherT
import cats.effect.IO
import cats.effect.Ref
import munit.CatsEffectSuite
import org.scalamock.stubs.Stubs
import org.typelevel.log4cats.Logger
import org.typelevel.log4cats.slf4j.Slf4jLogger

import ru.tpu.project.core.algebra.client.search.ProjectSearchClient
import ru.tpu.project.core.algebra.client.search.ProjectSearchQuery
import ru.tpu.project.core.algebra.client.search.ProjectSearchResult
import ru.tpu.project.core.algebra.client.search.SearchSort
import ru.tpu.project.core.algebra.repository.application.ApplicationRepository
import ru.tpu.project.core.algebra.repository.like.LikeRepository
import ru.tpu.project.core.algebra.repository.platform.PlatformRepository
import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.algebra.repository.skills.SkillsRepository
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.error.ClientError
import ru.tpu.project.core.domain.project.Project
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.service.common.CheckCapabilities

class ArchivedProjectSearchSpec extends CatsEffectSuite, Stubs:
  given Logger[IO] = Slf4jLogger.getLogger[IO]
  private val archived = ProjectId.unsafe("old00001")
  private val active = ProjectId.unsafe("live0001")

  private def snapshot(id: ProjectId): Project =
    val project = stub[Project]
    (() => project.id).returnsWith(id)
    project

  test("an archive during indexing removes only stale documents from single and batch writes"):
    val repo = stub[ProjectRepository[IO]]
    val search = stub[ProjectSearchClient[IO]]
    val old = snapshot(archived)
    val live = snapshot(active)
    val visible = Ref.unsafe[IO, Set[ProjectId]](Set(active, archived))
    val archiveDuringWrite = EitherT.liftF[IO, ClientError, Unit](visible.update(_ - archived))
    search.index.returnsWith(archiveDuringWrite)
    search.indexMany.returnsWith(archiveDuringWrite)
    search.delete.returnsWith(EitherT.pure(()))
    ((ids: List[ProjectId], functor: cats.Functor[IO]) => repo.findActiveIds(ids)(using functor)).returns: (ids, _) =>
      EitherT.liftF(visible.get.map(_.intersect(ids.toSet)))
    for
      _ <- ProjectIndexer.indexMany(repo, search, List(old, live), Map.empty).value.assertEquals(Right(()))
      _ <- visible.set(Set(active, archived))
      _ <- ProjectIndexer.index(repo, search, old).value.assertEquals(Right(()))
    yield
      assertEquals(search.delete.calls, List(archived, archived))

  test("an exact ID is counted only if active, before applying the requested offset"):
    val repo = stub[ProjectRepository[IO]]
    val search = stub[ProjectSearchClient[IO]]
    val service = ProjectService.impl[IO](
      repo, stub[UserRepository[IO]], stub[CheckCapabilities[IO]], search, stub[LikeRepository[IO]],
      stub[ApplicationRepository[IO]], stub[SkillsRepository[IO]], stub[PlatformRepository[IO]], stub[ProposalService[IO]]
    )
    search.search.returns: (query, _, ids) =>
      if query.q.nonEmpty then EitherT.pure(ProjectSearchResult(Nil, 0L))
      else EitherT.pure(ProjectSearchResult(ids, ids.size.toLong))
    repo.findMany.returns: ids =>
      EitherT.pure(ids.filter(_ == active).map(snapshot))

    def lookup(id: ProjectId, offset: Int) =
      val query = ProjectSearchQuery(id.value, Nil, Nil, Nil, Nil, Nil, Nil, SearchSort.Relevance, offset, 20, false)
      service.searchProjects(None, query).value

    for
      _ <- lookup(archived, 0).assertEquals(Right(ProjectSearchResponse(Nil, 0L, 0, 20)))
      _ <- lookup(archived, 1).assertEquals(Right(ProjectSearchResponse(Nil, 0L, 1, 20)))
      _ <- lookup(active, 1).assertEquals(Right(ProjectSearchResponse(Nil, 1L, 1, 20)))
    yield ()
