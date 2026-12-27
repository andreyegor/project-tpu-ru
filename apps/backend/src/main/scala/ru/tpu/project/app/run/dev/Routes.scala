package ru.tpu.project.app.run.dev

import cats.effect.Async
import cats.syntax.all.toSemigroupKOps
import org.http4s.HttpRoutes

import ru.tpu.project.app.domain.Modules
import ru.tpu.project.http.routes.application.ApplicationRoutes
import ru.tpu.project.http.routes.auth.AuthRoutes
import ru.tpu.project.http.routes.checkpoint.CheckpointRoutes
import ru.tpu.project.http.routes.complaint.ComplaintRoutes
import ru.tpu.project.http.routes.partner.PartnerRoutes
import ru.tpu.project.http.routes.platform.PlatformRoutes
import ru.tpu.project.http.routes.project.ProjectRoutes
import ru.tpu.project.http.routes.projectRoleType.ProjectRoleTypeRoutes
import ru.tpu.project.http.routes.score.ScoreRoutes
import ru.tpu.project.http.routes.skills.SkillsRoutes
import ru.tpu.project.http.routes.sprint.SprintRoutes
import ru.tpu.project.http.routes.tag.TagGroupRoutes
import ru.tpu.project.http.routes.tag.TagRoutes
import ru.tpu.project.http.routes.timesheet.TimesheetRoutes
import ru.tpu.project.http.routes.upload.FileRoutes
import ru.tpu.project.http.routes.upload.UploadRoutes
import ru.tpu.project.http.routes.user.UserRoutes

object Routes:
  def make[F[_]: Async](modules: Modules[F]): HttpRoutes[F] =
    UserRoutes.routes(modules.userService, modules.tokensBuilder) <+>
      AuthRoutes.routes(
        modules.authServise,
        modules.securityCookiesProvider,
        modules.tokensBuilder,
        requireGateway = true
      ) <+>
      CheckpointRoutes.routes(modules.checkpointService, modules.tokensBuilder) <+>
      ProjectRoutes.routes(modules.projectService, modules.proposalService, modules.projectDraftService, modules.tokensBuilder) <+>
      PartnerRoutes.routes(modules.partnerService, modules.tokensBuilder) <+>
      SkillsRoutes.routes(modules.skillsService, modules.tokensBuilder) <+>
      TagRoutes.routes(modules.tagsService, modules.tokensBuilder) <+>
      TagGroupRoutes.routes(modules.tagGroupService, modules.tokensBuilder) <+>
      PlatformRoutes.routes(modules.platformService, modules.tokensBuilder) <+>
      ProjectRoleTypeRoutes.routes(modules.projectRoleTypeService, modules.tokensBuilder) <+>
      ApplicationRoutes.routes(modules.applicationService, modules.tokensBuilder) <+>
      UploadRoutes.routes(modules.fileStorage, modules.publicBaseUrl, modules.tokensBuilder) <+>
      FileRoutes.routes(modules.fileStorage) <+>
      SprintRoutes.routes(modules.sprintService) <+>
      TimesheetRoutes.routes(modules.timesheetService, modules.tokensBuilder) <+>
      ScoreRoutes.routes(modules.scoreService, modules.tokensBuilder) <+>
      ComplaintRoutes.routes(modules.complaintService, modules.tokensBuilder)
