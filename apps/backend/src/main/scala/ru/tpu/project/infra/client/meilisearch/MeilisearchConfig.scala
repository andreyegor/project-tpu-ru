package ru.tpu.project.infra.client.meilisearch

import org.http4s.Uri

case class MeilisearchConfig(
  host: Uri,
  apiKey: String
)
