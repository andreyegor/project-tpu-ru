package ru.tpu.project.infra.repository

import cats.data.EitherT
import cats.data.NonEmptyList
import cats.effect.Async
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*

import ru.tpu.project.core.algebra.repository.user.*
import ru.tpu.project.core.domain.common.strings.Email
import ru.tpu.project.core.domain.common.strings.LimitedString
import ru.tpu.project.core.domain.common.strings.Link
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId
import ru.tpu.project.core.domain.skill.Skill
import ru.tpu.project.core.domain.user.*
import ru.tpu.project.core.domain.user.UserRoleTypeSkills
import ru.tpu.project.core.domain.user.roles.Role
import ru.tpu.project.core.domain.user.roles.RoleObject
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.domain.user.roles.admin.Admin
import ru.tpu.project.core.domain.user.roles.curator.Curator
import ru.tpu.project.core.domain.user.roles.default.Default
import ru.tpu.project.core.domain.user.roles.mentor.Mentor
import ru.tpu.project.core.domain.user.roles.moderator.Moderator
import ru.tpu.project.core.domain.user.roles.roop.Roop
import ru.tpu.project.core.domain.user.roles.student.Course
import ru.tpu.project.core.domain.user.roles.student.School
import ru.tpu.project.core.domain.user.roles.student.Student
import ru.tpu.project.core.domain.user.roles.student.StudentMeta
import ru.tpu.project.core.domain.user.roles.teacher.Teacher
import ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate

object UserDoobie:

  private[repository] def combineCapabilities(
    roleNames: List[String],
    excluded: Set[UserCapability]
  ): Set[UserCapability] =
    roleNames.foldLeft(Set.empty[UserCapability]) { case (acc, roleName) =>
      val roleCapabilities = roleName match
        case "Default" => Default.capabilities
        case "Student" => Student.capabilities
        case "Mentor" => Mentor.capabilities
        case "Teacher" => Teacher.capabilities
        case "Moderator" => Moderator.capabilities
        case "Curator" => Curator.capabilities
        case "Admin" => Admin.capabilities
        case "Roop" => Roop.capabilities
        case _ => Set.empty
      acc ++ roleCapabilities
    } -- excluded

  def impl[F[_]: Async](xa: Transactor[F], requireSeededIdentity: Boolean = false): UserRepository[F] =
    val runDoobie = RunDoobie.impl[F](xa)
    new UserRepository[F]:

      private type UserRow = (Int, String, Option[String], String, String, Option[String], String, Array[String], Option[String], Option[String], Option[String], Option[String], Option[String])

      private def loadUsersBatch(rows: List[UserRow]): ConnectionIO[List[User]] =
        if rows.isEmpty then List.empty.pure[ConnectionIO]
        else
          val userIds = rows.map(_._1)
          val nel = NonEmptyList.fromListUnsafe(userIds)
          for {
            rolesByUser <- (fr"""
              SELECT ur.user_id, urc.role_name
              FROM user_roles ur
              JOIN user_roles_catalog urc ON ur.role_id = urc.role_id
              WHERE """ ++ Fragments.in(fr"ur.user_id", nel))
              .query[(Int, String)]
              .to[List]
              .map(_.groupMap(_._1)(_._2))

            studentDetailsByUser <- (fr"""
              SELECT ud.user_id, ud.study_group, cc.course_name
              FROM user_student_details ud
              JOIN courses_catalog cc ON ud.course_id = cc.course_id
              WHERE """ ++ Fragments.in(fr"ud.user_id", nel))
              .query[(Int, String, String)]
              .to[List]
              .map(_.groupMap(_._1)(r => (r._2, r._3)))

            studentSchoolByUser <- (fr"""
              SELECT urs.user_id, sc.school_name
              FROM user_roles_schools urs
              JOIN schools_catalog sc ON urs.school_id = sc.school_id
              JOIN user_roles_catalog urc ON urs.role_id = urc.role_id
              WHERE urc.role_name = 'Student'
              AND """ ++ Fragments.in(fr"urs.user_id", nel))
              .query[(Int, String)]
              .to[List]
              .map(_.toMap)

            skillsByUser <- (fr"""
              SELECT us.user_id, prt.role_type_id, prt.name, s.skill_id, s.skill_name, s.role_type_id
              FROM user_skills us
              JOIN skills s ON us.skill_id = s.skill_id
              JOIN project_role_types_catalog prt ON us.role_type_id = prt.role_type_id
              WHERE """ ++ Fragments.in(fr"us.user_id", nel))
              .query[(Int, String, String, Skill)]
              .to[List]
              .map(_.groupMap(_._1)(r => (r._2, r._3, r._4)))

          } yield
            rows.map { row =>
              val (userId, email, profilePic, firstName, lastName, patronymStr, bio, excludedCaps, tg, vk, element, portfolioLink, interestsStr) = row
              val interestsOpt = interestsStr.flatMap(s => SafeString.from[100, 500](s).toOption)
              val roleNames = rolesByUser.getOrElse(userId, List.empty)

              val excludedSet = excludedCaps
                .flatMap(cap =>
                  try Some(UserCapability.valueOf(cap))
                  catch { case _: Exception => None }
                )
                .toSet

              val capabilities = combineCapabilities(roleNames, excludedSet)

              val roles: Set[Role] = roleNames.flatMap {
                case Student.name =>
                  for {
                    (group, courseName) <- studentDetailsByUser.getOrElse(userId, List.empty).headOption
                    schoolName <- studentSchoolByUser.get(userId)
                    course = Course.values.find(_.name == courseName).getOrElse(Course.First)
                    school = School.values.find(_.name == schoolName).getOrElse(School.BS)
                    groupStr = LimitedString.from[0, 63](group).getOrElse(LimitedString.from[0, 63]("").toOption.get)
                  } yield Student(UserId(userId), course, school, StudentMeta(groupStr)): Role
                case Teacher.name => Some(Teacher(UserId(userId)): Role)
                case Mentor.name => Some(Mentor(UserId(userId)): Role)
                case Admin.name => Some(Admin(UserId(userId)): Role)
                case Curator.name => Some(Curator(UserId(userId)): Role)
                case Moderator.name => Some(Moderator(UserId(userId)): Role)
                case Roop.name => Some(Roop(UserId(userId)): Role)
                case Default.name => Some(Default(UserId(userId)): Role)
                case _ => None
              }.toSet

              val skills: List[UserRoleTypeSkills] = skillsByUser
                .getOrElse(userId, List.empty)
                .groupBy(r => (r._1, r._2))
                .map { case ((roleTypeId, roleTypeName), entries) =>
                  UserRoleTypeSkills(
                    roleTypeId = ProjectRoleTypeId.unsafe(roleTypeId),
                    roleTypeName = SafeString.from[2, 64](roleTypeName).fold(_ => SafeString.trust[2, 64]("xx"), identity),
                    skills = entries.map(_._3)
                  )
                }
                .toList

              User(
                userId = UserId(userId),
                email = Email.from(email).fold(_ => Email.from("corrupted@b.c").toOption.get, identity),
                profilePicture = profilePic.flatMap(p => LimitedString.from[0, 2047](p).toOption),
                capabilities = capabilities,
                roles = roles,
                meta = UserMeta(
                  firstName = LimitedString.from[1, 255](firstName).fold(_ => LimitedString.trust[1, 255]("Corrupted"), identity),
                  lastName = LimitedString.from[1, 255](lastName).fold(_ => LimitedString.trust[1, 255]("Corrupted"), identity),
                  patronym = patronymStr.flatMap(p => LimitedString.from[1, 255](p).toOption),
                  bio = SafeString.from[0, 511](bio).fold(_ => SafeString.trust[0, 511](""), identity),
                  skills = skills,
                  messengers = UserMessengers(
                    telegram = tg.flatMap(v => LimitedString.from[1, 255](v).toOption),
                    vk = vk.flatMap(v => LimitedString.from[1, 255](v).toOption),
                    element = element.flatMap(v => LimitedString.from[1, 255](v).toOption)
                  ),
                  portfolioLink = portfolioLink.flatMap(p => Link.from(p).toOption),
                  interests = interestsOpt
                )
              )
            }

      private def loadUserById(userId: Int): ConnectionIO[Option[User]] =
        sql"""
          SELECT user_id, email, profile_picture, first_name, last_name, patronym, bio, excluded_capabilities,
                 messenger_telegram, messenger_vk, messenger_element, portfolio_link, interests
          FROM users
          WHERE user_id = $userId
        """.query[UserRow].option.flatMap:
          case None => None.pure[ConnectionIO]
          case Some(row) => loadUsersBatch(List(row)).map(l => Some(l.head))

      override def createOrUpdate(u: DtoUserUpdate): EitherT[F, RepositoryError, Int] =
        val email = u.email.map(_.value)
        val profilePictureProvided = u.profilePicture.isDefined
        val profilePictureValue = u.profilePicture.flatten.map(_.value)
        val firstName = u.meta.flatMap(_.firstName).map(_.value)
        val lastName = u.meta.flatMap(_.lastName).map(_.value)
        val patronym = u.meta.flatMap(_.patronym).map(_.value)
        val bio = u.meta.flatMap(_.bio).map(_.value)
        val skillIds = u.meta.flatMap(_.skillIds)
        val telegramProvided = u.meta.flatMap(_.messengers).flatMap(_.telegram).isDefined
        val vkProvided = u.meta.flatMap(_.messengers).flatMap(_.vk).isDefined
        val elementProvided = u.meta.flatMap(_.messengers).flatMap(_.element).isDefined
        val telegramValue = u.meta.flatMap(_.messengers).flatMap(_.telegram).flatten.map(_.value)
        val vkValue = u.meta.flatMap(_.messengers).flatMap(_.vk).flatten.map(_.value)
        val elementValue = u.meta.flatMap(_.messengers).flatMap(_.element).flatten.map(_.value)
        val portfolioLinkProvided = u.meta.flatMap(_.portfolioLink).isDefined
        val portfolioLinkValue = u.meta.flatMap(_.portfolioLink).flatten.map(_.value)
        val interestsProvided = u.meta.flatMap(_.interests).isDefined
        val interestsValue: Option[String] = u.meta.flatMap(_.interests).map(_.value)

        val upsertUser: ConnectionIO[Int] =
          sql"""
            INSERT INTO users (
              user_id, email, profile_picture, first_name, last_name, patronym, bio, portfolio_link, messenger_element, interests
            )
            VALUES (
              ${u.userID.value},
              COALESCE($email, ''),
              CASE WHEN $profilePictureProvided THEN $profilePictureValue ELSE NULL END,
              COALESCE($firstName, ''),
              COALESCE($lastName, ''),
              $patronym,
              COALESCE($bio, ''),
              CASE WHEN $portfolioLinkProvided THEN $portfolioLinkValue ELSE NULL END,
              $elementValue,
              CASE WHEN $interestsProvided THEN $interestsValue ELSE NULL END
            )
            ON CONFLICT (user_id)
            DO UPDATE SET
              email = CASE WHEN $email IS NOT NULL THEN $email ELSE users.email END,
              profile_picture = CASE
                WHEN $profilePictureProvided AND NOT users.is_custom_profile_picture THEN $profilePictureValue
                ELSE users.profile_picture
              END,
              first_name = CASE WHEN $firstName IS NOT NULL THEN $firstName ELSE users.first_name END,
              last_name = CASE WHEN $lastName IS NOT NULL THEN $lastName ELSE users.last_name END,
              patronym = CASE WHEN $patronym IS NOT NULL THEN $patronym ELSE users.patronym END,
              bio = CASE WHEN $bio IS NOT NULL THEN $bio ELSE users.bio END,
              messenger_telegram = CASE WHEN $telegramProvided THEN $telegramValue ELSE users.messenger_telegram END,
              messenger_vk = CASE WHEN $vkProvided THEN $vkValue ELSE users.messenger_vk END,
              messenger_element = CASE WHEN $elementProvided THEN $elementValue ELSE users.messenger_element END,
              portfolio_link = CASE WHEN $portfolioLinkProvided THEN $portfolioLinkValue ELSE users.portfolio_link END,
              interests = CASE WHEN $interestsProvided THEN $interestsValue ELSE users.interests END,
              vectors_outdated = TRUE
          """.update.run

        val updateSkills: Option[ConnectionIO[Unit]] = skillIds.map { roleTypeSkillIdsList =>
          for {
            _ <- sql"DELETE FROM user_skills WHERE user_id = ${u.userID.value}".update.run
            _ <- roleTypeSkillIdsList.traverse_ { rts =>
              rts.skillIds.traverse_(skillId =>
                sql"""
                  INSERT INTO user_skills (user_id, role_type_id, skill_id)
                  VALUES (${u.userID.value}, ${rts.roleTypeId.value}, ${skillId.value})
                  ON CONFLICT DO NOTHING
                """.update.run
              )
            }
          } yield ()
        }

        val write = upsertUser <* updateSkills.getOrElse(().pure[ConnectionIO])
        email match
          case Some(expected) if requireSeededIdentity =>
            val sync = sql"""
              SELECT user_id FROM users
              WHERE user_id = ${u.userID.value} AND email = $expected
              FOR UPDATE
            """.query[Int].option.flatMap:
              case Some(_) => write.map(_.asRight[RepositoryError])
              case None =>
                val conflict: RepositoryError = RepositoryError.Conflict(
                  "LOCAL_ACCOUNT_MISMATCH",
                  "Local account missing or ID belongs to another user. Check the local seed."
                )
                conflict.asLeft[Int].pure[ConnectionIO]
            runDoobie(sync).subflatMap(identity)
          case _ => runDoobie(write)

      override def setCustomProfilePicture(
        userId: UserId,
        profilePicture: Option[LimitedString[0, 2047]]
      ): EitherT[F, RepositoryError, Int] =
        runDoobie(
          sql"""
            UPDATE users
            SET profile_picture = ${profilePicture.map(_.value)},
                is_custom_profile_picture = ${profilePicture.isDefined}
            WHERE user_id = ${userId.value}
          """.update.run
        )

      override def find(u: UserId): EitherT[F, RepositoryError, Option[User]] =
        runDoobie(loadUserById(u.value))

      override def findMany(ids: List[UserId]): EitherT[F, RepositoryError, List[User]] =
        if ids.isEmpty then EitherT.pure(List.empty)
        else
          val nel = NonEmptyList.fromListUnsafe(ids.map(_.value))
          runDoobie(
            (fr"""
              SELECT user_id, email, profile_picture, first_name, last_name, patronym, bio, excluded_capabilities,
                     messenger_telegram, messenger_vk, messenger_element, portfolio_link, interests
              FROM users
              WHERE """ ++ Fragments.in(fr"user_id", nel))
              .query[UserRow]
              .to[List]
              .flatMap(loadUsersBatch)
          )

      override def find(query: String, offset: Int, limit: Int): EitherT[F, RepositoryError, FindUserPayload] =
        val normalizedQuery = query.trim
        val userRowsAndTotal: ConnectionIO[FindUserPayload] =
          if normalizedQuery.isEmpty then
            for
              total <- sql"""
                SELECT COUNT(*) FROM users
              """.query[Int].unique
              rows <- sql"""
                SELECT user_id, email, profile_picture, first_name, last_name, patronym, bio, excluded_capabilities,
                       messenger_telegram, messenger_vk, messenger_element, portfolio_link, interests
                FROM users
                ORDER BY user_id
                LIMIT $limit
                OFFSET $offset
              """.query[UserRow].to[List]
              users <- loadUsersBatch(rows)
            yield FindUserPayload(users, total, offset, limit)
          else
            for
              _ <- sql"SET LOCAL pg_trgm.word_similarity_threshold = 0.2".update.run
              total <- sql"""
                SELECT COUNT(*) FROM users
                WHERE lower($normalizedQuery) <% lower(email || ' ' || first_name || ' ' || last_name)
              """.query[Int].unique
              rows <- sql"""
                SELECT user_id, email, profile_picture, first_name, last_name, patronym, bio, excluded_capabilities,
                       messenger_telegram, messenger_vk, messenger_element, portfolio_link, interests
                FROM users
                WHERE lower($normalizedQuery) <% lower(email || ' ' || first_name || ' ' || last_name)
                ORDER BY word_similarity(
                  lower($normalizedQuery),
                  lower(email || ' ' || first_name || ' ' || last_name)
                ) DESC, user_id
                LIMIT $limit
                OFFSET $offset
              """.query[UserRow].to[List]
              users <- loadUsersBatch(rows)
            yield FindUserPayload(users, total, offset, limit)

        runDoobie(userRowsAndTotal)

      override def createOrUpdateRole[R <: Role](r: Role): EitherT[F, RepositoryError, Int] =
        runDoobie(
          for {
            roleId <- getRoleId(r)
            _ <- sql"""
              INSERT INTO user_roles (user_id, role_id)
              VALUES (${r.userId.value}, $roleId)
              ON CONFLICT (user_id, role_id) DO NOTHING
            """.update.run

            result <- handleRoleSpecificData(r, roleId)
          } yield result
        )

      override def deleteRole(r: Role): EitherT[F, RepositoryError, Int] =
        runDoobie(
          for {
            roleId <- getRoleId(r)
            _ <- deleteRoleSchools(r.userId, roleId)
            _ <- deleteRoleProjects(r.userId, roleId)
            _ <- r match {
              case _: Student =>
                sql"DELETE FROM user_student_details WHERE user_id = ${r.userId.value}".update.run
              case _ =>
                0.pure[ConnectionIO]
            }
            result <- sql"""
              DELETE FROM user_roles
              WHERE user_id = ${r.userId.value} AND role_id = $roleId
            """.update.run
          } yield result
        )

      override def deleteRole(userId: UserId, roleObject: RoleObject): EitherT[F, RepositoryError, Int] =
        val query: ConnectionIO[Int] = for {
          roleIdOpt <- sql"""
            SELECT role_id FROM user_roles_catalog WHERE role_name = ${roleObject.name}
          """.query[Int].option

          result <- roleIdOpt match
            case Some(roleId) =>
              for {
                _ <- deleteRoleSchools(userId, roleId)
                _ <- deleteRoleProjects(userId, roleId)

                _ <- if (roleObject == Student)
                  sql"DELETE FROM user_student_details WHERE user_id = ${userId.value}".update.run
                else
                  0.pure[ConnectionIO]

                deletedCount <- sql"""
                  DELETE FROM user_roles
                  WHERE user_id = ${userId.value} AND role_id = $roleId
                """.update.run

              } yield deletedCount
            case None =>
              0.pure[ConnectionIO]
        } yield result

        runDoobie(query)

      override def updateExcludedCapabilities(
        userId: UserId,
        excluded: Set[UserCapability]
      ): EitherT[F, RepositoryError, Int] =
        runDoobie(
          sql"""
            UPDATE users
            SET excluded_capabilities = ${excluded.map(_.toString).toArray}::text[]
            WHERE user_id = ${userId.value}
          """.update.run
        )

      private def getRoleId(r: Role): ConnectionIO[Int] =
        sql"""
          SELECT role_id FROM user_roles_catalog WHERE role_name = ${r.getClass.getSimpleName}
        """.query[Int].unique

      private def deleteRoleSchools(userId: UserId, roleId: Int): ConnectionIO[Int] =
        sql"""
          DELETE FROM user_roles_schools
          WHERE user_id = ${userId.value} AND role_id = $roleId
        """.update.run

      private def deleteRoleProjects(userId: UserId, roleId: Int): ConnectionIO[Int] =
        sql"""
          DELETE FROM user_roles_projects
          WHERE user_id = ${userId.value} AND role_id = $roleId
        """.update.run

      private def handleRoleSpecificData(r: Role, roleId: Int): ConnectionIO[Int] =
        r match
          case student: Student =>
            for {
              _ <- deleteRoleSchools(r.userId, roleId)
              schoolId <- sql"""
                SELECT school_id FROM schools_catalog WHERE school_name = ${student.school.name}
              """.query[Int].unique
              courseId <- sql"""
                SELECT course_id FROM courses_catalog WHERE course_name = ${student.course.name}
              """.query[Int].unique
              _ <- sql"""
                INSERT INTO user_roles_schools (user_id, role_id, school_id)
                VALUES (${r.userId.value}, $roleId, $schoolId)
                ON CONFLICT (user_id, role_id, school_id) DO NOTHING
              """.update.run
              result <- sql"""
                INSERT INTO user_student_details (user_id, course_id, study_group)
                VALUES (${r.userId.value}, $courseId, ${student.meta.group.value})
                ON CONFLICT (user_id) DO UPDATE SET
                  course_id = $courseId,
                  study_group = ${student.meta.group.value}
              """.update.run
            } yield result

          case _ =>
            1.pure[ConnectionIO]

      override def findCapabilities(u: UserId): EitherT[F, RepositoryError, Set[UserCapability]] =
        val query: ConnectionIO[Set[UserCapability]] = for {
          roleNames <- sql"""
      SELECT rc.role_name
      FROM user_roles_catalog rc
      JOIN user_roles ur ON rc.role_id = ur.role_id
      WHERE ur.user_id = ${u.value}
    """.query[String].to[List]

          excludedOpt <- sql"""
      SELECT excluded_capabilities
      FROM users
      WHERE user_id = ${u.value}
    """.query[List[UserCapability]].option
          excluded = excludedOpt.getOrElse(List.empty).toSet
        } yield combineCapabilities(roleNames, excluded)

        runDoobie(query)

      override def findVectors(
        userIds: List[UserId]
      ): EitherT[F, RepositoryError, List[(userId: UserId, tagsVector: Option[Array[Double]], textVector: Option[Array[Double]])]] =
        if userIds.isEmpty then EitherT.pure(List.empty)
        else
          val idStrs = NonEmptyList.fromListUnsafe(userIds.map(_.value))
          val query = (fr"""
              SELECT user_id, tags_vector, text_vector
              FROM users
              WHERE """ ++ Fragments.in(fr"user_id", idStrs))
            .query[(UserId, Option[PgVector], Option[PgVector])]
            .map((id, tagsVec, textVec) =>
              (userId = id, tagsVector = tagsVec.map(_.toArray), textVector = textVec.map(_.toArray))
            )
            .to[List]

          runDoobie(query)

      override def findOutdatedIds(limit: Int): EitherT[F, RepositoryError, List[UserId]] =
        runDoobie(
          sql"SELECT user_id FROM users WHERE vectors_outdated = TRUE LIMIT $limit"
            .query[Int]
            .to[List]
            .map(_.map(UserId.apply))
        )

      override def updateVectors(userId: UserId, tagsVector: Array[Double], textVector: Array[Double]): EitherT[F, RepositoryError, Unit] =
        runDoobie(
          sql"""
            UPDATE users
            SET tags_vector = ${PgVector(tagsVector)}, text_vector = ${PgVector(textVector)}, vectors_outdated = FALSE
            WHERE user_id = ${userId.value}
          """.update.run.void
        )
