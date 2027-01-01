package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.data.NonEmptyList
import cats.effect.Async
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*

import java.time.Instant
import java.time.LocalDate

import ru.tpu.project.core.algebra.repository.project.*
import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.domain.common.lists.LimitedList
import ru.tpu.project.core.domain.common.strings.Link
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.partner.ProjectPartner
import ru.tpu.project.core.domain.partner.ProjectPartnerId
import ru.tpu.project.core.domain.project.*
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoint
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpointId
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoints
import ru.tpu.project.core.domain.project.platform.PlatformId
import ru.tpu.project.core.domain.project.platform.ProjectPlatformLink
import ru.tpu.project.core.domain.project.role.ProjectRole
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.role.ProjectRoleType
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationStatus
import ru.tpu.project.core.domain.project.tag.ProjectTag
import ru.tpu.project.core.domain.project.tag.ProjectTagId
import ru.tpu.project.core.domain.project.tag.TagGroupId
import ru.tpu.project.core.domain.project.usecase.dto.DtoAudienceSegmentUpdate
import ru.tpu.project.core.domain.project.usecase.dto.DtoProjectDetailsUpdate
import ru.tpu.project.core.domain.project.usecase.dto.DtoProjectUpdate
import ru.tpu.project.core.domain.skill.Skill
import ru.tpu.project.core.domain.skill.SkillId
import ru.tpu.project.core.domain.user.UserId

object ProjectDoobie:
  def updateAudiences(projectId: String, audiences: List[DtoAudienceSegmentUpdate]): ConnectionIO[Unit] =
    for
      _ <- sql"DELETE FROM project_audiences WHERE project_id = $projectId".update.run.void
      _ <- audiences.zipWithIndex.traverse { case (seg, idx) =>
        val segmentNumber = idx + 1
        sql"""
          INSERT INTO project_audiences (project_id, segment_number, title, min_age, max_age, description)
          VALUES ($projectId, $segmentNumber, ${seg.title}, ${seg.minAge}, ${seg.maxAge}, ${seg.description})
        """.update.run
      }
    yield ()

  def updateProjectAggregatedTx(projectId: ProjectId, updateDto: DtoProjectUpdate): ConnectionIO[Unit] =
    for
      // projects: динамическая сборка сета
      projectSetClauses <- List(
        updateDto.title.map(t => fr"title = $t"),
        updateDto.description.map(d => fr"description = $d"),
        updateDto.primaryTagId.map(t => fr"primary_tag_id = ${t.value}"),
        Some(fr"edited_at = NOW()"),
        (updateDto.title orElse updateDto.description orElse updateDto.prdMeta.map(_ => ()) orElse updateDto.primaryTagId.map(_ => ()))
          .map(_ => fr"vectors_outdated = TRUE")
      ).flatten.pure[ConnectionIO]

      _ <- NonEmptyList.fromList(projectSetClauses) match
        case None => ().pure[ConnectionIO]
        case Some(clauses) =>
          val setFr = clauses.toList.reduce(_ ++ fr"," ++ _)
          (fr"UPDATE projects SET" ++ setFr ++ fr"WHERE project_id = ${projectId.value}")
            .update.run.void

      // Если пришли details, обновление специфичных полей
      _ <- updateDto.prdMeta match
        case None => ().pure[ConnectionIO]
        case Some(d) => d match
            case s: DtoProjectDetailsUpdate.Study =>
              val p = s.prdMeta
              sql"UPDATE study_project_details SET prerequisites=${p.prerequisites}, project_goal=${p.projectGoal}, key_functionality=${p.keyFunctionality.value.map(_.value)} WHERE project_id=${projectId.value}".update.run.void
            case c: DtoProjectDetailsUpdate.Case =>
              val p = c.prdMeta
              for
                _ <- sql"UPDATE case_project_details SET prerequisites=${p.prerequisites}, project_goal=${p.projectGoal}, functional=${p.functional.map(_.value)}, problem_statement=${p.problemStatement} WHERE project_id=${projectId.value}".update.run.void
                _ <- updateAudiences(projectId.value, p.audience.value)
              yield ()
            case r: DtoProjectDetailsUpdate.Real =>
              val p = r.prdMeta
              for
                _ <- sql"UPDATE real_project_details SET product_vision=${p.productVision}, project_goal=${p.projectGoal}, business_goal=${p.businessGoal}, functional=${p.functional.map(_.value)}, non_functional=${p.nonFunctional.map(_.value)}, business_metrics=${p.businessMetrics.map(_.value)}, project_plan=${p.projectPlan.map(_.value)} WHERE project_id=${projectId.value}".update.run.void
                _ <- updateAudiences(projectId.value, p.audience.value)
              yield ()

      // Если в запросе пришли роли
      _ <- updateDto.roleIdsToDelete.fold(().pure[ConnectionIO]) { toDelete =>
        toDelete.toList.traverse_ { id =>
          sql"DELETE FROM project_roles WHERE role_id=${id.value} AND project_id=${projectId.value}".update.run
        }
      }

      _ <- updateDto.rolesToUpdate.fold(().pure[ConnectionIO]) { toUpdate =>
        toUpdate.traverse_ { case (roleId, data) =>
          sql"""
            UPDATE project_roles
            SET places_count = ${data.placesCount},
                min_places_count = ${data.minPlacesCount},
                role_type_id = ${data.roleTypeId.value}
            WHERE role_id = ${roleId.value} AND project_id = ${projectId.value}
          """.update.run
        }
      }

      _ <- updateDto.rolesToInsert.fold(().pure[ConnectionIO]) { toInsert =>
        toInsert.traverse_ { data =>
          val newRoleId: ProjectRoleId = ProjectRoleId.random
          sql"""
            INSERT INTO project_roles (
              role_id, project_id, places_count, min_places_count, role_type_id
            ) VALUES (
              ${newRoleId.value},
              ${projectId.value},
              ${data.placesCount},
              ${data.minPlacesCount},
              ${data.roleTypeId.value}
            )
          """.update.run
        }
      }

      // Если пришли теги в запросе
      _ <- updateDto.tagsToDelete.fold(().pure[ConnectionIO]) { toDelete =>
        toDelete.toList.traverse_ { tagId =>
          sql"DELETE FROM project_tags WHERE project_id=${projectId.value} AND tag_id=${tagId.value}".update.run
        }
      }

      _ <- updateDto.tagsToInsert.fold(().pure[ConnectionIO]) { toInsert =>
        toInsert.toList.traverse_ { tagId =>
          sql"INSERT INTO project_tags (project_id, tag_id) VALUES (${projectId.value}, ${tagId.value})".update.run
        }
      }

      // Обновление платформ
      _ <- (updateDto.repository, updateDto.taskTracker, updateDto.otherPlatforms) match
        case (None, None, None) => ().pure[ConnectionIO]
        case _ =>
          val allLinks = updateDto.repository.getOrElse(Nil) ++
            updateDto.taskTracker.getOrElse(Nil) ++
            updateDto.otherPlatforms.getOrElse(Nil)
          for
            _ <- sql"DELETE FROM project_platform_links WHERE project_id=${projectId.value}".update.run.void
            _ <- allLinks.traverse_ { link =>
              sql"INSERT INTO project_platform_links (project_id, platform_id, url) VALUES (${projectId.value}, ${link.platformId.value}, ${link.url.value})".update.run
            }
          yield ()

      // Кастомные чекпоинты, если пришли...
      _ <- updateDto.customCheckpoints.fold(().pure[ConnectionIO]) { checkpoints =>
        for
          _ <- sql"DELETE FROM project_custom_checkpoints WHERE project_id = ${projectId.value}".update.run.void
          _ <- checkpoints.traverse_ { checkpoint =>
            sql"""
              INSERT INTO project_custom_checkpoints (project_id, title, deadline)
              VALUES (${projectId.value}, ${checkpoint.title.value}, ${checkpoint.deadline})
            """.update.run
          }
        yield ()
      }
    yield ()

  def impl[F[_]: Async](xa: Transactor[F]): ProjectRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)
    new ProjectRepository[F]:
      // The trigger reads this setting only inside the current transaction.
      private def setStatusActor(actor: Option[UserId]): ConnectionIO[Unit] =
        val value = actor.fold("job")(_.value.toString)
        sql"SELECT set_config('app.project_status_actor', $value, true)".query[String].unique.void

      override def create(p: CreateProjectPayload): EitherT[F, RepositoryError, Unit] =
        val (realPartnerId: Option[String], userPartnerId: Option[Int]) = p.partnerId match
          case partner: ProjectPartnerId =>
            (Some(partner.value.asInstanceOf[String]), None)

        val (projectType, insertDetails: ConnectionIO[Unit]) = p match
          case s: CreateStudyProjectPayload =>
            val keyFuncArray = s.prdMeta.keyFunctionality.value.map(_.value)
            val query =
              sql"""
                        INSERT INTO study_project_details (project_id, prerequisites, project_goal, key_functionality)
                        VALUES (
                          ${p.id.value},
                          ${s.prdMeta.prerequisites.value},
                          ${s.prdMeta.projectGoal.value},
                          $keyFuncArray
                        )
                      """.update.run.void
            ("Study", query)

          case c: CreateCaseProjectPayload =>
            val functionalArray = c.prdMeta.functional.map(_.value)
            val insertCaseDetails =
              sql"""
                        INSERT INTO case_project_details (project_id, prerequisites, project_goal, functional, problem_statement)
                        VALUES (
                          ${p.id.value},
                          ${c.prdMeta.prerequisites.value},
                          ${c.prdMeta.projectGoal.value},
                          $functionalArray,
                          ${c.prdMeta.problemStatement.value}
                        )
                      """.update.run.void

            val insertAudience = c.prdMeta.audience.value.zipWithIndex.traverse { case (seg, idx) =>
              val segmentNumber = idx + 1
              sql"""
                        INSERT INTO project_audiences (project_id, segment_number, title, min_age, max_age, description)
                        VALUES (
                          ${p.id.value},
                          $segmentNumber,
                          ${seg.title.value},
                          ${seg.minAge},
                          ${seg.maxAge},
                          ${seg.description.value}
                        )
                      """.update.run
            }.void

            ("Case", insertCaseDetails >> insertAudience)

          case r: CreateRealProjectPayload =>
            val functionalArray = r.prdMeta.functional.map(_.value)
            val nonFunctionalArray = r.prdMeta.nonFunctional.map(_.value)
            val businessMetricsArray = r.prdMeta.businessMetrics.map(_.value)
            val projectPlanArray = r.prdMeta.projectPlan.map(_.value)

            val insertRealDetails =
              sql"""
                        INSERT INTO real_project_details (
                          project_id, product_vision, project_goal, business_goal,
                          functional, non_functional, business_metrics, project_plan
                        ) VALUES (
                          ${p.id.value},
                          ${r.prdMeta.productVision.value},
                          ${r.prdMeta.projectGoal.value},
                          ${r.prdMeta.businessGoal.value},
                          $functionalArray,
                          $nonFunctionalArray,
                          $businessMetricsArray,
                          $projectPlanArray
                        )
                      """.update.run.void

            val insertAudience = r.prdMeta.audience.value.zipWithIndex.traverse { case (seg, idx) =>
              val segmentNumber = idx + 1
              sql"""
                        INSERT INTO project_audiences (project_id, segment_number, title, min_age, max_age, description)
                        VALUES (
                          ${p.id.value},
                          $segmentNumber,
                          ${seg.title.value},
                          ${seg.minAge},
                          ${seg.maxAge},
                          ${seg.description.value}
                        )
                      """.update.run
            }.void

            ("Real", insertRealDetails >> insertAudience)

        val transaction: ConnectionIO[Unit] = for {
          _ <- setStatusActor(Some(p.ownerId))
          _ <-
            sql"""
                      INSERT INTO projects (
                        project_id, title, description, type_id, owner_id, real_partner_id, user_partner_id,
                        primary_tag_id, status_id, checkpoint_id, created_at, edited_at, approved_at
                      ) VALUES (
                        ${p.id.value},
                        ${p.meta.title.value},
                        ${p.meta.description.value},
                        (SELECT type_id FROM project_types_catalog WHERE type_name = $projectType),
                        ${p.ownerId.value},
                        $realPartnerId,
                        $userPartnerId,
                        ${p.primaryTagId.value},
                        (SELECT status_id FROM project_statuses_catalog WHERE status_name = ${p.status.toString}),
                        ${p.checkpoints.value},
                        ${p.createdAt},
                        ${p.editedAt},
                        ${p.approvedAt}
                      )
                    """.update.run
          _ <- insertDetails

          _ <- p.customCheckpoints.traverse { checkpoint =>
            sql"""
                INSERT INTO project_custom_checkpoints (project_id, title, deadline)
                VALUES (${p.id.value}, ${checkpoint.title.value}, ${checkpoint.deadline})
              """.update.run
          }

          _ <- p.roles.toList.traverse { role =>
            for {
              _ <- sql"""
                        INSERT INTO project_roles (
                          role_id, project_id, places_count, min_places_count, role_type_id
                        ) VALUES (
                          ${role.roleId.value}, ${p.id.value}, ${role.placesCount},
                          ${role.minPlacesCount}, ${role.roleType.id.value}
                        )
                      """.update.run
              _ <- role.skills.toList.traverse { skill =>
                sql"""
                    INSERT INTO project_role_skills (role_id, skill_id)
                    VALUES (${role.roleId.value}, ${skill.skillId.value})
                    ON CONFLICT (role_id, skill_id) DO NOTHING
                  """.update.run
              }
            } yield ()
          }

          _ <- p.tags.toList.traverse { tagId =>
            sql"""
                INSERT INTO project_tags (project_id, tag_id)
                VALUES (${p.id.value}, ${tagId.value})
              """.update.run
          }

          _ <- (p.repository ++ p.taskTracker ++ p.otherPlatforms).traverse { link =>
            sql"""
                INSERT INTO project_platform_links (project_id, platform_id, url)
                VALUES (${p.id.value}, ${link.platformId.value}, ${link.url.value})
              """.update.run
          }
        } yield ()

        runDoobie(transaction).map(_ => ())

      inline override def find(id: ProjectId): EitherT[F, RepositoryError, Option[Project]] =
        findMany(List(id)).map(_.headOption)

      def updateProjectAggregatedTx(projectId: ProjectId, updateDto: DtoProjectUpdate): ConnectionIO[Unit] =
        for
          // projects: динамическая сборка сета
          projectSetClauses <- List(
            updateDto.title.map(t => fr"title = $t"),
            updateDto.description.map(d => fr"description = $d"),
            updateDto.primaryTagId.map(t => fr"primary_tag_id = ${t.value}"),
            Some(fr"edited_at = NOW()"),
            (updateDto.title orElse updateDto.description orElse updateDto.prdMeta.map(_ => ()) orElse updateDto.primaryTagId.map(_ => ()))
              .map(_ => fr"vectors_outdated = TRUE")
          ).flatten.pure[ConnectionIO]

          _ <- NonEmptyList.fromList(projectSetClauses) match
            case None => ().pure[ConnectionIO]
            case Some(clauses) =>
              val setFr = clauses.toList.reduce(_ ++ fr"," ++ _)
              (fr"UPDATE projects SET" ++ setFr ++ fr"WHERE project_id = ${projectId.value}")
                .update.run.void

          // Если пришли details, обновление специфичных полей
          _ <- updateDto.prdMeta match
            case None => ().pure[ConnectionIO]
            case Some(d) => d match
                case s: DtoProjectDetailsUpdate.Study =>
                  val p = s.prdMeta
                  sql"UPDATE study_project_details SET prerequisites=${p.prerequisites}, project_goal=${p.projectGoal}, key_functionality=${p.keyFunctionality.value.map(_.value)} WHERE project_id=${projectId.value}".update.run.void
                case c: DtoProjectDetailsUpdate.Case =>
                  val p = c.prdMeta
                  for
                    _ <- sql"UPDATE case_project_details SET prerequisites=${p.prerequisites}, project_goal=${p.projectGoal}, functional=${p.functional.map(_.value)}, problem_statement=${p.problemStatement} WHERE project_id=${projectId.value}".update.run.void
                    _ <- updateAudiences(projectId.value, p.audience.value)
                  yield ()
                case r: DtoProjectDetailsUpdate.Real =>
                  val p = r.prdMeta
                  for
                    _ <- sql"UPDATE real_project_details SET product_vision=${p.productVision}, project_goal=${p.projectGoal}, business_goal=${p.businessGoal}, functional=${p.functional.map(_.value)}, non_functional=${p.nonFunctional.map(_.value)}, business_metrics=${p.businessMetrics.map(_.value)}, project_plan=${p.projectPlan.map(_.value)} WHERE project_id=${projectId.value}".update.run.void
                    _ <- updateAudiences(projectId.value, p.audience.value)
                  yield ()

          // Если в запросе пришли роли
          _ <- updateDto.roleIdsToDelete.fold(().pure[ConnectionIO]) { toDelete =>
            toDelete.toList.traverse_ { id =>
              sql"DELETE FROM project_roles WHERE role_id=${id.value} AND project_id=${projectId.value}".update.run
            }
          }

          _ <- updateDto.rolesToUpdate.fold(().pure[ConnectionIO]) { toUpdate =>
            toUpdate.traverse_ { case (roleId, data) =>
              sql"""
                UPDATE project_roles
                SET places_count = ${data.placesCount},
                    min_places_count = ${data.minPlacesCount},
                    role_type_id = ${data.roleTypeId.value}
                WHERE role_id = ${roleId.value} AND project_id = ${projectId.value}
              """.update.run
            }
          }

          _ <- updateDto.rolesToInsert.fold(().pure[ConnectionIO]) { toInsert =>
            toInsert.traverse_ { data =>
              val newRoleId: ProjectRoleId = ProjectRoleId.random
              sql"""
                INSERT INTO project_roles (
                  role_id, project_id, places_count, min_places_count, role_type_id
                ) VALUES (
                  ${newRoleId.value},
                  ${projectId.value},
                  ${data.placesCount},
                  ${data.minPlacesCount},
                  ${data.roleTypeId.value}
                )
              """.update.run
            }
          }

          // Если пришли теги в запросе
          _ <- updateDto.tagsToDelete.fold(().pure[ConnectionIO]) { toDelete =>
            toDelete.toList.traverse_ { tagId =>
              sql"DELETE FROM project_tags WHERE project_id=${projectId.value} AND tag_id=${tagId.value}".update.run
            }
          }

          _ <- updateDto.tagsToInsert.fold(().pure[ConnectionIO]) { toInsert =>
            toInsert.toList.traverse_ { tagId =>
              sql"INSERT INTO project_tags (project_id, tag_id) VALUES (${projectId.value}, ${tagId.value})".update.run
            }
          }

          // Обновление платформ
          _ <- (updateDto.repository, updateDto.taskTracker, updateDto.otherPlatforms) match
            case (None, None, None) => ().pure[ConnectionIO]
            case _ =>
              val allLinks = updateDto.repository.getOrElse(Nil) ++
                updateDto.taskTracker.getOrElse(Nil) ++
                updateDto.otherPlatforms.getOrElse(Nil)
              for
                _ <- sql"DELETE FROM project_platform_links WHERE project_id=${projectId.value}".update.run.void
                _ <- allLinks.traverse_ { link =>
                  sql"INSERT INTO project_platform_links (project_id, platform_id, url) VALUES (${projectId.value}, ${link.platformId.value}, ${link.url.value})".update.run
                }
              yield ()

          // Кастомные чекпоинты, если пришли...
          _ <- updateDto.customCheckpoints.fold(().pure[ConnectionIO]) { checkpoints =>
            for
              _ <- sql"DELETE FROM project_custom_checkpoints WHERE project_id = ${projectId.value}".update.run.void
              _ <- checkpoints.traverse_ { checkpoint =>
                sql"""
                  INSERT INTO project_custom_checkpoints (project_id, title, deadline)
                  VALUES (${projectId.value}, ${checkpoint.title.value}, ${checkpoint.deadline})
                """.update.run
              }
            yield ()
          }
        yield ()

      override def findTeam(id: ProjectId): EitherT[F, RepositoryError, List[UserId]] =
        runDoobie(
          sql"""
            SELECT DISTINCT p.user_id
            FROM project_role_places p
            JOIN project_roles r ON p.role_id = r.role_id
            WHERE r.project_id = ${id.value}
          """.query[Int].to[List].map(_.map(UserId.apply))
        )

      override def removeTeamMember(projectId: ProjectId, userId: UserId): EitherT[F, RepositoryError, Int] =
        val transaction: ConnectionIO[Int] = for {
          _ <- sql"SELECT 1 FROM projects WHERE project_id = ${projectId.value} FOR UPDATE".query[Int].unique
          deletedPlaces <- sql"""
            DELETE FROM project_role_places
            WHERE user_id = ${userId.value}
              AND role_id IN (SELECT role_id FROM project_roles WHERE project_id = ${projectId.value})
          """.update.run
          _ <- sql"""
            UPDATE project_role_applications
            SET application_status_id = (
              SELECT application_status_id FROM project_role_applications_statuses_catalog
              WHERE application_status_name = ${ProjectRoleApplicationStatus.Rejected.name}
            )
            WHERE user_id = ${userId.value}
              AND role_id IN (SELECT role_id FROM project_roles WHERE project_id = ${projectId.value})
              AND application_status_id = (
                SELECT application_status_id FROM project_role_applications_statuses_catalog
                WHERE application_status_name = ${ProjectRoleApplicationStatus.Approved.name}
              )
          """.update.run
        } yield deletedPlaces

        runDoobie(transaction)

      override def findMany(ids: List[ProjectId]): EitherT[F, RepositoryError, List[Project]] =
        if ids.isEmpty then EitherT.pure(List.empty)
        else
          val idStrs = NonEmptyList.fromListUnsafe(ids.map(_.value))
          val query: ConnectionIO[List[Project]] = for {

            baseRows <- (fr"""
              SELECT p.project_id, p.title, p.description, p.owner_id, p.real_partner_id, p.user_partner_id,
                     (SELECT type_name FROM project_types_catalog WHERE type_id = p.type_id),
                     (SELECT status_name FROM project_statuses_catalog WHERE status_id = p.status_id),
                     p.checkpoint_id, p.created_at, p.edited_at, p.approved_at, p.is_promoted,
                     p.primary_tag_id, t.tag_name, t.group_id
              FROM projects p
              JOIN tags t ON p.primary_tag_id = t.tag_id
              WHERE""" ++ Fragments.in(fr"p.project_id", idStrs))
              .query[(String, String, String, Int, Option[String], Option[Int], String, String, String, Instant, Option[Instant], Option[Instant], Boolean, String, String, String)]
              .to[List]

            realPartnerIdByProject = baseRows.flatMap { case (pId, _, _, _, realPartId, _, _, _, _, _, _, _, _, _, _, _) =>
              realPartId.map(rId => pId -> rId)
            }.toMap

            distinctPartnerIds = NonEmptyList.fromList(realPartnerIdByProject.values.toList.distinct)
            partnerDataById <- distinctPartnerIds match
              case None => FC.pure(Map.empty[String, ProjectPartner])
              case Some(pIds) =>
                (fr"SELECT partner_id, name, profile_picture_link FROM project_partners WHERE" ++
                  Fragments.in(fr"partner_id", pIds))
                  .query[(String, String, Option[String])]
                  .to[List]
                  .map(_.map { case (id, name, pic) =>
                    id -> ProjectPartner(ProjectPartnerId.unsafe(id), SafeString.trust[0, 127](name), pic.map(Link.trust))
                  }.toMap)

            partnersEither = baseRows.traverse { case (pId, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _) =>
              realPartnerIdByProject.get(pId)
                .flatMap(rId => partnerDataById.get(rId))
                .toRight(new IllegalStateException(s"Project $pId has no partner!"))
                .map(pId -> _)
            }
            partners <- partnersEither.liftTo[ConnectionIO]
            partnerByProject = partners.toMap

            primaryTagByProject = baseRows.map { case (pId, _, _, _, _, _, _, _, _, _, _, _, _, ptId, ptName, ptGroupId) =>
              pId -> ProjectTag(ProjectTagId.unsafe(ptId), SafeString.trust(ptName), TagGroupId.unsafe(ptGroupId))
            }.toMap

            checkpointIdNel = NonEmptyList.fromList(baseRows.map(_._9).distinct)

            checkpointItemsById <- checkpointIdNel match
              case None => FC.pure(Map.empty[String, List[ProjectCheckpoint]])
              case Some(cIds) =>
                (fr"SELECT checkpoints_id, title, deadline FROM checkpoint_items WHERE" ++
                  Fragments.in(fr"checkpoints_id", cIds) ++ fr"ORDER BY deadline ASC")
                  .query[(String, String, LocalDate)].to[List]
                  .map(_.groupMap(_._1)(t => ProjectCheckpoint(SafeString.trust(t._2), t._3)))

            customCheckpointsByProject <-
            (fr"SELECT project_id, title, deadline FROM project_custom_checkpoints WHERE" ++
              Fragments.in(fr"project_id", idStrs) ++ fr"ORDER BY deadline ASC")
              .query[(String, String, LocalDate)].to[List]
              .map(_.groupMap(_._1)(t => ProjectCheckpoint(SafeString.trust(t._2), t._3)))

            roleRows <- (fr"""
              SELECT pr.role_id, pr.project_id, pr.places_count, pr.min_places_count,
                     pr.role_type_id, c.name
              FROM project_roles pr
              LEFT JOIN project_role_types_catalog c ON pr.role_type_id = c.role_type_id
              WHERE""" ++ Fragments.in(fr"pr.project_id", idStrs))
              .query[(String, String, Int, Int, String, String)].to[List]

            placesRows <- (fr"""
              SELECT p.role_id, p.user_id FROM project_role_places p
              JOIN project_roles r ON p.role_id = r.role_id
              WHERE""" ++ Fragments.in(fr"r.project_id", idStrs))
              .query[(String, Int)].to[List]
            placesByRole = placesRows.groupMap(_._1)(_._2)

            skillsRows <- (fr"""
              SELECT prs.role_id, s.skill_id, s.skill_name
              FROM project_role_skills prs
              JOIN project_roles pr ON prs.role_id = pr.role_id
              JOIN skills s ON prs.skill_id = s.skill_id
              WHERE""" ++ Fragments.in(fr"pr.project_id", idStrs))
              .query[(String, String, String)].to[List]
            skillsByRole = skillsRows.groupMap(_._1)(t => (t._2, t._3))

            rolesEither = roleRows.traverse { case (rId, pId, pCount, mpCount, rtId, rtName) =>
              ProjectRole.create(
                ProjectRoleId.unsafe(rId),
                ProjectRoleType(ProjectRoleTypeId.unsafe(rtId), SafeString.trust(rtName)),
                pCount, mpCount,
                placesByRole.getOrElse(rId, List.empty).map(UserId.apply).toSet,
                skillsByRole.getOrElse(rId, List.empty)
                  .map { case (sid, sn) => Skill(SkillId.unsafe(sid), SafeString.trust(sn), ProjectRoleTypeId.unsafe(rtId)) }.toSet,
              ).map(pId -> _)
            }
            roles <- rolesEither.leftMap(e => new IllegalStateException(s"Invalid role in DB: $e")).liftTo[ConnectionIO]
            rolesByProject = roles.groupMap(_._1)(_._2)

            tagsRows <- (fr"""
              SELECT pt.project_id, pt.tag_id, t.tag_name, t.group_id
              FROM project_tags pt
              JOIN tags t ON pt.tag_id = t.tag_id
              WHERE""" ++ Fragments.in(fr"pt.project_id", idStrs))
              .query[(String, String, String, String)].to[List]
            tagsByProject = tagsRows.groupMap(_._1)(t => ProjectTag(ProjectTagId.unsafe(t._2), SafeString.trust(t._3), TagGroupId.unsafe(t._4)))

            platformLinkRows <- (fr"""
              SELECT ppl.project_id, pl.category, ppl.platform_id, pl.name, ppl.url
              FROM project_platform_links ppl
              JOIN platforms pl ON ppl.platform_id = pl.platform_id
              WHERE""" ++ Fragments.in(fr"ppl.project_id", idStrs))
              .query[(String, String, String, String, String)].to[List]
            linksByProject = platformLinkRows.groupMap(_._1)(t => (t._2, ProjectPlatformLink(PlatformId.unsafe(t._3), SafeString.trust(t._4), Link.trust(t._5))))

            byType = baseRows.groupBy(_._7)

            studyDetailById <- NonEmptyList.fromList(byType.getOrElse("Study", Nil).map(_._1)) match
              case None => FC.pure(Map.empty[String, (String, String, List[String])])
              case Some(sIds) =>
                (fr"SELECT project_id, prerequisites, project_goal, key_functionality FROM study_project_details WHERE" ++
                  Fragments.in(fr"project_id", sIds))
                  .query[(String, String, String, List[String])].to[List]
                  .map(_.map(r => r._1 -> (r._2, r._3, r._4)).toMap)

            caseDetailById <- NonEmptyList.fromList(byType.getOrElse("Case", Nil).map(_._1)) match
              case None => FC.pure(Map.empty[String, (String, String, List[String], String)])
              case Some(cIds) =>
                (fr"SELECT project_id, prerequisites, project_goal, functional, problem_statement FROM case_project_details WHERE" ++
                  Fragments.in(fr"project_id", cIds))
                  .query[(String, String, String, List[String], String)].to[List]
                  .map(_.map(r => r._1 -> (r._2, r._3, r._4, r._5)).toMap)

            realDetailById <- NonEmptyList.fromList(byType.getOrElse("Real", Nil).map(_._1)) match
              case None => FC.pure(Map.empty[String, (String, String, String, List[String], List[String], List[String], List[String])])
              case Some(rIds) =>
                (fr"SELECT project_id, product_vision, project_goal, business_goal, functional, non_functional, business_metrics, project_plan FROM real_project_details WHERE" ++
                  Fragments.in(fr"project_id", rIds))
                  .query[(String, String, String, String, List[String], List[String], List[String], List[String])].to[List]
                  .map(_.map(r => r._1 -> (r._2, r._3, r._4, r._5, r._6, r._7, r._8)).toMap)

            audienceProjectIds = NonEmptyList.fromList(
              byType.getOrElse("Case", Nil).map(_._1) ++ byType.getOrElse("Real", Nil).map(_._1)
            )
            audienceByProject <- audienceProjectIds match
              case None => FC.pure(Map.empty[String, List[AudienceSegment]])
              case Some(pIds) =>
                (fr"SELECT project_id, title, min_age, max_age, description FROM project_audiences WHERE" ++
                  Fragments.in(fr"project_id", pIds) ++ fr"ORDER BY project_id, segment_number ASC")
                  .query[(String, String, Option[Int], Option[Int], String)].to[List]
                  .map(_.groupMap(_._1)(r => AudienceSegment(SafeString.trust(r._2), r._3, r._4, SafeString.trust(r._5))))

            projectsEither = baseRows.traverse:
              case (pId, title, desc, oId, _, _, typeName, statusName, checkId, createdAt, editedAt, approvedAt, isPromoted, _, _, _) =>
                val id = ProjectId.unsafe(pId)
                val partner = partnerByProject(pId)
                val status = ProjectStatus.valueOf(statusName)
                val checkItems = checkpointItemsById.getOrElse(checkId, List.empty)
                val checkpoints = ProjectCheckpoints(ProjectCheckpointId.unsafe(checkId), checkItems)
                val customCheckpoints = customCheckpointsByProject.getOrElse(pId, List.empty)
                val roles = rolesByProject.getOrElse(pId, List.empty).toSet
                val primaryTag = primaryTagByProject(pId)
                val tags = tagsByProject.getOrElse(pId, List.empty).toSet
                val owner = UserId(oId)
                val meta = ProjectMeta(SafeString.trust(title), SafeString.trust(desc))

                val projectLinks = linksByProject.getOrElse(pId, List.empty)
                val repository = projectLinks.collect { case ("Repository", link) => link }
                val taskTracker = projectLinks.collect { case ("TaskTracker", link) => link }
                val otherPlatforms = projectLinks.collect { case ("OtherPlatforms", link) => link }

                typeName match
                  case "Study" =>
                    studyDetailById.get(pId)
                      .toRight(new IllegalStateException(s"Missing study details for $pId"))
                      .map { case (prereq, goal, keyFunc) =>
                        StudyProject(id, owner, partner, status, checkpoints, customCheckpoints, roles, primaryTag, tags, meta,
                          StudyPrdMeta(SafeString.trust(prereq), SafeString.trust(goal),
                            LimitedList.trust(keyFunc.map(SafeString.trust))),
                          repository, taskTracker, otherPlatforms,
                          createdAt, editedAt, approvedAt, isPromoted)
                      }
                  case "Case" =>
                    caseDetailById.get(pId)
                      .toRight(new IllegalStateException(s"Missing case details for $pId"))
                      .map { case (prereq, goal, functional, problemStatement) =>
                        val audience = LimitedList.trust[1, 3, AudienceSegment](audienceByProject.getOrElse(pId, List.empty))
                        CaseProject(id, owner, partner, status, checkpoints, customCheckpoints, roles, primaryTag, tags, meta,
                          CasePrdMeta(SafeString.trust(prereq), audience, SafeString.trust(goal),
                            functional.map(SafeString.trust), SafeString.trust(problemStatement)),
                          repository, taskTracker, otherPlatforms,
                          createdAt, editedAt, approvedAt, isPromoted)
                      }
                  case "Real" =>
                    realDetailById.get(pId)
                      .toRight(new IllegalStateException(s"Missing real details for $pId"))
                      .map { case (pv, pg, bg, functional, nonFunctional, businessMetrics, projectPlan) =>
                        val audience = LimitedList.trust[1, 3, AudienceSegment](audienceByProject.getOrElse(pId, List.empty))
                        RealProject(id, owner, partner, status, checkpoints, customCheckpoints, roles, primaryTag, tags, meta,
                          RealPrdMeta(SafeString.trust(pv), audience, SafeString.trust(pg), SafeString.trust(bg),
                            functional.map(SafeString.trust), nonFunctional.map(SafeString.trust),
                            businessMetrics.map(SafeString.trust), projectPlan.map(SafeString.trust)),
                          repository, taskTracker, otherPlatforms,
                          createdAt, editedAt, approvedAt, isPromoted)
                      }
                  case unknown =>
                    Left(new IllegalStateException(s"Unknown project type: $unknown"))
            projects <- projectsEither.liftTo[ConnectionIO]

          } yield
            val projectById = projects.map(p => p.id -> p).toMap
            ids.flatMap(id => projectById.get(id))

          runDoobie(query)

      override def delete(id: ProjectId): EitherT[F, RepositoryError, Unit] =
        val query: ConnectionIO[Unit] =
          sql"DELETE FROM projects WHERE project_id = ${id.value}".update.run.void

        runDoobie(query)

      override def updateProjectAggregated(projectId: ProjectId, updateDto: DtoProjectUpdate): EitherT[F, RepositoryError, Unit] =
        runDoobie(updateProjectAggregatedTx(projectId, updateDto))

      override def findAllIds(): EitherT[F, RepositoryError, List[ProjectId]] =
        val ids = sql"SELECT project_id FROM projects"
          .query[String]
          .to[List]
          .map(_.map(ProjectId.unsafe))

        runDoobie(ids)

      override def findAllStatusSnapshots(statuses: NonEmptyList[ProjectStatus]): EitherT[F, RepositoryError, List[ProjectStatusSnapshot]] =
        val statusNames = statuses.map(_.toString)
        val query: ConnectionIO[List[ProjectStatusSnapshot]] = for {
          baseRows <- (fr"""
              SELECT p.project_id, psc.status_name, p.checkpoint_id
              FROM projects p
              JOIN project_statuses_catalog psc ON p.status_id = psc.status_id
              WHERE""" ++ Fragments.in(fr"psc.status_name", statusNames))
            .query[(String, String, String)].to[List]

          checkpointIdNel = NonEmptyList.fromList(baseRows.map(_._3).distinct)
          checkpointItemsById <- checkpointIdNel match
            case None => FC.pure(Map.empty[String, List[ProjectCheckpoint]])
            case Some(cIds) =>
              (fr"SELECT checkpoints_id, title, deadline FROM checkpoint_items WHERE" ++
                Fragments.in(fr"checkpoints_id", cIds) ++ fr"ORDER BY deadline ASC")
                .query[(String, String, LocalDate)].to[List]
                .map(_.groupMap(_._1)(t => ProjectCheckpoint(SafeString.trust(t._2), t._3)))

        } yield
          baseRows.map { case (pId, statusName, checkId) =>
            ProjectStatusSnapshot(
              ProjectId.unsafe(pId),
              ProjectStatus.valueOf(statusName),
              checkpointItemsById.getOrElse(checkId, List.empty)
            )
          }

        runDoobie(query)

      override def getOccupiedRoles(roleIds: NonEmptyList[ProjectRoleId]): EitherT[F, RepositoryError, Set[ProjectRoleId]] =
        val idsAsStrings: NonEmptyList[String] = roleIds.map(_.value)

        val queryFragment = fr"SELECT DISTINCT role_id FROM project_role_places WHERE" ++ Fragments.in(fr"role_id", idsAsStrings)

        val query = queryFragment
          .query[String]
          .map(ProjectRoleId.unsafe)
          .to[List]
          .map(_.toSet)

        runDoobie(query)

      override def getOccupiedCounts(roleIds: NonEmptyList[ProjectRoleId]): EitherT[F, RepositoryError, Map[ProjectRoleId, Int]] =
        val idsAsStrings: NonEmptyList[String] = roleIds.map(_.value)

        val query =
          (fr"SELECT role_id, COUNT(*) FROM project_role_places WHERE" ++
            Fragments.in(fr"role_id", idsAsStrings) ++ fr"GROUP BY role_id")
            .query[(String, Int)]
            .map { case (roleId, count) => ProjectRoleId.unsafe(roleId) -> count }
            .to[List]
            .map(_.toMap)

        runDoobie(query)

      override def startOrMarkNotImplemented(id: ProjectId): EitherT[F, RepositoryError, Unit] =
        val program =
          for
            // Approval locks the role before inserting a participant.
            _ <- sql"""
            SELECT 1 FROM project_roles WHERE project_id = ${id.value} ORDER BY role_id FOR UPDATE
          """.query[Int].to[List]
            hasParticipants <- sql"""
            SELECT EXISTS (
              SELECT 1 FROM project_roles r JOIN project_role_places p ON p.role_id = r.role_id
              WHERE r.project_id = ${id.value}
            )
          """.query[Boolean].unique
            target = if hasParticipants then ProjectStatus.InProgress else ProjectStatus.NotImplemented
            _ <- setStatusActor(None)
            updated <- sql"""
            UPDATE projects
            SET status_id = (SELECT status_id FROM project_statuses_catalog WHERE status_name = ${target.toString})
            WHERE project_id = ${id.value}
              AND status_id = (
                SELECT status_id FROM project_statuses_catalog WHERE status_name = ${ProjectStatus.RecruitmentCompleted.toString}
              )
          """.update.run
            _ <- sql"""
            UPDATE project_role_applications a
            SET application_status_id = (
              SELECT application_status_id FROM project_role_applications_statuses_catalog
              WHERE application_status_name = ${ProjectRoleApplicationStatus.Closed.name}
            )
            FROM project_roles r
            WHERE r.project_id = ${id.value} AND a.role_id = r.role_id
              AND a.application_status_id = (
                SELECT application_status_id FROM project_role_applications_statuses_catalog
                WHERE application_status_name = ${ProjectRoleApplicationStatus.Pending.name}
              )
          """.update.run.whenA(updated == 1 && !hasParticipants)
          yield ()
        runDoobie(program)

      override def updateStatus(
        id: ProjectId,
        expected: ProjectStatus,
        status: ProjectStatus,
        actor: Option[UserId],
        approvedAt: Option[Instant],
        comment: Option[String]
      ): EitherT[F, RepositoryError, Unit] =
        val query =
          sql"""
            UPDATE projects
            SET status_id = (SELECT status_id FROM project_statuses_catalog WHERE status_name = ${status.toString}),
                approved_at = COALESCE($approvedAt, approved_at),
                moderator_comment = COALESCE($comment, moderator_comment)
            WHERE project_id = ${id.value}
              AND status_id = (SELECT status_id FROM project_statuses_catalog WHERE status_name = ${expected.toString})
          """.update.run

        runDoobie(setStatusActor(actor) *> query).subflatMap:
          case 1 => Right(())
          case _ => Left(RepositoryError.Conflict("PROJECT_STATUS_CHANGED", "Project status has changed"))

      override def findModeratorComment(id: ProjectId): EitherT[F, RepositoryError, Option[SafeString[0, 1023]]] =
        runDoobie(
          sql"""
            SELECT moderator_comment FROM projects WHERE project_id = ${id.value}
          """.query[Option[SafeString[0, 1023]]].unique
        )

      override def updatePromoted(id: ProjectId, isPromoted: Boolean): EitherT[F, RepositoryError, Unit] =
        val query =
          sql"UPDATE projects SET is_promoted = $isPromoted WHERE project_id = ${id.value}".update.run.void

        runDoobie(query)

      override def getProjectOwnerStatusByRoleId(roleId: ProjectRoleId): EitherT[F, RepositoryError, (ownerId: UserId, projectId: ProjectId, status: ProjectStatus, projectType: ProjectType)] =
        val query =
          sql"""
            SELECT p.owner_id, p.project_id, sc.status_name, pt.type_name
            FROM project_roles pr
            JOIN projects p ON pr.project_id = p.project_id
            JOIN project_statuses_catalog sc ON p.status_id = sc.status_id
            JOIN project_types_catalog pt ON p.type_id = pt.type_id
            WHERE pr.role_id = ${roleId.value}
          """.query[(Int, String, String, String)].option
        runDoobie(query).subflatMap(
          _.map { case (ownerId, projectId, statusName, projectType) => (UserId(ownerId), ProjectId.unsafe(projectId), ProjectStatus.valueOf(statusName), ProjectType.fromString(projectType).get) }
            .toRight(RepositoryError.NotFound("ROLE_NOT_FOUND", "Role not found"): RepositoryError)
        )

      override def hasFreeSpots(roleId: ProjectRoleId): EitherT[F, RepositoryError, Boolean] =
        val query =
          sql"""
            SELECT (r.places_count - COUNT(p.user_id)) > 0
            FROM project_roles r
            LEFT JOIN project_role_places p ON p.role_id = r.role_id
            WHERE r.role_id = ${roleId.value}
            GROUP BY r.places_count
          """.query[Boolean].option
        runDoobie(query).subflatMap(
          _.toRight(RepositoryError.NotFound("ROLE_NOT_FOUND", "Role not found"))
        )

      override def findIdsByOwnerId(userId: UserId, offset: Int, limit: Int): EitherT[F, RepositoryError, (List[ProjectId], Long)] =
        val query: ConnectionIO[(List[ProjectId], Long)] = for {
          total <- sql"SELECT COUNT(*) FROM projects WHERE owner_id = ${userId.value}"
            .query[Long].unique
          ids <- sql"""
            SELECT project_id FROM projects
            WHERE owner_id = ${userId.value}
            ORDER BY created_at DESC
            LIMIT $limit OFFSET $offset
          """.query[String].to[List].map(_.map(ProjectId.unsafe))
        } yield (ids, total)
        runDoobie(query)

      override def findIdsByParticipantId(userId: UserId, offset: Int, limit: Int): EitherT[F, RepositoryError, (List[ProjectId], Long)] =
        val query: ConnectionIO[(List[ProjectId], Long)] = for {
          total <- sql"""
            SELECT COUNT(DISTINCT pr.project_id)
            FROM project_role_places p
            JOIN project_roles pr ON p.role_id = pr.role_id
            WHERE p.user_id = ${userId.value}
          """.query[Long].unique
          ids <- sql"""
            SELECT pr.project_id
            FROM project_role_places p
            JOIN project_roles pr ON p.role_id = pr.role_id
            JOIN projects proj ON pr.project_id = proj.project_id
            WHERE p.user_id = ${userId.value}
            GROUP BY pr.project_id, proj.created_at
            ORDER BY proj.created_at DESC
            LIMIT $limit OFFSET $offset
          """.query[String].to[List].map(_.map(ProjectId.unsafe))
        } yield (ids, total)
        runDoobie(query)
      override def findVectors(
        projectIds: List[ProjectId]
      ): EitherT[F, RepositoryError, List[(projectId: ProjectId, tagsVector: Option[Array[Double]], textVector: Option[Array[Double]])]] =
        if projectIds.isEmpty then EitherT.pure(List.empty)
        else
          val idStrs = NonEmptyList.fromListUnsafe(projectIds.map(_.value))
          val query = (fr"""
              SELECT project_id, tags_vector, text_vector
              FROM projects
              WHERE """ ++ Fragments.in(fr"project_id", idStrs))
            .query[(String, Option[PgVector], Option[PgVector])]
            .map((id, tagsVec, textVec) =>
              (projectId = ProjectId.unsafe(id), tagsVector = tagsVec.map(_.toArray), textVector = textVec.map(_.toArray))
            )
            .to[List]

          runDoobie(query)

      override def findOutdatedIds(limit: Int): EitherT[F, RepositoryError, List[ProjectId]] =
        runDoobie(
          sql"SELECT project_id FROM projects WHERE vectors_outdated = TRUE LIMIT $limit"
            .query[String]
            .to[List]
            .map(_.map(ProjectId.unsafe))
        )

      override def updateVectors(projectId: ProjectId, tagsVector: Array[Double], textVector: Array[Double]): EitherT[F, RepositoryError, Unit] =
        runDoobie(
          sql"""
            UPDATE projects
            SET tags_vector = ${PgVector(tagsVector)}, text_vector = ${PgVector(textVector)}, vectors_outdated = FALSE
            WHERE project_id = ${projectId.value}
          """.update.run.void
        )
