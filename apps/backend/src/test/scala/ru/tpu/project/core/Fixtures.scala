package ru.tpu.project.core

import cats.data.EitherT
import cats.effect.IO

import java.time.Instant
import java.time.LocalDate

import ru.tpu.project.core.domain.common.lists.LimitedList
import ru.tpu.project.core.domain.common.strings.*
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.partner.*
import ru.tpu.project.core.domain.project.*
import ru.tpu.project.core.domain.project.checkpoint.*
import ru.tpu.project.core.domain.project.role.*
import ru.tpu.project.core.domain.project.sprint.*
import ru.tpu.project.core.domain.project.tag.*
import ru.tpu.project.core.domain.user.*
import ru.tpu.project.core.domain.user.roles.Role
import ru.tpu.project.core.domain.user.roles.admin.Admin
import ru.tpu.project.core.domain.user.roles.mentor.Mentor
import ru.tpu.project.core.domain.user.roles.student.*

object Fixtures:
  def ok[A](value: A): EitherT[IO, RepositoryError, A] = EitherT.rightT(value)

  val ownerId = UserId(10)
  val adminId = UserId(20)
  val studentId = UserId(30)
  val otherId = UserId(40)

  def user(id: UserId, roles: Role*): User =
    User(
      id,
      Email.unsafe(s"user${id.value}@example.org"),
      None,
      roles.flatMap(_.typeMeta.capabilities).toSet,
      roles.toSet,
      UserMeta(
        firstName = LimitedString.trust("Алексей"),
        lastName = LimitedString.trust("Смирнов"),
        bio = SafeString.trust(""),
        skills = Nil,
        messengers = UserMessengers.empty
      )
    )

  def studentRole(id: UserId, course: Course): Student =
    Student(id, course, School.ISHITR, StudentMeta(LimitedString.trust("8К31")))

  val mentor = user(ownerId, Mentor(ownerId))
  val admin = user(adminId, Admin(adminId))
  val student = user(studentId, studentRole(studentId, Course.Second))
  val other = user(otherId, studentRole(otherId, Course.First))

  val projectId = ProjectId.unsafe("PROJECT1")
  val roleId = ProjectRoleId.unsafe("project-role-001")
  val start: LocalDate = LocalDate.of(2024, 2, 1)
  val (first, second) = Sprint.calculateDefaultSprints(java.time.YearMonth.from(start)).fold(throw _, identity)
  def hours(n: Int): WorkHours = WorkHours.fromInt(n).fold(throw _, identity)

  def checkpoints(dates: LocalDate*): ProjectCheckpoints =
    ProjectCheckpoints(
      ProjectCheckpointId.unsafe("CheckpointList01"),
      dates.toList.map(date => ProjectCheckpoint(SafeString.trust("Контрольная точка"), date))
    )

  val project = StudyProject(
    id = projectId,
    ownerId = ownerId,
    partner = ProjectPartner(ProjectPartnerId.random, SafeString.trust("ТПУ"), None),
    status = ProjectStatus.InProgress,
    checkpoints = checkpoints(start.minusWeeks(1), start, second.endDate),
    customCheckpoints = Nil,
    roles = Set(ProjectRole.create(roleId, ProjectRoleType(ProjectRoleTypeId.random, SafeString.trust("Разработчик")), 3, 1, Set(studentId), Set.empty).fold(throw _, identity)),
    primaryTag = ProjectTag(ProjectTagId.random, SafeString.trust("Разработка"), TagGroupId.random),
    tags = Set.empty,
    meta = ProjectMeta(SafeString.unsafe("Платформа для учёта часов участников студенческих проектов"), SafeString.unsafe("Описание проекта и его результатов. " * 4)),
    prdMeta = StudyPrdMeta(
      SafeString.unsafe("Знание языков программирования и принципов тестирования. " * 4),
      SafeString.unsafe("Упростить оценивание вклада студентов. " * 3),
      LimitedList.unsafe[0, 6, SafeString[30, 300]](List(SafeString.trust("Редактирование и просмотр оценок")))
    ),
    repository = Nil,
    taskTracker = Nil,
    otherPlatforms = Nil,
    createdAt = Instant.parse("2023-12-31T23:59:59Z"),
    editedAt = None,
    approvedAt = None
  )
