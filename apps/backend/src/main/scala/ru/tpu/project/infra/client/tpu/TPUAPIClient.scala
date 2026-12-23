package ru.tpu.project.infra.client.tpu

import cats.data.EitherT
import cats.effect.Async
import cats.effect.Clock
import cats.effect.kernel.Sync
import cats.syntax.all.*
import io.circe.Decoder
import io.circe.generic.auto.*
import org.http4s.*
import org.http4s.circe.*
import org.http4s.circe.CirceEntityDecoder.circeEntityDecoder
import org.http4s.client.Client
import org.http4s.headers.*
import org.typelevel.ci.CIStringSyntax
import scala.concurrent.duration.*

import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeoutException

import ru.tpu.project.core.algebra.client.university.UniversityApi
import ru.tpu.project.core.algebra.crypto.TokenEncryptor
import ru.tpu.project.core.domain.common.strings.LimitedString
import ru.tpu.project.core.domain.error.ClientError
import ru.tpu.project.core.domain.uniapi.*
import ru.tpu.project.core.domain.uniapi.oauth.OAuthAccessToken
import ru.tpu.project.core.domain.uniapi.oauth.OAuthRefreshToken
import ru.tpu.project.core.domain.uniapi.oauth.OauthLongTermSession
import ru.tpu.project.core.domain.uniapi.oauth.OauthShortTermSession
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.infra.client.tpu.implementation.*

object TPUAPIClient:
  def impl[F[_]: Async: Clock](
    config: TPUAPIConfig,
    httpClient: Client[F],
    tokenEncryptor: TokenEncryptor
  )(using logger: org.typelevel.log4cats.Logger[F]
  ): UniversityApi[F] = new UniversityApi[F]:
    override def login(
      code: String,
      codeVerifier: String,
      redirectUri: Option[String]
    ): EitherT[F, ClientError, OauthShortTermSession] =
      val uri = config.oauthDomain
        .withPath(Uri.Path.unsafeFromString("/access_token"))
        .withQueryParams(
          Map(
            "client_id" -> config.oAuthClientID,
            "client_secret" -> config.oAuthClientSecret,
            "code" -> code,
            "grant_type" -> "authorization_code",
            "code_verifier" -> codeVerifier,
            "redirect_uri" -> redirectUri.getOrElse(config.oAuthRedirectUri.renderString)
          )
        )
      val req = Request[F](Method.GET, uri)
      for {
        _ <- EitherT.liftF(
          Async[F].whenA(redirectUri.isEmpty)(
            logger.warn("Can't get redirect uri, fallback to default.")
          )
        )
        tokens <- autoRun[OAuthSessionLoginResp](req).map(_.toOAuthTokens)
        now <- EitherT.liftF(Clock[F].realTimeInstant)
      } yield
        OauthShortTermSession.create(
          tokens._1,
          tokens._2,
          now
        )

    override def refresh(
      session: OauthLongTermSession
    ): EitherT[F, ClientError, OauthShortTermSession] =
      val decryptedToken = tokenEncryptor.decrypt(session.encryptedToken)
      val uri = config.apiDomain
        .withPath(Uri.Path.unsafeFromString("/v2/auth/token"))
        .withQueryParams(
          Map(
            "apiKey" -> config.apiKey,
            "refresh_token" -> decryptedToken.value
          )
        )
      val req = Request[F](Method.PUT, uri)

      for {
        tokens <- autoRun[OAuthSessionResp](req).map(_.toOAuthTokens)
        now <- EitherT.liftF(Clock[F].realTimeInstant)
      } yield
        OauthShortTermSession.create(
          tokens._1,
          tokens._2,
          now
        )

    override def logout(session: OauthShortTermSession): EitherT[F, ClientError, Unit] =
      val uri = config.apiDomain
        .withPath(Uri.Path.unsafeFromString("/v2/auth/logout"))
      val req = Request[F](Method.POST, uri).withHeaders(
        Header.Raw(ci"apiKey", config.apiKey),
        Authorization(Credentials.Token(AuthScheme.Bearer, session.accessToken.value))
      )
      autoRun[Unit](req).map(_ => ())

    override def getUserData(
      session: OauthShortTermSession
    ): EitherT[F, ClientError, ApiUserData] =
      val userDataUri = config.apiDomain
        .withPath(Uri.Path.unsafeFromString("/v2/client/user/auth/info"))
        .withQueryParam("suppress_response_code", "0")
      val tokenValue = session.accessToken.value
      val userDataReq = Request[F](Method.GET, userDataUri).withHeaders(
        Header.Raw(ci"apiKey", config.apiKey),
        Authorization(Credentials.Token(AuthScheme.Bearer, tokenValue))
      )
      for {
        apiUserResp <- autoRun[ApiUserResp](userDataReq)
        userPicUri = config.apiDomain.withPath(Uri.Path.unsafeFromString(s"/v2/lichnost/foto/${apiUserResp.data.user_id.value}"))
        userPicReq = Request[F](Method.GET, userPicUri).withHeaders(Header.Raw(ci"apiKey", config.apiKey))
        apiProfilePic <- autoRun[ApiProfilePic](userPicReq)
      } yield (apiUserResp.toApiUserData(apiProfilePic.url))

    override def getStudentData(
      session: OauthShortTermSession
    ): EitherT[F, ClientError, Option[ApiStudentData]] =
      val infoStudyUri = config.apiDomain
        .withPath(Uri.Path.unsafeFromString("v2/student/info-study"))
      val infoStudyReq = Request[F](Method.GET, infoStudyUri).withHeaders(
        Header.Raw(ci"apiKey", config.apiKey),
        Authorization(
          Credentials.Token(AuthScheme.Bearer, session.accessToken.value)
        )
      )
      val infoShortUri = config.apiDomain
        .withPath(Uri.Path.unsafeFromString("v2/student/info-short"))
      val infoShortReq = Request[F](Method.GET, infoShortUri).withHeaders(
        Header.Raw(ci"apiKey", config.apiKey),
        Authorization(
          Credentials.Token(AuthScheme.Bearer, session.accessToken.value)
        )
      )

      // TODO сделано по доступной информации
      // Неясно как будет выглядеть информация если человек не был студентом
      // Или студент бывший
      for {
        studyOpt <- EitherT(autoRun[ApiInfoStudyResp](infoStudyReq).value.map {
          case Right(some) => Right(Some(some))
          case Left(_: ClientError.InvalidJson) => Right(None)
          case Left(other) => Left(other)
        })
        shortOpt <- EitherT(autoRun[ApiInfoShortResp](infoShortReq).value.map {
          case Right(some) => Right(Some(some))
          case Left(_: ClientError.InvalidJson) => Right(None)
          case Left(other) => Left(other)
        })
        now <- EitherT.liftF(Clock[F].realTimeInstant)
      } yield
        for {
          study <- studyOpt.map(_.data.studies)
          short <- shortOpt.map(_.data.studies)
          studyMap = study.map(st => (st.id, st)).toMap
          zipped = short.flatMap(sh => studyMap.get(sh.id).map(st => (st, sh)))
          filtered = zipped.filter { case (st, sh) =>
            st.course.isDefined && sh.school.isDefined && !st.isGraduated(now)
          }
          actual <- filtered.maxByOption(_(0).id)
          group = actual(0).group
          course <- actual(0).course
          school <- actual(1).school
        } yield
          ApiStudentData(
            course,
            school,
            LimitedString.unsafe[0, 63](group)
          )

    private def autoRun[D: Decoder](
      req: Request[F]
    ): EitherT[F, ClientError, D] =
      // Transport failures can contain query credentials. Do not retry an unknown failure with a one-time code.
      EitherT(
        retryWithBackoff(executeRequest[D](req)).handleErrorWith { e =>
          logger.error(s"${e.getClass.getSimpleName} executing ${req.method} ${req.uri.path}") >>
            Sync[F].pure(Left(ClientError.UnexpectedStatus("UPSTREAM_ERROR", "Request to the university API failed")))
        }
      )

    private def executeRequest[D: Decoder](
      req: Request[F]
    ): F[Either[ClientError, D]] =
      httpClient
        .run(req)
        .use { resp =>
          resp.status match
            case Status.Ok =>
              resp.as[D].attempt.map:
                case Right(value) => Right(value)
                case Left(_) => Left(ClientError.InvalidJson("UPSTREAM_INVALID_JSON", "Failed to parse the response body from the university API"))

            case Status.Unauthorized | Status.Forbidden =>
              // Здесь и далее `UPSTREAM` в коде говорит о том, что ошибка произошла не на стороне бэкенда, а на стороннем API, от которого ожидался ответ
              val error = ClientError.AuthFailed("UPSTREAM_AUTH_FAILED", "Authentication with the university API failed")
              logger.error(s"Auth failed for request ${req.method} ${req.uri.path}, status=${resp.status.code}") >>
                Sync[F].pure(Left(error))

            case Status.BadRequest =>
              val error = ClientError.BadRequest("UPSTREAM_BAD_REQUEST", "Invalid request sent to the university API")
              logger.error(s"Bad request for ${req.method} ${req.uri.path}, status=${resp.status.code}") >>
                Sync[F].pure(Left(error))

            case other =>
              val error = ClientError.UnexpectedStatus("UPSTREAM_UNEXPECTED_STATUS", "The university API returned an unexpected HTTP status")
              logger.error(s"Unexpected status for ${req.method} ${req.uri.path}, status=${other.code}") >>
                Sync[F].pure(Left(error))
        }
        .handleErrorWith:
          case _: TimeoutException | _: SocketTimeoutException | _: SocketException =>
            val error = ClientError.Timeout("UPSTREAM_TIMEOUT", "Connection to the university API timed out or was refused")
            logger.error(s"Timeout/Connection error for ${req.method} ${req.uri.path}") >>
              Sync[F].pure(Left(error))
          case _: org.http4s.InvalidMessageBodyFailure | _: org.http4s.MalformedMessageBodyFailure =>
            val error = ClientError.InvalidJson("UPSTREAM_INVALID_JSON", "Failed to parse the response body from the university API")
            logger.error(s"Invalid JSON response for ${req.method} ${req.uri.path}") >>
              Sync[F].pure(Left(error))

    private def retryWithBackoff[A](
      fa: F[Either[ClientError, A]],
      delay: FiniteDuration = 100.millis,
      maxRetries: Int = 3
    ): F[Either[ClientError, A]] =
      def go(retriesLeft: Int): F[Either[ClientError, A]] =
        if retriesLeft <= 0 then fa
        else
          fa.flatMap:
            case result @ Right(_) => Sync[F].pure(result)
            case error @ Left(
                _: ClientError.Timeout | _: ClientError.UnexpectedStatus
              ) =>
              if retriesLeft > 1 then
                cats.effect.Temporal[F].sleep(delay) >> go(retriesLeft - 1)
              else Sync[F].pure(error)
            case error => Sync[F].pure(error)

      go(maxRetries)
