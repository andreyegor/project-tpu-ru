package ru.tpu.project.http.routes.partner

import cats.effect.Async
import cats.implicits.toBifunctorOps
import cats.implicits.toFunctorOps
import io.circe.generic.auto.deriveDecoder
import org.http4s.*
import sttp.tapir.*
import sttp.tapir.json.circe.jsonBody

import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.domain.partner.*
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.service.partner.*
import ru.tpu.project.http.common.TapirCommon.serverInterpreter
import ru.tpu.project.http.middleware.AuthenticationMiddleware
import ru.tpu.project.http.routes.partner.PartnerErrors.createPartnerErrorOutput
import ru.tpu.project.http.routes.partner.PartnerErrors.getPartnerErrorOutput

object PartnerRoutes:
  private val accessCookieInput = cookie[Option[SessionAccessToken]]("accessToken")

  // GET /api/partners/{partnerId}
  private val getPartnerEndpoint = endpoint.get
    .in(
      "partners" / path[String]("partnerId")
        .mapDecode(s =>
          ProjectPartnerId.fromString(s) match
            case Some(id) => sttp.tapir.DecodeResult.Value(id)
            case None => sttp.tapir.DecodeResult.Error(s, new IllegalArgumentException("Invalid ProjectPartnerId"))
        )(_.value)
    )
    .out(jsonBody[PartnerResponse])
    .errorOut(getPartnerErrorOutput)

  // POST /api/partners
  private val createPartnerEndpoint = endpoint.post
    .in("partners")
    .in(jsonBody[CreatePartnerRequest].description("Данные для создания партнера"))
    .out(jsonBody[CreatePartnerResponse].description("Созданный партнер"))
    .errorOut(createPartnerErrorOutput)

  // GET /api/partners
  private val findPartnersEndpoint = endpoint.get
    .in("partners")
    .in(query[String]("query").description("Поисковый запрос").default(""))
    .in(query[Int]("offset").description("Смещение").default(0).validate(Validator.min(0)))
    .in(query[Int]("limit").description("Лимит результатов").default(10).validate(Validator.inRange(1, 100)))
    .out(jsonBody[PartnerListResponse])
    .errorOut(getPartnerErrorOutput)

  def publicEndpoints: List[AnyEndpoint] =
    List(findPartnersEndpoint, getPartnerEndpoint).map(_.tag("partners"))

  def authedEndpoints: List[AnyEndpoint] =
    List(createPartnerEndpoint).map(_.tag("partners"))

  def routes[F[_]: Async](
    partnerService: PartnerService[F],
    tokensBuilder: TokensBuilder[F]
  ): HttpRoutes[F] =
    val getPartnerServer = getPartnerEndpoint.serverLogic { partnerId =>
      partnerService.getPartner(partnerId).value.map(_.leftMap(_.toTapir))
    }

    val findPartnersServer = findPartnersEndpoint.serverLogic { case (query, offset, limit) =>
      partnerService
        .findPartners(query, offset, limit)
        .value
        .map(_.leftMap(_.toTapir))
    }

    val postPartnerServer = createPartnerEndpoint
      .securityIn(accessCookieInput)
      .serverSecurityLogic(AuthenticationMiddleware.securityLogic(tokensBuilder))
      .serverLogic { (adminId: UserId) => payload =>
        partnerService
          .createPartner(adminId, payload)
          .value
          .map(_.leftMap(_.toTapir))
      }

    serverInterpreter[F].toRoutes(List(getPartnerServer, postPartnerServer, findPartnersServer))
