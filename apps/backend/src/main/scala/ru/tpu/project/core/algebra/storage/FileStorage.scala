package ru.tpu.project.core.algebra.storage

trait FileStorage[F[_]]:
  def store(bytes: Array[Byte], contentType: String): F[String]
  def readBytes(filename: String): F[Option[Array[Byte]]]
