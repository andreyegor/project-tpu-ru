package ru.tpu.project.core.service.project

import cats.data.EitherT
import cats.effect.IO
import munit.CatsEffectSuite
import org.scalamock.stubs.Stubs
import org.typelevel.log4cats.Logger
import org.typelevel.log4cats.slf4j.Slf4jLogger

import java.time.Instant

import ru.tpu.project.core.Fixtures.*
import ru.tpu.project.core.algebra.client.search.ProjectSearchClient
import ru.tpu.project.core.algebra.repository.platform.PlatformRepository
import ru.tpu.project.core.algebra.repository.project.ProjectProposalRepository
import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.ClientError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.error.ValidationError
import ru.tpu.project.core.domain.project.ProjectStatus
import ru.tpu.project.core.domain.project.proposal.*
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.service.common.CheckCapabilities

class ProposalServiceSpec extends CatsEffectSuite, Stubs:
  given Logger[IO] = Slf4jLogger.getLogger[IO]
  private val id = ProposalId.random
  private val title = SafeString.unsafe[35, 100]("Обновлённое описание проекта для студентов университета")
  private val patch = UpdateProjectRequest.Study(title = Some(title))
  private val pending = ProjectUpdateProposal(id, projectId, ownerId, patch, ProposalStatus.Pending, None, None, Instant.EPOCH, None)

  private class Fixture:
    val proposals = stub[ProjectProposalRepository[IO]]
    val projects = stub[ProjectRepository[IO]]
    val platforms = stub[PlatformRepository[IO]]
    val users = stub[UserRepository[IO]]
    val search = stub[ProjectSearchClient[IO]]
    val service = ProposalService.impl(proposals, projects, platforms, CheckCapabilities.impl(users), search)

    users.findCapabilities.returnsWith(ok(Set(UserCapability.CanReviewProjects)))
    proposals.findById.returnsWith(ok(Some(pending)))
    projects.find.returnsWith(ok(Some(project)))

    def review(verdict: ProposalStatus) =
      service.reviewProposal(adminId, id, ReviewProposalRequest(verdict, Some(SafeString.unsafe("Решение")))).value

  List(ProjectStatus.Completed, ProjectStatus.NotImplemented, ProjectStatus.Rejected).foreach: status =>
    test(s"a pending proposal cannot change a project that has become $status"):
      val f = new Fixture
      f.projects.find.returnsWith(ok(Some(project.copy(status = status))))
      f.review(ProposalStatus.Approved).map: result =>
        assertEquals(result.left.map(_.code), Left("INVALID_PROJECT_STATUS"))
        assertEquals(f.proposals.applyReview.times, 0)
        assertEquals(f.search.index.times, 0)

  List(ProposalStatus.Approved, ProposalStatus.Rejected).foreach: verdict =>
    test(s"$verdict reports a concurrent review without retrying the write or changing the index"):
      val f = new Fixture
      val conflict = RepositoryError.Conflict("INVALID_PROPOSAL_STATUS", "Reviewed by another moderator")
      f.proposals.applyReview.returnsWith(EitherT.leftT(conflict))
      f.review(verdict).map: result =>
        assertEquals(result, Left(ValidationError.Invalid(conflict.code, conflict.msg): AppError))
        assertEquals(f.proposals.applyReview.times, 1)
        val change = f.proposals.applyReview.calls.head
        assertEquals(change._1, id)
        assertEquals(change._2, verdict)
        assertEquals(change._3, adminId)
        if verdict == ProposalStatus.Approved then
          assertEquals(change._6.map(_._1), Some(projectId))
          assertEquals(change._6.flatMap(_._2.title), Some(title))
        else assertEquals(change._6, None)
        assertEquals(f.search.index.times, 0)

    test(s"$verdict preserves unrelated repository errors"):
      val f = new Fixture
      val notFound = RepositoryError.NotFound("PROJECT_NOT_FOUND", "Project removed")
      f.proposals.applyReview.returnsWith(EitherT.leftT(notFound))
      f.review(verdict).map: result =>
        assertEquals(result, Left(notFound: AppError))
        assertEquals(f.search.index.times, 0)

  test("losing access before review blocks both data reads and writes"):
    val f = new Fixture
    f.users.findCapabilities.returnsWith(ok(Set.empty))
    f.review(ProposalStatus.Approved).map: result =>
      assertEquals(result.left.map(_.code), Left("INSUFFICIENT_PERMISSIONS"))
      assertEquals(f.proposals.findById.times, 0)
      assertEquals(f.projects.find.times, 0)
      assertEquals(f.proposals.applyReview.times, 0)

  test("an indexing outage after approval does not repeat the committed decision"):
    val f = new Fixture
    val updated = project.copy(meta = project.meta.copy(title = title))
    f.proposals.applyReview.returnsWith(ok(()))
    f.search.index.returnsWith(EitherT.leftT(ClientError.Timeout("MEILI_TIMEOUT", "Index unavailable")))
    for
      reads <- cats.effect.Ref.of[IO, Int](0)
      _ = f.projects.find.returnsWith(EitherT.liftF(reads.getAndUpdate(_ + 1).map(n => Some(if n == 0 then project else updated))))
      _ <- assertIO(f.review(ProposalStatus.Approved), Right(()))
    yield
      assertEquals(f.proposals.applyReview.times, 1)
      assertEquals(f.search.index.calls, List(updated))

  test("withdrawing a non-existent proposal differs from trying to withdraw another user's changes"):
    val f = new Fixture
    f.proposals.deletePending.returnsWith(ok(false))
    for
      denied <- f.service.cancelMyProposal(studentId, projectId).value
      _ = assertEquals(denied.left.map(_.code), Left("ACCESS_DENIED"))
      _ = assertEquals(f.proposals.deletePending.times, 0)
      missing <- f.service.cancelMyProposal(ownerId, projectId).value
      _ = assertEquals(missing.left.map(_.code), Left("PROPOSAL_NOT_FOUND"))
      _ = assertEquals(f.proposals.deletePending.calls, List(projectId))
    yield ()
