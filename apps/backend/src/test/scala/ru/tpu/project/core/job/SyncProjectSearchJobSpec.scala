package ru.tpu.project.core.job

import cats.data.EitherT
import cats.effect.IO
import munit.CatsEffectSuite
import org.scalamock.stubs.Stubs
import org.typelevel.log4cats.Logger
import org.typelevel.log4cats.slf4j.Slf4jLogger

import ru.tpu.project.core.Fixtures.*
import ru.tpu.project.core.algebra.client.embedding.EmbeddingClient
import ru.tpu.project.core.algebra.client.search.ProjectSearchClient
import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.error.ClientError
import ru.tpu.project.core.domain.project.ProjectId

class SyncProjectSearchJobSpec extends CatsEffectSuite, Stubs:
  given Logger[IO] = Slf4jLogger.getLogger[IO]

  test("sync batches by 100, combines paired vectors and removes only orphan documents"):
    val repo = stub[ProjectRepository[IO]]
    val search = stub[ProjectSearchClient[IO]]
    val ids = (1 to 101).map(i => ProjectId.unsafe(f"PRJ$i%05d")).toList
    val orphan = ProjectId.unsafe("ORPHAN01")
    (() => repo.findAllIds()).returnsWith(ok(ids))
    repo.findMany.returns(batch => ok(batch.map(id => project.copy(id = id))))
    val tags = Some(Array(1d, 3d))
    val text = Some(Array(5d, 7d))
    repo.findVectors.returns: batch =>
      ok(batch.zipWithIndex.map: (id, index) =>
        (projectId = id, tagsVector = tags.filter(_ => index < 2), textVector = text.filter(_ => index == 0 || index == 2))
      )
    (() => search.getAllIds).returnsWith(EitherT.rightT(List(ids.head, orphan)))
    search.indexMany.returnsWith(EitherT.rightT(()))
    search.delete.returnsWith(EitherT.rightT(()))
    SyncProjectSearchJob.run(repo, search).map: _ =>
      assertEquals(repo.findMany.calls, List(ids.take(100), ids.drop(100)))
      assertEquals(search.indexMany.calls.flatMap(_._1.map(_.id)), ids)
      val vectors = search.indexMany.calls.head._2.view.mapValues(_.toList).toMap
      assertEquals(vectors, Map(ids.head -> List(3d, 5d), ids(1) -> List(1d, 3d), ids(2) -> List(5d, 7d)))
      assertEquals(search.delete.calls, List(orphan))

  test("an indexing failure prevents orphan cleanup"):
    val repo = stub[ProjectRepository[IO]]
    val search = stub[ProjectSearchClient[IO]]
    (() => repo.findAllIds()).returnsWith(ok(List(projectId)))
    repo.findMany.returnsWith(ok(List(project)))
    repo.findVectors.returnsWith(ok(Nil))
    (() => search.getAllIds).returnsWith(EitherT.rightT(List(ProjectId.unsafe("ORPHAN01"))))
    search.indexMany.returnsWith(EitherT.leftT(ClientError.Timeout("TIMEOUT", "offline")))
    SyncProjectSearchJob.run(repo, search).map: _ =>
      assertEquals(search.indexMany.times, 1)
      assertEquals(search.delete.times, 0)

  test("a partial embedding pair is never persisted or sent to search"):
    val projects = stub[ProjectRepository[IO]]
    val users = stub[UserRepository[IO]]
    val embeddings = stub[EmbeddingClient[IO]]
    val search = stub[ProjectSearchClient[IO]]
    projects.findOutdatedIds.returnsWith(ok(List(projectId)))
    projects.findMany.returnsWith(ok(List(project)))
    embeddings.embed.returnsWith(EitherT.rightT(List(Array(1d, 2d))))
    UpdateVectorsJob.run(projects, users, embeddings, search).map: _ =>
      assertEquals(embeddings.embed.calls.map(_.length), List(2))
      assertEquals(projects.updateVectors.times, 0)
      assertEquals(search.indexMany.times, 0)
      assertEquals(users.findOutdatedIds.times, 0)

  test("missing project results never mark a partial batch as updated or publish it to search".fail):
    import org.http4s.*
    import org.http4s.client.Client
    import org.http4s.implicits.*
    import ru.tpu.project.infra.client.infinity.InfinityConfig
    import ru.tpu.project.infra.client.infinity.InfinityEmbeddingClient

    val projects = stub[ProjectRepository[IO]]
    val users = stub[UserRepository[IO]]
    val search = stub[ProjectSearchClient[IO]]
    val batch = List(project, project.copy(id = ProjectId.unsafe("PROJECT2")))
    projects.findOutdatedIds.returnsWith(ok(batch.map(_.id)))
    projects.findMany.returnsWith(ok(batch))
    projects.updateVectors.returnsWith(ok(()))
    search.indexMany.returnsWith(EitherT.rightT(()))
    users.findOutdatedIds.returnsWith(ok(Nil))
    users.findMany.returnsWith(ok(Nil))
    val upstream = Client.fromHttpApp(HttpApp[IO](_ =>
      IO.pure(Response[IO](Status.Ok).withEntity(
        """{"data":[{"index":0,"embedding":[1]},{"index":1,"embedding":[2]}]}"""
      ))
    ))
    val embeddings = InfinityEmbeddingClient.impl(InfinityConfig(uri"http://infinity.test"), upstream)
    UpdateVectorsJob.run(projects, users, embeddings, search).map: _ =>
      assertEquals((projects.updateVectors.times, search.indexMany.times, users.findOutdatedIds.times), (0, 0, 0))

  test("a partial user vector pair cannot replace a complete stored profile"):
    val projects = stub[ProjectRepository[IO]]
    val users = stub[UserRepository[IO]]
    val search = stub[ProjectSearchClient[IO]]
    val embeddings = stub[EmbeddingClient[IO]]
    projects.findOutdatedIds.returnsWith(ok(Nil))
    projects.findMany.returnsWith(ok(Nil))
    search.indexMany.returnsWith(EitherT.rightT(()))
    users.findOutdatedIds.returnsWith(ok(List(studentId)))
    users.findMany.returnsWith(ok(List(student)))
    embeddings.embed.returnsWith(EitherT.rightT(List(Array(1d))))
    UpdateVectorsJob.run(projects, users, embeddings, search).map: _ =>
      assertEquals(embeddings.embed.calls.map(_.length), List(2))
      assertEquals(users.updateVectors.times, 0)
