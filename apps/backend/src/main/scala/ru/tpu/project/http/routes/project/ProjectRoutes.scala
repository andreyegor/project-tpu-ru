package ru.tpu.project.http.routes.project

import cats.effect.Async
import cats.syntax.all.*
import io.circe.Json
import io.circe.parser.decode
import io.circe.syntax.*
import org.http4s.HttpRoutes
import sttp.tapir.*
import sttp.tapir.json.circe.*

import ru.tpu.project.core.algebra.client.search.ProjectSearchQuery
import ru.tpu.project.core.algebra.client.search.SearchSort
import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.ProjectStatus
import ru.tpu.project.core.domain.project.ProjectType
import ru.tpu.project.core.domain.project.proposal.ProposalId
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId
import ru.tpu.project.core.domain.project.tag.ProjectTagId
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.service.project.CreateProjectRequest
import ru.tpu.project.core.service.project.CreateProjectResponse
import ru.tpu.project.core.service.project.ModeratorCommentResponse
import ru.tpu.project.core.service.project.ProjectDraftResponse
import ru.tpu.project.core.service.project.ProjectDraftService
import ru.tpu.project.core.service.project.ProjectResponse
import ru.tpu.project.core.service.project.ProjectSearchResponse
import ru.tpu.project.core.service.project.ProjectService
import ru.tpu.project.core.service.project.PromoteProjectRequest
import ru.tpu.project.core.service.project.ProposalListResponse
import ru.tpu.project.core.service.project.ProposalResponse
import ru.tpu.project.core.service.project.ProposalService
import ru.tpu.project.core.service.project.ReviewProposalRequest
import ru.tpu.project.core.service.project.UpdateProjectRequest
import ru.tpu.project.core.service.project.UpdateProjectStatusRequest
import ru.tpu.project.core.service.user.UserCard
import ru.tpu.project.http.common.TapirCommon.serverInterpreter
import ru.tpu.project.http.middleware.AuthenticationMiddleware
import ru.tpu.project.http.openapi.OpenApiCommon.appErrorToTapir
import ru.tpu.project.http.routes.project.ProjectErrors.createProjectErrorOutput
import ru.tpu.project.http.routes.project.ProjectErrors.getProjectErrorOutput

object ProjectRoutes:
  private val accessCookieInput = cookie[Option[SessionAccessToken]]("accessToken")

  private val searchQuery: EndpointInput[ProjectSearchQuery] =
    query[String]("q").description("Текстовый запрос").default("")
      .and(query[List[ProjectType]]("projectType").description("Фильтр по типу проекта: Study | Case | Real").default(Nil))
      .and(query[List[ProjectStatus]]("status").description("Фильтр по статусу (можно несколько). Для статусов кроме Recruiting/RecruitmentCompleted/InProgress/Completed нужна capability CanSearchAnyProjects").default(Nil))
      .and(query[List[ProjectTagId]]("tagId").description("Фильтр по ID тега (можно несколько)").default(Nil))
      .and(query[List[ProjectRoleTypeId]]("roleTypeId").description("Фильтр по ID типа роли (можно несколько)").default(Nil))
      .and(query[List[UserId]]("userId").description("Фильтр по ID участника роли (можно несколько)").default(Nil))
      .and(query[List[UserId]]("managerId").description("Фильтр по ID менеджера проекта (можно несколько)").default(Nil))
      .and(query[SearchSort]("sort").description("Сортировка: relevance | created_asc | created_desc").default(SearchSort.Relevance))
      .and(query[Int]("offset").description("Смещение").default(0))
      .and(query[Int]("limit").description("Лимит (макс. 100)").default(20))
      .and(query[Boolean]("onlyApplied").description("Только проекты, на которые текущий пользователь подал заявку").default(false))
      .mapTo[ProjectSearchQuery]

  // GET /api/projects/{projectId}
  private val getProjectEndpoint = endpoint.get
    .in("projects" / path[ProjectId]("projectId"))
    .out(jsonBody[ProjectResponse])
    .errorOut(getProjectErrorOutput)

  // POST /api/projects/{projectId}/like
  private val likeProjectEndpoint = endpoint.post
    .in("projects" / path[ProjectId]("projectId") / "like")
    .out(statusCode(sttp.model.StatusCode.NoContent).description("Лайк поставлен"))
    .errorOut(createProjectErrorOutput)

  // DELETE /api/projects/{projectId}/like
  private val unlikeProjectEndpoint = endpoint.delete
    .in("projects" / path[ProjectId]("projectId") / "like")
    .out(statusCode(sttp.model.StatusCode.NoContent).description("Лайк убран"))
    .errorOut(createProjectErrorOutput)

  // GET /api/projects?q=...&status=...&tagId=...&roleTypeId=...&userId=...&managerId=...&sort=relevance&offset=0&limit=20
  private val searchProjectsEndpoint = endpoint.get
    .in("projects")
    .in(searchQuery)
    .out(jsonBody[ProjectSearchResponse])
    .errorOut(getProjectErrorOutput)

  // POST /api/projects
  private val createProjectEndpoint = endpoint.post
    .in("projects")
    .in(jsonBody[CreateProjectRequest].description("Данные для создания проекта. Укажите ровно одно поле — partnerId организации или userPartnerId пользователя."))
    .out(jsonBody[CreateProjectResponse].description("Id созданного проекта"))
    .errorOut(createProjectErrorOutput)

  // PATCH /api/projects/{projectId}
  private val updateProjectEndpoint = endpoint.patch
    .in("projects" / path[ProjectId]("projectId"))
    .in(jsonBody[UpdateProjectRequest].description("Данные для обновления проекта. Для смены заказчика укажите только partnerId или userPartnerId. Без них заказчик не изменится."))
    .out(jsonBody[ProjectResponse].description("Обновленный проект"))
    .errorOut(createProjectErrorOutput)

  // DELETE /api/projects/{projectId}
  private val deleteProjectEndpoint = endpoint.delete
    .in("projects" / path[ProjectId]("projectId"))
    .out(statusCode(sttp.model.StatusCode.NoContent).description("Проект успешно удален"))
    .errorOut(createProjectErrorOutput)

  private val updateStatusCodec: Codec.JsonCodec[Option[UpdateProjectStatusRequest]] =
    Codec.json[Option[UpdateProjectStatusRequest]] { raw =>
      if raw.isBlank then DecodeResult.Value(None)
      else
        decode[UpdateProjectStatusRequest](raw) match
          case Right(req) => DecodeResult.Value(Some(req))
          case Left(err) => DecodeResult.Error(raw, err)
    } { payload =>
      payload.fold("")(req => req.asJson.noSpaces)
    }

  private val updateProjectStatusBody: EndpointIO.Body[String, Option[UpdateProjectStatusRequest]] =
    stringBodyUtf8AnyFormat(updateStatusCodec)
      .description("Опциональный комментарий модератора (обязателен только для переходов в NeedsRework и Rejected)")

  // POST /api/projects/{projectId}/status/{status}
  private val updateProjectStatusEndpoint = endpoint.post
    .in("projects" / path[ProjectId]("projectId") / "status" / path[ProjectStatus]("status"))
    .in(updateProjectStatusBody)
    .out(statusCode(sttp.model.StatusCode.NoContent).description("Статус проекта успешно изменен"))
    .errorOut(createProjectErrorOutput)

  // GET /api/projects/{projectId}/review
  private val getModeratorCommentEndpoint = endpoint.get
    .in("projects" / path[ProjectId]("projectId") / "review")
    .out(jsonBody[ModeratorCommentResponse].description("Комментарий модератора к проекту"))
    .errorOut(createProjectErrorOutput)

  // PATCH /api/projects/{projectId}/promoted
  private val promoteProjectEndpoint = endpoint.patch
    .in("projects" / path[ProjectId]("projectId") / "promoted")
    .in(jsonBody[PromoteProjectRequest].description("Обновление статуса продвижения проекта"))
    .out(statusCode(sttp.model.StatusCode.NoContent).description("Статус продвижения успешно обновлен"))
    .errorOut(createProjectErrorOutput)

  // GET /api/me/projects/liked?offset=0&limit=20
  private val myLikedProjectsEndpoint = endpoint.get
    .in("me" / "projects" / "liked")
    .in(query[Int]("offset").description("Смещение").default(0))
    .in(query[Int]("limit").description("Лимит (макс. 100)").default(20))
    .out(jsonBody[ProjectSearchResponse].description("Лайкнутые проекты текущего пользователя"))
    .errorOut(getProjectErrorOutput)

  // GET /api/me/projects/managed?offset=0&limit=20
  private val myManagedProjectsEndpoint = endpoint.get
    .in("me" / "projects" / "managed")
    .in(query[Int]("offset").description("Смещение").default(0))
    .in(query[Int]("limit").description("Лимит (макс. 100)").default(20))
    .out(jsonBody[ProjectSearchResponse].description("Проекты, которыми управляет текущий пользователь"))
    .errorOut(getProjectErrorOutput)

  // GET /api/me/projects/participating?offset=0&limit=20
  private val myParticipatingProjectsEndpoint = endpoint.get
    .in("me" / "projects" / "participating")
    .in(query[Int]("offset").description("Смещение").default(0))
    .in(query[Int]("limit").description("Лимит (макс. 100)").default(20))
    .out(jsonBody[ProjectSearchResponse].description("Проекты, в которых участвует текущий пользователь"))
    .errorOut(getProjectErrorOutput)

  // GET /api/me/projects/applied?offset=0&limit=20
  private val myAppliedProjectsEndpoint = endpoint.get
    .in("me" / "projects" / "applied")
    .in(query[Int]("offset").description("Смещение").default(0))
    .in(query[Int]("limit").description("Лимит (макс. 100)").default(20))
    .out(jsonBody[ProjectSearchResponse].description("Проекты, на которые текущий пользователь подал заявку"))
    .errorOut(getProjectErrorOutput)

  // GET /api/me/projects/draft
  private val getMyDraftEndpoint = endpoint.get
    .in("me" / "projects" / "draft")
    .out(jsonBody[ProjectDraftResponse].description("Черновик проекта текущего пользователя"))
    .errorOut(getProjectErrorOutput)

  // PUT /api/me/projects/draft
  private val saveMyDraftEndpoint = endpoint.put
    .in("me" / "projects" / "draft")
    .in(jsonBody[Json].description("Произвольный JSON черновика (не валидируется)"))
    .out(statusCode(sttp.model.StatusCode.NoContent).description("Черновик сохранен"))
    .errorOut(getProjectErrorOutput)

  // DELETE /api/me/projects/draft
  private val deleteMyDraftEndpoint = endpoint.delete
    .in("me" / "projects" / "draft")
    .out(statusCode(sttp.model.StatusCode.NoContent).description("Черновик удален"))
    .errorOut(getProjectErrorOutput)

  // GET /api/projects/{projectId}/team
  private val getProjectTeamEndpoint = endpoint.get
    .in("projects" / path[ProjectId]("projectId") / "team")
    .out(jsonBody[List[UserCard]].description("Список участников проекта"))
    .errorOut(getProjectErrorOutput)

  // DELETE /api/projects/{projectId}/team/{userId}
  private val removeProjectTeamMemberEndpoint = endpoint.delete
    .in("projects" / path[ProjectId]("projectId") / "team" / path[UserId]("userId"))
    .in(query[Option[String]]("reason").description("Причина исключения из команды"))
    .out(statusCode(sttp.model.StatusCode.NoContent).description("Студент успешно исключен из команды проекта"))
    .errorOut(getProjectErrorOutput)

  // GET /api/projects/proposals?offset=0&limit=20
  private val listPendingProposalsEndpoint = endpoint.get
    .in("projects" / "proposals")
    .in(query[Int]("offset").description("Смещение").default(0))
    .in(query[Int]("limit").description("Лимит (макс. 100)").default(20))
    .out(jsonBody[ProposalListResponse].description("Список ожидающих заявок на обновление проектов"))
    .errorOut(createProjectErrorOutput)

  // GET /api/projects/{projectId}/proposal
  private val getProjectProposalEndpoint = endpoint.get
    .in("projects" / path[ProjectId]("projectId") / "proposal")
    .out(jsonBody[ProposalResponse].description("Ожидающая заявка на обновление проекта"))
    .errorOut(createProjectErrorOutput)

  // DELETE /api/projects/{projectId}/proposal
  private val cancelMyProposalEndpoint = endpoint.delete
    .in("projects" / path[ProjectId]("projectId") / "proposal")
    .out(statusCode(sttp.model.StatusCode.NoContent).description("Заявка на обновление успешно отозвана"))
    .errorOut(createProjectErrorOutput)

  // POST /api/projects/proposals/{proposalId}/review
  private val reviewProposalEndpoint = endpoint.post
    .in("projects" / "proposals" / path[ProposalId]("proposalId") / "review")
    .in(jsonBody[ReviewProposalRequest].description("Вердикт модератора: Approved или Rejected (с комментарием)"))
    .out(statusCode(sttp.model.StatusCode.NoContent).description("Вердикт по заявке успешно вынесен"))
    .errorOut(createProjectErrorOutput)

  // GET /api/projects/{projectId}/my-proposal
  private val getMyProposalEndpoint = endpoint.get
    .in("projects" / path[ProjectId]("projectId") / "my-proposal")
    .out(jsonBody[ProposalResponse].description("Ожидающая заявка автора на обновление проекта"))
    .errorOut(createProjectErrorOutput)

  // DELETE /api/projects/{projectId}/my-proposal
  private val cancelMyProposalAliasEndpoint = endpoint.delete
    .in("projects" / path[ProjectId]("projectId") / "my-proposal")
    .out(statusCode(sttp.model.StatusCode.NoContent).description("Заявка автора на обновление успешно отозвана"))
    .errorOut(createProjectErrorOutput)

  def publicEndpoints: List[AnyEndpoint] =
    List(getProjectEndpoint, searchProjectsEndpoint, getProjectTeamEndpoint).map(_.tag("project"))

  def authedEndpoints: List[AnyEndpoint] =
    List(
      createProjectEndpoint, updateProjectEndpoint, deleteProjectEndpoint,
      updateProjectStatusEndpoint, getModeratorCommentEndpoint, promoteProjectEndpoint,
      likeProjectEndpoint, unlikeProjectEndpoint,
      myLikedProjectsEndpoint, myManagedProjectsEndpoint,
      myParticipatingProjectsEndpoint, myAppliedProjectsEndpoint,
      getMyDraftEndpoint, saveMyDraftEndpoint, deleteMyDraftEndpoint,
      removeProjectTeamMemberEndpoint,
      listPendingProposalsEndpoint,
      getProjectProposalEndpoint,
      cancelMyProposalEndpoint,
      reviewProposalEndpoint,
      getMyProposalEndpoint,
      cancelMyProposalAliasEndpoint
    ).map(_.tag("project"))

  def routes[F[_]: Async](
    projectService: ProjectService[F],
    proposalService: ProposalService[F],
    projectDraftService: ProjectDraftService[F],
    tokensBuilder: TokensBuilder[F]
  ): HttpRoutes[F] =
    val getProjectServer = getProjectEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.optionalSecurityLogic(tokensBuilder))
      .serverLogic { (callerId: Option[UserId]) => projectId =>
        projectService
          .getProject(callerId, projectId)
          .value
          .map(_.leftMap(_.toTapir))
      }

    val boundedQuery = (q: ProjectSearchQuery) =>
      q.copy(offset = q.offset.max(0), limit = q.limit.min(100).max(1))

    val searchProjectsServer = searchProjectsEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.optionalSecurityLogic(tokensBuilder))
      .serverLogic { (callerId: Option[UserId]) => (query: ProjectSearchQuery) =>
        projectService
          .searchProjects(callerId, boundedQuery(query))
          .value
          .map(_.leftMap(_.toTapir))
      }

    val postProjectServer = createProjectEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (adminId: UserId) => payload =>
        projectService
          .createProject(adminId, payload)
          .value
          .map(_.leftMap(_.toTapir))
      }

    val updateProjectServer = updateProjectEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => (projectId, payload) =>
        projectService
          .updateProject(userId, projectId, payload)
          .value
          .map(_.leftMap(_.toTapir))
      }

    val deleteProjectServer = deleteProjectEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => projectId =>
        projectService
          .deleteProject(userId, projectId)
          .value
          .map(_.leftMap(_.toTapir))
      }

    val updateProjectStatusServer = updateProjectStatusEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => (projectId, status, payload) =>
        projectService
          .updateProjectStatus(userId, projectId, status, payload.flatMap(_.comment))
          .value
          .map(_.leftMap(appErrorToTapir))
      }

    val getModeratorCommentServer = getModeratorCommentEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (callerId: UserId) => projectId =>
        projectService
          .getModeratorComment(callerId, projectId)
          .value
          .map(_.leftMap(appErrorToTapir))
      }

    val promoteProjectServer = promoteProjectEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (adminId: UserId) => (projectId, req) =>
        projectService
          .promoteProject(adminId, projectId, req.isPromoted)
          .value
          .map(_.leftMap(appErrorToTapir))
      }

    val likeProjectServer = likeProjectEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => projectId =>
        projectService
          .likeProject(userId, projectId)
          .value
          .map(_.leftMap(appErrorToTapir))
      }

    val unlikeProjectServer = unlikeProjectEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => projectId =>
        projectService
          .unlikeProject(userId, projectId)
          .value
          .map(_.leftMap(appErrorToTapir))
      }

    val boundedPage = (offset: Int, limit: Int) => (offset.max(0), limit.min(100).max(1))

    val myLikedServer = myLikedProjectsEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => (offset, limit) =>
        val (o, l) = boundedPage(offset, limit)
        projectService.getMyLikedProjects(userId, o, l).value.map(_.leftMap(appErrorToTapir))
      }

    val myManagedServer = myManagedProjectsEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => (offset, limit) =>
        val (o, l) = boundedPage(offset, limit)
        projectService.getMyManagedProjects(userId, o, l).value.map(_.leftMap(appErrorToTapir))
      }

    val myParticipatingServer = myParticipatingProjectsEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => (offset, limit) =>
        val (o, l) = boundedPage(offset, limit)
        projectService.getMyParticipatingProjects(userId, o, l).value.map(_.leftMap(appErrorToTapir))
      }

    val myAppliedServer = myAppliedProjectsEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => (offset, limit) =>
        val (o, l) = boundedPage(offset, limit)
        projectService.getMyAppliedProjects(userId, o, l).value.map(_.leftMap(appErrorToTapir))
      }

    val getMyDraftServer = getMyDraftEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => _ =>
        projectDraftService.getMyDraft(userId).value.map(_.leftMap(appErrorToTapir))
      }

    val saveMyDraftServer = saveMyDraftEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => (data: Json) =>
        projectDraftService.saveMyDraft(userId, data).value.map(_.leftMap(appErrorToTapir))
      }

    val deleteMyDraftServer = deleteMyDraftEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (userId: UserId) => _ =>
        projectDraftService.deleteMyDraft(userId).value.map(_.leftMap(appErrorToTapir))
      }

    val getProjectTeamServer = getProjectTeamEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.optionalSecurityLogic(tokensBuilder))
      .serverLogic { (_: Option[UserId]) => projectId =>
        projectService.getProjectTeam(projectId).value.map(_.leftMap(_.toTapir))
      }

    val removeProjectTeamMemberServer = removeProjectTeamMemberEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (callerId: UserId) => (projectId, targetUserId, reason) =>
        projectService
          .removeTeamMember(callerId, projectId, targetUserId, reason)
          .value
          .map(_.leftMap(_.toTapir))
      }

    val listPendingProposalsServer = listPendingProposalsEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (callerId: UserId) => (offset, limit) =>
        val (o, l) = boundedPage(offset, limit)
        proposalService.listPendingProposals(callerId, o, l).value.map(_.leftMap(appErrorToTapir))
      }

    val getProjectProposalServer = getProjectProposalEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (callerId: UserId) => projectId =>
        proposalService.getProjectProposal(callerId, projectId).value.map(_.leftMap(appErrorToTapir))
      }

    val cancelMyProposalServer = cancelMyProposalEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (callerId: UserId) => projectId =>
        proposalService.cancelMyProposal(callerId, projectId).value.map(_.leftMap(appErrorToTapir))
      }

    val reviewProposalServer = reviewProposalEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (moderatorId: UserId) => (proposalId, req) =>
        proposalService.reviewProposal(moderatorId, proposalId, req).value.map(_.leftMap(appErrorToTapir))
      }

    val getMyProposalServer = getMyProposalEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (callerId: UserId) => projectId =>
        proposalService.getProjectProposal(callerId, projectId).value.map(_.leftMap(appErrorToTapir))
      }

    val cancelMyProposalAliasServer = cancelMyProposalAliasEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (callerId: UserId) => projectId =>
        proposalService.cancelMyProposal(callerId, projectId).value.map(_.leftMap(appErrorToTapir))
      }

    serverInterpreter[F].toRoutes(List(
      listPendingProposalsServer,
      reviewProposalServer,
      getProjectProposalServer,
      cancelMyProposalServer,
      getMyProposalServer,
      cancelMyProposalAliasServer,
      getProjectServer,
      searchProjectsServer,
      postProjectServer,
      updateProjectServer,
      deleteProjectServer,
      updateProjectStatusServer,
      getModeratorCommentServer,
      promoteProjectServer,
      likeProjectServer,
      unlikeProjectServer,
      myLikedServer,
      myManagedServer,
      myParticipatingServer,
      myAppliedServer,
      getMyDraftServer,
      saveMyDraftServer,
      deleteMyDraftServer,
      getProjectTeamServer,
      removeProjectTeamMemberServer
    ))
