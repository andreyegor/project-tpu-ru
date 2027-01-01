package ru.tpu.project.core.job

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*
import org.typelevel.log4cats.Logger

import ru.tpu.project.core.algebra.client.embedding.EmbeddingClient
import ru.tpu.project.core.algebra.client.search.ProjectSearchClient
import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.ClientError
import ru.tpu.project.core.domain.project.*
import ru.tpu.project.core.domain.user.User
import ru.tpu.project.core.service.project.ProjectIndexer

object UpdateVectorsJob:
  private val BatchSize = 20

  def run[F[_]: Async](
    projectRepo: ProjectRepository[F],
    userRepo: UserRepository[F],
    embeddingClient: EmbeddingClient[F],
    searchClient: ProjectSearchClient[F]
  )(using logger: Logger[F]
  ): F[Unit] =
    val job = for {
      updatedProjects <- processProjects(projectRepo, embeddingClient, searchClient)
      updatedUsers <- processUsers(userRepo, embeddingClient)
      _ <- EitherT.liftF(logger.info(s"UpdateVectorsJob: updated $updatedProjects projects, $updatedUsers users"))
    } yield ()

    job.value.flatMap:
      case Right(_) => Async[F].unit
      case Left(error) => logger.error(s"UpdateVectorsJob failed: ${error.code} ${error.msg}")

  private def processProjects[F[_]: Async](
    projectRepo: ProjectRepository[F],
    embeddingClient: EmbeddingClient[F],
    searchClient: ProjectSearchClient[F]
  ): EitherT[F, AppError, Int] =
    for {
      ids <- projectRepo.findOutdatedIds(BatchSize).leftWiden[AppError]
      projects <- projectRepo.findMany(ids).leftWiden[AppError]
      entries = projects.map(p => (p, projectTagsText(p), projectContentText(p)))
      allTexts = entries.flatMap((_, tags, content) => List(tags, content))
      vectors <- if allTexts.isEmpty then EitherT.pure[F, AppError](List.empty[Array[Double]])
      else embeddingClient.embed(allTexts).leftWiden[AppError]
      paired = entries.zip(vectors.grouped(2).toList)
      _ <- paired.traverse_ { case ((project, _, _), vecs) =>
        vecs match
          case List(tagsVec, textVec) =>
            projectRepo.updateVectors(project.id, tagsVec, textVec).leftWiden[AppError]
          case _ =>
            EitherT.leftT[F, Unit](
              ClientError.UnexpectedStatus("VECTOR_COUNT_MISMATCH", s"Expected 2 vectors for project ${project.id.value}, got ${vecs.size}")
            )
      }
      searchVectors = paired.collect { case ((project, _, _), List(tagsVec, textVec)) =>
        combineVectors(Some(tagsVec), Some(textVec)).map(project.id -> _)
      }.flatten.toMap
      _ <- ProjectIndexer.indexMany(projectRepo, searchClient, projects, searchVectors)
    } yield entries.size

  private def combineVectors(tags: Option[Array[Double]], text: Option[Array[Double]]): Option[Array[Double]] =
    (tags, text) match
      case (Some(t), Some(tx)) => Some(t.zip(tx).map((a, b) => (a + b) / 2))
      case (Some(t), None) => Some(t)
      case (None, Some(tx)) => Some(tx)
      case (None, None) => None

  private def processUsers[F[_]: Async](
    userRepo: UserRepository[F],
    embeddingClient: EmbeddingClient[F]
  ): EitherT[F, AppError, Int] =
    for {
      ids <- userRepo.findOutdatedIds(BatchSize).leftWiden[AppError]
      users <- userRepo.findMany(ids).leftWiden[AppError]
      entries = users.map(u => (u, userTagsText(u), userContentText(u)))
      allTexts = entries.flatMap((_, tags, content) => List(tags, content))
      vectors <- if allTexts.isEmpty then EitherT.pure[F, AppError](List.empty[Array[Double]])
      else embeddingClient.embed(allTexts).leftWiden[AppError]
      paired = entries.zip(vectors.grouped(2).toList)
      _ <- paired.traverse_ { case ((user, _, _), vecs) =>
        vecs match
          case List(tagsVec, textVec) =>
            userRepo.updateVectors(user.userId, tagsVec, textVec).leftWiden[AppError]
          case _ =>
            EitherT.leftT[F, Unit](
              ClientError.UnexpectedStatus("VECTOR_COUNT_MISMATCH", s"Expected 2 vectors for user ${user.userId.value}, got ${vecs.size}")
            )
      }
    } yield entries.size

  private def projectTagsText(p: Project): String =
    p.roles.flatMap(_.skills.map(_.skillName.value)).mkString(", ")

  private def projectContentText(p: Project): String =
    val tags = (Set(p.primaryTag) ++ p.tags).map(_.tagName.value).mkString(", ")
    val roleLines = p.roles.map { r =>
      val skills = r.skills.map(_.skillName.value).mkString(", ")
      s"${r.roleType.name.value}. Навыки: $skills"
    }.mkString(". ")

    val specific = p.prdMeta match
      case s: StudyPrdMeta =>
        List(
          s"Требования: ${s.prerequisites.value}",
          s"Цель: ${s.projectGoal.value}",
          s"Функциональность: ${s.keyFunctionality.value.map(_.value).mkString(", ")}",
        ).mkString(". ")
      case c: CasePrdMeta =>
        val audience = c.audience.value
          .map(a => s"${a.title.value}: ${a.description.value}")
          .mkString("; ")
        List(
          s"Требования: ${c.prerequisites.value}",
          s"Цель: ${c.projectGoal.value}",
          s"Задача: ${c.problemStatement.value}",
          s"Функции: ${c.functional.map(_.value).mkString(", ")}",
          s"Аудитория: $audience",
        ).mkString(". ")
      case r: RealPrdMeta =>
        val audience = r.audience.value
          .map(a => s"${a.title.value}: ${a.description.value}")
          .mkString("; ")
        List(
          s"Видение продукта: ${r.productVision.value}",
          s"Цель проекта: ${r.projectGoal.value}",
          s"Бизнес-цель: ${r.businessGoal.value}",
          s"Функции: ${r.functional.map(_.value).mkString(", ")}",
          s"Нефункциональные требования: ${r.nonFunctional.map(_.value).mkString(", ")}",
          s"Бизнес-метрики: ${r.businessMetrics.map(_.value).mkString(", ")}",
          s"План: ${r.projectPlan.map(_.value).mkString(", ")}",
          s"Аудитория: $audience",
        ).mkString(". ")
      case _ => ""

    List(
      s"Теги: $tags",
      p.meta.title.value,
      p.meta.description.value,
      specific,
      s"Роли: $roleLines",
    ).filter(_.nonEmpty).mkString(". ")

  private def userTagsText(u: User): String =
    u.meta.skills.flatMap(_.skills.map(_.skillName.value)).mkString(", ")

  private def userContentText(u: User): String =
    val skills = u.meta.skills
      .map(rts => s"${rts.roleTypeName.value}: ${rts.skills.map(_.skillName.value).mkString(", ")}")
      .mkString("; ")
    List(
      s"${u.meta.firstName.value} ${u.meta.lastName.value}",
      u.meta.bio.value,
      s"Навыки: $skills",
    ).filter(_.nonEmpty).mkString(". ")
