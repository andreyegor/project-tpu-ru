package ru.tpu.project.core.algebra.crypto

import cats.data.OptionT

import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.session.SessionRefreshToken
import ru.tpu.project.core.domain.user.UserId

trait TokensBuilder[F[_]]:
  def buildAccessToken(userId: UserId): F[SessionAccessToken]
  def decodeAccessToken(accessToken: SessionAccessToken): OptionT[F, UserId]
  def buildRefreshToken: SessionRefreshToken
