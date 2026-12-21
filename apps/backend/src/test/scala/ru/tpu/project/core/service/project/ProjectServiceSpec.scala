package ru.tpu.project.core.service.project

import cats.data.EitherT
import cats.data.NonEmptyList
import cats.effect.IO
import io.circe.syntax.*
import munit.CatsEffectSuite
import org.scalamock.stubs.Stubs
import org.typelevel.log4cats.Logger
import org.typelevel.log4cats.slf4j.Slf4jLogger

import java.time.Instant
import java.time.LocalDate.now

import ru.tpu.project.core.algebra.client.search.IndexStats
import ru.tpu.project.core.algebra.client.search.ProjectSearchClient
import ru.tpu.project.core.algebra.client.search.ProjectSearchQuery
import ru.tpu.project.core.algebra.client.search.ProjectSearchResult
import ru.tpu.project.core.algebra.repository.application.ApplicationRepository
import ru.tpu.project.core.algebra.repository.application.FindUserApplicationsResult
import ru.tpu.project.core.algebra.repository.like.LikeRepository
import ru.tpu.project.core.algebra.repository.platform.PlatformRepository
import ru.tpu.project.core.algebra.repository.project.CreateProjectPayload
import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.algebra.repository.skills.SkillsRepository
import ru.tpu.project.core.algebra.repository.user.FindUserPayload
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.common.lists.LimitedList
import ru.tpu.project.core.domain.common.strings.Email
import ru.tpu.project.core.domain.common.strings.LimitedString
import ru.tpu.project.core.domain.common.strings.Link
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.AccessError
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.ClientError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.error.ValidationError
import ru.tpu.project.core.domain.partner.ProjectPartner
import ru.tpu.project.core.domain.partner.ProjectPartnerId
import ru.tpu.project.core.domain.project.*
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoint
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpointId
import ru.tpu.project.core.domain.project.checkpoint.ProjectCheckpoints
import ru.tpu.project.core.domain.project.platform.Platform
import ru.tpu.project.core.domain.project.platform.PlatformCategory
import ru.tpu.project.core.domain.project.platform.PlatformId
import ru.tpu.project.core.domain.project.platform.ProjectPlatformLink
import ru.tpu.project.core.domain.project.proposal.ProposalId
import ru.tpu.project.core.domain.project.role.ProjectRole
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.role.ProjectRoleType
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplication
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationId
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationStatus
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationType
import ru.tpu.project.core.domain.project.tag.ProjectTag
import ru.tpu.project.core.domain.project.tag.ProjectTagId
import ru.tpu.project.core.domain.project.usecase.dto.DtoProjectUpdate
import ru.tpu.project.core.domain.project.usecase.dto.RoleUpdateData
import ru.tpu.project.core.domain.skill.Skill
import ru.tpu.project.core.domain.skill.SkillId
import ru.tpu.project.core.domain.user.User
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.UserMessengers
import ru.tpu.project.core.domain.user.UserMeta
import ru.tpu.project.core.domain.user.roles.Role
import ru.tpu.project.core.domain.user.roles.RoleObject
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.domain.user.roles.admin.Admin
import ru.tpu.project.core.domain.user.roles.default.Default
import ru.tpu.project.core.domain.user.roles.mentor.Mentor
import ru.tpu.project.core.domain.user.roles.moderator.Moderator
import ru.tpu.project.core.domain.user.roles.student.Course.Fourth
import ru.tpu.project.core.domain.user.roles.student.School.ISHITR
import ru.tpu.project.core.domain.user.roles.student.Student
import ru.tpu.project.core.domain.user.roles.student.StudentMeta
import ru.tpu.project.core.service.common.CheckCapabilities

class ProjectServiceSpec extends CatsEffectSuite, Stubs:

  given Logger[IO] = Slf4jLogger.getLogger[IO]

  val noopSearchClient: ProjectSearchClient[IO] = new ProjectSearchClient[IO]:
    override def setupIndex = IO.unit
    override def index(project: Project) = EitherT.pure(())
    override def indexMany(projects: List[Project], vectors: Map[ProjectId, Array[Double]] = Map.empty) = EitherT.pure(())
    override def delete(id: ProjectId) = EitherT.pure(())
    override def search(query: ProjectSearchQuery, userVector: Option[Array[Double]] = None, restrictToIds: List[ProjectId] = List.empty) = EitherT.pure(ProjectSearchResult(List.empty, 0))
    override def getIndexStats = EitherT.pure(IndexStats(0, None))
    override def getAllIds = EitherT.pure(List.empty)

  val noopLikeRepo: LikeRepository[IO] = new LikeRepository[IO]:
    override def like(projectId: ProjectId, userId: UserId, likedAt: java.time.Instant) = EitherT.pure(())
    override def unlike(projectId: ProjectId, userId: UserId) = EitherT.pure(())
    override def likedProjectIds(userId: UserId, projectIds: List[ProjectId]) = EitherT.pure(Set.empty[ProjectId])
    override def findAllLikedIds(userId: UserId, offset: Int, limit: Int) = EitherT.pure((List.empty[ProjectId], 0L))

  val noopApplicationRepo: ApplicationRepository[IO] = new ApplicationRepository[IO]:
    override def create(application: ProjectRoleApplication) = EitherT.pure(())
    override def findById(id: ProjectRoleApplicationId) = EitherT.pure(None)
    override def findAsStudent(userId: UserId, applicationType: Option[ProjectRoleApplicationType], status: Option[ProjectRoleApplicationStatus], projectId: Option[ProjectId], offset: Int, limit: Int) = EitherT.pure(FindUserApplicationsResult(List.empty, 0, offset, limit))
    override def findAsOwner(ownerId: UserId, applicationType: Option[ProjectRoleApplicationType], status: Option[ProjectRoleApplicationStatus], projectId: Option[ProjectId], offset: Int, limit: Int) = EitherT.pure(FindUserApplicationsResult(List.empty, 0, offset, limit))
    override def updateStatus(id: ProjectRoleApplicationId, status: ProjectRoleApplicationStatus) = EitherT.pure(())
    override def approve(applicationId: ProjectRoleApplicationId, studentId: UserId, roleId: ProjectRoleId) = EitherT.pure((approved = false, hasFreeSpots = false))
    override def closePendingForRole(roleId: ProjectRoleId) = EitherT.pure(())
    override def findProjectIdsByApplicant(userId: UserId, offset: Int, limit: Int) = EitherT.pure((List.empty[ProjectId], 0L))
    override def findAllAppliedProjectIds(userId: UserId) = EitherT.pure(List.empty[ProjectId])
    override def countApplicantsByRole(projectId: ProjectId) = EitherT.pure(Map.empty[ProjectRoleId, Int])
    override def findAppliedRoleIds(userId: UserId, projectId: ProjectId) = EitherT.pure(Set.empty[ProjectRoleId])
    override def isAcceptedInOtherProject(userId: UserId, excludeProjectId: ProjectId) = EitherT.pure(false)
    override def countPendingApplications(userId: UserId) = EitherT.pure(0)

  val noopSkillsRepo: SkillsRepository[IO] = new SkillsRepository[IO]:
    override def create(skill: Skill) = EitherT.pure(1)
    override def update(skill: Skill) = EitherT.pure(1)
    override def delete(skillId: SkillId) = EitherT.pure(1)
    override def find(query: String, roleTypeId: Option[ProjectRoleTypeId], offset: Int, limit: Int) = EitherT.pure(List.empty)
    override def findById(skillId: SkillId) = EitherT.pure(None)
    override def findByIds(skillIds: List[SkillId]) = EitherT.pure(List.empty)

  val proposalServiceMock: ProposalService[IO] = new ProposalService[IO]:
    override def submitProposal(userId: UserId, projectId: ProjectId, req: UpdateProjectRequest): EitherT[IO, AppError, Unit] = EitherT.pure(())

    override def hasPendingProposal(projectId: ProjectId): EitherT[IO, AppError, Boolean] = EitherT.pure(false)

    override def listPendingProposals(callerId: UserId, offset: Int, limit: Int): EitherT[IO, AppError, ProposalListResponse] = ???

    override def getProjectProposal(callerId: UserId, projectId: ProjectId): EitherT[IO, AppError, ProposalResponse] = ???

    override def cancelMyProposal(callerId: UserId, projectId: ProjectId): EitherT[IO, AppError, Unit] = EitherT.pure(())

    override def reviewProposal(moderatorId: UserId, proposalId: ProposalId, req: ReviewProposalRequest): EitherT[IO, AppError, Unit] = EitherT.pure(())

  val repoPlatformId: PlatformId = PlatformId.random
  val taskTrackerPlatformId: PlatformId = PlatformId.random
  val designPlatformId: PlatformId = PlatformId.random

  val testPlatforms: List[Platform] = List(
    Platform(repoPlatformId, SafeString.trust("Репозиторий"), PlatformCategory.Repository),
    Platform(taskTrackerPlatformId, SafeString.trust("Трекер"), PlatformCategory.TaskTracker),
    Platform(designPlatformId, SafeString.trust("Дизайн"), PlatformCategory.OtherPlatforms)
  )

  val repositoryLinks: List[ProjectPlatformLink] = List(ProjectPlatformLink(repoPlatformId, SafeString.trust("Репозиторий"), Link.trust("https://example.com/repo")))
  val taskTrackerLinks: List[ProjectPlatformLink] = List(ProjectPlatformLink(taskTrackerPlatformId, SafeString.trust("Трекер"), Link.trust("https://example.com/tracker")))
  val otherPlatformLinks: List[ProjectPlatformLink] = List(ProjectPlatformLink(designPlatformId, SafeString.trust("Дизайн"), Link.trust("https://example.com/design")))

  val noopPlatformRepo: PlatformRepository[IO] = new PlatformRepository[IO]:
    override def findAll = EitherT.pure(testPlatforms)
    override def findByCategory(category: PlatformCategory) = EitherT.pure(testPlatforms.filter(_.category == category))
    override def findById(id: PlatformId) = EitherT.pure(testPlatforms.find(_.platformId.value == id.value))
    override def findByIds(ids: List[PlatformId]) = EitherT.pure(testPlatforms.filter(p => ids.map(_.value).contains(p.platformId.value)))
    override def create(platform: Platform) = EitherT.pure(1)
    override def update(platform: Platform) = EitherT.pure(1)
    override def delete(id: PlatformId) = EitherT.pure(1)

  val noopUserRepo: UserRepository[IO] = new UserRepository[IO]:
    override def createOrUpdate(u: ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate) = ???
    override def setCustomProfilePicture(userId: UserId, profilePicture: Option[LimitedString[0, 2047]]) = ???
    override def find(u: UserId) = EitherT.pure(None)
    override def find(query: String, offset: Int, limit: Int) = EitherT.pure(FindUserPayload(List.empty, 0, offset, limit))
    override def createOrUpdateRole[R <: Role](r: Role) = ???
    override def deleteRole(r: Role) = ???
    override def deleteRole(userId: UserId, roleObject: RoleObject) = ???
    override def updateExcludedCapabilities(userId: UserId, excluded: Set[UserCapability]) = ???
    override def findCapabilities(u: UserId) = EitherT.pure(Set.empty)
    override def findMany(ids: List[UserId]) = EitherT.pure(List.empty)
    override def findVectors(userIds: List[UserId]) = EitherT.pure(List.empty)
    override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
    override def updateVectors(userId: UserId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

  val managerId: UserId = UserId(1)
  val hackerId: UserId = UserId(2)
  val testProjectId: ProjectId = ProjectId.unsafe("PRJFTEST")

  val testTitle = SafeString.trust[35, 100]("Тестовое наименование функционала витрины решений с валидацией") // 61 chars
  val testDescription = SafeString.trust[100, 500]("Длинное описание проекта, содержащее информацию о целях, задачах и тре6ованиях к реализации, превышающее минимальную длину в 100 символов.") // 140 chars
  val testPrerequisites = SafeString.trust[200, 600]("Пререквизиты для успешного прохождения курса и выполнения проекта: Базовые знания программирования на языке Scala, понимание основных концепций функционального программирования, библиотек Cats Effect, а также умение работать с Postgres.") // 243 chars
  val testProjectGoal = SafeString.trust[100, 500]("Цель данного проекта заключается в разработке полнофункционального REST API сервиса для каталога проектов с гибкой валидацией полей и ролевой моделью.") // 152 chars
  val testKeyFunc = SafeString.trust[30, 300]("Основной функционал системы: регистрация пользователей и авторизация.") // 69 chars

  val reqMeta = ProjectMeta(
    title = testTitle,
    description = testDescription
  )
  val reqPrdMeta = StudyPrdMeta(
    prerequisites = testPrerequisites,
    projectGoal = testProjectGoal,
    keyFunctionality = LimitedList.unsafe[0, 6, SafeString[30, 300]](List(testKeyFunc))
  )

  val createReq = CreateProjectRequest.Study(
    partnerId = ProjectPartnerId.unsafe("12345678"),
    meta = reqMeta,
    prdMeta = reqPrdMeta,
    checkpoints = ProjectCheckpointId.unsafe("1234567890123456"),
    customCheckpoints = List(ProjectCheckpoint(SafeString.trust("КАСТОМНЫЙ ЧЕКПОИНТ ПРОЕКТА"), now)),
    roles = Set(CreateProjectRolePayload(roleTypeId = ProjectRoleTypeId.random, placesCount = 1, minPlacesCount = 1, skillIds = Set.empty)),
    primaryTagId = ProjectTagId.random,
    tagIds = Set(ProjectTagId.random),
    repository = repositoryLinks,
    taskTracker = taskTrackerLinks,
    otherPlatforms = otherPlatformLinks
  )

  val oldRoleId = ProjectRoleId.random
  val keptRoleId = ProjectRoleId.random
  val testGroupId = ru.tpu.project.core.domain.project.tag.TagGroupId.random
  val oldTag = ProjectTag(ProjectTagId.random, SafeString.trust("СТАРЫЙ ТЕГ 123456"), testGroupId)
  val keptTag = ProjectTag(ProjectTagId.random, SafeString.trust("ОЧЕНЬ КРУТОЙ И КЛАССНЫЙ ТЕГ 987"), testGroupId)

  val javaSkill = Skill(SkillId.random, SafeString.trust("Java Spring"), ProjectRoleTypeId.random)
  val scalaSkill = Skill(SkillId.random, SafeString.trust("Scala Cats Effect"), ProjectRoleTypeId.random)
  val dbSkill = Skill(SkillId.random, SafeString.trust("Postgres"), ProjectRoleTypeId.random)
  // Имитация проекта, который уже лежит в БД
  val existingProject = StudyProject(
    id = testProjectId,
    ownerId = managerId,
    partner = ProjectPartner(ProjectPartnerId.random, SafeString.trust("Тест"), None),
    status = ProjectStatus.Pending,
    checkpoints = ProjectCheckpoints(ProjectCheckpointId.random, checkpoints = List(ProjectCheckpoint(SafeString.trust("ЗАГОЛОВОК ЧЕКПОИНТА"), now))),
    customCheckpoints = List(),
    roles = Set(
      ProjectRole.create(
        oldRoleId,
        ProjectRoleType(ProjectRoleTypeId.random, SafeString.trust("role")),
        5,
        1,
        Set.empty,
        Set(javaSkill, dbSkill),
      ).toOption.get,
      ProjectRole.create(
        keptRoleId,
        ProjectRoleType(ProjectRoleTypeId.random, SafeString.trust("role")),
        3,
        1,
        Set.empty,
        Set(scalaSkill, dbSkill),
      ).toOption.get
    ),
    primaryTag = keptTag,
    tags = Set(oldTag),
    meta = reqMeta,
    prdMeta = reqPrdMeta,
    repository = List.empty,
    taskTracker = List.empty,
    otherPlatforms = List.empty,
    createdAt = Instant.now(),
    editedAt = None,
    approvedAt = None
  )

  val mockCheckCapabilities: CheckCapabilities[IO] = new CheckCapabilities[IO]:
    def find(u: UserId) = EitherT.pure(if u == managerId then Set(UserCapability.CanManageOwnProjects, UserCapability.CanCreateProjects) else Set.empty)
    def isSubset(u: UserId, caps: Set[UserCapability]) = find(u).map(c => caps.subsetOf(c))
    def subsetOrError(u: UserId, caps: Set[UserCapability]) =
      isSubset(u, caps).flatMap(b => EitherT.cond(b, (), AccessError.Forbidden("INSUFFICIENT_PERMISSIONS", "You do not have permission to do this."): AppError))

  val ownerUser = User(
    userId = managerId,
    email = Email.unsafe("owner@test.fun"),
    profilePicture = Option.empty,
    capabilities = Set.empty,
    roles = Set(Admin(managerId)),
    meta = UserMeta(
      firstName = LimitedString.trust("Админ"),
      lastName = LimitedString.trust("Тестовый"),
      bio = SafeString.trust("Тестовый админ"),
      skills = List.empty,
      messengers = UserMessengers.empty,
      portfolioLink = None
    )
  )
  val ownerUserRepo: UserRepository[IO] = new UserRepository[IO]:
    override def find(u: UserId) = EitherT.pure(if u == managerId then Some(ownerUser) else None)
    override def createOrUpdate(u: ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate) = ???
    override def setCustomProfilePicture(userId: UserId, profilePicture: Option[LimitedString[0, 2047]]) = ???
    override def find(query: String, offset: Int, limit: Int) = ???
    override def createOrUpdateRole[R <: Role](r: Role) = ???
    override def deleteRole(r: Role) = ???
    override def deleteRole(userId: UserId, roleObject: RoleObject) = ???
    override def updateExcludedCapabilities(userId: UserId, excluded: Set[UserCapability]) = ???
    override def findCapabilities(u: UserId) = ???
    override def findMany(ids: List[UserId]) = ???
    override def findVectors(userIds: List[UserId]) = EitherT.pure(List.empty)
    override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
    override def updateVectors(userId: UserId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

  test("CreateProjectRequest should fail decoding when customCheckpoints is omitted"):
    val json = (createReq: CreateProjectRequest).asJson
    val stripped = json.asObject.get.remove("customCheckpoints").asJson
    val decoded = stripped.as[CreateProjectRequest]
    decoded match
      case Left(err: io.circe.DecodingFailure) =>
        assert(err.getMessage.contains("customCheckpoints"), s"Expected customCheckpoints error, got: $err")
      case other => fail(s"Expected DecodingFailure for missing customCheckpoints, got: $other")

  private class WriteFixture:
    val projects = stub[ProjectRepository[IO]]
    val search = stub[ProjectSearchClient[IO]]
    val likes = stub[LikeRepository[IO]]
    val service = ProjectService.impl[IO](
      projects, noopUserRepo, mockCheckCapabilities, search, likes, noopApplicationRepo,
      noopSkillsRepo, noopPlatformRepo, proposalServiceMock
    )
    projects.create.returnsWith(EitherT.pure(()))
    projects.find.returns(id => EitherT.pure(Some(existingProject.copy(id = id))))
    search.index.returnsWith(EitherT.pure(()))

    def create = service.createProject(managerId, createReq).value
    def savedId(result: Either[AppError, CreateProjectResponse]): ProjectId =
      assertEquals(projects.create.times, 1)
      val id = projects.create.calls.head.id
      assertEquals(result, Right(CreateProjectResponse(id)))
      assertEquals(projects.find.calls.toList, List(id))
      id

  test("createProject saves the pending project and indexes the persisted record once"):
    val f = new WriteFixture
    f.create.map: result =>
      val id = f.savedId(result)
      val saved = f.projects.create.calls.head
      assertEquals(saved.status, ProjectStatus.Pending)
      assert(saved.roles.nonEmpty)
      assert(saved.checkpoints.value.nonEmpty)
      assert(saved.customCheckpoints.nonEmpty)
      assertEquals(saved.customCheckpoints, createReq.customCheckpoints)
      assertEquals(f.search.index.calls.map(_.id).toList, List(id))

  test("createProject propagates a failed write without attempting a reload or indexing"):
    val f = new WriteFixture
    val error = RepositoryError.Conflict("CONFLICT", "Duplicate project")
    f.projects.create.returnsWith(EitherT.leftT(error))
    f.create.map: result =>
      assertEquals(result, Left(error: AppError))
      assertEquals(f.projects.create.times, 1)
      assertEquals(f.projects.find.times, 0)
      assertEquals(f.search.index.times, 0)

  test("a missing record on reload does not cause a second write or indexing of stale data"):
    val f = new WriteFixture
    f.projects.find.returnsWith(EitherT.pure(None))
    f.create.map: result =>
      val _ = f.savedId(result)
      assertEquals(f.search.index.times, 0)

  test("a repository error on reload leaves creation successful and skips indexing"):
    val f = new WriteFixture
    f.projects.find.returnsWith(EitherT.leftT(RepositoryError.NotFound("NOT_FOUND", "Missing record")))
    f.create.map: result =>
      val _ = f.savedId(result)
      assertEquals(f.search.index.times, 0)

  test("unexpected read failures after a successful insert still return the saved project ID"):
    val f = new WriteFixture
    f.projects.find.returnsWith(EitherT(IO.raiseError(new IllegalStateException("Read unavailable"))))
    f.create.map: result =>
      val _ = f.savedId(result)
      assertEquals(f.search.index.times, 0)

  test("an indexing timeout does not turn a successful project creation into a failed request"):
    val f = new WriteFixture
    f.search.index.returnsWith(EitherT.leftT(ClientError.Timeout("MEILI_TIMEOUT", "Index unavailable")))
    f.create.map: result =>
      val id = f.savedId(result)
      assertEquals(f.search.index.calls.map(_.id).toList, List(id))

  test("an exception while indexing does not duplicate or roll back the committed creation"):
    val f = new WriteFixture
    f.search.index.returnsWith(EitherT(IO.raiseError(new IllegalStateException("Disconnected"))))
    f.create.map: result =>
      val id = f.savedId(result)
      assertEquals(f.search.index.calls.map(_.id).toList, List(id))

  test("likeProject preserves conflicts unrelated to foreign keys"):
    val f = new WriteFixture
    val error = RepositoryError.Conflict("CONFLICT", "Concurrent write")
    f.likes.like.returnsWith(EitherT.leftT(error))
    f.service.likeProject(managerId, testProjectId).value.map: result =>
      assertEquals(result, Left(error: AppError))
      assertEquals(f.likes.like.times, 1)
      assertEquals(f.likes.unlike.times, 0)

  test("getProject should fail with PROJECT_NOT_FOUND if missing"):
    val mockProjectRepo = new ProjectRepository[IO]:
      override def create(p: CreateProjectPayload) = ???
      override def find(id: ProjectId) = EitherT.pure(None)
      override def findTeam(id: ProjectId) = ???
      override def findMany(ids: List[ProjectId]) = ???
      override def findAllIds() = ???
      override def delete(id: ProjectId) = ???
      override def updateProjectAggregated(projectId: ProjectId, updateDto: DtoProjectUpdate) = ???
      override def getOccupiedRoles(roleIds: NonEmptyList[ProjectRoleId]) = ???
      override def getOccupiedCounts(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Map.empty[ProjectRoleId, Int])
      override def updateStatus(id: ProjectId, status: ProjectStatus, approvedAt: Option[Instant], comment: Option[String]) = ???
      override def findModeratorComment(id: ProjectId) = EitherT.pure(None)
      override def updatePromoted(id: ProjectId, isPromoted: Boolean) = ???
      override def getProjectOwnerStatusByRoleId(roleId: ProjectRoleId) = ???
      override def hasFreeSpots(roleId: ProjectRoleId) = ???
      override def findIdsByOwnerId(userId: UserId, offset: Int, limit: Int) = ???
      override def findIdsByParticipantId(userId: UserId, offset: Int, limit: Int) = ???
      override def findVectors(projectIds: List[ProjectId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(projectId: ProjectId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    val service = ProjectService.impl[IO](mockProjectRepo, noopUserRepo, mockCheckCapabilities, noopSearchClient, noopLikeRepo, noopApplicationRepo, noopSkillsRepo, noopPlatformRepo, proposalServiceMock)
    val result = service.getProject(None, testProjectId).value.unsafeRunSync()

    assert(result.isLeft)
    result match
      case Left(RepositoryError.NotFound(code, _)) => assertEquals(code, "PROJECT_NOT_FOUND")
      case _ => fail("Expected PROJECT_NOT_FOUND")

  test("updateProject should fail with ROLES_OCCUPIED if trying to delete a role that has users"):
    // Удаление роли теперь явное — через roleIdsToDelete
    val updateReq = UpdateProjectRequest.Study(
      title = Some(testTitle),
      description = Some(testDescription),
      prdMeta = Some(UpdateStudyPrdMeta(
        prerequisites = testPrerequisites,
        projectGoal = testProjectGoal,
        keyFunctionality = LimitedList.unsafe(List(testKeyFunc))
      )),
      roles = Some(List(
        RoleUpdateDto(roleId = Some(keptRoleId), roleTypeId = ProjectRoleTypeId.random, placesCount = 10, minPlacesCount = 1)
      )),
      roleIdsToDelete = Some(Set(oldRoleId)),
      primaryTagId = Some(keptTag.tagId),
      tagIds = Some(Set.empty),
      repository = None,
      taskTracker = None,
      otherPlatforms = None,
      customCheckpoints = Some(List.empty)
    )

    val adminUser = User(
      userId = managerId,
      email = Email.unsafe("admin@test.fun"),
      profilePicture = Option.empty,
      capabilities = Set.empty,
      roles = Set(Admin(managerId)),
      meta = UserMeta(
        firstName = LimitedString.trust("Админ"),
        lastName = LimitedString.trust("Тестовый"),
        bio = SafeString.trust("Тестовый админ"),
        skills = List.empty,
        messengers = UserMessengers.empty,
        portfolioLink = None
      )
    )
    val mockUserRepo = new UserRepository[IO]:
      override def find(u: UserId) = EitherT.pure(if u == managerId then Some(adminUser) else None)
      override def createOrUpdate(u: ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate) = ???
      override def setCustomProfilePicture(userId: UserId, profilePicture: Option[LimitedString[0, 2047]]) = ???
      override def find(query: String, offset: Int, limit: Int) = ???
      override def createOrUpdateRole[R <: Role](r: Role) = ???
      override def deleteRole(r: Role) = ???
      override def deleteRole(userId: UserId, roleObject: RoleObject) = ???
      override def updateExcludedCapabilities(userId: UserId, excluded: Set[UserCapability]) = ???
      override def findCapabilities(u: UserId) = ???
      override def findMany(ids: List[UserId]) = ???
      override def findVectors(userIds: List[UserId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(userId: UserId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    val repoMock = new ProjectRepository[IO]:
      override def find(id: ProjectId) = EitherT.pure(Some(existingProject))
      override def findTeam(id: ProjectId) = ???
      override def findMany(ids: List[ProjectId]) = ???
      override def findAllIds() = ???
      override def getOccupiedRoles(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Set(oldRoleId))
      override def getOccupiedCounts(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Map.empty[ProjectRoleId, Int])
      override def updateProjectAggregated(projectId: ProjectId, dtoUpd: DtoProjectUpdate) =
        fail("Не должен был дойти до сохранения!")
      override def create(project: CreateProjectPayload) = ???
      override def delete(id: ProjectId) = ???
      override def updateStatus(id: ProjectId, status: ProjectStatus, approvedAt: Option[Instant], comment: Option[String]) = ???
      override def findModeratorComment(id: ProjectId) = EitherT.pure(None)
      override def updatePromoted(id: ProjectId, isPromoted: Boolean) = ???
      override def getProjectOwnerStatusByRoleId(roleId: ProjectRoleId) = ???
      override def hasFreeSpots(roleId: ProjectRoleId) = ???
      override def findIdsByOwnerId(userId: UserId, offset: Int, limit: Int) = ???
      override def findIdsByParticipantId(userId: UserId, offset: Int, limit: Int) = ???
      override def findVectors(projectIds: List[ProjectId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(projectId: ProjectId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    val service = ProjectService.impl[IO](repoMock, mockUserRepo, mockCheckCapabilities, noopSearchClient, noopLikeRepo, noopApplicationRepo, noopSkillsRepo, noopPlatformRepo, proposalServiceMock)

    val result = service.updateProject(managerId, testProjectId, updateReq).value.unsafeRunSync()

    assert(result.isLeft)
    result match
      case Left(ValidationError.Invalid(code, _)) => assertEquals(code, "ROLES_OCCUPIED")
      case _ => fail("Expected ROLES_OCCUPIED")

  test("updateProject should not delete roles omitted from the request and upsert only passed ones"):
    var capturedDto: Option[DtoProjectUpdate] = None
    var occupiedCheckCalled = false

    val repoMock = new ProjectRepository[IO]:
      override def find(id: ProjectId) = EitherT.pure(Some(existingProject))
      override def findTeam(id: ProjectId) = ???
      override def findMany(ids: List[ProjectId]) = ???
      override def findAllIds() = ???
      override def getOccupiedRoles(roleIds: NonEmptyList[ProjectRoleId]) =
        occupiedCheckCalled = true
        EitherT.pure(Set.empty[ProjectRoleId])
      override def getOccupiedCounts(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Map.empty[ProjectRoleId, Int])
      override def updateProjectAggregated(projectId: ProjectId, dtoUpd: DtoProjectUpdate) =
        capturedDto = Some(dtoUpd)
        EitherT.pure(())
      override def create(project: CreateProjectPayload) = ???
      override def delete(id: ProjectId) = ???
      override def updateStatus(id: ProjectId, status: ProjectStatus, approvedAt: Option[Instant], comment: Option[String]) = ???
      override def findModeratorComment(id: ProjectId) = EitherT.pure(None)
      override def updatePromoted(id: ProjectId, isPromoted: Boolean) = ???
      override def getProjectOwnerStatusByRoleId(roleId: ProjectRoleId) = ???
      override def hasFreeSpots(roleId: ProjectRoleId) = ???
      override def findIdsByOwnerId(userId: UserId, offset: Int, limit: Int) = ???
      override def findIdsByParticipantId(userId: UserId, offset: Int, limit: Int) = ???
      override def findVectors(projectIds: List[ProjectId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(projectId: ProjectId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    val service = ProjectService.impl[IO](repoMock, ownerUserRepo, mockCheckCapabilities, noopSearchClient, noopLikeRepo, noopApplicationRepo, noopSkillsRepo, noopPlatformRepo, proposalServiceMock)

    val newRoleTypeId = ProjectRoleTypeId.random
    val updateReq = UpdateProjectRequest.Study(
      title = Some(testTitle),
      description = Some(testDescription),
      prdMeta = Some(UpdateStudyPrdMeta(
        prerequisites = testPrerequisites,
        projectGoal = testProjectGoal,
        keyFunctionality = LimitedList.unsafe(List(testKeyFunc))
      )),
      roles = Some(List(
        RoleUpdateDto(roleId = Some(keptRoleId), roleTypeId = newRoleTypeId, placesCount = 10, minPlacesCount = 1),
        RoleUpdateDto(roleId = None, roleTypeId = newRoleTypeId, placesCount = 4, minPlacesCount = 2)
      )),
      primaryTagId = Some(keptTag.tagId),
      tagIds = None,
      repository = None,
      taskTracker = None,
      otherPlatforms = None,
      customCheckpoints = Some(List.empty)
    )

    val result = service.updateProject(managerId, testProjectId, updateReq).value.unsafeRunSync()

    assert(result.isRight)
    // oldRoleId не упомянут в запросе — роль должна остаться, а не удалиться
    assert(!occupiedCheckCalled)
    val dto = capturedDto.get
    assertEquals(dto.roleIdsToDelete, None)
    assertEquals(dto.rolesToUpdate, Some(List((keptRoleId, RoleUpdateData(10, 1, newRoleTypeId)))))
    assertEquals(dto.rolesToInsert.map(_.size), Some(1))

  test("updateProject should delete only explicitly passed roleIdsToDelete"):
    var capturedDto: Option[DtoProjectUpdate] = None

    val repoMock = new ProjectRepository[IO]:
      override def find(id: ProjectId) = EitherT.pure(Some(existingProject))
      override def findTeam(id: ProjectId) = ???
      override def findMany(ids: List[ProjectId]) = ???
      override def findAllIds() = ???
      override def getOccupiedRoles(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Set.empty[ProjectRoleId])
      override def getOccupiedCounts(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Map.empty[ProjectRoleId, Int])
      override def updateProjectAggregated(projectId: ProjectId, dtoUpd: DtoProjectUpdate) =
        capturedDto = Some(dtoUpd)
        EitherT.pure(())
      override def create(project: CreateProjectPayload) = ???
      override def delete(id: ProjectId) = ???
      override def updateStatus(id: ProjectId, status: ProjectStatus, approvedAt: Option[Instant], comment: Option[String]) = ???
      override def findModeratorComment(id: ProjectId) = EitherT.pure(None)
      override def updatePromoted(id: ProjectId, isPromoted: Boolean) = ???
      override def getProjectOwnerStatusByRoleId(roleId: ProjectRoleId) = ???
      override def hasFreeSpots(roleId: ProjectRoleId) = ???
      override def findIdsByOwnerId(userId: UserId, offset: Int, limit: Int) = ???
      override def findIdsByParticipantId(userId: UserId, offset: Int, limit: Int) = ???
      override def findVectors(projectIds: List[ProjectId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(projectId: ProjectId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    val service = ProjectService.impl[IO](repoMock, ownerUserRepo, mockCheckCapabilities, noopSearchClient, noopLikeRepo, noopApplicationRepo, noopSkillsRepo, noopPlatformRepo, proposalServiceMock)

    val updateReq = UpdateProjectRequest.Study(
      title = Some(testTitle),
      description = Some(testDescription),
      prdMeta = Some(UpdateStudyPrdMeta(
        prerequisites = testPrerequisites,
        projectGoal = testProjectGoal,
        keyFunctionality = LimitedList.unsafe(List(testKeyFunc))
      )),
      roles = None,
      roleIdsToDelete = Some(Set(oldRoleId)),
      primaryTagId = None,
      tagIds = None,
      repository = None,
      taskTracker = None,
      otherPlatforms = None,
      customCheckpoints = None
    )

    val result = service.updateProject(managerId, testProjectId, updateReq).value.unsafeRunSync()

    assert(result.isRight)
    val dto = capturedDto.get
    assertEquals(dto.roleIdsToDelete, Some(Set(oldRoleId)))
    assertEquals(dto.rolesToUpdate, None)
    assertEquals(dto.rolesToInsert, None)

  test("updateProject should fail with PLACES_OCCUPIED when reducing places below occupied count"):
    val updateReq = UpdateProjectRequest.Study(
      title = Some(testTitle),
      description = Some(testDescription),
      prdMeta = Some(UpdateStudyPrdMeta(
        prerequisites = testPrerequisites,
        projectGoal = testProjectGoal,
        keyFunctionality = LimitedList.unsafe(List(testKeyFunc))
      )),
      roles = Some(List(
        RoleUpdateDto(roleId = Some(keptRoleId), roleTypeId = ProjectRoleTypeId.random, placesCount = 2, minPlacesCount = 1)
      )),
      primaryTagId = Some(keptTag.tagId),
      tagIds = None,
      repository = None,
      taskTracker = None,
      otherPlatforms = None,
      customCheckpoints = Some(List.empty)
    )

    val repoMock = new ProjectRepository[IO]:
      override def find(id: ProjectId) = EitherT.pure(Some(existingProject))
      override def findTeam(id: ProjectId) = ???
      override def findMany(ids: List[ProjectId]) = ???
      override def findAllIds() = ???
      override def getOccupiedRoles(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Set.empty[ProjectRoleId])
      override def getOccupiedCounts(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Map(keptRoleId -> 3))
      override def updateProjectAggregated(projectId: ProjectId, dtoUpd: DtoProjectUpdate) =
        fail("Не должен был дойти до сохранения!")
      override def create(project: CreateProjectPayload) = ???
      override def delete(id: ProjectId) = ???
      override def updateStatus(id: ProjectId, status: ProjectStatus, approvedAt: Option[Instant], comment: Option[String]) = ???
      override def findModeratorComment(id: ProjectId) = EitherT.pure(None)
      override def updatePromoted(id: ProjectId, isPromoted: Boolean) = ???
      override def getProjectOwnerStatusByRoleId(roleId: ProjectRoleId) = ???
      override def hasFreeSpots(roleId: ProjectRoleId) = ???
      override def findIdsByOwnerId(userId: UserId, offset: Int, limit: Int) = ???
      override def findIdsByParticipantId(userId: UserId, offset: Int, limit: Int) = ???
      override def findVectors(projectIds: List[ProjectId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(projectId: ProjectId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    val service = ProjectService.impl[IO](repoMock, ownerUserRepo, mockCheckCapabilities, noopSearchClient, noopLikeRepo, noopApplicationRepo, noopSkillsRepo, noopPlatformRepo, proposalServiceMock)

    val result = service.updateProject(managerId, testProjectId, updateReq).value.unsafeRunSync()

    assert(result.isLeft)
    result match
      case Left(ValidationError.Invalid(code, _)) => assertEquals(code, "PLACES_OCCUPIED")
      case _ => fail("Expected PLACES_OCCUPIED")

  test("updateProjectStatus should succeed when user is admin, project is Pending and target status is Recruiting"):
    val adminId = UserId(99)
    val adminUser = User(
      userId = adminId,
      email = Email.unsafe("admin@test.fun"),
      profilePicture = Option.empty,
      capabilities = Set.empty,
      roles = Set(Admin(adminId)),
      meta = UserMeta(
        firstName = LimitedString.trust("Админ"),
        lastName = LimitedString.trust("Тестовый"),
        bio = SafeString.trust("Тестовый админ"),
        skills = List.empty,
        messengers = UserMessengers.empty,
        portfolioLink = None
      )
    )
    val mockCaps = new CheckCapabilities[IO]:
      def find(u: UserId) = EitherT.pure(if u == adminId then Set(UserCapability.CanUpdateProjectStatus) else Set.empty)
      def isSubset(u: UserId, caps: Set[UserCapability]) = find(u).map(c => caps.subsetOf(c))
      def subsetOrError(u: UserId, caps: Set[UserCapability]) =
        isSubset(u, caps).flatMap(b => EitherT.cond(b, (), AccessError.Forbidden("INSUFFICIENT_PERMISSIONS", "You do not have permission to do this."): AppError))

    val mockUserRepo = new UserRepository[IO]:
      override def find(u: UserId) = EitherT.pure(if u == adminId then Some(adminUser) else None)
      override def createOrUpdate(u: ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate) = ???
      override def setCustomProfilePicture(userId: UserId, profilePicture: Option[LimitedString[0, 2047]]) = ???
      override def find(query: String, offset: Int, limit: Int) = ???
      override def createOrUpdateRole[R <: Role](r: Role) = ???
      override def deleteRole(r: Role) = ???
      override def deleteRole(userId: UserId, roleObject: RoleObject) = ???
      override def updateExcludedCapabilities(userId: UserId, excluded: Set[UserCapability]) = ???
      override def findCapabilities(u: UserId) = EitherT.pure(if u == adminId then Set(UserCapability.CanUpdateProjectStatus, UserCapability.CanReviewProjects) else Set.empty)
      override def findMany(ids: List[UserId]) = ???
      override def findVectors(userIds: List[UserId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(userId: UserId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    var updatedStatus: Option[ProjectStatus] = None
    var updateCalled = false

    val repoMock = new ProjectRepository[IO]:
      override def find(id: ProjectId) = EitherT.pure(Some(existingProject))
      override def findTeam(id: ProjectId) = ???
      override def findMany(ids: List[ProjectId]) = ???
      override def findAllIds() = ???
      override def updateStatus(id: ProjectId, status: ProjectStatus, approvedAt: Option[Instant], comment: Option[String]) =
        updatedStatus = Some(status)
        updateCalled = true
        EitherT.pure(())
      override def create(p: CreateProjectPayload) = ???
      override def delete(id: ProjectId) = ???
      override def updateProjectAggregated(projectId: ProjectId, updateDto: DtoProjectUpdate) = ???
      override def getOccupiedRoles(roleIds: NonEmptyList[ProjectRoleId]) = ???
      override def getOccupiedCounts(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Map.empty[ProjectRoleId, Int])
      override def findModeratorComment(id: ProjectId) = EitherT.pure(None)
      override def updatePromoted(id: ProjectId, isPromoted: Boolean) = ???
      override def getProjectOwnerStatusByRoleId(roleId: ProjectRoleId) = ???
      override def hasFreeSpots(roleId: ProjectRoleId) = ???
      override def findIdsByOwnerId(userId: UserId, offset: Int, limit: Int) = ???
      override def findIdsByParticipantId(userId: UserId, offset: Int, limit: Int) = ???
      override def findVectors(projectIds: List[ProjectId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(projectId: ProjectId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    val service = ProjectService.impl[IO](repoMock, mockUserRepo, mockCaps, noopSearchClient, noopLikeRepo, noopApplicationRepo, noopSkillsRepo, noopPlatformRepo, proposalServiceMock)
    val result = service.updateProjectStatus(adminId, testProjectId, ProjectStatus.Recruiting, None).value.unsafeRunSync()

    assert(result.isRight)
    assert(updateCalled)
    assertEquals(updatedStatus, Some(ProjectStatus.Recruiting))

  test("updateProjectStatus should fail if transition is not allowed for the current project status"):
    val adminId = UserId(99)
    val adminUser = User(
      userId = adminId,
      email = Email.unsafe("admin@test.fun"),
      profilePicture = Option.empty,
      capabilities = Set.empty,
      roles = Set(Admin(adminId)),
      meta = UserMeta(
        firstName = LimitedString.trust("Админ"),
        lastName = LimitedString.trust("Тестовый"),
        bio = SafeString.trust("Тестовый админ"),
        skills = List.empty,
        messengers = UserMessengers.empty,
        portfolioLink = None
      )
    )
    val mockCaps = new CheckCapabilities[IO]:
      def find(u: UserId) = EitherT.pure(if u == adminId then Set(UserCapability.CanUpdateProjectStatus) else Set.empty)
      def isSubset(u: UserId, caps: Set[UserCapability]) = find(u).map(c => caps.subsetOf(c))
      def subsetOrError(u: UserId, caps: Set[UserCapability]) =
        isSubset(u, caps).flatMap(b => EitherT.cond(b, (), AccessError.Forbidden("INSUFFICIENT_PERMISSIONS", "You do not have permission to do this."): AppError))

    val mockUserRepo = new UserRepository[IO]:
      override def find(u: UserId) = EitherT.pure(if u == adminId then Some(adminUser) else None)
      override def createOrUpdate(u: ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate) = ???
      override def setCustomProfilePicture(userId: UserId, profilePicture: Option[LimitedString[0, 2047]]) = ???
      override def find(query: String, offset: Int, limit: Int) = ???
      override def createOrUpdateRole[R <: Role](r: Role) = ???
      override def deleteRole(r: Role) = ???
      override def deleteRole(userId: UserId, roleObject: RoleObject) = ???
      override def updateExcludedCapabilities(userId: UserId, excluded: Set[UserCapability]) = ???
      override def findCapabilities(u: UserId) = EitherT.pure(if u == adminId then Set(UserCapability.CanUpdateProjectStatus) else Set.empty)
      override def findMany(ids: List[UserId]) = ???
      override def findVectors(userIds: List[UserId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(userId: UserId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    val activeProject = existingProject.copy(status = ProjectStatus.InProgress)

    val repoMock = new ProjectRepository[IO]:
      override def find(id: ProjectId) = EitherT.pure(Some(activeProject))
      override def findTeam(id: ProjectId) = ???
      override def findMany(ids: List[ProjectId]) = ???
      override def findAllIds() = ???
      override def updateStatus(id: ProjectId, status: ProjectStatus, approvedAt: Option[Instant], comment: Option[String]) = EitherT.pure(())
      override def create(p: CreateProjectPayload) = ???
      override def delete(id: ProjectId) = ???
      override def updateProjectAggregated(projectId: ProjectId, updateDto: DtoProjectUpdate) = ???
      override def getOccupiedRoles(roleIds: NonEmptyList[ProjectRoleId]) = ???
      override def getOccupiedCounts(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Map.empty[ProjectRoleId, Int])
      override def findModeratorComment(id: ProjectId) = EitherT.pure(None)
      override def updatePromoted(id: ProjectId, isPromoted: Boolean) = ???
      override def getProjectOwnerStatusByRoleId(roleId: ProjectRoleId) = ???
      override def hasFreeSpots(roleId: ProjectRoleId) = ???
      override def findIdsByOwnerId(userId: UserId, offset: Int, limit: Int) = ???
      override def findIdsByParticipantId(userId: UserId, offset: Int, limit: Int) = ???
      override def findVectors(projectIds: List[ProjectId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(projectId: ProjectId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    val service = ProjectService.impl[IO](repoMock, mockUserRepo, mockCaps, noopSearchClient, noopLikeRepo, noopApplicationRepo, noopSkillsRepo, noopPlatformRepo, proposalServiceMock)
    val result = service.updateProjectStatus(adminId, testProjectId, ProjectStatus.Recruiting, None).value.unsafeRunSync()

    assert(result.isLeft)
    result match
      case Left(ValidationError.Invalid(code, _)) => assertEquals(code, "INVALID_STATUS_TRANSITION")
      case _ => fail("Expected INVALID_STATUS_TRANSITION")

  test("promoteProject should succeed and call updatePromoted when user has CanPromoteProject"):
    val adminId = UserId(99)
    val mockCaps = new CheckCapabilities[IO]:
      def find(u: UserId) = EitherT.pure(if u == adminId then Set(UserCapability.CanPromoteProject) else Set.empty)
      def isSubset(u: UserId, caps: Set[UserCapability]) = find(u).map(c => caps.subsetOf(c))
      def subsetOrError(u: UserId, caps: Set[UserCapability]) =
        isSubset(u, caps).flatMap(b => EitherT.cond(b, (), AccessError.Forbidden("INSUFFICIENT_PERMISSIONS", "You do not have permission to do this."): AppError))

    var promotedValue: Option[Boolean] = None

    val repoMock = new ProjectRepository[IO]:
      override def find(id: ProjectId) = EitherT.pure(Some(existingProject))
      override def findTeam(id: ProjectId) = ???
      override def findMany(ids: List[ProjectId]) = ???
      override def findAllIds() = ???
      override def updatePromoted(id: ProjectId, isPromoted: Boolean) =
        promotedValue = Some(isPromoted)
        EitherT.pure(())
      override def findModeratorComment(id: ProjectId) = EitherT.pure(None)
      override def create(p: CreateProjectPayload) = ???
      override def delete(id: ProjectId) = ???
      override def updateProjectAggregated(projectId: ProjectId, updateDto: DtoProjectUpdate) = ???
      override def getOccupiedRoles(roleIds: NonEmptyList[ProjectRoleId]) = ???
      override def getOccupiedCounts(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Map.empty[ProjectRoleId, Int])
      override def updateStatus(id: ProjectId, status: ProjectStatus, approvedAt: Option[Instant], comment: Option[String]) = ???
      override def getProjectOwnerStatusByRoleId(roleId: ProjectRoleId) = ???
      override def hasFreeSpots(roleId: ProjectRoleId) = ???
      override def findIdsByOwnerId(userId: UserId, offset: Int, limit: Int) = ???
      override def findIdsByParticipantId(userId: UserId, offset: Int, limit: Int) = ???
      override def findVectors(projectIds: List[ProjectId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(projectId: ProjectId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    val service = ProjectService.impl[IO](repoMock, noopUserRepo, mockCaps, noopSearchClient, noopLikeRepo, noopApplicationRepo, noopSkillsRepo, noopPlatformRepo, proposalServiceMock)
    val result = service.promoteProject(adminId, testProjectId, isPromoted = true).value.unsafeRunSync()

    assert(result.isRight)
    assertEquals(promotedValue, Some(true))

  test("promoteProject should fail with INSUFFICIENT_PERMISSIONS when user lacks CanPromoteProject"):
    val repoMock = new ProjectRepository[IO]:
      override def find(id: ProjectId) = EitherT.pure(Some(existingProject))
      override def findTeam(id: ProjectId) = ???
      override def findMany(ids: List[ProjectId]) = ???
      override def findAllIds() = ???
      override def updatePromoted(id: ProjectId, isPromoted: Boolean) =
        fail("Не должен был дойти до updatePromoted!")
      override def findModeratorComment(id: ProjectId) = EitherT.pure(None)
      override def create(p: CreateProjectPayload) = ???
      override def delete(id: ProjectId) = ???
      override def updateProjectAggregated(projectId: ProjectId, updateDto: DtoProjectUpdate) = ???
      override def getOccupiedRoles(roleIds: NonEmptyList[ProjectRoleId]) = ???
      override def getOccupiedCounts(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Map.empty[ProjectRoleId, Int])
      override def updateStatus(id: ProjectId, status: ProjectStatus, approvedAt: Option[Instant], comment: Option[String]) = ???
      override def getProjectOwnerStatusByRoleId(roleId: ProjectRoleId) = ???
      override def hasFreeSpots(roleId: ProjectRoleId) = ???
      override def findIdsByOwnerId(userId: UserId, offset: Int, limit: Int) = ???
      override def findIdsByParticipantId(userId: UserId, offset: Int, limit: Int) = ???
      override def findVectors(projectIds: List[ProjectId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(projectId: ProjectId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    val service = ProjectService.impl[IO](repoMock, noopUserRepo, mockCheckCapabilities, noopSearchClient, noopLikeRepo, noopApplicationRepo, noopSkillsRepo, noopPlatformRepo, proposalServiceMock)
    val result = service.promoteProject(hackerId, testProjectId, isPromoted = true).value.unsafeRunSync()

    assert(result.isLeft)
    result match
      case Left(AccessError.Forbidden(code, _)) => assertEquals(code, "INSUFFICIENT_PERMISSIONS")
      case _ => fail("Expected INSUFFICIENT_PERMISSIONS")

  test("updateProject should fail with FORBIDDEN_EDIT_FIELD if a mentor attempts to edit roles or tags"):
    val mentorId = managerId
    val mentorUser = User(
      userId = mentorId,
      email = Email.unsafe("mentor@test.fun"),
      profilePicture = Option.empty,
      capabilities = Set.empty,
      roles = Set(Mentor(mentorId)),
      meta = UserMeta(
        firstName = LimitedString.trust("Ментор"),
        lastName = LimitedString.trust("Тестовый"),
        bio = SafeString.trust("Тестовый ментор"),
        skills = List.empty,
        messengers = UserMessengers.empty,
        portfolioLink = None
      )
    )
    val mockUserRepo = new UserRepository[IO]:
      override def find(u: UserId) = EitherT.pure(if u == mentorId then Some(mentorUser) else None)
      override def createOrUpdate(u: ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate) = ???
      override def setCustomProfilePicture(userId: UserId, profilePicture: Option[LimitedString[0, 2047]]) = ???
      override def find(query: String, offset: Int, limit: Int) = ???
      override def createOrUpdateRole[R <: Role](r: Role) = ???
      override def deleteRole(r: Role) = ???
      override def deleteRole(userId: UserId, roleObject: RoleObject) = ???
      override def updateExcludedCapabilities(userId: UserId, excluded: Set[UserCapability]) = ???
      override def findCapabilities(u: UserId) = ???
      override def findMany(ids: List[UserId]) = ???
      override def findVectors(userIds: List[UserId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(userId: UserId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    val updateReq = UpdateProjectRequest.Study(
      title = Some(testTitle),
      description = Some(testDescription),
      prdMeta = Some(UpdateStudyPrdMeta(
        prerequisites = testPrerequisites,
        projectGoal = testProjectGoal,
        keyFunctionality = LimitedList.unsafe(List(testKeyFunc))
      )),
      roles = Some(List(
        RoleUpdateDto(roleId = Some(keptRoleId), roleTypeId = ProjectRoleTypeId.random, placesCount = 10, minPlacesCount = 1)
      )),
      primaryTagId = Some(keptTag.tagId),
      tagIds = Some(Set.empty),
      repository = Some(List.empty),
      taskTracker = Some(List.empty),
      otherPlatforms = Some(List.empty),
      customCheckpoints = Some(List.empty)
    )

    val service = ProjectService.impl[IO](new ProjectRepository[IO] {
      override def create(p: CreateProjectPayload) = ???
      override def find(id: ProjectId) = ???
      override def findTeam(id: ProjectId) = ???
      override def findMany(ids: List[ProjectId]) = ???
      override def findAllIds() = ???
      override def delete(id: ProjectId) = ???
      override def updateProjectAggregated(projectId: ProjectId, updateDto: DtoProjectUpdate) = ???
      override def getOccupiedRoles(roleIds: NonEmptyList[ProjectRoleId]) = ???
      override def getOccupiedCounts(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Map.empty[ProjectRoleId, Int])
      override def updateStatus(id: ProjectId, status: ProjectStatus, approvedAt: Option[Instant], comment: Option[String]) = ???
      override def findModeratorComment(id: ProjectId) = EitherT.pure(None)
      override def updatePromoted(id: ProjectId, isPromoted: Boolean) = ???
      override def getProjectOwnerStatusByRoleId(roleId: ProjectRoleId) = ???
      override def hasFreeSpots(roleId: ProjectRoleId) = ???
      override def findIdsByOwnerId(userId: UserId, offset: Int, limit: Int) = ???
      override def findIdsByParticipantId(userId: UserId, offset: Int, limit: Int) = ???
      override def findVectors(projectIds: List[ProjectId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(projectId: ProjectId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())
    }, mockUserRepo, mockCheckCapabilities, noopSearchClient, noopLikeRepo, noopApplicationRepo, noopSkillsRepo, noopPlatformRepo, proposalServiceMock)

    val result = service.updateProject(mentorId, testProjectId, updateReq).value.unsafeRunSync()

    assert(result.isLeft)
    result match
      case Left(AccessError.Forbidden(code, _)) => assertEquals(code, "FORBIDDEN_EDIT_FIELD")
      case _ => fail("Expected FORBIDDEN_EDIT_FIELD")

  test("updateProject should allow a mentor to replace custom checkpoints"):
    val mentorId = managerId
    val mentorUser = User(
      userId = mentorId,
      email = Email.unsafe("mentor@test.fun"),
      profilePicture = Option.empty,
      capabilities = Set.empty,
      roles = Set(Mentor(mentorId)),
      meta = UserMeta(
        firstName = LimitedString.trust("Ментор"),
        lastName = LimitedString.trust("Тестовый"),
        bio = SafeString.trust("Тестовый ментор"),
        skills = List.empty,
        messengers = UserMessengers.empty,
        portfolioLink = None
      )
    )
    val mockUserRepo = new UserRepository[IO]:
      override def find(u: UserId) = EitherT.pure(if u == mentorId then Some(mentorUser) else None)
      override def createOrUpdate(u: ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate) = ???
      override def setCustomProfilePicture(userId: UserId, profilePicture: Option[LimitedString[0, 2047]]) = ???
      override def find(query: String, offset: Int, limit: Int) = ???
      override def createOrUpdateRole[R <: Role](r: Role) = ???
      override def deleteRole(r: Role) = ???
      override def deleteRole(userId: UserId, roleObject: RoleObject) = ???
      override def updateExcludedCapabilities(userId: UserId, excluded: Set[UserCapability]) = ???
      override def findCapabilities(u: UserId) = ???
      override def findMany(ids: List[UserId]) = ???
      override def findVectors(userIds: List[UserId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(userId: UserId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    val updateReq = UpdateProjectRequest.Study(
      title = Some(testTitle),
      description = Some(testDescription),
      prdMeta = Some(UpdateStudyPrdMeta(
        prerequisites = testPrerequisites,
        projectGoal = testProjectGoal,
        keyFunctionality = LimitedList.unsafe(List(testKeyFunc))
      )),
      roles = None,
      primaryTagId = Some(keptTag.tagId),
      tagIds = None,
      repository = None,
      taskTracker = None,
      otherPlatforms = None,
      customCheckpoints = Some(List(ProjectCheckpoint(SafeString.trust("НОВЫЙ КАСТОМНЫЙ ЧЕКПОИНТ МЕНТОРА"), now)))
    )

    var receivedCustomCheckpoints: List[ProjectCheckpoint] = Nil

    val service = ProjectService.impl[IO](new ProjectRepository[IO] {
      override def find(id: ProjectId) = EitherT.pure(Some(existingProject))
      override def updateProjectAggregated(projectId: ProjectId, updateDto: DtoProjectUpdate) =
        receivedCustomCheckpoints = updateDto.customCheckpoints.getOrElse(Nil)
        EitherT.pure(())
      override def create(p: CreateProjectPayload) = ???
      override def findTeam(id: ProjectId) = ???
      override def findMany(ids: List[ProjectId]) = ???
      override def findAllIds() = ???
      override def delete(id: ProjectId) = ???
      override def getOccupiedRoles(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Set.empty)
      override def getOccupiedCounts(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Map.empty[ProjectRoleId, Int])
      override def updateStatus(id: ProjectId, status: ProjectStatus, approvedAt: Option[Instant], comment: Option[String]) = ???
      override def findModeratorComment(id: ProjectId) = EitherT.pure(None)
      override def updatePromoted(id: ProjectId, isPromoted: Boolean) = ???
      override def getProjectOwnerStatusByRoleId(roleId: ProjectRoleId) = ???
      override def hasFreeSpots(roleId: ProjectRoleId) = ???
      override def findIdsByOwnerId(userId: UserId, offset: Int, limit: Int) = ???
      override def findIdsByParticipantId(userId: UserId, offset: Int, limit: Int) = ???
      override def findVectors(projectIds: List[ProjectId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(projectId: ProjectId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())
    }, mockUserRepo, mockCheckCapabilities, noopSearchClient, noopLikeRepo, noopApplicationRepo, noopSkillsRepo, noopPlatformRepo, proposalServiceMock)

    val result = service.updateProject(mentorId, testProjectId, updateReq).value.unsafeRunSync()

    assert(result.isRight)
    assertEquals(receivedCustomCheckpoints, updateReq.customCheckpoints.getOrElse(Nil))

  test("updateProject should pass new custom checkpoints to repository when owner sends them"):
    val ownerId = managerId
    val ownerUser = User(
      userId = ownerId,
      email = Email.unsafe("owner@test.fun"),
      profilePicture = Option.empty,
      capabilities = Set.empty,
      roles = Set(Default(ownerId)),
      meta = UserMeta(
        firstName = LimitedString.trust("Владелец"),
        lastName = LimitedString.trust("Тестовый"),
        bio = SafeString.trust("Тестовый владелец"),
        skills = List.empty,
        messengers = UserMessengers.empty,
        portfolioLink = None
      )
    )
    val mockUserRepo = new UserRepository[IO]:
      override def find(u: UserId) = EitherT.pure(if u == ownerId then Some(ownerUser) else None)
      override def createOrUpdate(u: ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate) = ???
      override def setCustomProfilePicture(userId: UserId, profilePicture: Option[LimitedString[0, 2047]]) = ???
      override def find(query: String, offset: Int, limit: Int) = ???
      override def createOrUpdateRole[R <: Role](r: Role) = ???
      override def deleteRole(r: Role) = ???
      override def deleteRole(userId: UserId, roleObject: RoleObject) = ???
      override def updateExcludedCapabilities(userId: UserId, excluded: Set[UserCapability]) = ???
      override def findCapabilities(u: UserId) = ???
      override def findMany(ids: List[UserId]) = ???
      override def findVectors(userIds: List[UserId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(userId: UserId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    val newCustomCheckpoints = List(
      ProjectCheckpoint(SafeString.trust("ОБНОВЛЁННЫЙ КАСТОМНЫЙ ЧЕКПОИНТ"), now)
    )
    val updateReq = UpdateProjectRequest.Study(
      title = Some(testTitle),
      description = Some(testDescription),
      prdMeta = Some(UpdateStudyPrdMeta(
        prerequisites = testPrerequisites,
        projectGoal = testProjectGoal,
        keyFunctionality = LimitedList.unsafe(List(testKeyFunc))
      )),
      roles = Some(List.empty),
      primaryTagId = Some(keptTag.tagId),
      tagIds = Some(Set.empty),
      repository = None,
      taskTracker = None,
      otherPlatforms = None,
      customCheckpoints = Some(newCustomCheckpoints)
    )

    var receivedCustomCheckpoints: List[ProjectCheckpoint] = Nil

    val service = ProjectService.impl[IO](new ProjectRepository[IO] {
      override def find(id: ProjectId) = EitherT.pure(Some(existingProject))
      override def updateProjectAggregated(projectId: ProjectId, updateDto: DtoProjectUpdate) =
        receivedCustomCheckpoints = updateDto.customCheckpoints.getOrElse(Nil)
        EitherT.pure(())
      override def create(p: CreateProjectPayload) = ???
      override def findTeam(id: ProjectId) = ???
      override def findMany(ids: List[ProjectId]) = ???
      override def findAllIds() = ???
      override def delete(id: ProjectId) = ???
      override def getOccupiedRoles(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Set.empty)
      override def getOccupiedCounts(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Map.empty[ProjectRoleId, Int])
      override def updateStatus(id: ProjectId, status: ProjectStatus, approvedAt: Option[Instant], comment: Option[String]) = ???
      override def findModeratorComment(id: ProjectId) = EitherT.pure(None)
      override def updatePromoted(id: ProjectId, isPromoted: Boolean) = ???
      override def getProjectOwnerStatusByRoleId(roleId: ProjectRoleId) = ???
      override def hasFreeSpots(roleId: ProjectRoleId) = ???
      override def findIdsByOwnerId(userId: UserId, offset: Int, limit: Int) = ???
      override def findIdsByParticipantId(userId: UserId, offset: Int, limit: Int) = ???
      override def findVectors(projectIds: List[ProjectId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(projectId: ProjectId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())
    }, mockUserRepo, mockCheckCapabilities, noopSearchClient, noopLikeRepo, noopApplicationRepo, noopSkillsRepo, noopPlatformRepo, proposalServiceMock)

    val result = service.updateProject(ownerId, testProjectId, updateReq).value.unsafeRunSync()

    assert(result.isRight)
    assertEquals(receivedCustomCheckpoints, newCustomCheckpoints) // newCustomCheckpoints уже List[...]

  test("updateProjectStatus should require non-empty comment for NeedsRework or Rejected status"):
    val moderatorId = UserId(10)
    val moderatorCaps = new CheckCapabilities[IO]:
      def find(u: UserId) = EitherT.pure(if u == moderatorId then Set(UserCapability.CanUpdateProjectStatus) else Set.empty)
      def isSubset(u: UserId, caps: Set[UserCapability]) = find(u).map(c => caps.subsetOf(c))
      def subsetOrError(u: UserId, caps: Set[UserCapability]) =
        isSubset(u, caps).flatMap(b => EitherT.cond(b, (), AccessError.Forbidden("INSUFFICIENT_PERMISSIONS", "You do not have permission to do this."): AppError))
    val moderatorUser = User(
      userId = moderatorId,
      email = Email.unsafe("test@mail.fun"),
      profilePicture = Option.empty,
      capabilities = Set.empty,
      roles = Set(Default(moderatorId), Student(moderatorId, Fourth, ISHITR, StudentMeta(LimitedString.trust("8КТЕСТ"))), Moderator(moderatorId)),
      meta = UserMeta(
        firstName = LimitedString.trust("Модератор"),
        lastName = LimitedString.trust("Тестовый"),
        bio = SafeString.trust("Тестовый модератор"),
        skills = List.empty,
        messengers = UserMessengers.empty,
        portfolioLink = None
      )
    )
    val mockUserRepo = new UserRepository[IO]:
      override def find(u: UserId) = EitherT.pure(if u == moderatorId then Some(moderatorUser) else None)
      override def createOrUpdate(u: ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate) = ???
      override def setCustomProfilePicture(userId: UserId, profilePicture: Option[LimitedString[0, 2047]]) = ???
      override def find(query: String, offset: Int, limit: Int) = ???
      override def createOrUpdateRole[R <: Role](r: Role) = ???
      override def deleteRole(r: Role) = ???
      override def deleteRole(userId: UserId, roleObject: RoleObject) = ???
      override def updateExcludedCapabilities(userId: UserId, excluded: Set[UserCapability]) = ???
      override def findCapabilities(u: UserId) = EitherT.pure(if u == moderatorId then Set(UserCapability.CanUpdateProjectStatus, UserCapability.CanReviewProjects) else Set.empty)
      override def findMany(ids: List[UserId]) = ???
      override def findVectors(userIds: List[UserId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(userId: UserId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    val service = ProjectService.impl[IO](new ProjectRepository[IO] {
      override def create(p: CreateProjectPayload) = ???
      override def find(id: ProjectId) = EitherT.pure(Some(existingProject))
      override def findTeam(id: ProjectId) = ???
      override def findMany(ids: List[ProjectId]) = ???
      override def findAllIds() = ???
      override def delete(id: ProjectId) = ???
      override def updateProjectAggregated(projectId: ProjectId, updateDto: DtoProjectUpdate) = ???
      override def getOccupiedRoles(roleIds: NonEmptyList[ProjectRoleId]) = ???
      override def getOccupiedCounts(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Map.empty[ProjectRoleId, Int])
      override def updateStatus(id: ProjectId, status: ProjectStatus, approvedAt: Option[Instant], comment: Option[String]) = ???
      override def findModeratorComment(id: ProjectId) = EitherT.pure(None)
      override def updatePromoted(id: ProjectId, isPromoted: Boolean) = ???
      override def getProjectOwnerStatusByRoleId(roleId: ProjectRoleId) = ???
      override def hasFreeSpots(roleId: ProjectRoleId) = ???
      override def findIdsByOwnerId(userId: UserId, offset: Int, limit: Int) = ???
      override def findIdsByParticipantId(userId: UserId, offset: Int, limit: Int) = ???
      override def findVectors(projectIds: List[ProjectId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(projectId: ProjectId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())
    }, mockUserRepo, moderatorCaps, noopSearchClient, noopLikeRepo, noopApplicationRepo, noopSkillsRepo, noopPlatformRepo, proposalServiceMock)

    val result = service.updateProjectStatus(moderatorId, testProjectId, ProjectStatus.NeedsRework, None).value.unsafeRunSync()

    assert(result.isLeft)
    result match
      case Left(ValidationError.Invalid(code, _)) => assertEquals(code, "COMMENT_REQUIRED")
      case _ => fail("Expected COMMENT_REQUIRED")

  test("updateProjectStatus should successfully transition Pending project to Recruiting by Moderator"):
    val moderatorId = UserId(10)
    val moderatorCaps = new CheckCapabilities[IO]:
      def find(u: UserId) = EitherT.pure(if u == moderatorId then Set(UserCapability.CanUpdateProjectStatus) else Set.empty)
      def isSubset(u: UserId, caps: Set[UserCapability]) = find(u).map(c => caps.subsetOf(c))
      def subsetOrError(u: UserId, caps: Set[UserCapability]) =
        isSubset(u, caps).flatMap(b => EitherT.cond(b, (), AccessError.Forbidden("INSUFFICIENT_PERMISSIONS", "You do not have permission to do this."): AppError))

    val moderatorUser = User(
      userId = moderatorId,
      email = Email.unsafe("test@mail.fun"),
      profilePicture = Option.empty,
      capabilities = Set.empty,
      roles = Set(Default(moderatorId), Student(moderatorId, Fourth, ISHITR, StudentMeta(LimitedString.trust("8КТЕСТ"))), Moderator(moderatorId)),
      meta = UserMeta(
        firstName = LimitedString.trust("Модератор"),
        lastName = LimitedString.trust("Тестовый"),
        bio = SafeString.trust("Тестовый модератор"),
        skills = List.empty,
        messengers = UserMessengers.empty,
        portfolioLink = None
      )
    )
    val mockUserRepo = new UserRepository[IO]:
      override def find(u: UserId) = EitherT.pure(if u == moderatorId then Some(moderatorUser) else None)
      override def createOrUpdate(u: ru.tpu.project.core.domain.user.usecase.dto.DtoUserUpdate) = ???
      override def setCustomProfilePicture(userId: UserId, profilePicture: Option[LimitedString[0, 2047]]) = ???
      override def find(query: String, offset: Int, limit: Int) = ???
      override def createOrUpdateRole[R <: Role](r: Role) = ???
      override def deleteRole(r: Role) = ???
      override def deleteRole(userId: UserId, roleObject: RoleObject) = ???
      override def updateExcludedCapabilities(userId: UserId, excluded: Set[UserCapability]) = ???
      override def findCapabilities(u: UserId) = EitherT.pure(if u == moderatorId then Set(UserCapability.CanUpdateProjectStatus, UserCapability.CanReviewProjects) else Set.empty)
      override def findMany(ids: List[UserId]) = ???
      override def findVectors(userIds: List[UserId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(userId: UserId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    var updatedStatus: Option[ProjectStatus] = None
    var updatedComment: Option[String] = None

    val mockProjectRepo = new ProjectRepository[IO]:
      override def find(id: ProjectId) = EitherT.pure(Some(existingProject))
      override def findTeam(id: ProjectId) = ???
      override def updateStatus(id: ProjectId, status: ProjectStatus, approvedAt: Option[Instant], comment: Option[String]) =
        updatedStatus = Some(status)
        updatedComment = comment
        EitherT.pure(())
      override def create(p: CreateProjectPayload) = ???
      override def findMany(ids: List[ProjectId]) = ???
      override def findAllIds() = ???
      override def delete(id: ProjectId) = ???
      override def updateProjectAggregated(projectId: ProjectId, updateDto: DtoProjectUpdate) = ???
      override def getOccupiedRoles(roleIds: NonEmptyList[ProjectRoleId]) = ???
      override def getOccupiedCounts(roleIds: NonEmptyList[ProjectRoleId]) = EitherT.pure(Map.empty[ProjectRoleId, Int])
      override def findModeratorComment(id: ProjectId) = EitherT.pure(None)
      override def updatePromoted(id: ProjectId, isPromoted: Boolean) = ???
      override def getProjectOwnerStatusByRoleId(roleId: ProjectRoleId) = ???
      override def hasFreeSpots(roleId: ProjectRoleId) = ???
      override def findIdsByOwnerId(userId: UserId, offset: Int, limit: Int) = ???
      override def findIdsByParticipantId(userId: UserId, offset: Int, limit: Int) = ???
      override def findVectors(projectIds: List[ProjectId]) = EitherT.pure(List.empty)
      override def findOutdatedIds(limit: Int) = EitherT.pure(List.empty)
      override def updateVectors(projectId: ProjectId, tagsVector: Array[Double], textVector: Array[Double]) = EitherT.pure(())

    val service = ProjectService.impl[IO](mockProjectRepo, mockUserRepo, moderatorCaps, noopSearchClient, noopLikeRepo, noopApplicationRepo, noopSkillsRepo, noopPlatformRepo, proposalServiceMock)

    val result = service.updateProjectStatus(moderatorId, testProjectId, ProjectStatus.Recruiting, None).value.unsafeRunSync()

    assert(result.isRight)
    assertEquals(updatedStatus, Some(ProjectStatus.Recruiting))
    assertEquals(updatedComment, None)
