package ru.tpu.project.core.service.application

import cats.data.EitherT
import cats.effect.Async
import cats.effect.Clock
import cats.implicits.toBifunctorOps

import ru.tpu.project.core.algebra.repository.application.ApplicationRepository
import ru.tpu.project.core.algebra.repository.project.ProjectRepository
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.error.AccessError
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.error.ValidationError
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.ProjectStatus
import ru.tpu.project.core.domain.project.ProjectType
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplication
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationId
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationStatus
import ru.tpu.project.core.domain.project.role.application.ProjectRoleApplicationType
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.domain.user.roles.student.Course
import ru.tpu.project.core.domain.user.roles.student.Student
import ru.tpu.project.core.service.common.CheckCapabilities

trait ApplicationService[F[_]]:
  def createApplication(callerId: UserId, req: CreateApplicationRequest): EitherT[F, AppError, CreateApplicationResponse]
  def updateApplicationStatus(callerId: UserId, applicationId: ProjectRoleApplicationId, targetStatus: ProjectRoleApplicationStatus): EitherT[F, AppError, Unit]
  def listApplications(
    userId: UserId,
    mode: ApplicationListMode,
    applicationType: Option[ProjectRoleApplicationType],
    status: Option[ProjectRoleApplicationStatus],
    projectId: Option[ProjectId],
    offset: Int,
    limit: Int
  ): EitherT[F, AppError, ListApplicationsResponse]

object ApplicationService:
  def impl[F[_]: Async](
    applicationRepo: ApplicationRepository[F],
    projectRepo: ProjectRepository[F],
    userRepo: UserRepository[F],
    checkCapabilities: CheckCapabilities[F]
  ): ApplicationService[F] =
    new ApplicationService[F]:

      override def createApplication(callerId: UserId, req: CreateApplicationRequest): EitherT[F, AppError, CreateApplicationResponse] =
        req.`type` match
          case ProjectRoleApplicationType.Application =>
            for {
              _ <- checkCapabilities.subsetOrError(callerId, Set(UserCapability.CanApplyOnProjectRoles))

              user <- userRepo.find(callerId).leftWiden[AppError]
                .subflatMap(_.toRight(RepositoryError.NotFound("USER_NOT_FOUND", "User not found"): AppError))

              student <- EitherT.fromOption[F](user.roles.collectFirst { case s: Student => s },
                ValidationError.Invalid("NOT_A_STUDENT", "User does not have a student profile"): AppError
              )

              project <- projectRepo.getProjectOwnerStatusByRoleId(req.roleId).leftWiden[AppError]

              _ <- EitherT.cond[F](
                (
                  (project.projectType == ProjectType.Study && Set(Course.First, Course.Second).contains(student.course)) ||
                    (project.projectType == ProjectType.Real && Set(Course.Third, Course.Fourth).contains(student.course)) ||
                    (project.projectType == ProjectType.Case && Set(Course.First, Course.Second, Course.Third, Course.Fourth).contains(student.course))
                ),
                (),
                ValidationError.Invalid("WRONG_COURSE", "You can't apply on this project")
              )
              _ <- EitherT.cond[F](
                project.status == ProjectStatus.Recruiting,
                (),
                ValidationError.Invalid("PROJECT_NOT_ACCEPTING", "Applications are only open for projects in recruiting status"): AppError
              )

              alreadyPending <- applicationRepo.hasPendingApplicationForRole(
                callerId,
                req.roleId,
                ProjectRoleApplicationType.Application
              ).leftWiden[AppError]

              _ <- EitherT.cond[F](
                !alreadyPending,
                (),
                RepositoryError.Conflict("APPLICATION_ALREADY_EXISTS", "Active application for this role already exists"): AppError
              )

              pendingCount <- applicationRepo.countPendingApplications(callerId).leftWiden[AppError]

              _ <- EitherT.cond[F](
                pendingCount < 5,
                (),
                ValidationError.Invalid("TOO_MANY_ACTIVE_APPLICATIONS", "You cannot have more than 5 active applications at the same time"): AppError
              )

              projectPendingCount <- applicationRepo.countPendingApplicationsInProject(callerId, project.projectId).leftWiden[AppError]

              _ <- EitherT.cond[F](
                projectPendingCount < 2,
                (),
                ValidationError.Invalid("TOO_MANY_PROJECT_APPLICATIONS", "You cannot apply to more than 2 roles in the same project"): AppError
              )

              hasFreeSpots <- projectRepo.hasFreeSpots(req.roleId).leftWiden[AppError]

              _ <- EitherT.cond[F](
                hasFreeSpots,
                (),
                ValidationError.Invalid("ROLE_FULL", "No free spots available on this role"): AppError
              )

              now <- EitherT.liftF(Clock[F].realTimeInstant)

              application = ProjectRoleApplication(
                applicationID = ProjectRoleApplicationId.random,
                studentID = callerId,
                roleID = req.roleId,
                projectID = project.projectId,
                createdAt = now,
                status = ProjectRoleApplicationStatus.Pending,
                applicationType = ProjectRoleApplicationType.Application,
              )

              _ <- applicationRepo.create(application).leftMap:
                case _: RepositoryError.Conflict =>
                  RepositoryError.Conflict("APPLICATION_ALREADY_EXISTS", "Active application for this role already exists"): AppError
                case err => err: AppError
            } yield CreateApplicationResponse(application.applicationID)

          case ProjectRoleApplicationType.Invitation =>
            for {
              _ <- checkCapabilities.subsetOrError(callerId, Set(UserCapability.CanManageOwnProjectsApplications))

              studentId <- EitherT.fromOption[F](
                req.studentId,
                ValidationError.Invalid("STUDENT_ID_REQUIRED", "studentId is required for invitations"): AppError
              )

              project <- projectRepo.getProjectOwnerStatusByRoleId(req.roleId).leftWiden[AppError]

              _ <- EitherT.cond[F](
                project.ownerId == callerId,
                (),
                AccessError.Forbidden("ACCESS_DENIED", "You can only invite to your own projects"): AppError
              )

              user <- userRepo.find(studentId).leftWiden[AppError]
                .subflatMap(_.toRight(RepositoryError.NotFound("USER_NOT_FOUND", "User not found"): AppError))

              student <- EitherT.fromOption[F](user.roles.collectFirst { case s: Student => s },
                ValidationError.Invalid("NOT_A_STUDENT", "User does not have a student profile"): AppError
              )

              _ <- EitherT.cond[F](
                (
                  (project.projectType == ProjectType.Study && Set(Course.First, Course.Second).contains(student.course)) ||
                    (project.projectType == ProjectType.Real && Set(Course.Third, Course.Fourth).contains(student.course)) ||
                    (project.projectType == ProjectType.Case && Set(Course.First, Course.Second, Course.Third, Course.Fourth).contains(student.course))
                ),
                (),
                ValidationError.Invalid("WRONG_COURSE", "You can't invite this student to this project"): AppError
              )

              _ <- EitherT.cond[F](
                project.status == ProjectStatus.Recruiting,
                (),
                ValidationError.Invalid("PROJECT_NOT_ACCEPTING", "Invitations are only open for projects in recruiting status"): AppError
              )

              alreadyInvited <- applicationRepo.hasPendingApplicationForRole(
                studentId,
                req.roleId,
                ProjectRoleApplicationType.Invitation
              ).leftWiden[AppError]

              _ <- EitherT.cond[F](
                !alreadyInvited,
                (),
                RepositoryError.Conflict("INVITATION_ALREADY_EXISTS", "Active invitation for this student and role already exists"): AppError
              )

              hasFreeSpots <- projectRepo.hasFreeSpots(req.roleId).leftWiden[AppError]

              _ <- EitherT.cond[F](
                hasFreeSpots,
                (),
                ValidationError.Invalid("ROLE_FULL", "No free spots available on this role"): AppError
              )

              now <- EitherT.liftF(Clock[F].realTimeInstant)

              invitation = ProjectRoleApplication(
                applicationID = ProjectRoleApplicationId.random,
                studentID = studentId,
                roleID = req.roleId,
                projectID = project.projectId,
                createdAt = now,
                status = ProjectRoleApplicationStatus.Pending,
                applicationType = ProjectRoleApplicationType.Invitation,
              )

              _ <- applicationRepo.create(invitation).leftMap:
                case _: RepositoryError.Conflict =>
                  RepositoryError.Conflict("INVITATION_ALREADY_EXISTS", "Active invitation for this student and role already exists"): AppError
                case err => err: AppError
            } yield CreateApplicationResponse(invitation.applicationID)

      override def listApplications(
        userId: UserId,
        mode: ApplicationListMode,
        applicationType: Option[ProjectRoleApplicationType],
        status: Option[ProjectRoleApplicationStatus],
        projectId: Option[ProjectId],
        offset: Int,
        limit: Int
      ): EitherT[F, AppError, ListApplicationsResponse] =
        val fetch = mode match
          case ApplicationListMode.AsStudent => applicationRepo.findAsStudent(userId, applicationType, status, projectId, offset, limit)
          case ApplicationListMode.AsOwner => applicationRepo.findAsOwner(userId, applicationType, status, projectId, offset, limit)
        fetch.leftWiden[AppError].map { result =>
          ListApplicationsResponse(result.applications, result.total, result.offset, result.limit)
        }

      override def updateApplicationStatus(
        callerId: UserId,
        applicationId: ProjectRoleApplicationId,
        targetStatus: ProjectRoleApplicationStatus
      ): EitherT[F, AppError, Unit] =
        for {
          application <- applicationRepo.findById(applicationId).leftWiden[AppError]
            .subflatMap(_.toRight(RepositoryError.NotFound("APPLICATION_NOT_FOUND", "Application not found"): AppError))

          _ <- EitherT.cond[F](
            application.status == ProjectRoleApplicationStatus.Pending,
            (),
            ValidationError.Invalid("INVALID_APPLICATION_STATUS", "Only pending records can be updated"): AppError
          )

          _ <- (application.applicationType, targetStatus) match

            case (ProjectRoleApplicationType.Application, ProjectRoleApplicationStatus.Cancelled) =>
              for {
                _ <- checkCapabilities.subsetOrError(callerId, Set(UserCapability.CanApplyOnProjectRoles))
                _ <- EitherT.cond[F](
                  application.studentID == callerId,
                  (),
                  AccessError.Forbidden("ACCESS_DENIED", "You can only cancel your own applications"): AppError
                )
                _ <- applicationRepo.updateStatus(applicationId, ProjectRoleApplicationStatus.Cancelled).leftWiden[AppError]
              } yield ()

            case (ProjectRoleApplicationType.Application, _) =>
              for {
                _ <- checkCapabilities.subsetOrError(callerId, Set(UserCapability.CanManageOwnProjectsApplications))
                _ <- EitherT.cond[F](
                  targetStatus == ProjectRoleApplicationStatus.Approved || targetStatus == ProjectRoleApplicationStatus.Rejected,
                  (),
                  ValidationError.Invalid("INVALID_STATUS", "Allowed statuses for applications: Approved, Rejected, Cancelled"): AppError
                )
                project <- projectRepo.getProjectOwnerStatusByRoleId(application.roleID).leftWiden[AppError]
                _ <- EitherT.cond[F](
                  project.ownerId == callerId,
                  (),
                  AccessError.Forbidden("ACCESS_DENIED", "You can only manage applications for your own projects"): AppError
                )
                _ <- targetStatus match
                  case ProjectRoleApplicationStatus.Approved =>
                    for {
                      alreadyAccepted <- applicationRepo.isAcceptedInOtherProject(application.studentID, application.projectID).leftWiden[AppError]
                      _ <- EitherT.cond[F](
                        !alreadyAccepted,
                        (),
                        ValidationError.Invalid("ALREADY_IN_PROJECT", "Student is already accepted into another project"): AppError
                      )
                      result <- applicationRepo.approve(application.applicationID, application.studentID, application.roleID).leftWiden[AppError]
                      _ <- if !result.approved then
                        EitherT.leftT[F, Unit](ValidationError.Invalid("ROLE_FULL", "No free spots available on this role"): AppError)
                      else if !result.hasFreeSpots then
                        applicationRepo.closePendingForRole(application.roleID).leftWiden[AppError]
                      else
                        EitherT.pure[F, AppError](())
                    } yield ()
                  case _ =>
                    applicationRepo.updateStatus(applicationId, targetStatus).leftWiden[AppError]
              } yield ()

            case (ProjectRoleApplicationType.Invitation, ProjectRoleApplicationStatus.Cancelled) =>
              for {
                _ <- checkCapabilities.subsetOrError(callerId, Set(UserCapability.CanManageOwnProjectsApplications))
                project <- projectRepo.getProjectOwnerStatusByRoleId(application.roleID).leftWiden[AppError]
                _ <- EitherT.cond[F](
                  project.ownerId == callerId,
                  (),
                  AccessError.Forbidden("ACCESS_DENIED", "You can only cancel your own invitations"): AppError
                )
                _ <- applicationRepo.updateStatus(applicationId, ProjectRoleApplicationStatus.Cancelled).leftWiden[AppError]
              } yield ()

            case (ProjectRoleApplicationType.Invitation, _) =>
              for {
                _ <- checkCapabilities.subsetOrError(callerId, Set(UserCapability.CanApplyOnProjectRoles))
                _ <- EitherT.cond[F](
                  targetStatus == ProjectRoleApplicationStatus.Approved || targetStatus == ProjectRoleApplicationStatus.Rejected,
                  (),
                  ValidationError.Invalid("INVALID_STATUS", "Allowed statuses for invitations: Approved (accept), Rejected (decline), Cancelled"): AppError
                )
                _ <- EitherT.cond[F](
                  application.studentID == callerId,
                  (),
                  AccessError.Forbidden("ACCESS_DENIED", "You can only respond to your own invitations"): AppError
                )
                _ <- targetStatus match
                  case ProjectRoleApplicationStatus.Approved =>
                    for {
                      alreadyAccepted <- applicationRepo.isAcceptedInOtherProject(application.studentID, application.projectID).leftWiden[AppError]
                      _ <- EitherT.cond[F](
                        !alreadyAccepted,
                        (),
                        ValidationError.Invalid("ALREADY_IN_PROJECT", "Student is already accepted into another project"): AppError
                      )
                      result <- applicationRepo.approve(application.applicationID, application.studentID, application.roleID).leftWiden[AppError]
                      _ <- if !result.approved then
                        EitherT.leftT[F, Unit](ValidationError.Invalid("ROLE_FULL", "No free spots available on this role"): AppError)
                      else if !result.hasFreeSpots then
                        applicationRepo.closePendingForRole(application.roleID).leftWiden[AppError]
                      else
                        EitherT.pure[F, AppError](())
                    } yield ()
                  case _ =>
                    applicationRepo.updateStatus(applicationId, targetStatus).leftWiden[AppError]
              } yield ()
        } yield ()
