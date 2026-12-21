package ru.tpu.project.infra.client.infinity

import org.http4s.Uri

case class InfinityConfig(
  host: Uri,
  model: String = "sentence-transformers/all-mpnet-base-v2"
)
