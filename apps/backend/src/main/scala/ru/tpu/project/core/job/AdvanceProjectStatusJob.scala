package ru.tpu.project.core.job

import cats.data.EitherT
import cats.data.NonEmptyList
import cats.effect.Async
import cats.effect.Clock
import cats.syntax.all.*
import org.typelevel.log4cats.Logger

import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.project.ProjectStatus

object AdvanceProjectStatusJob:
  def run[F[_]: Async](
    projectRepo: ProjectRepository[F]
  )(using logger: Logger[F]
  ): F[Unit] =
    val job = for {
      snapshots <- projectRepo.findAllStatusSnapshots(NonEmptyList.of(
        ProjectStatus.Recruiting,
        ProjectStatus.RecruitmentCompleted,
        ProjectStatus.InProgress
      )).leftWiden[AppError]
      _ <- EitherT.liftF(logger.info(s"AdvanceProjectStatusJob: checking ${snapshots.size} projects"))
      nowInstant <- EitherT.liftF(Clock[F].realTimeInstant)
      now = nowInstant.atZone(java.time.ZoneOffset.UTC).toLocalDate
      _ <- EitherT.liftF(snapshots.traverse_ { snapshot =>
        val checkpoints = snapshot.checkpoints
        val deadline = (i: Int) => checkpoints.lift(i).exists(!_.deadline.isAfter(now))
        val update = snapshot.status match
          case ProjectStatus.Recruiting if deadline(0) =>
            projectRepo.updateStatus(snapshot.id, snapshot.status, ProjectStatus.RecruitmentCompleted, None, None, None).leftWiden[AppError]
          case ProjectStatus.RecruitmentCompleted if deadline(1) =>
            projectRepo.startOrMarkNotImplemented(snapshot.id).leftWiden[AppError]
          case ProjectStatus.InProgress if deadline(checkpoints.length - 1) =>
            projectRepo.updateStatus(snapshot.id, snapshot.status, ProjectStatus.Completed, None, None, None).leftWiden[AppError]
          case _ => EitherT.rightT[F, AppError](())
        update.value.flatMap:
          case Right(_) => Async[F].unit
          case Left(err) => logger.error(s"Failed to advance status for project ${snapshot.id.value}: ${err.code} ${err.msg}")
      })
    } yield ()

    job.value.flatMap:
      case Right(_) => Async[F].unit
      case Left(err) => logger.error(s"AdvanceProjectStatusJob failed: ${err.code} ${err.msg}")
