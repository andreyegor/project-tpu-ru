package ru.tpu.project.infra.client.tpu.implementation

import ru.tpu.project.core.domain.uniapi.oauth.OAuthAccessToken
import ru.tpu.project.core.domain.uniapi.oauth.OAuthRefreshToken

private[tpu] case class OAuthSessionLoginResp(
  access_token: String,
  refresh_token: String
):
  def toOAuthTokens: (OAuthAccessToken, OAuthRefreshToken) =
    (OAuthAccessToken(access_token), OAuthRefreshToken(refresh_token))
