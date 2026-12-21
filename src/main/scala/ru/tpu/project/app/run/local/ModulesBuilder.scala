package ru.tpu.project.app.run.local

import cats.effect.Async
import cats.effect.kernel.Resource
import doobie.util.transactor.Transactor
import fs2.io.net.Network
import org.http4s.client.Client
import org.http4s.ember.client.EmberClientBuilder
import org.typelevel.log4cats.Logger
import ru.tpu.project.*
import ru.tpu.project.app.domain.Modules
import ru.tpu.project.core.*
import ru.tpu.project.core.service.*
import ru.tpu.project.infra.client.infinity.InfinityConfig
import ru.tpu.project.infra.client.infinity.InfinityEmbeddingClient
import ru.tpu.project.infra.client.meilisearch.MeilisearchConfig
import ru.tpu.project.infra.client.meilisearch.MeilisearchProjectClient
import ru.tpu.project.infra.client.meilisearch.MeilisearchRawClient

import scala.concurrent.duration.*

object ModulesBuilder:
  private val infinityTimeout = 10.minutes

  def make[F[_]: Async: Network](
    secrets: Secrets,
    httpClient: Client[F],
    repo: Transactor[F]
  )(using Logger[F]
  ): Resource[F, Modules[F]] =
    for {
      infinityClient <- EmberClientBuilder
        .default[F]
        .withTimeout(infinityTimeout)
        .withIdleConnectionTime(infinityTimeout + 1.minute)
        .build
      xa = repo
      meiliRaw = MeilisearchRawClient.impl[F](secrets.meilisearchConfig, httpClient)
      searchClient = MeilisearchProjectClient.impl[F](meiliRaw, "projects")
      _ <- Resource.eval(searchClient.setupIndex)
      embeddingClient = InfinityEmbeddingClient.impl[F](secrets.infinityConfig, infinityClient)

      tokensBuilder = infra.crypto.TokensBuilder
        .impl[F](secrets.tokensBuilderKey)
      given algebra.crypto.Hasher = infra.crypto.Sha256Hasher.impl

      tokenEncryptor = infra.crypto.AesGcmTokenEncryptor
        .impl(secrets.tokensEncryptionKey)

      securityCookiesProvider = infra.http.SecurityCookiesProvider
        .developmentImpl

      uniApiClient = infra.client.uniMock.MockAPIClient.impl[F]()
      userRepo = infra.repository.UserDoobie.impl(xa, requireSeededIdentity = true)
      sessionRepo = infra.repository.SessionDoobie.impl(xa)
      oauthSessionRepo = infra.repository.OauthSessionsDoobie.impl(xa)
      projectRepo = infra.repository.ProjectDoobie.impl(xa)
      partnerRepo = infra.repository.PartnerDoobie.impl(xa)
      skillsRepo = infra.repository.SkillsDoobie.impl(xa)
      tagRepo = infra.repository.TagDoobie.impl(xa)
      tagGroupRepo = infra.repository.TagGroupDoobie.impl(xa)
      platformRepo = infra.repository.PlatformDoobie.impl(xa)
      checkpointRepo = infra.repository.CheckpointDoobie.impl(xa)
      roleTypeRepo = infra.repository.RoleTypeDoobie.impl(xa)
      applicationRepo = infra.repository.ApplicationDoobie.impl(xa)
      likeRepo = infra.repository.LikeDoobie.impl(xa)
      sprintRepo = infra.repository.SprintDoobie.impl(xa)
      hoursRepo = infra.repository.SprintStudentHoursDoobie.impl(xa)
      walletRepo = infra.repository.StudentWalletDoobie.impl(xa)
      complaintRepo = infra.repository.ComplaintDoobie.impl(xa)
      overrideRepo = infra.repository.ProjectOverrideDoobie.impl(xa)
      draftRepo = infra.repository.ProjectDraftDoobie.impl(xa)
      proposalRepo = infra.repository.ProjectProposalDoobie.impl(xa)

      authServiseAlg = auth.AuthService.impl(
        tokensBuilder,
        uniApiClient,
        userRepo,
        sessionRepo,
        oauthSessionRepo,
        tokenEncryptor
      )

      checkCapabilities = service.common.CheckCapabilities.impl(userRepo)

      userServiceAlg = service.user.UserService.impl(userRepo, checkCapabilities)

      proposalServiceAlg = service.project.ProposalService.impl(proposalRepo, projectRepo, platformRepo, checkCapabilities, searchClient)
      projectServiceAlg = service.project.ProjectService.impl(projectRepo, userRepo, checkCapabilities, searchClient, likeRepo, applicationRepo, skillsRepo, platformRepo, proposalServiceAlg)
      projectDraftServiceAlg = service.project.ProjectDraftService.impl(draftRepo)
      applicationServiceAlg = service.application.ApplicationService.impl(applicationRepo, projectRepo, userRepo, checkCapabilities)
      partnerServiceAlg = service.partner.PartnerService.impl(partnerRepo, checkCapabilities)
      skillsServiceAlg = service.skill.SkillsService.impl(skillsRepo, checkCapabilities)
      tagGroupServiceAlg = service.tag.TagGroupService.impl(tagGroupRepo, checkCapabilities)
      tagServiceAlg = service.tag.TagService.impl(tagRepo, tagGroupRepo, checkCapabilities)
      platformServiceAlg = service.platform.PlatformService.impl(platformRepo, checkCapabilities)
      checkpointServiceAlg = service.checkpoint.CheckpointService.impl(checkpointRepo, checkCapabilities)
      projectRoleTypeServiceAlg = service.projectRoleType.ProjectRoleTypeService.impl(roleTypeRepo, checkCapabilities)
      sprintServiceAlg = service.sprint.SprintService.impl(projectRepo, sprintRepo)
      timesheetServiceAlg = service.timesheet.TimesheetService.impl(projectRepo, sprintRepo, hoursRepo, overrideRepo, userRepo)
      scoreServiceAlg = service.score.ScoreService.impl(walletRepo, userRepo)
      complaintServiceAlg = service.complaint.ComplaintService.impl(complaintRepo, userRepo)

      fileStorage = infra.storage.LocalFileStorage.impl[F](secrets.uploadDir)

      modules = Modules[F](
        tokensBuilder,
        authServiseAlg,
        userServiceAlg,
        projectServiceAlg,
        proposalServiceAlg,
        projectDraftServiceAlg,
        applicationServiceAlg,
        partnerServiceAlg,
        skillsServiceAlg,
        checkpointServiceAlg,
        tagServiceAlg,
        tagGroupServiceAlg,
        platformServiceAlg,
        projectRoleTypeServiceAlg,
        sprintServiceAlg,
        timesheetServiceAlg,
        scoreServiceAlg,
        complaintServiceAlg,
        securityCookiesProvider,
        oauthSessionRepo,
        userRepo,
        sessionRepo,
        uniApiClient,
        tokenEncryptor,
        searchClient,
        projectRepo,
        sprintRepo,
        fileStorage,
        embeddingClient,
        secrets.publicBaseUrl
      )
    } yield modules

  case class Secrets(
    tokensBuilderKey: String,
    tokensEncryptionKey: String,
    meilisearchConfig: MeilisearchConfig,
    infinityConfig: InfinityConfig,
    uploadDir: String,
    publicBaseUrl: String
  )
