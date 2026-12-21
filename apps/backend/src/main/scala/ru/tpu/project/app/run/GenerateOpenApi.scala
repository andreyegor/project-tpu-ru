package ru.tpu.project.app.run

import cats.effect.IO
import cats.effect.IOApp
import sttp.apispec.openapi.Server
import sttp.apispec.openapi.circe.yaml.*
import sttp.tapir.*
import sttp.tapir.docs.openapi.OpenAPIDocsInterpreter

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.http.openapi.OpenApiHeader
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
import ru.tpu.project.http.routes.upload.UploadRoutes
import ru.tpu.project.http.routes.user.UserRoutes

object GenerateOpenApi extends IOApp.Simple:
  private val accessCookieInput =
    cookie[Option[SessionAccessToken]]("accessToken")

  def run: IO[Unit] =
    val publicEndpoints = AuthRoutes.publicEndpoints ++ UserRoutes.publicEndpoints ++ PartnerRoutes.publicEndpoints ++ ProjectRoutes.publicEndpoints ++ SkillsRoutes.publicEndpoints ++ SprintRoutes.publicEndpoints ++ TagRoutes.publicEndpoints ++ TagGroupRoutes.publicEndpoints ++ PlatformRoutes.publicEndpoints ++ ProjectRoleTypeRoutes.publicEndpoints ++ CheckpointRoutes.publicEndpoints
    val authedEndpoints = AuthRoutes.authedEndpoints ++ UserRoutes.authedEndpoints ++ PartnerRoutes.authedEndpoints ++ ProjectRoutes.authedEndpoints ++ SkillsRoutes.authedEndpoints ++ TagRoutes.authedEndpoints ++ TagGroupRoutes.authedEndpoints ++ PlatformRoutes.authedEndpoints ++ ProjectRoleTypeRoutes.authedEndpoints ++ CheckpointRoutes.authedEndpoints ++ ApplicationRoutes.authedEndpoints ++ UploadRoutes.authedEndpoints ++ TimesheetRoutes.authedEndpoints ++ ComplaintRoutes.authedEndpoints ++ ScoreRoutes.authedEndpoints

    val allEndpoints = publicEndpoints ++ authedEndpoints.map(_.in(accessCookieInput))
    val openApi = OpenApiHeader.ServerUrls.foldLeft(
      OpenAPIDocsInterpreter()
        .toOpenAPI(allEndpoints, OpenApiHeader.Title, OpenApiHeader.Version)
    )((acc, url) => acc.addServer(Server(url)))

    val yaml = openApi.toYaml
    val outPath = Path.of("..", "..", "contracts", "openapi.yaml")

    IO.blocking {
      Files.writeString(
        outPath,
        yaml,
        StandardCharsets.UTF_8
      )
    }.void
