package ru.tpu.project.infra.client.tpu

import org.http4s.Uri

case class TPUAPIConfig(
  apiDomain: Uri,
  oauthDomain: Uri,
  oAuthRedirectUri: Uri,
  apiKey: String,
  oAuthClientID: String,
  oAuthClientSecret: String
)
