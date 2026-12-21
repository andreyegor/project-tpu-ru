package ru.tpu.project.infra.client.tpu.implementation

import ru.tpu.project.core.domain.uniapi.oauth.OAuthAccessToken
import ru.tpu.project.core.domain.uniapi.oauth.OAuthRefreshToken

case class OAuthSessionResp(
  body: OAuthSessionRespBody
):
  def toOAuthTokens: (OAuthAccessToken, OAuthRefreshToken) =
    (OAuthAccessToken(body.token), OAuthRefreshToken(body.refresh_token))

private[tpu] case class OAuthSessionRespBody(
  token: String,
  refresh_token: String
)
