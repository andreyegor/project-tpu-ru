package ru.tpu.project.core.algebra.client.embedding

import cats.data.EitherT

import ru.tpu.project.core.domain.error.ClientError

trait EmbeddingClient[F[_]]:
  def embed(texts: List[String]): EitherT[F, ClientError, List[Array[Double]]]
