package ru.tpu.project.core.algebra.crypto

trait Hasher:
  def hash(value: String): String
  def verify(hash: String, token: String): Boolean
