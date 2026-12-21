package ru.tpu.project.infra.crypto

import cats.data.OptionT
import cats.effect.Clock
import cats.effect.Sync
import cats.syntax.all.*
import pdi.jwt.Jwt
import pdi.jwt.JwtAlgorithm
import pdi.jwt.JwtClaim

import java.security.SecureRandom
import java.time.Clock as JavaClock
import java.util.Base64

import ru.tpu.project.core.algebra.crypto.TokensBuilder
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.session.SessionRefreshToken
import ru.tpu.project.core.domain.user.UserId

object TokensBuilder:
  def impl[F[_]: Sync: Clock](yourSecretKey: String): TokensBuilder[F] =
    new TokensBuilder[F]:
      private val secretKey = yourSecretKey
      private val algo = JwtAlgorithm.HS256

      override def buildAccessToken(userID: UserId): F[SessionAccessToken] =
        for {
          now <- Clock[F].realTimeInstant
          claim = JwtClaim(
            subject = Some(userID.value.toString),
            issuedAt = Some(now.getEpochSecond),
            expiration = Some(now.plusSeconds(3600).getEpochSecond) // 1 час
          )
        } yield SessionAccessToken(Jwt.encode(claim, secretKey, algo))

      override def decodeAccessToken(
        accessToken: SessionAccessToken
      ): OptionT[F, UserId] =
        for {
          claim <- OptionT.fromOption(
            Jwt.decode(accessToken.value, secretKey, Seq(algo)).toOption
          )
          if claim.isValid(using JavaClock.systemUTC())
          str <- OptionT.fromOption(claim.subject)
          userId <- OptionT.fromOption(UserId.fromOption(str))
        } yield userId

      override def buildRefreshToken: SessionRefreshToken =
        val random = new SecureRandom()
        val bytes = new Array[Byte](64)
        random.nextBytes(bytes)
        SessionRefreshToken(
          Base64.getUrlEncoder.withoutPadding().encodeToString(bytes)
        )
