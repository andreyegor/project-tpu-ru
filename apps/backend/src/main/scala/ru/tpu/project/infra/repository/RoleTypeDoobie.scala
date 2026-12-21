package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.functor.toFunctorOps
import doobie.*
import doobie.implicits.toSqlInterpolator

import ru.tpu.project.core.algebra.repository.projectRoleType.ProjectRoleTypeRepository
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.role.ProjectRoleType
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId

object RoleTypeDoobie:
  def impl[F[_]: Async](xa: Transactor[F]): ProjectRoleTypeRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)

    new ProjectRoleTypeRepository[F]:
      override def update(updatedRoleType: ProjectRoleType): EitherT[F, RepositoryError, Unit] =
        runDoobie(
          sql"""
            UPDATE project_role_types_catalog
            SET name = ${updatedRoleType.name.value}
            WHERE role_type_id = ${updatedRoleType.id.value}
          """.update.run
        ).void

      override def findAll(): EitherT[F, RepositoryError, List[ProjectRoleType]] =
        val sqlQuery = sql"""
          SELECT role_type_id, name
          FROM project_role_types_catalog
          ORDER BY name
        """.query[(String, String)]
          .map { case (id, name) => ProjectRoleType(ProjectRoleTypeId.unsafe(id), SafeString.trust(name)) }
          .to[List]

        runDoobie(sqlQuery)

      override def delete(id: ProjectRoleTypeId): EitherT[F, RepositoryError, Unit] =
        runDoobie(
          sql"""
            DELETE FROM project_role_types_catalog
            WHERE role_type_id = ${id.value}
          """.update.run
        ).void

      override def create(newRoleType: ProjectRoleType): EitherT[F, RepositoryError, ProjectRoleType] =
        runDoobie(
          sql"""
            INSERT INTO project_role_types_catalog (role_type_id, name)
            VALUES (${newRoleType.id.value}, ${newRoleType.name.value})
          """.update.run
        ).as(newRoleType)
