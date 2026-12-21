package ru.tpu.project.infra.crypto

import java.security.MessageDigest
import java.util.Base64

import ru.tpu.project.core.algebra.crypto.Hasher

object Sha256Hasher:
  def impl: Hasher = new Hasher:
    override def hash(value: String): String =
      val digest = MessageDigest.getInstance("SHA-256")
      val bytes = value.getBytes("UTF-8")
      val hashBytes = digest.digest(bytes)
      Base64.getEncoder.encodeToString(hashBytes)

    override def verify(hash: String, value: String): Boolean =
      val computedHash = this.hash(value)
      MessageDigest.isEqual(
        Base64.getDecoder.decode(hash),
        Base64.getDecoder.decode(computedHash)
      )
